// @vitest-environment node
import { describe, expect, it } from "vitest";
import { createAccountKeysetEnvelope } from "./AccountKeysetCrypto";
import { loadEntries, saveEntry, sealEntry, openEntry, type EntryFiles } from "./PrivateEntryStore";
import type { Entry } from "../domain/DomainModels";

const uid = "synthetic-owner";
const id = "entry-0001";
const text = (bytes: Uint8Array) => new TextDecoder().decode(bytes);
const entry = (body: string, updatedAt = 1) => ({
  id, timestamp: 1, updatedAt, kind: "Incident", title: "t", body,
  incidentLatitude: 45.5, attachmentIds: ["media-1"], unknownField: { kept: true },
}) as unknown as Entry;

function memory() {
  const data = new Map<string, { bytes: Uint8Array; generation: number }>();
  let next = 1;
  const files: EntryFiles = {
    list: async (folder) => [...data.keys()].filter((k) => k.startsWith(`${folder}/`)).map((k) => k.slice(folder.length + 1)),
    read: async (folder, name) => data.get(`${folder}/${name}`)?.bytes ?? null,
    generation: async (folder, name) => data.get(`${folder}/${name}`)?.generation.toString() ?? null,
    write: async (folder, name, bytes) => void data.set(`${folder}/${name}`, { bytes, generation: next++ }),
  };
  const put = (folder: string, value: unknown) =>
    files.write(folder, `${id}.json`, new TextEncoder().encode(JSON.stringify(value)));
  return { data, files, put };
}

async function account() {
  const { envelope, keyset } = await createAccountKeysetEnvelope(uid, crypto.getRandomValues(new Uint8Array(32)));
  const directory = {
    ownerUid: uid, keyId: envelope.keyId, epoch: envelope.epoch,
    algorithm: envelope.algorithm, publicKey: envelope.publicKey,
  };
  return { keyset, directory };
}

const LEGACY = `history/private_entries/${id}.json`;
const SEALED = `encrypted_entries/${id}.json`;

describe("encrypted private entries", () => {
  it("saves only ciphertext and reads every field back", async () => {
    const { keyset, directory } = await account();
    const { data, files } = memory();
    await saveEntry(files, uid, entry("very secret words"), keyset, directory);
    expect([...data.keys()]).toEqual([SEALED]);
    expect(text(data.get(SEALED)!.bytes)).not.toContain("very secret words");
    expect((await loadEntries(files, uid, keyset, directory)).entries).toEqual([entry("very secret words")]);
  });

  it("refuses another entry, another account and damaged bytes", async () => {
    const { keyset, directory } = await account();
    const sealed = await sealEntry(uid, entry("a") as never, directory);
    await expect(openEntry(uid, "entry-0002", sealed, keyset)).rejects.toThrow();
    await expect(openEntry("other", id, sealed, keyset)).rejects.toThrow();
    const damaged = JSON.parse(text(sealed));
    damaged.payload = `${damaged.payload.slice(0, 20)}${damaged.payload[20] === "A" ? "B" : "A"}${damaged.payload.slice(21)}`;
    await expect(openEntry(uid, id, new TextEncoder().encode(JSON.stringify(damaged)), keyset)).rejects.toThrow();
  });

  it("converts a readable entry, keeps it, and writes one receipt for its version", async () => {
    const { keyset, directory } = await account();
    const { data, files, put } = memory();
    await put("history/private_entries", entry("old"));
    await loadEntries(files, uid, keyset, directory);
    await loadEntries(files, uid, keyset, directory);
    expect([...data.keys()].sort()).toEqual([SEALED, `entry_receipts/${id}.1.json`, LEGACY].sort());
  });

  it("writes no receipt when the upload cannot be verified", async () => {
    const { keyset, directory } = await account();
    const { data, files, put } = memory();
    await put("history/private_entries", entry("old"));
    const write = files.write;
    files.write = (folder, name, bytes) =>
      write(folder, name, folder === "encrypted_entries" ? bytes.slice(0, 40) : bytes);
    const loaded = await loadEntries(files, uid, keyset, directory);
    expect(loaded.entries).toEqual([entry("old")]);
    expect(data.has(LEGACY)).toBe(true);
    expect([...data.keys()].some((k) => k.startsWith("entry_receipts"))).toBe(false);
  });

  it("keeps the later change from an older app", async () => {
    const { keyset, directory } = await account();
    const { files, put } = memory();
    await saveEntry(files, uid, entry("new app", 2), keyset, directory);
    await put("history/private_entries", entry("older app, later", 3));
    expect((await loadEntries(files, uid, keyset, directory)).entries[0].body).toBe("older app, later");
    expect((await loadEntries(files, uid, keyset, directory)).entries[0].body).toBe("older app, later");
  });

  it("saves a readable entry without keys and never overwrites a locked encrypted one", async () => {
    const { keyset, directory } = await account();
    const { data, files } = memory();
    await saveEntry(files, uid, entry("no recovery yet"), null, null);
    expect(data.has(LEGACY)).toBe(true);
    data.clear();
    await saveEntry(files, uid, entry("sealed"), keyset, directory);
    await expect(saveEntry(files, uid, entry("blind edit", 9), null, null)).rejects.toThrow("Unlock");
    expect(await loadEntries(files, uid, null, null)).toEqual({ entries: [], locked: 1 });
  });

  it("encrypts a new note while locked when the password has opened this key before", async () => {
    const { keyset, directory } = await account();
    const { data, files } = memory();
    await expect(saveEntry(files, uid, entry("sealed while locked"), null, directory)).resolves.toBe(true);
    expect([...data.keys()]).toEqual([SEALED]);
    expect(text(data.get(SEALED)!.bytes)).not.toContain("sealed while locked");
    expect(await loadEntries(files, uid, null, null)).toEqual({ entries: [], locked: 1 });
    expect((await loadEntries(files, uid, keyset, directory)).entries).toEqual([entry("sealed while locked")]);
  });

  it("keeps the readable form for an edit, and when a locked encrypted save fails", async () => {
    const { directory } = await account();
    const { data, files, put } = memory();
    await put("history/private_entries", entry("old"));
    await expect(saveEntry(files, uid, entry("edit", 2), null, directory)).resolves.toBe(false);
    expect([...data.keys()]).toEqual([LEGACY]);
    data.clear();
    const write = files.write;
    files.write = (folder, name, bytes) =>
      write(folder, name, folder === "encrypted_entries" ? bytes.slice(0, 40) : bytes);
    await expect(saveEntry(files, uid, entry("must survive"), null, directory)).resolves.toBe(false);
    expect(text(data.get(LEGACY)!.bytes)).toContain("must survive");
  });

  it("clears the text from the readable copy on permanent deletion", async () => {
    const { keyset, directory } = await account();
    const { data, files, put } = memory();
    await put("history/private_entries", entry("delete me"));
    await saveEntry(files, uid, { ...entry(""), title: "Deleted entry", purgedAt: 5 } as Entry, keyset, directory);
    expect(text(data.get(LEGACY)!.bytes)).not.toContain("delete me");
  });
});
