// Encrypted safety plan sections (issue #32). This build only reads them; it cannot write them yet.
// Android reads the same envelope in SafetyPlanSeal.kt, and both are tested against safety-plan-seal-v1.json.
import { accountKeysetWrappers, fromBase64, type UnlockedAccountKeyset } from "./AccountKeysetCrypto";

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
