// Connects the encrypted entry store to Firebase Storage and the account keyset.
import type { EntryFiles } from "./PrivateEntryStore";
import { accountKeysetSession, firebase } from "./AccountService";

export async function entryCloud(uid: string): Promise<{ files: EntryFiles; directory: unknown }> {
  const { storage, db } = await firebase();
  const { ref, getBytes, getMetadata, listAll, uploadBytes } = await import("firebase/storage");
  const at = (folder: string, name?: string) =>
    ref(storage, `accounts/${uid}/${folder}${name ? `/${name}` : ""}`);
  const missing = (error: unknown) => (error as { code?: string }).code === "storage/object-not-found";
  let directory: unknown = null;
  if (accountKeysetSession.current(uid)) {
    const { doc, getDoc } = await import("firebase/firestore");
    directory = (await getDoc(doc(db, "accountKeyDirectories", uid))).data() ?? null;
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
      write: async (folder, name, bytes) => {
        await uploadBytes(at(folder, name), bytes, { contentType: "application/json" });
      },
    },
  };
}
