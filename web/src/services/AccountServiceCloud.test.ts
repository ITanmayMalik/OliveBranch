import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyHistory, emptyProfile, type Entry, type Event, type Profile } from "../domain/DomainModels";
import type { UnlockedAccountKeyset } from "./AccountKeysetCrypto";

const mocks = vi.hoisted(() => {
  vi.stubEnv("VITE_FIREBASE_API_KEY", "test-api-key");
  vi.stubEnv("VITE_FIREBASE_AUTH_DOMAIN", "test.firebaseapp.com");
  vi.stubEnv("VITE_FIREBASE_PROJECT_ID", "olive-test");
  vi.stubEnv("VITE_FIREBASE_STORAGE_BUCKET", "olive-test.appspot.com");
  vi.stubEnv("VITE_FIREBASE_APP_ID", "1:123:web:abc");

  const deviceStore = new Map<string, unknown>();
  const accountStore = new Map<string, unknown>();
  const storageObjects = new Map<string, Uint8Array>();

  return {
    deviceStore,
    accountStore,
    storageObjects,
    localCache: new Map<string, { profile: Profile | null; history: { settings: Event[]; triggers: Event[]; private_entries: Entry[] } }>(),
    currentUser: null as {
      uid: string;
      displayName: string | null;
      email: string | null;
      getIdTokenResult: ReturnType<typeof vi.fn>;
      reload: ReturnType<typeof vi.fn>;
    } | null,
    signInWithEmailAndPassword: vi.fn(async (..._args: unknown[]) => ({ user: mocks.currentUser })),
    signOut: vi.fn(async (..._args: unknown[]) => {}),
    reauthenticateWithCredential: vi.fn(async (..._args: unknown[]) => {}),
    updatePassword: vi.fn(async (..._args: unknown[]) => {}),
    httpsCallable: vi.fn((..._args: unknown[]) => async (..._a: unknown[]) => ({ data: {} })),
    prepareRecovery: vi.fn(async (_uid: string, _current: string, _next: string) => ({
      commit: vi.fn(async () => {}),
      abort: vi.fn(async () => {}),
    })),
    onSnapshot: vi.fn((..._args: unknown[]) => () => {}),
    setDoc: vi.fn(async (..._args: unknown[]) => {}),
    getDocFromServer: vi.fn(async (..._args: unknown[]): Promise<{ exists: () => boolean; data?: () => unknown }> => ({ exists: () => false })),
    unwrapRoomKeyBytes: vi.fn(async (..._args: unknown[]): Promise<Uint8Array | null> => null),
    parseWrapper: vi.fn(() => null as unknown),
    unwrapWrapper: vi.fn(async (..._args: unknown[]): Promise<Uint8Array | null> => null),
  };
});

vi.mock("./LocalDataStore", () => ({
  createLocal: vi.fn(),
  loginLocal: vi.fn(),
  changeLocalPassword: vi.fn(),
  readLocal: vi.fn(async (uid: string) => {
    return (
      mocks.localCache.get(uid) ?? {
        profile: null,
        history: { settings: [], triggers: [], private_entries: [] },
      }
    );
  }),
  writeLocal: vi.fn(async (uid: string, _raw: Uint8Array, data: { profile: Profile | null; history: { settings: Event[]; triggers: Event[]; private_entries: Entry[] } }) => {
    mocks.localCache.set(uid, data);
  }),
  database: Promise.resolve({
    get: vi.fn(async (store: string, key: string) =>
      store === "device" ? mocks.deviceStore.get(key) : mocks.accountStore.get(key),
    ),
    put: vi.fn(async (store: string, val: unknown, key?: string) => {
      if (store === "device") mocks.deviceStore.set(String(key), val);
      else mocks.accountStore.set((val as { id: string }).id, val);
    }),
    delete: vi.fn(async (store: string, key: string) => {
      if (store === "device") mocks.deviceStore.delete(key);
      else mocks.accountStore.delete(key);
    }),
    getAllKeys: vi.fn(async () => [...mocks.deviceStore.keys()]),
    clear: vi.fn(async (store: string) => {
      if (store === "vaults") mocks.localCache.clear();
    }),
  }),
}));

