// Public key pinning (issue #32).
import { beforeEach, describe, expect, it, vi } from "vitest";
import { acceptKeyChange, keyChanges, noteRecipientKeys, pinKey, purgeDeletedPins } from "./KeyPins";

const key = (publicKey: string, keyId = publicKey) => ({ keyId, epoch: 1, publicKey });
const stored = new Map<string, string>();

beforeEach(() => {
  stored.clear();
  vi.stubGlobal("localStorage", {
    get length() { return stored.size; },
    key: (index: number) => [...stored.keys()][index],
    removeItem: (name: string) => stored.delete(name),
    getItem: (name: string) => stored.get(name) ?? null,
    setItem: (name: string, value: string) => void stored.set(name, value),
  });
});

describe("key pins", () => {
  it("remembers the first key and keeps using it until a new one is accepted", () => {
    expect(pinKey("me", "friend", key("old"))).toEqual({ key: key("old"), changed: false });
    expect(pinKey("me", "friend", key("new"))).toEqual({ key: key("old"), changed: true });
    expect(keyChanges("me")).toEqual([{ uid: "friend", ...key("new") }]);
    acceptKeyChange("me", { uid: "friend", ...key("new") });
    expect(keyChanges("me")).toEqual([]);
    expect(pinKey("me", "friend", key("new"))).toEqual({ key: key("new"), changed: false });
  });

  it("notices a different public key under the same key ID", () => {
    pinKey("me", "friend", key("old", "id"));
    expect(pinKey("me", "friend", key("swapped", "id"))?.changed).toBe(true);
  });

  it("does not accept a key that was not the one shown", () => {
    pinKey("me", "friend", key("old"));
    pinKey("me", "friend", key("second"));
    pinKey("me", "friend", key("third"));
    acceptKeyChange("me", { uid: "friend", ...key("second") });
    expect(keyChanges("me")).toEqual([{ uid: "friend", ...key("third") }]);
  });

  it("forgets the question when the remembered key comes back", () => {
    pinKey("me", "friend", key("old"));
    pinKey("me", "friend", key("new"));
    pinKey("me", "friend", key("old"));
    expect(keyChanges("me")).toEqual([]);
  });

  it("does not ask about a new key of one's own that is unlocked here", () => {
    pinKey("me", "me", key("old"));
    expect(pinKey("me", "me", key("new"), key("new"))?.changed).toBe(false);
    expect(pinKey("me", "me", key("other"), key("new"))?.changed).toBe(true);
  });

  it("rejects a replacement with the unlocked ID and epoch but different public bytes", () => {
    pinKey("me", "me", key("old"));
    expect(pinKey("me", "me", key("fake", "new"), key("new"))).toEqual({ key: key("old"), changed: true });
  });

  it("keeps matching public bytes bound to their original ID and epoch", () => {
    pinKey("me", "friend", key("old"));
    expect(pinKey("me", "friend", key("old", "other"))).toEqual({ key: key("old"), changed: true });
    const [shown] = keyChanges("me");
    expect(pinKey("me", "friend", { ...key("old"), epoch: 2 })).toEqual({ key: key("old"), changed: true });
    expect(acceptKeyChange("me", shown)).toBe(false);
    expect(keyChanges("me")).toEqual([{ uid: "friend", ...key("old"), epoch: 2 }]);
  });

  it.each(["{", "null", "[]", '{"friend":{}}', '{"friend":{"keyId":"id","epoch":1,"publicKey":"a","pending":{}}}'])(
    "does not overwrite damaged storage %s", raw => {
      stored.set("olive.keyPins.me", raw);
      expect(() => pinKey("me", "friend", key("new"))).toThrow();
      expect(keyChanges("me")).toEqual([]);
      noteRecipientKeys("me", [{ uid: "friend", accountKeyset: key("new") }]);
      expect(stored.get("olive.keyPins.me")).toBe(raw);
    });

  it("preserves trust across transient read failures even when writing works", () => {
    pinKey("me", "friend", key("old"));
    vi.spyOn(localStorage, "getItem").mockImplementationOnce(() => { throw new Error("blocked"); });
    expect(() => pinKey("me", "friend", key("new"))).toThrow();
    expect(pinKey("me", "friend", key("new"))?.key).toEqual(key("old"));
  });

  it("removes only confirmed erased viewers, including their pending changes", async () => {
    for (const uid of ["erased", "active", "locked", "offline"]) {
      pinKey(uid, "friend", key("old"));
      pinKey(uid, "friend", key("new"));
    }
    await purgeDeletedPins(async uid => {
      if (uid === "offline") throw new Error("offline");
      return uid;
    });
    expect(stored.has("olive.keyPins.erased")).toBe(false);
    for (const uid of ["active", "locked", "offline"]) expect(keyChanges(uid)).toHaveLength(1);
  });

  it("records keys for the SOS copy and never throws, even without storage", () => {
    vi.stubGlobal("localStorage", {
      getItem: () => { throw new Error("blocked"); },
      setItem: () => { throw new Error("blocked"); },
    });
    expect(() => noteRecipientKeys("you", [{ uid: "admin", accountKeyset: null }])).not.toThrow();
    noteRecipientKeys("you", [{ uid: "admin", accountKeyset: key("old") }]);
    noteRecipientKeys("you", [{ uid: "admin", accountKeyset: key("new") }]);
  });
});
