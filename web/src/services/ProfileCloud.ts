// Reads and writes accounts/{uid}/profile.json, encrypting its private fields when switched on (issue #32).
import { accountKeysetSession, firebase } from "./AccountService";
import { encryptionSwitches } from "./EncryptionSwitches";
import { database } from "./LocalDataStore";
import {
  needsUpkeep, openProfile, prepareProfile, verifiedCopy, type EncryptionSwitches, type ProfileKeys, type SealMark,
} from "./ProfilePrivacy";
import { isSealed, openSealed } from "./SafetyPlanSeal";
import { readStoredObject } from "./StoredAccountJson";
import type { Profile } from "../domain/DomainModels";

type Current = { stored: Partial<Profile>; mark: SealMark; generation: string | null };

/** This account's keys, or null when they are not unlocked in this tab. */
export async function profileKeys(uid: string): Promise<ProfileKeys> {
  const keyset = accountKeysetSession.current(uid);
  if (!keyset) return null;
  try {
    const { db } = await firebase();
    const { doc, getDoc } = await import("firebase/firestore");
    const directory = (await getDoc(doc(db, "accountKeyDirectories", uid))).data();
    return directory && directory.keyId === keyset.keyId && directory.epoch === keyset.epoch
      ? { keyset, directory } : null;
  } catch {
    return null;
  }
}

async function profileReference(uid: string) {
  const { storage } = await firebase();
  const { ref } = await import("firebase/storage");
  return ref(storage, `accounts/${uid}/profile.json`);
}

/** The profile as the account holds it now, or null when there is none. */
export async function readCurrentProfile(uid: string): Promise<Current | null> {
  const { getBytes, getMetadata } = await import("firebase/storage");
  const reference = await profileReference(uid);
  try {
    // The version is read first: a change in between then makes the upload fail instead of being lost.
    const metadata = await getMetadata(reference);
    const stored = readStoredObject(await getBytes(reference, 65536)) as Partial<Profile> | null;
    if (!stored) throw new Error("The existing profile could not be read.");
    return {
      stored,
      mark: (metadata.customMetadata?.sealed as SealMark | undefined) ?? null,
      generation: metadata.generation ?? null,
    };
  } catch (error) {
    if ((error as { code?: string }).code === "storage/object-not-found") return null;
    throw error;
  }
}

async function upload(uid: string, stored: Partial<Profile>, mark: SealMark, generation: string | null) {
  const { uploadBytes } = await import("firebase/storage");
  await uploadBytes(
    await profileReference(uid),
    new TextEncoder().encode(JSON.stringify(stored, null, 2)),
    {
      contentType: "application/json",
      customMetadata: {
        schemaVersion: "2", format: "pretty-json",
        ...(mark ? { sealed: mark } : {}),
        // The storage rules refuse the upload when the account holds a newer version.
        ...(generation ? { baseGeneration: generation } : {}),
      },
    },
  );
}

/**
 * Saves `next` over `current`, then downloads it again and opens it. Only a copy that opened to the same details is
 * marked verified, which starts the wait before the readable fields may be removed.
 *
 * @returns The profile exactly as it was stored.
 */
export async function writeProfile(
  uid: string, next: Profile, current: Current | null, switches?: EncryptionSwitches | null,
): Promise<Partial<Profile>> {
  const on = switches === undefined ? await encryptionSwitches() : switches;
  const keys = await profileKeys(uid);
  const { stored, mark } = await prepareProfile(next, current?.stored ?? null, current?.mark ?? null, uid, on, keys);
  await upload(uid, stored, mark, current?.generation ?? null);
  const envelope = stored.encryptedPrivate as { sealed?: unknown; verifiedAt?: number } | undefined;
  if (on?.encryptProfiles && keys && envelope?.sealed && !envelope.verifiedAt) {
    try {
      const saved = await readCurrentProfile(uid);
      if (saved && await verifiedCopy(saved.stored, next, uid, keys)) {
        const verified = { ...saved.stored, encryptedPrivate: { ...saved.stored.encryptedPrivate, verifiedAt: on.now } };
        await upload(uid, verified, mark, saved.generation);
        return verified;
      }
    } catch {
      // The profile is saved. It is verified the next time.
    }
  }
  return stored;
}

const offlineKey = (uid: string) => `profilePrivate:${uid}`;
const aes = (raw: Uint8Array) =>
  crypto.subtle.importKey("raw", raw as BufferSource, "AES-GCM", false, ["encrypt", "decrypt"]);

/**
 * Fills a stored profile with its private fields. An opened copy is also kept in this browser, encrypted with the
 * value its PIN protects, so an SOS report can include it when the account keys are locked.
 */
export async function openCloudProfile(uid: string, stored: Profile, raw: Uint8Array): Promise<Profile> {
  if (!(stored.encryptedPrivate as { cleaned?: boolean } | undefined)?.cleaned) return stored;
  const { profile, locked } = await openProfile(stored, uid, await profileKeys(uid));
  try {
    const store = await database;
    if (!locked) {
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await aes(raw),
        new TextEncoder().encode(JSON.stringify(profile)));
      await store.put("device", { iv, data }, offlineKey(uid));
      return profile;
    }
    const saved = await store.get("device", offlineKey(uid)) as { iv: Uint8Array; data: ArrayBuffer } | undefined;
    if (saved) {
      const copy = JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: saved.iv as BufferSource }, await aes(raw), saved.data))) as Profile;
      return {
        ...stored, abuserName: copy.abuserName, situation: copy.situation, affectedNames: copy.affectedNames,
        contacts: copy.contacts, safetyIntake: copy.safetyIntake, address: copy.address,
      };
    }
  } catch {
    // A missing or unreadable local copy never stops the profile from loading.
    if (!locked) return profile;
  }
  return { ...stored, privateLocked: true };
}

/** Opens the encrypted old and new values the phone records in activity history. */
export async function openHistory<T extends { changes?: { before: string; after: string }[] }>(
  uid: string, rows: T[],
): Promise<T[]> {
  const sealed = rows.some((row) => row.changes?.some((change) => isSealed(change.before) || isSealed(change.after)));
  if (!sealed) return rows;
  const keyset = accountKeysetSession.current(uid);
  // The website never uploads these rows again, so a placeholder cannot replace the stored value.
  const open = async (value: string) => isSealed(value)
    ? await openSealed(uid, "history", value, uid, keyset) ?? "Encrypted" : value;
  return Promise.all(rows.map(async (row) => row.changes ? { ...row, changes: await Promise.all(
    row.changes.map(async (change) => ({
      ...change, before: await open(change.before), after: await open(change.after),
    }))) } : row));
}

/** Converts, verifies or cleans an existing profile. Failing changes nothing and is tried again later. */
export async function upkeepProfile(uid: string): Promise<void> {
  const switches = await encryptionSwitches();
  if (!switches?.encryptProfiles) return;
  const keys = await profileKeys(uid);
  const current = await readCurrentProfile(uid);
  if (!current || !await needsUpkeep(current.stored, current.mark, uid, switches, keys)) return;
  const { profile, locked } = await openProfile(current.stored as Profile, uid, keys);
  if (!locked) await writeProfile(uid, profile, current, switches);
}
