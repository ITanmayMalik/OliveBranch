// Web app users: signs in accounts and reads their stored profile data.
import { entryCloud } from "./PrivateEntryCloud";
import { loadEntries, saveEntry } from "./PrivateEntryStore";
import {
  createLocal,
  loginLocal,
  readLocal,
  writeLocal,
  database,
  changeLocalPassword,
} from "./LocalDataStore";
import { guardKey, pinProof, unwrapKey, wrapKey } from "./EncryptionService";
import { changePasswordWithRecovery } from "./PasswordChangeCoordinator";
import { readStoredObject } from "./StoredAccountJson";
import type { UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import {
  emptyHistory,
  emailNotificationsOn,
  emptyProfile,
  normalizeCover,
  passwordExcludesUsername,
  signInEmail,
  purgeEntry,
  validPin,
  type Profile,
  type Identity,
  type Role,
  type Enrollment,
  type History,
  type Category,
  type Event,
  type Entry,
} from "../domain/DomainModels";
export const cloudMode = Boolean(
  import.meta.env.VITE_FIREBASE_API_KEY &&
  import.meta.env.VITE_FIREBASE_AUTH_DOMAIN &&
  import.meta.env.VITE_FIREBASE_PROJECT_ID &&
  import.meta.env.VITE_FIREBASE_STORAGE_BUCKET &&
  import.meta.env.VITE_FIREBASE_APP_ID,
);
type Cloud = typeof import("./FirebaseClient");
let cloud: Cloud | null = null;
let unlockedAccountKeyset: UnlockedAccountKeyset | null = null;
// Names the account key that password recovery has opened here. It holds no key material.
const provenKey = (uid: string) => `olive.recoveryProven:${uid}`;

/** Keeps non-extractable recovery keys in this tab only and binds them to one signed-in account. */
export const accountKeysetSession = {
  install(keyset: UnlockedAccountKeyset) {
    unlockedAccountKeyset = keyset;
    try {
      localStorage.setItem(provenKey(keyset.accountId), `${keyset.keyId}:${keyset.epoch}`);
    } catch {
      // Without storage, notes saved after a reload stay readable until the next unlock.
    }
  },
  proven(uid: string): string | null {
    try {
      return localStorage.getItem(provenKey(uid));
    } catch {
      return null;
    }
  },
  forget(uid: string) {
    try {
      localStorage.removeItem(provenKey(uid));
    } catch {
      // Nothing was stored.
    }
  },
  current(uid: string) {
    return unlockedAccountKeyset?.accountId === uid ? unlockedAccountKeyset : null;
  },
  clear() {
    unlockedAccountKeyset = null;
  },
};
// A new recovery key is kept here, locked with the password, until the server holds its recovery copy.
export const pendingRecovery = {
  async save(uid: string, password: string, key: Uint8Array) {
    await (await database).put("device", await wrapKey(password, key), `pendingRecovery:${uid}`);
  },
  async read(uid: string, password: string): Promise<Uint8Array | null> {
    const saved = await (await database).get("device", `pendingRecovery:${uid}`);
    return saved ? unwrapKey(password, saved) : null;
  },
  async clear(uid: string) {
    await (await database).delete("device", `pendingRecovery:${uid}`);
  },
};
// Opens Firebase once and waits until the saved sign-in session is ready.
export async function firebase() {
  cloud ??= await import("./FirebaseClient");
  await cloud.authReady;
  if (cloudMode) {
    void import("./AccountDevicesService").then((devices) => devices.watchNewSignIns()).catch(() => undefined);
  }
  return cloud;
}
// Older versions stored a check value of the phone's secret word in the account. The server deletes it.
async function removeStoredTrigger(): Promise<void> {
  try {
    const { functions } = await firebase();
    await (await import("firebase/functions")).httpsCallable(functions, "syncAccountSummary")();
  } catch {
    // It is tried again each time the account is read.
  }
}
async function recordWebSignIn(uid: string, registerOnly: boolean): Promise<void> {
  if (!cloudMode) return;
  try {
    await (await import("./AccountDevicesService")).recordThisBrowser(uid, registerOnly);
  } catch {
    // Sign-in notifications are best-effort and must not block account access.
  }
}
// Tells other signed-in devices to reload account files after a profile or history write.
export async function notifyAccountChanged(uid: string) {
  const { db } = await firebase();
  const { doc, setDoc, increment, serverTimestamp } = await import("firebase/firestore");
  await setDoc(
    doc(db, "accountSync", uid),
    { revision: increment(1), updatedAt: serverTimestamp() },
    { merge: true },
  );
}
// Watches a private, content-free marker so changes in Storage appear on other devices.
export async function observeAccountChanges(
  uid: string,
  onChange: () => void,
  onError: (error: Error) => void,
) {
  const { db } = await firebase();
  const { doc, onSnapshot } = await import("firebase/firestore");
  return onSnapshot(
    doc(db, "accountSync", uid),
    () => onChange(),
    (error) => onError(error),
  );
}
type EmailChoice = Pick<Profile, "emailCommunicationConsent" | "emailNotificationsEnabled">;
// Keeps the email choice made on the phone unless this browser changed it since it last read the profile.
function mergeEmailChoice(
  next: Profile,
  lastRead: Profile | null,
  stored: Record<string, unknown>,
): EmailChoice {
  const turnedOn = emailNotificationsOn(next) && !(lastRead && emailNotificationsOn(lastRead));
  const switched =
    (next.emailNotificationsEnabled !== false) !== (lastRead?.emailNotificationsEnabled !== false);
  const consentChanged =
    Boolean(next.emailCommunicationConsent) !== Boolean(lastRead?.emailCommunicationConsent);
  const consent = turnedOn || consentChanged
    ? Boolean(next.emailCommunicationConsent)
    : stored.emailCommunicationConsent === true;
  const enabled = turnedOn || switched
    ? next.emailNotificationsEnabled
    : stored.emailNotificationsEnabled;
  return {
    emailCommunicationConsent: Boolean(next.email.trim()) && consent,
    emailNotificationsEnabled: typeof enabled === "boolean" ? enabled : undefined,
  };
}
const maxPinDelay = 900_000;

// Keep the read and write together across tabs. Never await Web Crypto inside IDB.
async function updatePinState<T>(update: (saved: Enrollment | undefined) => T, key = "current") {
  const db = await database;
  const tx = db.transaction?.("device", "readwrite");
  const saved: Enrollment | undefined = tx
    ? await tx.store.get(key)
    : await db.get("device", key);
  const previous = saved && { ...saved };
  const result = update(saved);
  const changed = (field: string) =>
    saved?.[field as keyof Enrollment] !== previous?.[field as keyof Enrollment];
  if (saved && (Object.keys(saved).some(changed) || Object.keys(previous ?? {}).some(changed))) {
    if (tx) await tx.store.put(saved, key);
    else await db.put("device", saved, key);
  }
  if (tx) await tx.done;
  return result;
}

// A wait is counted down by clocks that changing the computer's date does not move: the time this page has been
// running, and the website's own clock when it can be reached.
const lockMarks = new Map<string, { id: string; left: number; at: number }>();
let serverClock: { time: number; at: number } | undefined;

async function serverTime() {
  if (serverClock) {
    const elapsed = performance.now() - serverClock.at;
    if (elapsed >= 0 && elapsed < 60_000) return serverClock.time + elapsed;
  }
  try {
    const response = await fetch("/api/health", { cache: "no-store", signal: AbortSignal.timeout(2000) });
    const time = Date.parse(response.headers.get("date") ?? "");
    if (!response.ok || !Number.isFinite(time)) return undefined;
    serverClock = { time, at: performance.now() };
    return time;
  } catch {
    return undefined;
  }
}

// Asked only while a wait is running, so unlocking never depends on the network.
async function lockClock(key: string) {
  const saved: Enrollment | undefined = await (await database).get("device", key);
  return saved?.lockLeft || saved?.lockedUntil ? serverTime() : undefined;
}

function remainingDelay(saved: Enrollment, serverNow?: number) {
  // A wait saved by an earlier version as a date is carried over once.
  if (saved.lockedUntil) {
    // Legacy deadlines have no monotonic anchor. Offline, use the delay for this lockout tier.
    const tier = saved.pinLockouts ?? 0;
    const fallback = tier > 0 && tier < 5 ? 30_000 * 2 ** (tier - 1) : maxPinDelay;
    saved.lockLeft = serverNow === undefined ? fallback
      : Math.min(Math.max(saved.lockedUntil - serverNow, 0), maxPinDelay);
    saved.lockId = crypto.randomUUID();
    saved.lockedUntil = 0;
  }
  if (!saved.lockLeft) return 0;
  const now = performance.now();
  const id = saved.lockId ?? "";
  let mark = lockMarks.get(saved.uid);
  if (mark?.id !== id) lockMarks.set(saved.uid, mark = { id, left: saved.lockLeft, at: now });
  // The smallest value wins, so several open tabs do not count the same time twice.
  let left = Math.min(saved.lockLeft, mark.left - (now - mark.at), maxPinDelay);
  if (serverNow !== undefined) {
    if (saved.lockServer) left = Math.min(left, saved.lockServer.left - (serverNow - saved.lockServer.at));
    else saved.lockServer = { at: serverNow, left };
  }
  saved.lockLeft = Math.max(0, Math.ceil(left));
  return saved.lockLeft;
}

function clearDelay(saved: Enrollment) {
  saved.lockedUntil = 0;
  saved.lockLeft = 0;
  saved.lockServer = undefined;
}

export async function pinLockRemainingMs(uid: string, appLock = false) {
  const key = appLock ? appLockKey(uid) : undefined;
  const serverNow = await lockClock(key ?? "current");
  return updatePinState((saved) =>
    saved?.uid === uid ? remainingDelay(saved, serverNow) : 0,
  key);
}

// Safe Contacts, Staff and Admins keep their app lock apart from a User's private entry in the same browser.
const appLockKey = (uid: string) => `app-lock:${uid}`;

/**
 * Improves what earlier versions left in this browser. A saved PIN keeps working and gets its second lock without
 * being typed. Copies of the profile and notes of a cloud account are removed: only the PIN protected them, and they
 * are always read from the account itself.
 */
export async function protectBrowserStorage() {
  const db = await database;
  if (cloudMode) await db.clear("vaults");
  for (const key of await db.getAllKeys("device")) {
    if (typeof key !== "string" || (key !== "current" && !key.startsWith(appLockKey("")))) continue;
    type Legacy = Enrollment & { triggerHash?: string; cover?: unknown };
    const old = await db.get("device", key) as Legacy | undefined;
    if (!old?.pinKey || (old.pinKey.guard && !old.triggerHash && old.cover === undefined && old.webCover === "GAME")) continue;
    const guarded = await guardKey(old.pinKey);
    await updatePinState((saved?: Legacy) => {
      if (!saved) return;
      saved.webCover = "GAME";
      delete saved.cover;
      if (!saved.pinKey.guard && saved.pinKey.salt === guarded.salt) saved.pinKey = guarded;
      // The secret word belongs to the phone, and nothing here ever used it.
      delete saved.triggerHash;
    }, key);
  }
}

function retryMessage(ms: number) {
  const minutes = ms >= 60_000;
  const count = Math.ceil(ms / (minutes ? 60_000 : 1000));
  return `Try again in ${count} ${minutes ? "minute" : "second"}${count === 1 ? "" : "s"}.`;
}

type GuardAnswer = { share?: string; remaining?: number; waitMs?: number; blocked?: boolean };

async function pinGuard(name: "pinGuardSet" | "pinGuardCheck", uid: string, data: { id: string; proof: string }, timeout?: number) {
  const { auth, functions } = await firebase();
  await auth.authStateReady();
  // Another account's answer must never count against this PIN.
  if (auth.currentUser?.uid !== uid) throw new Error("Sign in again.");
  const { httpsCallable } = await import("firebase/functions");
  try {
    return (await httpsCallable(functions, name, { timeout })(data)).data as GuardAnswer;
  } catch (error) {
    const { code, message } = error as { code?: string; message?: string };
    if (code === "functions/unauthenticated") {
      // The server's session refusals ask for a sign-in. A rejected App Check does not, and signing in cannot fix it.
      throw new Error(/sign in/i.test(message ?? "")
        ? "Sign in again."
        : "Olive Branch could not verify this browser, so the PIN was not checked. Reload the page and try again.");
    }
    throw new Error("Could not check the PIN. Connect to the internet and try again.");
  }
}

// In a cloud account the PIN opens the key only together with a half that the server keeps and rations.
async function protectPin(uid: string, pin: string, raw: Uint8Array, timeout?: number): Promise<Pick<Enrollment, "pinKey" | "pinServer">> {
  if (!cloudMode) return { pinKey: await guardKey(await wrapKey(pin, raw)) };
  const pinServer = { id: crypto.randomUUID(), salt: crypto.randomUUID() };
  const { share } = await pinGuard("pinGuardSet", uid, { id: pinServer.id, proof: await pinProof(pin, pinServer.salt) }, timeout);
  if (!share) throw new Error("Could not save the PIN. Try again.");
  return { pinKey: await guardKey(await wrapKey(`${pin}:${share}`, raw)), pinServer };
}

async function verifyWithServer(pin: string, saved: Enrollment, appLock: boolean, unlocking: boolean) {
  const key = appLock ? appLockKey(saved.uid) : undefined;
  const waiting = await pinLockRemainingMs(saved.uid, appLock);
  if (waiting) throw new Error(retryMessage(waiting));
  const { id, salt } = saved.pinServer!;
  const answer = await pinGuard("pinGuardCheck", saved.uid, { id, proof: await pinProof(pin, salt) });
  if (answer.blocked) {
    // With the saved PIN gone, signing in with the password leads to choosing a new one.
    const db = await database;
    const tx = db.transaction?.("device", "readwrite");
    const slot = key ?? "current";
    const current: Enrollment | undefined = tx ? await tx.store.get(slot) : await db.get("device", slot);
    // A delayed reply must never remove another tab's new PIN or another user's SOS access.
    if (current?.uid === saved.uid && current.pinServer?.id === id) {
      if (!appLock) {
        // Only the private entry screen needs this ID for locked SOS. No key or PIN is retained.
        if (tx) await tx.store.put(saved.uid, "blocked-entry");
        else await db.put("device", saved.uid, "blocked-entry");
      }
      if (tx) await tx.store.delete(slot);
      else await db.delete("device", slot);
    }
    if (tx) await tx.done;
    throw new Error("Too many wrong tries. This PIN no longer works. Sign in with your password to choose a new one.");
  }
  if (answer.waitMs) {
    const wait = answer.waitMs;
    await updatePinState((record) => {
      if (record?.uid !== saved.uid || record.pinServer?.id !== id) return;
      clearDelay(record);
      record.lockLeft = wait;
      record.lockId = crypto.randomUUID();
      lockMarks.set(record.uid, { id: record.lockId, left: wait, at: performance.now() });
    }, key);
    throw new Error(`Too many tries. ${retryMessage(wait)}`);
  }
  if (!answer.share)
    throw new Error(unlocking ? `Incorrect PIN. ${answer.remaining} attempts remaining.` : "Current PIN is incorrect.");
  const raw = await unwrapKey(`${pin}:${answer.share}`, saved.pinKey);
  const current = await updatePinState((record) => {
    if (!record || record.uid !== saved.uid || record.pinKey.salt !== saved.pinKey.salt) return false;
    clearDelay(record);
    record.failures = 0;
    record.pinLockouts = 0;
    record.pinLength = validPin(pin) ? pin.length : undefined;
    return true;
  }, key);
  if (!current) {
    raw.fill(0);
    throw new Error("Sign in again.");
  }
  return { enrollment: saved, raw };
}

// The box salts of PINs this tab gave the server's half, old to new: the PIN itself did not change.
const upgraded = new Map<string, string>();
const upgrading = new Set<string>();
const samePin = (record: Enrollment, seen: Enrollment) =>
  record.pinKey.salt === seen.pinKey.salt || record.pinKey.salt === upgraded.get(seen.pinKey.salt);

// A PIN saved by an earlier version gets the server's half after it is typed correctly. Unlocking never waits for this.
async function moveToServer(pin: string, saved: Enrollment, raw: Uint8Array, key = "current") {
  if (upgrading.has(key)) return;
  upgrading.add(key);
  // Locking the tab clears the caller's copy while the server is still being asked.
  const copy = raw.slice();
  try {
    const next = await protectPin(saved.uid, pin, copy, 10_000);
    await updatePinState((record) => {
      if (record?.uid !== saved.uid || record.pinKey.salt !== saved.pinKey.salt) return;
      upgraded.set(saved.pinKey.salt, next.pinKey.salt);
      Object.assign(record, next);
    }, key);
  } finally {
    copy.fill(0);
    upgrading.delete(key);
  }
}

async function verifyPin(pin: string, uid?: string, appLock = false, upgrade = true) {
  const key = uid && appLock ? appLockKey(uid) : undefined;
  if (cloudMode) {
    const record: Enrollment | undefined = await (await database).get("device", key ?? "current");
    if (record?.pinServer && (uid === undefined || record.uid === uid))
      return verifyWithServer(pin, record, appLock, uid === undefined || appLock);
  }
  const unlocking = uid === undefined || appLock;
  const serverNow = await lockClock(key ?? "current");
  // Reserve the guess before the slow check, including the fifth guess.
  const attempt = await updatePinState((saved) => {
    if (!saved || (uid !== undefined && saved.uid !== uid))
      return { error: appLock ? "Sign in again." : uid === undefined ? "Incorrect PIN." : "Enroll this browser first." };
    const remaining = remainingDelay(saved, serverNow);
    if (remaining) return { error: retryMessage(remaining) };
    saved.pinAttempt = (saved.pinAttempt ?? 0) + 1;
    saved.failures = (saved.failures ?? 0) + 1;
    let rejection = unlocking
      ? `Incorrect PIN. ${5 - saved.failures} attempts remaining.`
      : "Current PIN is incorrect.";
    if (saved.failures >= 5) {
      const lockouts = saved.pinLockouts ?? 0;
      const delay = Math.min(30_000 * 2 ** lockouts, maxPinDelay);
      saved.lockLeft = delay;
      saved.lockId = crypto.randomUUID();
      saved.lockServer = undefined;
      lockMarks.set(saved.uid, { id: saved.lockId, left: delay, at: performance.now() });
      saved.pinLockouts = Math.min(lockouts + 1, 5);
      saved.failures = 0;
      rejection = `Too many tries. ${retryMessage(delay)}`;
    }
    return { saved, rejection };
  }, key);
  if (!attempt.saved) throw new Error(attempt.error);
  const { saved, rejection } = attempt;
  let raw: Uint8Array;
  try {
    raw = await unwrapKey(pin, saved.pinKey);
  } catch {
    throw new Error(rejection);
  }
  const current = await updatePinState((record) => {
    if (!record || record.uid !== saved.uid || !samePin(record, saved))
      return false;
    // Keep guesses reserved after this one, even if checks finish out of order.
    const later = (record.pinAttempt ?? 0) - (saved.pinAttempt ?? 0);
    if (later >= 0 && later < 5) {
      record.failures = record.lockLeft ? later : Math.min(record.failures, later);
      clearDelay(record);
      record.pinLockouts = 0;
      record.pinLength = validPin(pin) ? pin.length : undefined;
    }
    return true;
  }, key);
  if (!current) {
    raw.fill(0);
    throw new Error("Sign in again.");
  }
  // Tried again at the next unlock if the server cannot be reached now.
  if (cloudMode && upgrade) void moveToServer(pin, saved, raw, key).catch(() => undefined);
  return { enrollment: saved, raw };
}

export class Accounts {
  identity: Identity | null = null;
  private raw: Uint8Array | null = null;
  // While the app lock is shown, the account waits here so that nothing can act as it.
  private waiting: { identity: Identity; raw: Uint8Array } | null = null;
  private queue: Promise<unknown> = Promise.resolve();
  // The profile as this tab last read or saved it, used to tell a web change from an old value.
  private lastReadProfile: Profile | null = null;
  async authenticate(
    username: string,
    password: string,
    role: Role,
    create = false,
  ) {
    // Local demo accounts do not contact Firebase.
    if (!cloudMode) {
      const result = await (create ? createLocal : loginLocal)(
        username,
        password,
        role,
      );
      this.identity = result.identity;
      this.raw = result.raw;
    } else {
      const { auth, functions } = await firebase();
      const sdk = await import("firebase/auth");
      const { httpsCallable } = await import("firebase/functions");
      let user;
      // Firebase creates the sign-in account before Olive saves its profile.
      if (create) {
        if (role === "STAFF" || role === "ADMIN")
          throw new Error(
            "Organization accounts must be provisioned by an administrator.",
          );
        const normalized = username.trim().toLowerCase();
        await httpsCallable(
          functions,
          "createPublicAccount",
        )({
          username: normalized,
          password,
          role,
        });
        user = (
          await sdk.signInWithEmailAndPassword(
            auth,
            signInEmail(normalized, role),
            password,
          )
        ).user;
      } else {
        // A second lookup supports older accounts that saved the username in a different form.
        try {
          user = (
            await sdk.signInWithEmailAndPassword(
              auth,
              signInEmail(username, role),
              password,
            )
          ).user;
        } catch (error) {
          if (role === "STAFF" || role === "ADMIN") {
            try {
              const result = await httpsCallable(
                functions,
                "resolveOrganizationLogin",
              )({ identifier: username.trim().toLowerCase(), role, password });
              user = (
                await sdk.signInWithEmailAndPassword(
                  auth,
                  String((result.data as { authEmail: string }).authEmail),
                  password,
                )
              ).user;
            } catch (failure) {
              const code = (failure as { code?: string })?.code;
              // Counted alike for known and unknown logins, so neither answer says which ones exist.
              if (code === "functions/resource-exhausted" || code === "auth/too-many-requests")
                throw new Error("Too many sign-in attempts. Try again in 15 minutes.");
              if (code === "functions/unavailable" || code === "auth/network-request-failed")
                throw new Error("Could not connect. Check your connection and try again.");
              // The same words for a wrong password and an unknown account, so nobody learns which logins exist.
              throw new Error(
                "Sign-in did not work. Check the selected role, the username or email, and the password.",
              );
            }
          } else if (role !== "USER")
            user = (
              await sdk.signInWithEmailAndPassword(
                auth,
                signInEmail(username, "USER"),
                password,
              )
            ).user;
          else throw error;
        }
        if (role === "STAFF" || role === "ADMIN") {
          await httpsCallable(functions, "restoreOrganizationLoginAlias")();
          await user.reload();
        }
      }
      const claims = await user.getIdTokenResult();
      if (
        (role === "ADMIN" || role === "STAFF") &&
        claims.claims.role !== role
      ) {
        await sdk.signOut(auth);
        throw new Error("This account does not have that organization role.");
      }
      this.identity = {
        uid: user.uid,
        username: user.displayName || user.email!.split("@")[0],
        role,
      };
      void recordWebSignIn(user.uid, create);
      // Turns on password recovery and unlocks the account keys, so notes can be saved encrypted.
      // A failure never blocks sign-in: notes are then saved as before and converted later.
      try {
        await (await import("./BrowserAccountKeysetRecovery")).prepareRecoveryAtSignIn(user.uid, password);
      } catch {
        // The recovery card shows the state and lets the person try again. Until the password opens
        // the key again, new notes are not encrypted to it.
        accountKeysetSession.forget(user.uid);
      }
      const db = await database;
      const saved = await db.get("accounts", `CLOUD:${user.uid}`);
      // A missing history file means this account has no saved activity yet.
      try {
        this.raw = saved
          ? await unwrapKey(password, saved.passwordKey)
          : crypto.getRandomValues(new Uint8Array(32));
      } catch {
        this.raw = crypto.getRandomValues(new Uint8Array(32));
        await db.delete("device", "current");
      }
      await db.put("accounts", {
        id: `CLOUD:${user.uid}`,
        passwordKey: await wrapKey(password, this.raw),
      });
    }
    return this.load();
  }
  /** Entries that exist only in encrypted form and cannot be opened in this tab. */
  lockedEntries = 0;
  // Notes encrypted while the keys were locked, kept in memory so this tab can still show them.
  private sealedHere = new Map<string, Entry>();
  async load(): Promise<{ profile: Profile | null; history: History }> {
    const { identity, raw } = this.active();
    // Only local demo accounts keep their profile and history in this browser.
    if (!cloudMode) {
      const value = await readLocal(identity.uid, raw);
      value.history.private_entries = value.history.private_entries.map((e) =>
        purgeEntry(e),
      );
      return value;
    }
    const { storage, auth } = await firebase();
    if (auth.currentUser?.uid !== identity.uid)
      throw new Error("Sign in to reconnect to your account.");
    const { ref, getBytes, listAll } = await import("firebase/storage");
    let profile: Profile | null = null;
    const history = emptyHistory();
    // Return an empty history when an older account has not created this file yet.
    try {
      const bytes = await getBytes(
        ref(storage, `accounts/${identity.uid}/profile.json`),
        65536,
      );
      const saved = readStoredObject(bytes) as Partial<Profile> | null;
      if (!saved)
        throw new Error(
          "This account profile is incomplete or damaged. Open the account in the updated Android app to save it again, then retry.",
        );
      profile = {
        ...emptyProfile(identity.username, identity.role),
        ...saved,
        coverType: normalizeCover(saved.coverType),
        triggerHash: "",
      };
      if (saved.triggerHash) void removeStoredTrigger();
      if (
        profile!.username !== identity.username ||
        profile!.role !== identity.role
      )
        throw new Error("Account profile does not match this sign-in.");
    } catch (error) {
      if ((error as { code?: string }).code !== "storage/object-not-found")
        throw error;
    }
    for (const category of Object.keys(history) as Category[]) {
      if (category === "private_entries") {
        const { files, directory } = await entryCloud(identity.uid);
        const loaded = await loadEntries(files, identity.uid, accountKeysetSession.current(identity.uid), directory);
        const read = new Set(loaded.entries.map((row) => row.id));
        const unread = [...this.sealedHere.values()].filter((entry) => !read.has(entry.id));
        this.lockedEntries = Math.max(0, loaded.locked - unread.length);
        history.private_entries = [...unread, ...(loaded.entries as unknown as Entry[])].map((entry) =>
          purgeEntry(entry),
        );
        continue;
      }
      const listing = await listAll(
        ref(storage, `accounts/${identity.uid}/history/${category}`),
      );
      // One interrupted or older history upload is ignored so it cannot lock the user out of every web feature.
      const rows = (
        await Promise.all(
          listing.items.map(async (item) => readStoredObject(await getBytes(item, 65536))),
        )
      ).filter((row): row is Record<string, unknown> => row !== null);
      history[category] = rows as unknown as Event[];
    }
    this.rememberProfile(identity, profile);
    return { profile, history };
  }
  // A request that finishes after a lock or account change must not bring its profile back into memory.
  private rememberProfile(owner: Identity, profile: Profile | null) {
    if (this.identity === owner) this.lastReadProfile = profile;
  }
  private active() {
    if (!this.identity || !this.raw)
      throw new Error("Unlock your account first.");
    return { identity: this.identity, raw: this.raw.slice() };
  }
  async enroll(profile: Profile, pin: string) {
    const { identity, raw } = this.active();
    const enrollment: Enrollment = {
      uid: identity.uid,
      username: identity.username,
      webCover: "GAME",
      role: profile.role,
      ...await protectPin(identity.uid, pin, raw),
      pinLength: validPin(pin) ? pin.length : undefined,
      failures: 0,
      lockedUntil: 0,
      lockLeft: 0,
      pinLockouts: 0,
    };
    const db = await database;
    await db.put("device", enrollment, "current");
    if (cloudMode) await db.delete("device", "blocked-entry");
    return enrollment;
  }
  async unlock(pin: string) {
    let enrollment: Enrollment;
    let raw: Uint8Array;
    try {
      ({ enrollment, raw } = await verifyPin(pin));
    } catch (error) {
      this.lock();
      throw error;
    }
    this.raw = raw;
    this.identity = {
      uid: enrollment.uid,
      username: enrollment.username,
      role: enrollment.role,
    };
    try {
      if (cloudMode) {
        void recordWebSignIn(enrollment.uid, true);
        const account = await this.load();
        if (!account.profile) throw new Error("Sign in again to finish setup.");
        return account;
      }
      const value = await readLocal(enrollment.uid, raw);
      if (!value.profile) throw new Error("Sign in again to finish setup.");
      return {
        ...value,
        history: {
          ...value.history,
          private_entries: value.history.private_entries.map((e) =>
            purgeEntry(e),
          ),
        },
      };
    } catch (error) {
      this.lock();
      throw error;
    }
  }
  /** The account behind the app lock while this tab is locked. */
  get lockedIdentity(): Identity | null {
    return this.waiting?.identity ?? null;
  }
  /** Reads this browser's app lock for the signed-in or locked account. */
  async appLock(): Promise<Enrollment | undefined> {
    const uid = (this.identity ?? this.lockedIdentity)?.uid;
    return uid ? (await database).get("device", appLockKey(uid)) : undefined;
  }
  /** Saves the app lock. The PIN protects a random value, so it is never a way to the account's own keys. */
  async saveAppLock(pin: string) {
    if (!validPin(pin)) throw new Error("Enter 4–6 digits.");
    const identity = this.identity;
    if (!identity) throw new Error("Unlock your account first.");
    const enrollment: Enrollment = {
      uid: identity.uid,
      username: identity.username,
      webCover: "GAME",
      role: identity.role,
      ...await protectPin(identity.uid, pin, crypto.getRandomValues(new Uint8Array(32))),
      pinLength: pin.length,
      failures: 0,
      lockedUntil: 0,
      lockLeft: 0,
      pinLockouts: 0,
    };
    if (this.identity !== identity) throw new Error("Unlock your account first.");
    await (await database).put("device", enrollment, appLockKey(identity.uid));
  }
  /** Locks the app in this tab only. Encryption keys stay in this tab's memory, as they did before. */
  suspend() {
    if (!this.identity || !this.raw) return;
    this.waiting = { identity: this.identity, raw: this.raw };
    this.identity = null;
    this.raw = null;
  }
  /** Opens a locked tab again. A wrong PIN counts for every tab of this browser. */
  async resume(pin: string) {
    const waiting = this.waiting;
    if (!waiting) throw new Error("Sign in again.");
    const { raw } = await verifyPin(pin, waiting.identity.uid, true);
    raw.fill(0);
    if (this.waiting !== waiting) throw new Error("Sign in again.");
    this.waiting = null;
    this.identity = waiting.identity;
    this.raw = waiting.raw;
  }
  lock() {
    this.waiting?.raw.fill(0);
    this.waiting = null;
    this.raw?.fill(0);
    this.raw = null;
    this.identity = null;
    this.lastReadProfile = null;
    this.sealedHere.clear();
    accountKeysetSession.clear();
  }
  async saveProfile(profile: Profile) {
    if (
      profile.username !== this.active().identity.username ||
      profile.role !== this.active().identity.role
    )
      throw new Error("Account mismatch.");
    return this.serialize(async () => {
      const { identity, raw } = this.active();
      const lastRead = this.lastReadProfile;
      // Saving also clears a check value that an older version stored in the account.
      let savedProfile = { ...profile, triggerHash: "" };
      // Preserve preferences that can only be changed on the phone.
      if (cloudMode) {
        const { storage } = await firebase();
        const { ref, getBytes, uploadBytes } = await import("firebase/storage");
        const profileRef = ref(storage, `accounts/${identity.uid}/profile.json`);
        try {
          const current = readStoredObject(await getBytes(profileRef, 65536));
          if (!current) throw new Error("The existing profile could not be read.");
          savedProfile = {
            ...savedProfile,
            coverType: normalizeCover(current.coverType),
            language: typeof current.language === "string" ? current.language : profile.language,
            ...mergeEmailChoice(profile, lastRead, current),
            // Another device may have added encrypted fields after this tab read the profile.
            ...(current.encryptedPrivate ? { encryptedPrivate: current.encryptedPrivate as Profile["encryptedPrivate"] } : {}),
          };
        } catch (error) {
          if ((error as { code?: string }).code !== "storage/object-not-found") throw error;
        }
        await uploadBytes(
          profileRef,
          new TextEncoder().encode(JSON.stringify(savedProfile, null, 2)),
          {
            contentType: "application/json",
            customMetadata: { schemaVersion: "2", format: "pretty-json" },
          },
        );
        this.rememberProfile(identity, savedProfile);
        await notifyAccountChanged(identity.uid);
      } else {
        const cache = await readLocal(identity.uid, raw);
        await writeLocal(identity.uid, raw, { ...cache, profile: savedProfile });
      }
      await updatePinState((enrollment) => {
        if (enrollment?.uid === identity.uid) enrollment.webCover = "GAME";
      });
      return savedProfile;
    });
  }
  async saveRecord(category: Category, record: Event | Entry) {
    return this.serialize(async () => {
      const { identity, raw } = this.active();
      // Cloud accounts register this browser so encrypted features can identify it.
      if (cloudMode) {
        if (category === "private_entries") {
          const { files, directory } = await entryCloud(identity.uid);
          const entry = record as Entry;
          if (await saveEntry(files, identity.uid, entry, accountKeysetSession.current(identity.uid), directory))
            this.sealedHere.set(entry.id, entry);
          await notifyAccountChanged(identity.uid);
          return;
        }
        const { storage } = await firebase();
        const { ref, uploadBytes } = await import("firebase/storage");
        await uploadBytes(
          ref(
            storage,
            `accounts/${identity.uid}/history/${category}/${record.id}.json`,
          ),
          new TextEncoder().encode(JSON.stringify(record, null, 2)),
          { contentType: "application/json" },
        );
        await notifyAccountChanged(identity.uid);
        return;
      }
      const cache = await readLocal(identity.uid, raw);
      const records = cache.history[category] as (Event | Entry)[];
      cache.history[category] = [
        record,
        ...records.filter((r) => r.id !== record.id),
      ] as Entry[] & Event[];
      await writeLocal(identity.uid, raw, cache);
    });
  }
  private serialize<T>(action: () => Promise<T>) {
    const owner = this.identity;
    const pending = this.queue.catch(() => {}).then(() => {
      // Work still waiting when the account locks must never run as the next account.
      if (this.identity !== owner) throw new Error("Unlock your account first.");
      return action();
    });
    this.queue = pending;
    return pending;
  }
  async changePassword(current: string, next: string) {
    const identity = this.identity;
    const raw = this.raw;
    if (!identity || !raw) throw new Error("Unlock your account first.");
    if (!passwordExcludesUsername(next, identity.username)) {
      throw new Error("Your new password must not contain your username.");
    }
    if (!cloudMode) return changeLocalPassword(identity, current, next);
    const { auth } = await firebase();
    const { reauthenticateWithCredential, EmailAuthProvider, updatePassword } =
      await import("firebase/auth");
    const user = auth.currentUser;
    if (!user || user.uid !== identity.uid) throw new Error("Sign in again first.");
    await reauthenticateWithCredential(
      user,
      EmailAuthProvider.credential(user.email!, current),
    );
    const { prepareBrowserPasswordRecoveryChange } = await import("./BrowserAccountKeysetRecovery");
    await changePasswordWithRecovery({
      prepare: () => prepareBrowserPasswordRecoveryChange(identity.uid, current, next),
      changeSignInPassword: async () => {
        if (auth.currentUser?.uid !== identity.uid) throw new Error("Sign-in account changed. Try again.");
        await updatePassword(user, next);
      },
      saveLocalPassword: async () => {
        if (this.identity?.uid !== identity.uid || this.raw !== raw) throw new Error("Account session changed.");
        // Locking the tab clears the live buffer while PBKDF2 is awaiting its result.
        const snapshot = raw.slice();
        try {
          await (await database).put("accounts", {
            id: `CLOUD:${identity.uid}`,
            passwordKey: await wrapKey(next, snapshot),
          });
        } finally {
          snapshot.fill(0);
        }
      },
    });
  }
  async changePin(current: string, next: string) {
    const identity = this.identity;
    if (!identity) throw new Error("Unlock your account first.");
    const { raw: candidate, enrollment } = await verifyPin(current, identity.uid, false, false);
    if (identity !== this.identity) {
      candidate.fill(0);
      throw new Error("Unlock your account first.");
    }
    const { raw } = this.active();
    let mismatch = raw.length ^ candidate.length;
    for (let i = 0; i < raw.length; i++) mismatch |= raw[i] ^ candidate[i];
    candidate.fill(0);
    let protectedPin: Pick<Enrollment, "pinKey" | "pinServer">;
    try {
      if (mismatch) throw new Error("Current PIN is incorrect.");
      protectedPin = await protectPin(identity.uid, next, raw);
    } finally {
      raw.fill(0);
    }
    const changed = await updatePinState((saved) => {
      if (this.identity !== identity || saved?.uid !== identity.uid || !samePin(saved, enrollment)) return false;
      Object.assign(saved, protectedPin);
      saved.pinLength = validPin(next) ? next.length : undefined;
      saved.failures = 0;
      saved.pinLockouts = 0;
      saved.lockedUntil = 0;
      saved.lockLeft = 0;
      saved.lockServer = undefined;
      saved.pinAttempt = 0;
      return true;
    });
    if (!changed) throw new Error("Enroll this browser first.");
  }
  async signOut() {
    const uid = (this.identity ?? this.lockedIdentity)?.uid;
    this.lock();
    // A failed delete must not stop the sign-out. The old PIN cannot open anything without the password.
    if (uid) await database.then((db) => db.delete("device", appLockKey(uid))).catch(() => {});
    if (cloudMode) {
      const { auth } = await firebase();
      await (await import("firebase/auth")).signOut(auth);
    }
  }
}
export const accounts = new Accounts();
