// Web app users: creates discreet safe-app entry links.
import { cloudMode, firebase } from "./AccountService";
import { database } from "./LocalDataStore";
import { readCover, writeCover } from "./CoverStateStore";
import { toBase64 } from "./EncryptionService";
import { entryLinkUrl } from "../sites/SiteRouting";
import { tokenDigest, validEntryToken } from "./EntryTokenPolicy";
export { tokenDigest, validEntryToken } from "./EntryTokenPolicy";
const newToken = () => toBase64(crypto.getRandomValues(new Uint8Array(32)))
  .replaceAll("+", "-")
  .replaceAll("/", "_")
  .replace(/=+$/, "");
// Creates a new shared link for this account. The old one stops working everywhere.
export async function issueEntryLink(uid: string) {
  const token = newToken();
  const hash = await tokenDigest(token);
  // Cloud links use the signed-in account key; local demos use a browser-only key.
  if (cloudMode) {
    const { db, auth } = await firebase();
    if (auth.currentUser?.uid !== uid)
      throw new Error("Sign in again to create a link.");
    const { doc, setDoc, serverTimestamp } = await import("firebase/firestore");
    await setDoc(doc(db, "webEntryLinks", uid), {
      tokenHash: hash,
      updatedAt: serverTimestamp(),
    });
  }
  await keepToken(uid, token, hash, hash);
  return entryLinkUrl(token, location.origin);
}
// Remembers the token in this browser, with the account's shared link as it was at that moment.
async function keepToken(uid: string, token: string, hash: string, shared: string) {
  const db = await database;
  await db.put("device", hash, `entry-hash:${uid}`);
  await db.put("device", shared, `entry-shared:${uid}`);
  await writeCover(`${uid}:personal-link`, token);
}
// Gives this browser its own way to the PIN. The PINs in other browsers keep working,
// because the account's shared link stays the same until the user replaces it.
export async function ensureBrowserEntry(uid: string) {
  const saved = await savedEntryLink(uid);
  if (saved) return saved;
  if (!cloudMode) return issueEntryLink(uid);
  const { db, auth } = await firebase();
  if (auth.currentUser?.uid !== uid) throw new Error("Sign in again to set up this browser.");
  const { doc, getDoc } = await import("firebase/firestore");
  const shared = (await getDoc(doc(db, "webEntryLinks", uid))).data()?.tokenHash;
  if (typeof shared !== "string") return issueEntryLink(uid);
  const token = newToken();
  await keepToken(uid, token, await tokenDigest(token), shared);
  return entryLinkUrl(token, location.origin);
}
// The link the user may copy to another device. A link that only works in this browser is not offered.
export async function sharedEntryLink(uid: string) {
  const saved = await savedEntryLink(uid);
  if (!saved) return null;
  const db = await database;
  return (await db.get("device", `entry-hash:${uid}`)) === (await db.get("device", `entry-shared:${uid}`)) ? saved : null;
}
// Checks that a private entry link belongs to this account and is still active.
export async function verifyEntryLink(
  uid: string,
  token: string,
  localOnly = false,
) {
  if (!validEntryToken(token)) return false;
  const hash = await tokenDigest(token);
  if (cloudMode && !localOnly) {
    const { db, auth } = await firebase();
    if (auth.currentUser?.uid !== uid) return false;
    const { doc, getDoc } = await import("firebase/firestore");
    const saved = await getDoc(doc(db, "webEntryLinks", uid));
    const shared = saved.data()?.tokenHash;
    const local = await database;
    if (shared === hash) {
      await keepToken(uid, token, hash, shared);
      return true;
    }
    // This browser's own token counts for as long as the shared link has not been replaced.
    return typeof shared === "string" && (await local.get("device", `entry-hash:${uid}`)) === hash &&
      (await local.get("device", `entry-shared:${uid}`)) === shared;
  }
  return (await (await database).get("device", `entry-hash:${uid}`)) === hash;
}
// Reads the private entry link saved in this browser and verifies it before use.
export async function savedEntryLink(uid: string) {
  const token = await readCover<string | null>(`${uid}:personal-link`, null);
  if (!token) return null;
  return (await verifyEntryLink(uid, token))
    ? entryLinkUrl(token, location.origin)
    : null;
}
