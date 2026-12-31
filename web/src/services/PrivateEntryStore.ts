// Encrypted private notes and incident reports (issue #32). The server only ever receives ciphertext.
// Android writes the same envelope in PrivateEntryEnvelope.kt. Keep the two in step.
import type { Entry } from "../domain/DomainModels";
import {
  accountKeysetWrappers,
  fromBase64,
  toBase64,
  type UnlockedAccountKeyset,
} from "./AccountKeysetCrypto";

const FORMAT = "olivebranch.privateEntry";
const LEGACY = "history/private_entries";
const ENCRYPTED = "encrypted_entries";
const RECEIPTS = "entry_receipts";
type Stored = Record<string, unknown>;

/** Files below `accounts/{uid}/`. `read` and `generation` answer null for a missing file. */
export interface EntryFiles {
  list(folder: string): Promise<string[]>;
  read(folder: string, name: string): Promise<Uint8Array | null>;
  generation(folder: string, name: string): Promise<string | null>;
  write(folder: string, name: string, bytes: Uint8Array): Promise<void>;
}

const aad = (uid: string, entryId: string) =>
  new TextEncoder().encode(`${FORMAT}|1|${uid}|${entryId}`);

/** Order-independent text of an entry, used to prove that a decrypted copy lost nothing. */
export function canonical(value: unknown): string {
  if (Array.isArray(value)) return `[${value.map(canonical).join(",")}]`;
  if (value && typeof value === "object")
    return `{${Object.entries(value as Stored)
      .filter(([, v]) => v !== undefined)
      .sort(([a], [b]) => (a < b ? -1 : 1))
      .map(([k, v]) => `${JSON.stringify(k)}:${canonical(v)}`)
      .join(",")}}`;
  return JSON.stringify(value) ?? "null";
}

export async function sealEntry(
  uid: string,
  entry: Stored,
  directory: unknown,
): Promise<Uint8Array> {
  const entryId = String(entry.id);
  const raw = crypto.getRandomValues(new Uint8Array(32));
  try {
    const key = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt"]);
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const sealed = new Uint8Array(
      await crypto.subtle.encrypt(
        { name: "AES-GCM", iv, additionalData: aad(uid, entryId) },
        key,
        new TextEncoder().encode(JSON.stringify(entry)),
      ),
    );
    const payload = new Uint8Array(12 + sealed.length);
    payload.set(iv);
    payload.set(sealed, 12);
    return new TextEncoder().encode(
      JSON.stringify({
        format: FORMAT,
        version: 1,
        accountId: uid,
        entryId,
        key: await accountKeysetWrappers.wrap(uid, raw, directory),
        payload: toBase64(payload),
      }),
    );
  } finally {
    raw.fill(0);
  }
}

/** Throws for another account or entry, an unknown version, a wrong key or damaged bytes. */
export async function openEntry(
  uid: string,
  entryId: string,
  bytes: Uint8Array,
  keyset: UnlockedAccountKeyset,
): Promise<Stored> {
  const envelope = JSON.parse(new TextDecoder().decode(bytes)) as Stored;
  if (
    envelope.format !== FORMAT || envelope.version !== 1 ||
    envelope.accountId !== uid || envelope.entryId !== entryId ||
    typeof envelope.payload !== "string"
  )
    throw new Error("Unsupported encrypted entry.");
  const raw = await accountKeysetWrappers.unwrap(uid, envelope.key, keyset);
  if (!raw) throw new Error("This entry uses a key that is not unlocked here.");
  try {
    const payload = fromBase64(envelope.payload);
    const key = await crypto.subtle.importKey("raw", raw as BufferSource, "AES-GCM", false, ["decrypt"]);
    const plain = await crypto.subtle.decrypt(
      { name: "AES-GCM", iv: payload.slice(0, 12), additionalData: aad(uid, entryId) },
      key,
      payload.slice(12),
    );
    const entry = JSON.parse(new TextDecoder().decode(plain)) as Stored;
    if (entry.id !== entryId) throw new Error("Unsupported encrypted entry.");
    return entry;
  } finally {
    raw.fill(0);
  }
}

/** A permanent deletion wins, then the later change. Edit history from both copies is kept. */
export function newestEntry(a: Stored, b: Stored): Stored {
  const x = a as unknown as Entry;
  const y = b as unknown as Entry;
  const newest = x.purgedAt ? x : y.purgedAt ? y : (x.updatedAt ?? 0) > (y.updatedAt ?? 0) ? x : y;
  const edits = new Map([...(x.edits ?? []), ...(y.edits ?? [])].map((e) => [e.id, e]));
  if (newest.purgedAt || !edits.size) return newest as unknown as Stored;
  return {
    ...newest,
    edits: [...edits.values()].sort((l, r) => l.timestamp - r.timestamp),
  } as unknown as Stored;
}

