import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import * as encryption from "./EncryptionService";
import { Accounts, pinLockRemainingMs, protectBrowserStorage } from "./AccountService";
import { emptyProfile, type Entry } from "../domain/DomainModels";
import { database, readLocal } from "./LocalDataStore";

const memory = vi.hoisted(() => {
  vi.stubEnv("VITE_FIREBASE_API_KEY", "");
  return new Map<string, unknown>();
});
let pending = Promise.resolve();
vi.mock("idb", () => ({ openDB: async () => ({
  transaction: (store: string, mode: string) => {
    expect(mode).toBe("readwrite");
    const ready = pending;
    let release!: () => void;
    pending = new Promise<void>((resolve) => { release = resolve; });
    return {
      store: {
        get: async (key: string) => {
          await ready;
          return structuredClone(memory.get(`${store}:${key}`));
        },
        put: async (value: unknown, key: string) => memory.set(`${store}:${key}`, structuredClone(value)),
      },
      get done() {
        release();
        return Promise.resolve();
      },
    };
  },
  get: async (store: string, key: string) => structuredClone(memory.get(`${store}:${key}`)),
  put: async (store: string, value: {id?: string}, key?: string) => memory.set(`${store}:${key ?? value.id}`, structuredClone(value)),
  add: async (store: string, value: {id: string}) => {
    const key = `${store}:${value.id}`;
    if (memory.has(key)) throw new Error("Duplicate key");
    memory.set(key, structuredClone(value));
  },
  delete: async (store: string, key: string) => memory.delete(`${store}:${key}`),
  getAllKeys: async (store: string) =>
    [...memory.keys()].filter((key) => key.startsWith(`${store}:`)).map((key) => key.slice(store.length + 1)),
}) }));

const password = "Test-password1!";
const profile = () => emptyProfile("tester", "USER");
const entry = (id: string, body = "Private test note"): Entry => ({
  id, body, title: "", kind: "Note", timestamp: Date.now(), updatedAt: Date.now(), pinned: false, edits: [],
});
beforeEach(() => memory.clear());
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});
async function enrolled() {
  const account = new Accounts();
  await account.authenticate("Tester", password, "USER", true);
  await account.saveProfile(profile());
  await account.enroll(profile(), "246810");
  return account;
}