vi.mock("./FirebaseClient", () => ({
  authReady: Promise.resolve(),
  auth: {
    authStateReady: async () => {},
    get currentUser() {
      return mocks.currentUser;
    },
  },
  db: {},
  storage: {},
  functions: {},
}));

vi.mock("firebase/auth", () => ({
  signInWithEmailAndPassword: (...args: unknown[]) => mocks.signInWithEmailAndPassword(...args),
  signOut: (...args: unknown[]) => mocks.signOut(...args),
  reauthenticateWithCredential: (...args: unknown[]) => mocks.reauthenticateWithCredential(...args),
  updatePassword: (...args: unknown[]) => mocks.updatePassword(...args),
  EmailAuthProvider: { credential: (email: string, pass: string) => ({ email, pass }) },
}));

vi.mock("firebase/functions", () => ({
  httpsCallable: (...args: unknown[]) => mocks.httpsCallable(...args),
}));

vi.mock("firebase/firestore", () => ({
  doc: (_db: unknown, col: string, id: string) => ({ path: `${col}/${id}` }),
  setDoc: (...args: unknown[]) => mocks.setDoc(...args),
  increment: (n: number) => ({ inc: n }),
  serverTimestamp: () => "ts",
  onSnapshot: (...args: unknown[]) => mocks.onSnapshot(...args),
  getDocFromServer: (...args: unknown[]) => mocks.getDocFromServer(...args),
}));

vi.mock("firebase/storage", () => ({
  ref: (_storage: unknown, path: string) => ({ fullPath: path }),
  getBytes: vi.fn(async (reference: { fullPath: string }) => {
    const found = mocks.storageObjects.get(reference.fullPath);
    if (!found) throw Object.assign(new Error("Missing"), { code: "storage/object-not-found" });
    return found;
  }),
  getMetadata: vi.fn(async (reference: { fullPath: string }) => {
    if (!mocks.storageObjects.has(reference.fullPath))
      throw Object.assign(new Error("missing"), { code: "storage/object-not-found" });
    return { generation: "1" };
  }),
  deleteObject: vi.fn(async () => undefined),
  uploadBytes: vi.fn(async (reference: { fullPath: string }, bytes: Uint8Array) => {
    mocks.storageObjects.set(reference.fullPath, bytes);
  }),
  listAll: vi.fn(async (reference: { fullPath: string }) => {
    const prefix = reference.fullPath + "/";
    const items = [...mocks.storageObjects.keys()]
      .filter((k) => k.startsWith(prefix))
      .map((fullPath) => ({ fullPath, name: fullPath.slice(prefix.length) }));
    return { items };
  }),
}));

vi.mock("./BrowserAccountKeysetRecovery", () => ({
  prepareBrowserPasswordRecoveryChange: (uid: string, current: string, next: string) =>
    mocks.prepareRecovery(uid, current, next),
}));

vi.mock("./MessagingService", () => ({
  messageDevice: vi.fn(async () => ({ deviceId: "dev-1" })),
  unwrapRoomKeyBytes: (...args: unknown[]) => mocks.unwrapRoomKeyBytes(...args),
}));

vi.mock("./AccountKeysetCrypto", () => ({
  accountKeysetWrappers: {
    parse: () => mocks.parseWrapper(),
    unwrap: (...args: unknown[]) => mocks.unwrapWrapper(...args),
  },
}));

import {
  Accounts,
  accountKeysetSession,
  cloudMode,
  notifyAccountChanged,
  observeAccountChanges,
  protectBrowserStorage,
} from "./AccountService";
import { database } from "./LocalDataStore";
import { toBase64, unwrapKey, wrapKey } from "./EncryptionService";
import { loadSharedPrivateEntry } from "./SharedPrivateEntryService";

