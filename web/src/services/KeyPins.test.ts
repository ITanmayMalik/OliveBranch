// Public key pinning (issue #32).
import { beforeEach, describe, expect, it, vi } from "vitest";
import { acceptKeyChange, keyChanges, noteRecipientKeys, pinKey } from "./KeyPins";

const key = (publicKey: string, keyId = publicKey) => ({ keyId, epoch: 1, publicKey });
const stored = new Map<string, string>();

beforeEach(() => {
  stored.clear();
  vi.stubGlobal("localStorage", {
    getItem: (name: string) => stored.get(name) ?? null,
    setItem: (name: string, value: string) => void stored.set(name, value),
  });
});

describe("key pins", () => {
  it("remembers the first key and keeps using it until a new one is accepted", () => {
    expect(pinKey("me", "friend", key("old"))).toEqual({ key: key("old"), changed: false });
    expect(pinKey("me", "friend", key("new"))).toEqual({ key: key("old"), changed: true });
    expect(keyChanges("me")).toEqual([{ uid: "friend", publicKey: "new" }]);
    acceptKeyChange("me", "friend", "new");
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
    acceptKeyChange("me", "friend", "second");
    expect(keyChanges("me")).toEqual([{ uid: "friend", publicKey: "third" }]);
  });

  it("forgets the question when the remembered key comes back", () => {
    pinKey("me", "friend", key("old"));
    pinKey("me", "friend", key("new"));
    pinKey("me", "friend", key("old"));
    expect(keyChanges("me")).toEqual([]);
  });

  it("does not ask about a new key of one's own that is unlocked here", () => {
    pinKey("me", "me", key("old"));
    expect(pinKey("me", "me", key("new"), { keyId: "new", epoch: 1 })?.changed).toBe(false);
    expect(pinKey("me", "me", key("other"), { keyId: "new", epoch: 1 })?.changed).toBe(true);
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
