// Encrypted safety plan text (issue #32). Plan sections are only read so far; the copy sent with SOS is also written.
// Android uses the same envelope in SafetyPlanSeal.kt, and both are tested against safety-plan-seal-v1.json.
import {
  accountKeysetWrappers, fromBase64, toBase64, type AccountWrappedKey, type UnlockedAccountKeyset,
} from "./AccountKeysetCrypto";

const PREFIX = '{"oliveSealed":1,';

export const isSealed = (value: unknown): value is string =>
  typeof value === "string" && value.startsWith(PREFIX);

/** Binds the text to one owner and one section, so it cannot be moved to another. */
const aad = (ownerUid: string, key: string) =>
  new TextEncoder().encode(`olivebranch.planSection|1|${ownerUid}|${key}`);

/** The section text, or null when this account has no key for it, the keys are locked or it is damaged. */
export async function openSealed(
  ownerUid: string,
  key: string,
  value: string,
  viewerUid: string,
  keyset: UnlockedAccountKeyset | null,
): Promise<string | null> {
  try {
    const envelope = JSON.parse(value) as { keys?: Record<string, unknown>; payload?: unknown };
    if (!isSealed(value) || typeof envelope.payload !== "string") return null;
    const raw = await accountKeysetWrappers.unwrap(viewerUid, envelope.keys?.[viewerUid], keyset);
    if (!raw) return null;
    try {
      const payload = fromBase64(envelope.payload);
      const content = await crypto.subtle.importKey("raw", raw as BufferSource, "AES-GCM", false, ["decrypt"]);
      return new TextDecoder().decode(await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: payload.slice(0, 12), additionalData: aad(ownerUid, key) },
        content,
        payload.slice(12),
      ));
    } finally {
      raw.fill(0);
    }
  } catch {
    return null;
  }
}

/**
 * Encrypts text under a new key, with one copy of that key for each reader's public account key.
 * A reader whose key is unusable is left out. Fails when nobody is left who could open the text.
 */
export async function sealText(
  ownerUid: string,
  key: string,
  text: string,
  readers: { uid: string; accountKeyset?: object | null }[],
): Promise<string> {
  const raw = crypto.getRandomValues(new Uint8Array(32));
  try {
    const keys: Record<string, AccountWrappedKey> = {};
    for (const { uid, accountKeyset } of readers) {
      if (!accountKeyset) continue;
      try {
        keys[uid] = await accountKeysetWrappers.wrap(uid, raw, { ...accountKeyset, ownerUid: uid });
      } catch {
        // The other readers can still open it.
      }
    }
    if (!Object.keys(keys).length) throw new Error("Nobody can open this text.");
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const content = await crypto.subtle.importKey("raw", raw as BufferSource, "AES-GCM", false, ["encrypt"]);
    const encrypted = new Uint8Array(await crypto.subtle.encrypt(
      { name: "AES-GCM", iv, additionalData: aad(ownerUid, key) }, content, new TextEncoder().encode(text)));
    const payload = new Uint8Array(iv.length + encrypted.length);
    payload.set(iv);
    payload.set(encrypted, iv.length);
    // The server recognizes this exact start.
    return JSON.stringify({ oliveSealed: 1, payload: toBase64(payload), keys });
  } finally {
    raw.fill(0);
  }
}
