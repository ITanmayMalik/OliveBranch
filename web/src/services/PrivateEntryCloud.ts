// Connects the encrypted entry store to Firebase Storage and the account keyset.
import type { EntryFiles } from "./PrivateEntryStore";
import { accountKeysetSession, firebase } from "./AccountService";

export async function entryCloud(uid: string): Promise<{ files: EntryFiles; directory: unknown }> {
  const { storage, db } = await firebase();
  const { ref, getBytes, getMetadata, listAll, uploadBytes, deleteObject } = await import("firebase/storage");
  const at = (folder: string, name?: string) =>
    ref(storage, `accounts/${uid}/${folder}${name ? `/${name}` : ""}`);
  const missing = (error: unknown) => (error as { code?: string }).code === "storage/object-not-found";
  let directory: unknown = null;
  const unlocked = accountKeysetSession.current(uid);
  const proven = unlocked ? null : accountKeysetSession.proven(uid);
  if (unlocked || proven) {
    const { doc, getDoc } = await import("firebase/firestore");
    try {
      const found = (await getDoc(doc(db, "accountKeyDirectories", uid))).data();
      // While locked, only the exact key the account password has opened may receive a new note.
      if (found && (unlocked || `${found.keyId}:${found.epoch}` === proven)) directory = found;
    } catch (error) {
      if (unlocked) throw error;
    }
  }
  return {
    directory,
    files: {
      list: async (folder) => (await listAll(at(folder))).items.map((item) => item.name),
      read: async (folder, name) => {
        try {
          return new Uint8Array(await getBytes(at(folder, name), 8 * 1024 * 1024));
        } catch (error) {
          if (missing(error)) return null;
          throw error;
        }
      },
      generation: async (folder, name) => {
        try {
          return (await getMetadata(at(folder, name))).generation;
        } catch (error) {
          if (missing(error)) return null;
          throw error;
        }
      },
      remove: async (folder, name) => { await deleteObject(at(folder, name)); },
      write: async (folder, name, bytes) => {
        await uploadBytes(at(folder, name), bytes, { contentType: "application/json" });
      },
    },
  };
}