describe("local account lifecycle with real encryption", () => {
  it("normalizes identities, encrypts stored notes, and restores them after locking", async () => {
    const a = await enrolled();
    await a.saveRecord("private_entries", entry("one"));
    expect(JSON.stringify([...memory.values()])).not.toContain("Private test note");
    a.lock();
    expect(a.identity).toBeNull();
    await expect(a.load()).rejects.toThrow("Unlock your account first");
    const restored = await a.unlock("246810");
    expect(restored.history.private_entries[0].body).toBe("Private test note");
    expect(a.identity?.username).toBe("tester");
  });
  it("keeps phone cover preferences separate from browser enrollment", async () => {
    const a = await enrolled();
    const p = { ...profile(), coverType: "FITNESS" as const, triggerHash: "new-trigger" };
    await a.saveProfile(p);
    const enrollment = await (await database).get("device", "current");
    expect(enrollment.webCover).toBe("GAME");
    // The word that opens the phone app is never kept here, not even its check value.
    expect(enrollment).not.toHaveProperty("triggerHash");
    expect((await a.load()).profile).toMatchObject({ coverType: "FITNESS", triggerHash: "" });
  });
  it("isolates roles and accounts and rejects duplicate names and wrong credentials", async () => {
    const a = await enrolled();
    await a.saveRecord("private_entries", entry("one"));
    await expect(new Accounts().authenticate("tester", password, "USER", true)).rejects.toThrow("unavailable");
    await expect(new Accounts().authenticate("tester", "wrong", "USER")).rejects.toThrow("Sign-in failed");
    await expect(new Accounts().authenticate("missing", password, "USER")).rejects.toThrow("Sign-in failed");
    const b = new Accounts();
    const initial = await b.authenticate("tester", password, "SAFE_CONTACT", true);
    expect(initial.history.private_entries).toEqual([]);
    expect(b.identity?.uid).not.toBe(a.identity?.uid);
    await expect(a.saveProfile({...profile(), username: "someone_else"})).rejects.toThrow("Account mismatch");
  });
  it("counts failed PINs, resets after five attempts, and clears failures on success", async () => {
    const a = await enrolled();
    a.lock();
    vi.useFakeTimers({ toFake: ["Date", "performance"] });
    for (let attempt = 1; attempt <= 5; attempt++) {
      await expect(a.unlock("000000")).rejects.toThrow(attempt === 5 ? "Too many tries. Try again in 30 seconds." : `${5 - attempt} attempts remaining`);
      expect(a.identity).toBeNull();
    }
    expect((await (await database).get("device", "current")).failures).toBe(0);
    const uid = (await (await database).get("device", "current")).uid;
    expect(await pinLockRemainingMs(uid)).toBe(30_000);
    expect(await pinLockRemainingMs("another")).toBe(0);
    const check = vi.spyOn(encryption, "unwrapKey");
    vi.advanceTimersByTime(29_999);
    await expect(new Accounts().unlock("246810")).rejects.toThrow("Try again in 1 second.");
    expect(check).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    await a.unlock("246810");
    expect(await (await database).get("device", "current")).toMatchObject({
      failures: 0, lockedUntil: 0, lockLeft: 0, pinLockouts: 0,
    });
    expect(a.identity?.username).toBe("tester");
  }, 20_000);
  it("never leaves a saved PIN that a copy of the browser's text could be guessed from", async () => {
    const a = await enrolled();
    const { pinKey } = await (await database).get("device", "current");
    expect(pinKey.guard.extractable).toBe(false);
    await expect(crypto.subtle.exportKey("raw", pinKey.guard)).rejects.toThrow();
    // Without the browser's own key even the right PIN looks wrong.
    const copied = JSON.parse(JSON.stringify(pinKey));
    delete copied.guard;
    await expect(encryption.unwrapKey("246810", copied)).rejects.toThrow();
    await a.unlock("246810");
  });
  it("protects a PIN saved by an earlier version without asking for it or changing its lockout", async () => {
    const a = await enrolled();
    await a.saveAppLock("4826");
    const db = await database;
    const appLock = `app-lock:${a.identity!.uid}`;
    const old = async (pin: string) => encryption.wrapKey(pin, await encryption.unwrapKey(pin, (await db.get("device", pin === "4826" ? appLock : "current")).pinKey));
    await db.put("device", { ...await db.get("device", "current"), pinKey: await old("246810"), failures: 3, pinLockouts: 2, triggerHash: "old" }, "current");
    await db.put("device", { ...await db.get("device", appLock), pinKey: await old("4826") }, appLock);
    await db.put("device", "other", "signin-device-id");
    await protectBrowserStorage();
    const saved = await db.get("device", "current");
    expect(saved).toMatchObject({ failures: 3, pinLockouts: 2 });
    expect(saved).not.toHaveProperty("triggerHash");
    expect(saved.pinKey.guard.extractable).toBe(false);
    expect((await db.get("device", appLock)).pinKey.guard.extractable).toBe(false);
    expect(await db.get("device", "signin-device-id")).toBe("other");
    await protectBrowserStorage();
    expect((await db.get("device", "current")).pinKey.box).toEqual(saved.pinKey.box);
    await db.put("device", { ...saved, cover: "legacy", triggerHash: "old" }, "current");
    await protectBrowserStorage();
    const cleaned = await db.get("device", "current");
    expect(cleaned).not.toHaveProperty("cover");
    expect(cleaned).not.toHaveProperty("triggerHash");
    expect(cleaned.pinKey.box).toEqual(saved.pinKey.box);
    await expect(a.unlock("000000")).rejects.toThrow("1 attempts remaining");
    await a.unlock("246810");
    a.suspend();
    await a.resume("4826");
    expect(a.identity?.username).toBe("tester");
  }, 20_000);
  it("still opens a PIN saved by an earlier version when it could not be protected", async () => {
    const a = await enrolled();
    const db = await database;
    const saved = await db.get("device", "current");
    const plain = await encryption.wrapKey("246810", await encryption.unwrapKey("246810", saved.pinKey));
    await db.put("device", { ...saved, pinKey: plain }, "current");
    vi.spyOn(encryption, "guardKey").mockRejectedValue(new Error());
    await expect(protectBrowserStorage()).rejects.toThrow();
    await a.unlock("246810");
  });
  it("accepts legacy records and clears a partial failure count on success", async () => {
    const a = await enrolled();
    const db = await database;
    const saved = await db.get("device", "current");
    delete saved.lockedUntil;
    delete saved.pinLockouts;
    await db.put("device", saved, "current");
    await expect(a.changePin("000000", "135790")).rejects.toThrow("Current PIN");
    expect((await db.get("device", "current")).failures).toBe(1);
    await a.unlock("246810");
    expect(await db.get("device", "current")).toMatchObject({
      failures: 0, lockedUntil: 0, lockLeft: 0, pinLockouts: 0,
    });
  });
  it("doubles repeated locks up to 15 minutes, whatever the computer date says", async () => {
    const a = await enrolled();
    const uid = a.identity!.uid;
    vi.useFakeTimers({ toFake: ["Date", "performance"] });
    const check = vi.spyOn(encryption, "unwrapKey").mockRejectedValue(new Error());
    for (const seconds of [30, 60, 120, 240, 480, 900, 900]) {
      for (let i = 4; i > 0; i--)
        await expect(a.unlock("000000")).rejects.toThrow(`Incorrect PIN. ${i} attempts remaining.`);
      await expect(a.unlock("000000")).rejects.toThrow("Too many tries.");
      expect(await pinLockRemainingMs(uid)).toBe(seconds * 1000);
      if (seconds === 120) {
        vi.advanceTimersByTime(59_999);
        await expect(a.unlock("000000")).rejects.toThrow("Try again in 2 minutes.");
        vi.advanceTimersByTime(60_001);
      } else if (seconds === 30) {
        // Moving the date either way neither ends nor lengthens a wait.
        vi.setSystemTime(Date.now() + 86_400_000);
        expect(await pinLockRemainingMs(uid)).toBe(30_000);
        vi.setSystemTime(Date.now() - 172_800_000);
        expect(await pinLockRemainingMs(uid)).toBe(30_000);
        vi.advanceTimersByTime(29_999);
        expect(await pinLockRemainingMs(uid)).toBe(1);
        vi.advanceTimersByTime(1);
      } else vi.advanceTimersByTime(seconds * 1000);
      expect(await pinLockRemainingMs(uid)).toBe(0);
    }
    expect(check).toHaveBeenCalledTimes(35);
    expect((await (await database).get("device", "current")).pinLockouts).toBe(5);
  });
  it("counts a wait saved by an earlier version, and time passed by the website's clock", async () => {
    const a = await enrolled();
    const uid = a.identity!.uid;
    const db = await database;
    vi.useFakeTimers({ toFake: ["Date", "performance"] });
    let website = Date.parse("2030-01-01T00:00:00Z");
    vi.stubGlobal("fetch", vi.fn(async () => new Response("", { headers: { date: new Date(website).toUTCString() } })));
    await db.put("device", { ...await db.get("device", "current"), lockedUntil: website + 600_000 }, "current");
    vi.setSystemTime(website + 86_400_000);
    expect(await pinLockRemainingMs(uid)).toBe(600_000);
    // A reopened page has run for no time, but the website's clock has moved on.
    website += 500_000;
    vi.advanceTimersByTime(61_000);
    expect(await pinLockRemainingMs(uid)).toBe(100_000);
    vi.unstubAllGlobals();
  });
  it("uses the legacy lockout tier offline even after the date was moved forward", async () => {
    const a = await enrolled();
    const db = await database;
    vi.useFakeTimers({ toFake: ["Date", "performance"] });
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("offline")));
    try {
      await db.put("device", { ...await db.get("device", "current"), pinLockouts: 1,
        lockedUntil: Date.now() + 30_000 }, "current");
      vi.setSystemTime(Date.now() + 86_400_000);
      expect(await pinLockRemainingMs(a.identity!.uid)).toBe(30_000);
      vi.advanceTimersByTime(30_000);
      expect(await pinLockRemainingMs(a.identity!.uid)).toBe(0);
    } finally {
      vi.unstubAllGlobals();
    }
  });
  it("reserves only five parallel guesses across accounts and shares the lock with PIN changes", async () => {
    const a = await enrolled();
    vi.useFakeTimers({ toFake: ["Date", "performance"] });
    const check = vi.spyOn(encryption, "unwrapKey");
    const results = await Promise.allSettled([
      ...Array.from({ length: 5 }, () => new Accounts().unlock("000000")),
      new Accounts().unlock("246810"),
    ]);
    expect(results.every((result) => result.status === "rejected")).toBe(true);
    expect(check).toHaveBeenCalledTimes(5);
    await expect(a.changePin("246810", "135790")).rejects.toThrow("Try again in 30 seconds.");
    expect(check).toHaveBeenCalledTimes(5);
    await a.authenticate("tester", password, "USER");
    await a.enroll(profile(), "135790");
    expect(await pinLockRemainingMs(a.identity!.uid)).toBe(0);
    await a.unlock("135790");
  }, 20_000);
  it("rotates PIN and password without losing records or accepting old credentials", async () => {
    const a = await enrolled();
    await a.saveRecord("private_entries", entry("one"));
    await expect(a.changePin("bad", "135790")).rejects.toThrow("Current PIN");
    await a.changePin("246810", "135790");
    await a.changePassword(password, "New-password2!");
    a.lock();
    await expect(a.unlock("246810")).rejects.toThrow("Incorrect PIN");
    expect((await a.unlock("135790")).history.private_entries).toHaveLength(1);
    await expect(new Accounts().authenticate("tester", password, "USER")).rejects.toThrow("Sign-in failed");
    const b = new Accounts();
    expect((await b.authenticate("tester", "New-password2!", "USER")).history.private_entries).toHaveLength(1);
  }, 20_000);
  it("serializes concurrent writes, replaces existing rows, and recovers after a failed save", async () => {
    const a = await enrolled();
    await Promise.all([a.saveRecord("private_entries", entry("one")), a.saveRecord("private_entries", entry("two"))]);
    await a.saveRecord("private_entries", entry("one", "Edited"));
    const notes = (await a.load()).history.private_entries;
    expect(notes).toHaveLength(2);
    expect(notes.find(row => row.id === "one")?.body).toBe("Edited");
    await a.signOut();
    await expect(a.saveRecord("private_entries", entry("blocked"))).rejects.toThrow("Unlock");
    await a.authenticate("tester", password, "USER");
    await a.saveRecord("private_entries", entry("three"));
    expect((await a.load()).history.private_entries).toHaveLength(3);
  });
  it("requires enrollment and completed setup before a browser can unlock", async () => {
    const a = new Accounts();
    await expect(a.unlock("246810")).rejects.toThrow("Incorrect PIN");
    await a.authenticate("tester", password, "USER", true);
    await expect(a.changePin("246810", "135790")).rejects.toThrow("Enroll this browser");
    await a.enroll(profile(), "246810");
    a.lock();
    await expect(a.unlock("246810")).rejects.toThrow("finish setup");
    expect(a.identity).toBeNull();
    expect((await readLocal("absent", crypto.getRandomValues(new Uint8Array(32)))) .history.private_entries).toEqual([]);
  });
});
