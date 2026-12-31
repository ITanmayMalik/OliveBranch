// Remembers the public account key of everyone a plan was encrypted for, and notices when the server hands out a
// different one (issue #32). Kept only in this browser. Android follows the same rules in KeyPins.kt.

export type AccountKey = { keyId: string; epoch: number; publicKey: string };
type Pin = AccountKey & { pending?: AccountKey };
type Pins = Record<string, Pin>;

const prefix = "olive.keyPins.";
const storageName = (viewerUid: string) => prefix + viewerUid;
const listeners = new Set<() => void>();
let revision = 0;

function load(viewerUid: string): Pins {
  try {
    const raw = localStorage.getItem(storageName(viewerUid));
    const pins: Pins = JSON.parse(raw ?? "{}");
    if (pins && typeof pins === "object" && !Array.isArray(pins) &&
        Object.values(pins).every(pin => asKey(pin) && (!("pending" in pin) || asKey(pin.pending)))) {
      return pins;
    }
  } catch {
    // Do not expose stored data in a parser error or replace an unreadable record.
  }
  throw new Error("Cannot read remembered encryption keys. Nothing was saved.");
}

function notify() {
  revision++;
  listeners.forEach((listener) => listener());
}

function store(viewerUid: string, pins: Pins) {
  localStorage.setItem(storageName(viewerUid), JSON.stringify(pins));
  notify();
}

/** A lock can be reversed. Only erase this browser's records after confirmed deletion. */
export async function purgeDeletedPins(state: (uid: string) => Promise<unknown>) {
  const names = Array.from({ length: localStorage.length }, (_, i) => localStorage.key(i));
  for (const name of names) {
    if (!name?.startsWith(prefix)) continue;
    try {
      if (await state(name.slice(prefix.length)) === "erased") {
        localStorage.removeItem(name);
        notify();
      }
    } catch {
      // Try again on a later visit.
    }
  }
}

const asKey = (value: unknown): AccountKey | null => {
  const key = value as Partial<AccountKey> | null | undefined;
  return key && typeof key.keyId === "string" && key.keyId &&
    typeof key.epoch === "number" && Number.isSafeInteger(key.epoch) && key.epoch > 0 &&
    typeof key.publicKey === "string" && key.publicKey ? { keyId: key.keyId, epoch: key.epoch, publicKey: key.publicKey } : null;
};

const same = (a: AccountKey | undefined | null, b: AccountKey) =>
  a?.keyId === b.keyId && a.epoch === b.epoch && a.publicKey === b.publicKey;

/**
 * Compares a key from the server with the remembered one, remembering it the first time. Returns the key that plan
 * text may be encrypted for: the server's, or the remembered one while a different key has not been accepted.
 *
 * @param own This account's unlocked keys. A new key of one's own that they already hold needs no question.
 */
export function pinKey(
  viewerUid: string, uid: string, value: unknown, own?: AccountKey | null,
): { key: AccountKey; changed: boolean } | null {
  const server = asKey(value);
  if (!server) return null;
  const pins = load(viewerUid);
  const pin = Object.hasOwn(pins, uid) ? pins[uid] : undefined;
  const ownReset = uid === viewerUid && same(own, server);
  if (!pin || same(pin, server) || ownReset) {
    if (!pin || pin.pending || !same(pin, server)) store(viewerUid, { ...pins, [uid]: server });
    return { key: server, changed: false };
  }
  if (!same(pin.pending, server)) store(viewerUid, { ...pins, [uid]: { ...pin, pending: server } });
  return { key: asKey(pin)!, changed: true };
}

/** The keys waiting for the person to accept them. */
export function keyChanges(viewerUid: string): (AccountKey & { uid: string })[] {
  try {
    return Object.entries(load(viewerUid))
      .flatMap(([uid, pin]) => pin.pending ? [{ uid, ...asKey(pin.pending)! }] : []);
  } catch {
    return [];
  }
}

/** Trust only the exact key and metadata shown by this warning. */
export function acceptKeyChange(viewerUid: string, change: AccountKey & { uid: string }): boolean {
  try {
    const pins = load(viewerUid);
    const pending = pins[change.uid]?.pending;
    if (!pending || !same(pending, change)) return false;
    store(viewerUid, { ...pins, [change.uid]: asKey(pending)! });
    return true;
  } catch {
    return false;
  }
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
