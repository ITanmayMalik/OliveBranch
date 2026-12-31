// Remembers the public account key of everyone a plan was encrypted for, and notices when the server hands out a
// different one (issue #32). Kept only in this browser. Android follows the same rules in KeyPins.kt.

export type AccountKey = { keyId: string; epoch: number; publicKey: string };
type Pin = AccountKey & { pending?: AccountKey };
type Pins = Record<string, Pin>;

const storageName = (viewerUid: string) => `olive.keyPins.${viewerUid}`;
/** Used when the browser refuses storage, so a change is still noticed until the page closes. */
const memory = new Map<string, string>();
const listeners = new Set<() => void>();
let revision = 0;

function load(viewerUid: string): Pins {
  const name = storageName(viewerUid);
  try {
    return JSON.parse(memory.get(name) ?? localStorage.getItem(name) ?? "{}") as Pins;
  } catch {
    return {};
  }
}

function store(viewerUid: string, pins: Pins) {
  const name = storageName(viewerUid);
  const value = JSON.stringify(pins);
  try {
    localStorage.setItem(name, value);
    memory.delete(name);
  } catch {
    memory.set(name, value);
  }
  revision++;
  listeners.forEach((listener) => listener());
}

const asKey = (value: unknown): AccountKey | null => {
  const key = value as Partial<AccountKey> | null | undefined;
  return key && typeof key.keyId === "string" && typeof key.epoch === "number" && typeof key.publicKey === "string" &&
    key.publicKey ? { keyId: key.keyId, epoch: key.epoch, publicKey: key.publicKey } : null;
};

/**
 * Compares a key from the server with the remembered one, remembering it the first time. Returns the key that plan
 * text may be encrypted for: the server's, or the remembered one while a different key has not been accepted.
 *
 * @param own This account's unlocked keys. A new key of one's own that they already hold needs no question.
 */
export function pinKey(
  viewerUid: string, uid: string, value: unknown, own?: { keyId: string; epoch: number } | null,
): { key: AccountKey; changed: boolean } | null {
  const server = asKey(value);
  if (!server) return null;
  const pins = load(viewerUid);
  const pin = pins[uid];
  const ownReset = uid === viewerUid && pin && pin.keyId !== server.keyId &&
    own?.keyId === server.keyId && own.epoch === server.epoch;
  if (!pin || pin.publicKey === server.publicKey || ownReset) {
    if (!pin || pin.pending || pin.keyId !== server.keyId || pin.epoch !== server.epoch ||
        pin.publicKey !== server.publicKey) {
      store(viewerUid, { ...pins, [uid]: server });
    }
    return { key: server, changed: false };
  }
  if (pin.pending?.publicKey !== server.publicKey) store(viewerUid, { ...pins, [uid]: { ...pin, pending: server } });
  return { key: asKey(pin)!, changed: true };
}

/** The keys waiting for the person to accept them. */
export function keyChanges(viewerUid: string): { uid: string; publicKey: string }[] {
  return Object.entries(load(viewerUid))
    .flatMap(([uid, pin]) => pin.pending ? [{ uid, publicKey: pin.pending.publicKey }] : []);
}

/** Trusts the new key the person was shown. A key that changed again since then is asked about again. */
export function acceptKeyChange(viewerUid: string, uid: string, publicKey: string) {
  const pins = load(viewerUid);
  const pending = pins[uid]?.pending;
  if (pending?.publicKey === publicKey) store(viewerUid, { ...pins, [uid]: pending });
}

export const keyPinsRevision = () => revision;
export function subscribeKeyPins(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

/**
 * For the copy sent with SOS: records the administrators' keys and any change. The copy still goes to the keys the
 * server gave, because an administrator must be able to open it. Never throws.
 */
export function noteRecipientKeys(viewerUid: string, recipients: { uid: string; accountKeyset?: unknown }[]) {
  try {
    for (const { uid, accountKeyset } of recipients) pinKey(viewerUid, uid, accountKeyset);
  } catch {
    // The alert's plan copy matters more than the record.
  }
}