function parse(bytes: Uint8Array | null): Stored | null {
  if (!bytes) return null;
  try {
    const value = JSON.parse(new TextDecoder().decode(bytes));
    return value && typeof value === "object" && !Array.isArray(value) ? (value as Stored) : null;
  } catch {
    return null;
  }
}

/** Uploads ciphertext, downloads it again and decrypts it. Success means the copy is readable. */
async function writeVerified(
  files: EntryFiles,
  uid: string,
  entry: Stored,
  keyset: UnlockedAccountKeyset,
  directory: unknown,
) {
  const name = `${entry.id}.json`;
  await files.write(ENCRYPTED, name, await sealEntry(uid, entry, directory));
  const stored = await files.read(ENCRYPTED, name);
  if (!stored || canonical(await openEntry(uid, String(entry.id), stored, keyset)) !== canonical(entry))
    throw new Error("The encrypted copy could not be verified. Try saving again.");
}

/**
 * Reads readable and encrypted copies. While the account keys are unlocked, readable entries are also
 * converted. The readable file is never deleted here: a receipt tells the server which version of it
 * was verified, and the server removes that version 30 days later.
 */
export async function loadEntries(
  files: EntryFiles,
  uid: string,
  keyset: UnlockedAccountKeyset | null,
  directory: unknown,
): Promise<{ entries: Stored[]; locked: number }> {
  const [legacyNames, encryptedNames, receiptNames] = await Promise.all([
    files.list(LEGACY),
    files.list(ENCRYPTED),
    files.list(RECEIPTS),
  ]);
  const receipts = new Set(receiptNames);
  const names = [...new Set([...legacyNames, ...encryptedNames])];
  let locked = 0;
  const rows = await Promise.all(
    names.map(async (name) => {
      const id = name.replace(/\.json$/, "");
      const hasLegacy = legacyNames.includes(name);
      // Taken before the bytes, so a later change to the readable file never gets this receipt.
      const generation = hasLegacy && keyset && directory ? await files.generation(LEGACY, name) : null;
      const legacy = hasLegacy ? parse(await files.read(LEGACY, name)) : null;
      let sealed: Stored | null = null;
      if (encryptedNames.includes(name)) {
        const bytes = await files.read(ENCRYPTED, name);
        try {
          if (!keyset || !bytes) throw new Error("locked");
          sealed = await openEntry(uid, id, bytes, keyset);
        } catch {
          // Never overwrite a copy that cannot be read here.
          if (!legacy) locked += 1;
          return legacy;
        }
      }
      const entry = legacy && sealed ? newestEntry(legacy, sealed) : (sealed ?? legacy);
      if (entry && legacy && entry.id === id && keyset && directory && generation) {
        try {
          if (!sealed || canonical(sealed) !== canonical(entry))
            await writeVerified(files, uid, entry, keyset, directory);
          const receipt = `${id}.${generation}.json`;
          if (!receipts.has(receipt))
            await files.write(RECEIPTS, receipt, new TextEncoder().encode("{}"));
        } catch {
          // Conversion is tried again on the next load. The readable copy stays.
        }
      }
      return entry;
    }),
  );
  return { entries: rows.filter((row): row is Stored => row !== null), locked };
}

/**
 * Saves one entry. An entry that already has an encrypted copy needs the unlocked account keys. While
 * they are locked, a directory is passed only when the account password has opened this key before, and
 * a new entry is then encrypted to it. Otherwise the entry is saved in the readable form used before and
 * converted at a later sign-in. Answers true when the entry was saved but cannot be read back here.
 */
export async function saveEntry(
  files: EntryFiles,
  uid: string,
  entry: Entry,
  keyset: UnlockedAccountKeyset | null,
  directory: unknown,
): Promise<boolean> {
  const name = `${entry.id}.json`;
  const plain = new TextEncoder().encode(JSON.stringify(entry, null, 2));
  const stored = JSON.parse(JSON.stringify(entry)) as Stored;
  if (keyset && directory) {
    await writeVerified(files, uid, stored, keyset, directory);
    // A permanent deletion must also clear the text from a readable copy that still exists.
    if (entry.purgedAt && (await files.generation(LEGACY, name)))
      await files.write(LEGACY, name, plain);
    return false;
  }
  if (await files.generation(ENCRYPTED, name)) {
    // Automatic cleanup of old trash waits until the keys are unlocked.
    if (entry.purgedAt) return false;
    throw new Error("Unlock your encrypted notes with your account password, then try again.");
  }
  if (directory && !(await files.generation(LEGACY, name))) {
    try {
      const sealed = await sealEntry(uid, stored, directory);
      await files.write(ENCRYPTED, name, sealed);
      if (toBase64((await files.read(ENCRYPTED, name)) ?? new Uint8Array()) === toBase64(sealed))
        return true;
    } catch {
      // Keeping the note comes first, so a failed encrypted save falls back to the readable form.
    }
  }
  await files.write(LEGACY, name, plain);
  return false;
}
