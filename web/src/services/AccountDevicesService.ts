// Signed-in users: lists the account's devices, answers new-device warnings and removes a device.
import { accounts, firebase } from "./AccountService";
import { database } from "./LocalDataStore";

export type AccountDevice = {
  id: string;
  /** "key" is a chat key that no recorded sign-in belongs to. */
  kind: "login" | "key";
  platform: "APP" | "WEB" | "";
  name: string;
  firstSeenAt: number | null;
  lastSeenAt: number | null;
  thisDevice: boolean;
  warn: boolean;
};

/** The sessions were ended but this browser could not sign in again, so it must say so and ask for the password. */
export class SignedOutError extends Error {
  constructor(readonly removed: boolean) {
    super("This browser is signed out.");
  }
}

const listeners = new Set<() => void>();
/** Runs the callback after this browser answers a warning or removes a device. */
export function onDevicesChanged(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

const codeOf = (error: unknown) => (error as { code?: string })?.code ?? "";

async function call<T>(name: string, data: Record<string, unknown> = {}): Promise<T> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, name)({ deviceId: await signinDeviceId(), ...data })).data as T;
}

async function signinDeviceId(): Promise<string> {
  const db = await database;
  const existing = await db.get("device", "signin-device-id");
  if (typeof existing === "string" && /^[A-Za-z0-9_-]{16,64}$/.test(existing)) {
    return existing;
  }
  const bytes = crypto.getRandomValues(new Uint8Array(18));
  let binary = "";
  bytes.forEach((b) => (binary += String.fromCharCode(b)));
  const created = btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
  await db.put("device", created, "signin-device-id");
  return created;
}

/** A plain name such as "Chrome on Windows". It never contains a person's name. */
export function browserName(agent = navigator.userAgent): string {
  const browser = /Edg\//.test(agent) ? "Edge" : /OPR\//.test(agent) ? "Opera" : /Firefox\/|FxiOS\//.test(agent) ? "Firefox"
    : /Chrome\/|CriOS\//.test(agent) ? "Chrome" : /Safari\//.test(agent) ? "Safari" : "Web browser";
  const system = /Android/.test(agent) ? "Android" : /iPhone|iPad/.test(agent) ? "iPhone or iPad" : /Windows/.test(agent) ? "Windows"
    : /Mac OS X/.test(agent) ? "Mac" : /CrOS/.test(agent) ? "Chromebook" : /Linux/.test(agent) ? "Linux" : "";
  return system ? `${browser} on ${system}` : browser;
}

/** Records this browser with its chat key. It never makes a key: only one that was already saved is named. */
export async function recordThisBrowser(uid: string, registerOnly: boolean): Promise<void> {
  const saved = await (await database).get("device", `message-keys:${uid}`);
  const messageDeviceId = saved
    ? (await (await import("./MessagingService")).messageDevice(uid)).deviceId : undefined;
  await call("recordDeviceSignIn", {
    platform: "WEB", registerOnly, name: browserName(), ...(messageDeviceId ? { messageDeviceId } : {}),
  });
}

let watching = false;
/**
 * Reports each new sign-in of this browser, also one that only confirmed the password, so that the server does not
 * take it for an unknown device. The server ignores it for a browser that is not on record.
 */
export async function watchNewSignIns(): Promise<void> {
  if (watching) return;
  watching = true;
  const { auth } = await firebase();
  const { onIdTokenChanged } = await import("firebase/auth");
  let seen = "";
  onIdTokenChanged(auth, (user) => {
    void (async () => {
      const at = String((await user?.getIdTokenResult())?.claims.auth_time ?? "");
      if (!at || at === seen) return;
      seen = at;
      await call("accountDevices").catch(() => { seen = ""; });
    })().catch(() => undefined);
  });
}

export async function listDevices(): Promise<AccountDevice[]> {
  const load = async () => (await call<{ devices: AccountDevice[] }>("accountDevices")).devices;
  const devices = await load();
  const uid = accounts.identity?.uid;
  if (!uid || devices.some((device) => device.thisDevice)) return devices;
  await recordThisBrowser(uid, true);
  return load();
}

export async function confirmDevice(id: string): Promise<void> {
  await call("accountDeviceConfirm", { id });
  listeners.forEach((listener) => listener());
}

/** Signs this browser in again and checks that the server accepts the new session. */
export async function reconnect(password: string): Promise<void> {
  const { auth } = await firebase();
  const email = auth.currentUser?.email || lastEmail;
  if (!email) throw new Error("Sign out here, then sign in to your account again.");
  const { signInWithEmailAndPassword } = await import("firebase/auth");
  for (let attempt = 0; ; attempt++) {
    await signInWithEmailAndPassword(auth, email, password);
    try {
      await call("accountDevices");
      return;
    } catch (error) {
      // Two server clocks can differ by a moment. Any other failure is not about the session.
      if (!sessionEnded(error)) return;
      if (attempt >= 1) throw error;
      await new Promise((resolve) => setTimeout(resolve, 2_000));
    }
  }
}
// Firebase forgets the account when it notices the ended session.
let lastEmail = "";

/** True when the server ended this session because a device was removed. */
// A failed App Check is also "unauthenticated", with only that word as its message. It does not end the session.
export const sessionEnded = (error: unknown) =>
  codeOf(error) === "functions/unauthenticated" && (error as { message?: string }).message !== "Unauthenticated";

let removing = 0;
/**
 * True when this account may not work for the organization any more, or was signed out everywhere. Not while this
 * browser removes a device itself, because then it is signed in again a moment later.
 */
export async function accountClosed(): Promise<boolean> {
  if (removing) return false;
  const { auth } = await firebase();
  try {
    await auth.currentUser?.getIdToken(true);
    return !auth.currentUser;
  } catch (error) {
    return !removing && ["auth/user-disabled", "auth/user-not-found", "auth/user-token-expired"].includes(codeOf(error));
  }
}

/** Removes a device. Firebase ends every session, so this browser signs in again with the same password at once. */
export async function removeDevice(id: string, password: string): Promise<void> {
  removing++;
  try {
    await removeDeviceNow(id, password);
  } finally {
    removing--;
  }
}

async function removeDeviceNow(id: string, password: string): Promise<void> {
  const { auth } = await firebase();
  const { reauthenticateWithCredential, EmailAuthProvider } = await import("firebase/auth");
  const user = auth.currentUser;
  if (!user?.email || user.uid !== accounts.identity?.uid) throw new Error("Sign in again first.");
  lastEmail = user.email;
  try {
    await reauthenticateWithCredential(user, EmailAuthProvider.credential(user.email, password));
  } catch (error) {
    if (["auth/wrong-password", "auth/invalid-credential"].includes(codeOf(error)))
      throw new Error("That password is not correct. Nothing was removed.");
    throw error;
  }
  await user.getIdToken(true);
  let failure: unknown;
  try {
    await call("accountDeviceRemove", { id });
  } catch (error) {
    failure = error;
  }
  // These answers come before the server changes anything.
  if (["functions/failed-precondition", "functions/not-found"].includes(codeOf(failure))) throw failure;
  try {
    await reconnect(password);
  } catch {
    throw new SignedOutError(!failure);
  }
  listeners.forEach((listener) => listener());
  if (failure) throw new Error("The removal did not finish. If the device is still in the list, remove it again.");
}
