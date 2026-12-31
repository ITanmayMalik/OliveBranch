import {it, expect} from "vitest";
import {changeChatKey, changeChatKeyFrom, archivedChatKeys, sameKey, restoreChatKey, decryptChatMessage} from "./ChatKeyHistory";
async function encrypt(text: string, key: CryptoKey) {
 const iv = crypto.getRandomValues(new Uint8Array(12));
 const cipher = new Uint8Array(await crypto.subtle.encrypt({name: "AES-GCM", iv}, key, new TextEncoder().encode(text)));
 const bytes = new Uint8Array(iv.length + cipher.length); bytes.set(iv); bytes.set(cipher, iv.length);
 return btoa(String.fromCharCode(...bytes));
}
it("successive changes preserve history but old keys cannot open new ciphertext or the history bundle", async () => {
 const old = crypto.getRandomValues(new Uint8Array(32));
 const first = await restoreChatKey(old, 0, "");
 const early = await encrypt("Earlier", first);
 const changed = await changeChatKey(old, 0, 1, "");
 const next = await restoreChatKey(changed.raw, 1, changed.encryptedHistory);
 const later = await encrypt("Later", next);
 expect(await decryptChatMessage(early, next, 0)).toBe("Earlier");
 await expect(decryptChatMessage(later, first, 1)).rejects.toThrow();
 await expect(restoreChatKey(old, 1, changed.encryptedHistory)).rejects.toThrow();
 const again = await changeChatKey(changed.raw, 1, 3, changed.encryptedHistory);
 const reopened = await restoreChatKey(again.raw, 3, again.encryptedHistory);
 expect(await decryptChatMessage(early, reopened, 0)).toBe("Earlier");
 expect(await decryptChatMessage(later, reopened, 1)).toBe("Later");
 await expect(decryptChatMessage(later, reopened, 2)).rejects.toThrow();
 old.fill(0); changed.raw.fill(0); again.raw.fill(0);
});

it("web reads the same AES-GCM history fixture as Android", async () => {
 const {readFile} = await import("node:fs/promises");
 const data = JSON.parse(await readFile(new URL("../../../app/src/test/resources/chat-key-history-v1.json", import.meta.url), "utf8"));
 const raw = Uint8Array.from(atob(data.currentKey), c => c.charCodeAt(0));
 const key = await restoreChatKey(raw, 1, data.keyHistory);
 expect(await decryptChatMessage(data.earlierMessage, key, 0)).toBe("Earlier fixture");
 expect(await decryptChatMessage(data.currentMessage, key, 1)).toBe("Current fixture");
 raw.fill(0);
});

it("collects earlier keys from the archive and ignores copies that do not open their own generation", async () => {
  const zero = crypto.getRandomValues(new Uint8Array(32));
  const one = await changeChatKey(zero, 0, 1, "");
  const two = await changeChatKey(one.raw, 1, 2, one.encryptedHistory);
  const junk = crypto.getRandomValues(new Uint8Array(32));
  const known = await archivedChatKeys([
    {generation: 1, keyHistory: one.encryptedHistory, candidates: [one.raw]},
    {generation: 1, candidates: [junk]},
    {generation: 2, keyHistory: two.encryptedHistory, candidates: [junk]},
  ]);
  expect([...known.keys()].sort()).toEqual([0, 1]);
  expect(sameKey(known.get(0), zero) && sameKey(known.get(1), one.raw)).toBe(true);
  await expect(changeChatKeyFrom(known, 1)).rejects.toThrow("Invalid chat key change");
});