describe("AccountService cloud flows and SharedPrivateEntryService", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.deviceStore.clear();
    mocks.accountStore.clear();
    mocks.storageObjects.clear();
    mocks.localCache.clear();
    accountKeysetSession.clear();
  });

  afterEach(() => {
    vi.unstubAllEnvs();
  });

  // Stands in for the server's half of a PIN: it gives it out for the proof it was set up with.
  const guards = new Map<string, { proof: string; share: string }>();
  let answer: object | undefined;
  const pinServer = (name: string) => async (data: unknown) => {
    const { id, proof } = data as { id: string; proof: string };
    if (name === "pinGuardSet") guards.set(id, { proof, share: `share-of-${id}` });
    const saved = guards.get(id);
    if (name === "pinGuardCheck" && answer) return { data: answer };
    return { data: saved?.proof === proof ? { share: saved.share } : { remaining: 4 } };
  };

  it("opens a PIN only with the server's half, and follows its waits and blocks", async () => {
    const svc = new Accounts();
    const user = { uid: "uid-9", displayName: "user_nine", email: "user_nine@yourolivebranch.invalid",
      getIdTokenResult: vi.fn(async () => ({ claims: { role: "USER" } })), reload: vi.fn(async () => {}) };
    mocks.currentUser = user;
    mocks.signInWithEmailAndPassword.mockResolvedValue({ user });
    let offline = false;
    mocks.httpsCallable.mockImplementation((_f, name) => {
      if (name !== "pinGuardSet" && name !== "pinGuardCheck") return async () => ({ data: {} });
      if (offline) return async () => { throw Object.assign(new Error(), { code: "functions/unavailable" }); };
      return pinServer(name as string);
    });
    await svc.authenticate("user_nine", "Pass123!", "USER");
    const profile = { ...emptyProfile("user_nine", "USER"), fullName: "Sam", dob: "1995-04-12" };
    await svc.saveProfile(profile);
    await svc.enroll(profile, "246810");
    const db = await database;
    const saved = { ...await db.get("device", "current") };
    // Without the server's half, the saved text does not open even with the right PIN.
    await expect(unwrapKey("246810", saved.pinKey)).rejects.toThrow();

    offline = true;
    await expect(svc.unlock("246810")).rejects.toThrow("Connect to the internet");
    offline = false;
    await svc.unlock("246810");

    // A wait set by the server holds here without asking again.
    answer = { waitMs: 60_000 };
    await expect(svc.unlock("246810")).rejects.toThrow("Too many tries. Try again in 1 minute.");
    answer = undefined;
    await expect(svc.unlock("246810")).rejects.toThrow("Try again in");
    await db.put("device", { ...saved }, "current");

    answer = { blocked: true };
    const replacement = { ...saved, pinServer: { ...saved.pinServer, id: "new-pin" } };
    mocks.httpsCallable.mockImplementationOnce(() => async () => {
      await db.put("device", replacement, "current");
      return { data: { blocked: true } };
    });
    await expect(svc.unlock("246810")).rejects.toThrow("no longer works");
    expect(await db.get("device", "current")).toEqual(replacement);
    expect(await db.get("device", "blocked-entry")).toBeUndefined();
    await db.put("device", saved, "current");
    await expect(svc.unlock("246810")).rejects.toThrow("no longer works");
    expect(await db.get("device", "blocked-entry")).toBe(saved.uid);
    expect(await db.get("device", "current")).toBeUndefined();
    answer = undefined;

    // A PIN saved by an earlier version gets the server's half when it is next typed correctly.
    const raw = await unwrapKey(`246810:share-of-${saved.pinServer.id}`, saved.pinKey);
    await db.put("device", { ...saved, pinServer: undefined, pinKey: await wrapKey("246810", raw) }, "current");
    await svc.authenticate("user_nine", "Pass123!", "USER");
    // Unlocking does not wait for the server's half, and a PIN change made meanwhile still works.
    let release!: () => void;
    const held = new Promise<void>((resolve) => { release = resolve; });
    mocks.httpsCallable.mockImplementation((_f, name) => {
      if (name !== "pinGuardSet" && name !== "pinGuardCheck") return async () => ({ data: {} });
      return async (data: unknown) => { await held; return pinServer(name as string)(data); };
    });
    await svc.unlock("246810");
    expect((await db.get("device", "current")).pinServer).toBeUndefined();
    release();
    await vi.waitFor(async () => expect((await db.get("device", "current")).pinServer).toBeDefined());
    expect((await db.get("device", "current")).pinServer.id).not.toBe(saved.pinServer.id);
    await svc.unlock("246810");

    // The first PIN change on a PIN that has no server's half yet.
    mocks.httpsCallable.mockImplementation((_f, name) =>
      name === "pinGuardSet" || name === "pinGuardCheck" ? pinServer(name as string) : async () => ({ data: {} }));
    await db.put("device", { ...saved, pinServer: undefined, pinKey: await wrapKey("246810", raw) }, "current");
    await svc.changePin("246810", "135790");
    await svc.unlock("135790");

    // A rejected App Check is not reported as an ended sign-in.
    mocks.httpsCallable.mockImplementation((_f, name) => {
      if (name !== "pinGuardCheck") return async () => ({ data: {} });
      return async () => { throw Object.assign(new Error("Unauthenticated"), { code: "functions/unauthenticated" }); };
    });
    await expect(svc.unlock("135790")).rejects.toThrow("could not verify this browser");
  }, 30_000);

  it("verifies cloudMode, authenticate (create + staff alias fallback), saveProfile, saveRecord, enroll, unlock, password/pin change, and signOut", async () => {
    expect(cloudMode).toBe(true);
    const svc = new Accounts();

    const makeUser = (uid: string, username: string, role: string) => ({
      uid,
      displayName: username,
      email: `${username}@yourolivebranch.invalid`,
      getIdTokenResult: vi.fn(async () => ({ claims: { role } })),
      reload: vi.fn(async () => {}),
    });

    // Public create account + sign-in + load empty profile/history.
    mocks.httpsCallable.mockImplementation((_f, name) => {
      if (name === "resolveOrganizationLogin") return async () => ({ data: { authEmail: "staff@org.ca" } });
      if (name === "pinGuardSet" || name === "pinGuardCheck") return pinServer(name as string);
      return async () => ({ data: {} });
    });
    const user1 = makeUser("uid-1", "user_one", "USER");
    mocks.currentUser = user1;
    mocks.signInWithEmailAndPassword.mockResolvedValue({ user: user1 });

    const created = await svc.authenticate("user_one", "Pass123!", "USER", true);
    expect(created.profile).toBeNull();
    expect(mocks.setDoc).toHaveBeenCalledTimes(0);

    // Save profile, save record, reload from storage.
    const profile: Profile = {
      ...emptyProfile("user_one", "USER"),
      fullName: "Alex Rivera",
      dob: "1995-04-12",
      triggerHash: "trig-hash",
    };
    const savedProfile = await svc.saveProfile(profile);
    expect(savedProfile).toMatchObject({ fullName: "Alex Rivera", triggerHash: "" });
    expect(mocks.setDoc).toHaveBeenCalled();

    // A Zen cover picked on the phone survives a later save and reload on the website.
    const profilePath = "accounts/uid-1/profile.json";
    mocks.storageObjects.set(
      profilePath,
      new TextEncoder().encode(JSON.stringify({ ...profile, coverType: "ZEN" })),
    );
    expect((await svc.saveProfile(profile)).coverType).toBe("ZEN");
    expect(JSON.parse(new TextDecoder().decode(mocks.storageObjects.get(profilePath))).coverType).toBe("ZEN");
    expect((await svc.load()).profile?.coverType).toBe("ZEN");

    // Encrypted private fields written by a newer app are kept, even when this tab never read them.
    const encryptedPrivate = { version: 1, ciphertext: "c2VhbGVk" };
    mocks.storageObjects.set(profilePath, new TextEncoder().encode(JSON.stringify({ ...profile, encryptedPrivate })));
    expect((await svc.saveProfile(profile)).encryptedPrivate).toEqual(encryptedPrivate);
    expect(JSON.parse(new TextDecoder().decode(mocks.storageObjects.get(profilePath))).encryptedPrivate).toEqual(encryptedPrivate);
    expect((await svc.load()).profile?.encryptedPrivate).toEqual(encryptedPrivate);

    // The phone's secret word is never uploaded, and an old check value in the account is reported for deletion.
    const cleanUps = () => mocks.httpsCallable.mock.calls.filter(([, name]) => name === "syncAccountSummary").length;
    const before = cleanUps();
    expect(JSON.parse(new TextDecoder().decode(mocks.storageObjects.get(profilePath))).triggerHash).toBe("");
    await svc.load();
    expect(cleanUps()).toBe(before);
    mocks.storageObjects.set(profilePath, new TextEncoder().encode(JSON.stringify(profile)));
    expect((await svc.load()).profile?.triggerHash).toBe("");
    await vi.waitFor(() => expect(cleanUps()).toBe(before + 1));

    await svc.saveRecord("settings", { id: "ev-1", timestamp: 100, action: "Updated" });
    // This account has no recovery key, so the note is not uploaded at all, readable or otherwise.
    await expect(svc.saveRecord("private_entries", {
      id: "note-1",
      timestamp: 100,
      updatedAt: 100,
      kind: "Note",
      title: "T",
      body: "B",
      pinned: false,
      edits: [],
    })).rejects.toThrow("Unlock");
    expect([...mocks.storageObjects.keys()].some((key) => String(key).includes("note-1"))).toBe(false);

    const reloaded = await svc.load();
    expect(reloaded.profile?.fullName).toBe("Alex Rivera");
    expect(reloaded.history.private_entries).toHaveLength(0);

    // Enroll + wrong PIN + lock/unlock + changePassword + changePin + signOut.
    await svc.enroll(profile, "123456");
    // Nothing private stays in this browser behind the PIN alone, not even from an earlier version.
    expect(mocks.localCache.size).toBe(0);
    mocks.localCache.set("uid-1", { profile, history: emptyHistory() });
    await protectBrowserStorage();
    expect(mocks.localCache.size).toBe(0);
    await expect(svc.unlock("999999")).rejects.toThrow(/Incorrect PIN/i);
    const unlocked = await svc.unlock("123456");
    expect(unlocked.profile?.username).toBe("user_one");

    await expect(svc.changePassword("Pass123!", "USER_ONE1!")).rejects.toThrow("must not contain your username");
    expect(mocks.prepareRecovery).not.toHaveBeenCalled();
    expect(mocks.updatePassword).not.toHaveBeenCalled();
    await svc.changePassword("Pass123!", "NewPass1!");
    expect(mocks.prepareRecovery).toHaveBeenCalledWith(user1.uid, "Pass123!", "NewPass1!");
    expect(mocks.updatePassword).toHaveBeenCalled();
    const prepared = await mocks.prepareRecovery.mock.results[0].value;
    expect(prepared.commit).toHaveBeenCalledOnce();
    await expect(svc.changePin("999999", "654321")).rejects.toThrow(/incorrect/i);
    await svc.changePin("123456", "654321");

    await svc.signOut();
    expect(mocks.signOut).toHaveBeenCalled();

    // Staff alias resolution fallback and role mismatch rejection.
    const staffUser = makeUser("staff-1", "staff_one", "STAFF");
    mocks.currentUser = staffUser;
    mocks.signInWithEmailAndPassword
      .mockRejectedValueOnce(new Error("user-not-found"))
      .mockResolvedValueOnce({ user: staffUser });
    await expect(svc.authenticate("staff_one", "Pass123!", "STAFF", false)).resolves.toBeTruthy();

    await expect(svc.authenticate("staff_one", "Pass123!", "ADMIN", true)).rejects.toThrow(/administrator/i);
    mocks.signInWithEmailAndPassword.mockResolvedValueOnce({ user: makeUser("u2", "badrole", "USER") });
    await expect(svc.authenticate("badrole", "Pass123!", "STAFF", false)).rejects.toThrow(/organization role/i);

    // observeAccountChanges and notifyAccountChanged.
    mocks.onSnapshot.mockImplementation((_ref, onNext) => {
      (onNext as () => void)();
      return () => {};
    });
    const onChange = vi.fn();
    await observeAccountChanges("uid-1", onChange, vi.fn());
    expect(onChange).toHaveBeenCalled();
    await notifyAccountChanged("uid-1");
  }, 20_000);

  it("keeps the phone's email choice on unrelated saves and saves a change made here", async () => {
    const svc = new Accounts();
    const user = {
      uid: "uid-9",
      displayName: "user_nine",
      email: "user_nine@users.olive.invalid",
      getIdTokenResult: vi.fn(async () => ({ claims: { role: "USER" } })),
      reload: vi.fn(async () => {}),
    };
    mocks.currentUser = user;
    mocks.signInWithEmailAndPassword.mockResolvedValue({ user });
    const path = "accounts/uid-9/profile.json";
    const store = (value: object) =>
      mocks.storageObjects.set(path, new TextEncoder().encode(JSON.stringify(value)));
    const stored = () => JSON.parse(new TextDecoder().decode(mocks.storageObjects.get(path)));
    const base = {
      ...emptyProfile("user_nine", "USER"),
      email: "nine@example.com",
      emailCommunicationConsent: true,
    };

    // Older profile: no value yet, and an unrelated save does not invent one.
    store(base);
    let page = (await svc.authenticate("user_nine", "Pass123!", "USER")).profile!;
    page = await svc.saveProfile({ ...page, phone: "1" });
    expect(stored()).not.toHaveProperty("emailNotificationsEnabled");

    // The phone turns email off while this page still holds the old value.
    store({ ...stored(), emailNotificationsEnabled: false });
    page = await svc.saveProfile({ ...page, phone: "2" });
    expect(stored()).toMatchObject({ phone: "2", emailNotificationsEnabled: false, emailCommunicationConsent: true });
    expect(page.emailNotificationsEnabled).toBe(false);

    // On and off from this browser are both saved.
    page = await svc.saveProfile({ ...page, emailNotificationsEnabled: true });
    expect(stored().emailNotificationsEnabled).toBe(true);
    page = await svc.saveProfile({ ...page, emailNotificationsEnabled: false });
    expect(stored().emailNotificationsEnabled).toBe(false);
    expect((await svc.load()).profile?.emailNotificationsEnabled).toBe(false);

    // The phone agrees to email and turns it on; an old page must not undo that.
    store({ ...base, emailCommunicationConsent: false });
    page = (await svc.load()).profile!;
    store({ ...base, emailCommunicationConsent: true, emailNotificationsEnabled: true });
    page = await svc.saveProfile({ ...page, phone: "3" });
    expect(stored()).toMatchObject({ emailNotificationsEnabled: true, emailCommunicationConsent: true });

    // Turning it on here wins even when only the agreement looked different on this page.
    store({ ...base, emailCommunicationConsent: false });
    page = (await svc.load()).profile!;
    store({ ...base, emailCommunicationConsent: false, emailNotificationsEnabled: false });
    page = await svc.saveProfile({ ...page, emailCommunicationConsent: true, emailNotificationsEnabled: true });
    expect(stored()).toMatchObject({ emailNotificationsEnabled: true, emailCommunicationConsent: true });

    // Removing the address also withdraws the agreement.
    await svc.saveProfile({ ...page, email: "", emailCommunicationConsent: false });
    expect(stored()).toMatchObject({ email: "", emailCommunicationConsent: false });
  }, 20_000);

  it("does not bring a profile back into memory when a load or save finishes after lock", async () => {
    const { getBytes } = await import("firebase/storage");
    const remembered = (svc: Accounts) =>
      (svc as unknown as { lastReadProfile: Profile | null }).lastReadProfile;
    const pathOf = (uid: string) => `accounts/${uid}/profile.json`;
    const stored = (uid: string) =>
      JSON.parse(new TextDecoder().decode(mocks.storageObjects.get(pathOf(uid))));
    const signIn = async (svc: Accounts, uid: string, username: string) => {
      const user = {
        uid,
        displayName: username,
        email: `${username}@users.olive.invalid`,
        getIdTokenResult: vi.fn(async () => ({ claims: { role: "USER" } })),
        reload: vi.fn(async () => {}),
      };
      mocks.currentUser = user;
      mocks.signInWithEmailAndPassword.mockResolvedValue({ user });
      return (await svc.authenticate(username, "Pass123!", "USER")).profile!;
    };
    const holdNextRead = () => {
      let release!: () => void;
      let started!: () => void;
      const reached = new Promise<void>((resolve) => { started = resolve; });
      const gate = new Promise<void>((resolve) => { release = resolve; });
      vi.mocked(getBytes).mockImplementationOnce(async (reference) => {
        const bytes = mocks.storageObjects.get((reference as { fullPath: string }).fullPath)!;
        started();
        await gate;
        return bytes as unknown as ArrayBuffer;
      });
      return { reached, release };
    };

    for (const kind of ["load", "save"] as const) {
      mocks.storageObjects.clear();
      const first = {
        ...emptyProfile("first_user", "USER"),
        email: "first@example.com",
        emailCommunicationConsent: true,
        emailNotificationsEnabled: true,
      };
      const second = {
        ...emptyProfile("second_user", "USER"),
        email: "second@example.com",
        emailCommunicationConsent: true,
        emailNotificationsEnabled: false,
      };
      mocks.storageObjects.set(pathOf("uid-a"), new TextEncoder().encode(JSON.stringify(first)));
      mocks.storageObjects.set(pathOf("uid-b"), new TextEncoder().encode(JSON.stringify(second)));

      const svc = new Accounts();
      const page = await signIn(svc, "uid-a", "first_user");
      const held = holdNextRead();
      const late = kind === "load" ? svc.load() : svc.saveProfile({ ...page, phone: "1" });
      await held.reached;
      const queued = svc.saveProfile({ ...page, phone: "queued" });
      const queuedResult = expect(queued).rejects.toThrow("Unlock your account first.");
      svc.lock();
      if (kind === "load") {
        // Nothing is ahead of the queued save here, so it fails as soon as the account is locked.
        held.release();
        await late;
        expect(remembered(svc), kind).toBeNull();
        await queuedResult;
      }

      const next = await signIn(svc, "uid-b", "second_user");
      if (kind === "save") {
        held.release();
        await late;
        await queuedResult;
      }
      expect(remembered(svc)?.username, kind).toBe("second_user");

      // The second account's phone choice still wins over an unrelated save here.
      await svc.saveProfile({ ...next, phone: "2" });
      expect(stored("uid-b")).toMatchObject({ username: "second_user", phone: "2", emailNotificationsEnabled: false });
      expect(stored("uid-a").username).toBe("first_user");
      expect(stored("uid-a").phone).toBe(kind === "save" ? "1" : "");
    }
  }, 20_000);

  it("decrypts shared private entries via device-wrapped and account-keyset keys", async () => {
    const identity = { uid: "uid-2", username: "friend", role: "SAFE_CONTACT" as const };
    expect(await loadSharedPrivateEntry("  ", identity)).toBeNull();

    // Missing doc returns null.
    mocks.getDocFromServer.mockResolvedValueOnce({ exists: () => false });
    expect(await loadSharedPrivateEntry("e1", identity)).toBeNull();

    // Encrypt real entry JSON with AES-GCM.
    const rawKey = crypto.getRandomValues(new Uint8Array(32));
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const cryptoKey = await crypto.subtle.importKey("raw", rawKey, "AES-GCM", false, ["encrypt", "decrypt"]);
    const plain = new TextEncoder().encode(
      JSON.stringify({
        id: "e-shared",
        kind: "Incident",
        title: "Shared Incident",
        body: "Detail",
        attachmentIds: ["doc-1", "doc-1", ""],
        pinned: true,
        timestamp: 500,
        updatedAt: 600,
      }),
    );
    const cipher = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, tagLength: 128 }, cryptoKey, plain));
    const combined = new Uint8Array(iv.length + cipher.length);
    combined.set(iv, 0);
    combined.set(cipher, iv.length);

    mocks.getDocFromServer.mockResolvedValue({
      exists: () => true,
      data: () => ({
        ciphertext: toBase64(combined),
        deviceWrappedKeys: { "uid-2--dev-1": "wrapped-1" },
      }),
    });
    mocks.unwrapRoomKeyBytes.mockResolvedValueOnce(rawKey.slice());

    const loaded = await loadSharedPrivateEntry("e-shared", identity);
    expect(loaded?.title).toBe("Shared Incident");
    expect(loaded?.attachmentIds).toEqual(["doc-1"]);
    expect(loaded?.kind).toBe("Incident");

    // Account-keyset wrapper fallback branch.
    accountKeysetSession.install({ accountId: "uid-2" } as UnlockedAccountKeyset);
    mocks.unwrapRoomKeyBytes.mockResolvedValueOnce(null);
    mocks.parseWrapper.mockReturnValueOnce({ wrapped: true });
    mocks.unwrapWrapper.mockResolvedValueOnce(rawKey.slice());
    const fromKeyset = await loadSharedPrivateEntry("e-shared", identity);
    expect(fromKeyset?.pinned).toBe(true);
  });
});
