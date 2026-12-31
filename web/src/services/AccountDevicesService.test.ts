import { beforeEach, describe, expect, it, vi } from "vitest";

const mocks = vi.hoisted(() => ({
  store: new Map<string, unknown>(),
  calls: [] as Array<{ name: string; data: Record<string, unknown> }>,
  answers: new Map<string, () => unknown>(),
  user: null as null | { uid: string; email: string; getIdToken: () => Promise<string> },
  signIn: vi.fn(async (..._args: unknown[]) => ({})),
  reauth: vi.fn(async (..._args: unknown[]) => ({})),
  tokenChanged: null as null | ((user: unknown) => void),
}));
vi.mock("./AccountService", () => ({
  accounts: { get identity() { return { uid: "u1", username: "one", role: "USER" }; } },
  firebase: async () => ({ functions: {}, auth: { get currentUser() { return mocks.user; } } }),
}));
vi.mock("./LocalDataStore", () => ({
  database: Promise.resolve({
    get: async (_store: string, key: string) => mocks.store.get(key),
    put: async (_store: string, value: unknown, key: string) => { mocks.store.set(key, value); },
  }),
}));
vi.mock("./MessagingService", () => ({ messageDevice: async () => ({ deviceId: "chat-key-of-browser" }) }));
vi.mock("firebase/functions", () => ({
  httpsCallable: (_functions: unknown, name: string) => async (data: Record<string, unknown>) => {
    mocks.calls.push({ name, data });
    return { data: mocks.answers.get(name)?.() };
  },
}));
vi.mock("firebase/auth", () => ({
  signInWithEmailAndPassword: (...args: unknown[]) => mocks.signIn(...args),
  reauthenticateWithCredential: (...args: unknown[]) => mocks.reauth(...args),
  onIdTokenChanged: (_auth: unknown, listener: (user: unknown) => void) => { mocks.tokenChanged = listener; },
  EmailAuthProvider: { credential: (email: string, password: string) => ({ email, password }) },
}));

import { accountClosed, browserName, listDevices, recordThisBrowser, removeDevice, SignedOutError, watchNewSignIns } from "./AccountDevicesService";

const fail = (code: string) => Object.assign(new Error(code), { code });
const names = () => mocks.calls.map((call) => call.name);

beforeEach(() => {
  mocks.store.clear(); mocks.calls.length = 0; mocks.answers.clear();
  mocks.signIn.mockReset().mockResolvedValue({}); mocks.reauth.mockReset().mockResolvedValue({});
  mocks.user = { uid: "u1", email: "one@users.olive.invalid", getIdToken: async () => "token" };
});

describe("account devices", () => {
  it("reports each new sign-in once, not each token refresh", async () => {
    await watchNewSignIns();
    const user = (at: number) => ({ getIdTokenResult: async () => ({ claims: { auth_time: at } }) });
    for (const at of [100, 100, 200]) {
      mocks.tokenChanged?.(user(at));
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    mocks.tokenChanged?.(null);
    expect(names()).toEqual(["accountDevices", "accountDevices"]);
  });

  it("knows a removed account, but not while this browser removes a device itself", async () => {
    expect(await accountClosed()).toBe(false);
    for (const code of ["auth/user-disabled", "auth/user-not-found", "auth/user-token-expired"]) {
      mocks.user = { uid: "u1", email: "one@staff.olive.invalid", getIdToken: async () => { throw fail(code); } };
      expect(await accountClosed()).toBe(true);
    }
    mocks.user = { uid: "u1", email: "one@staff.olive.invalid", getIdToken: async () => { throw fail("auth/network-request-failed"); } };
    expect(await accountClosed()).toBe(false);
    mocks.user = { uid: "u1", email: "one@staff.olive.invalid", getIdToken: async () => "token" };
    let during: Promise<boolean> | undefined;
    mocks.answers.set("accountDeviceRemove", () => { during = accountClosed(); });
    await removeDevice("d2", "Pass123!");
    expect(await during).toBe(false);
  });

  it("names the browser and never makes a chat key just to report one", async () => {
    expect(browserName("Mozilla/5.0 (Windows NT 10.0) Chrome/140 Safari/537 Edg/140")).toBe("Edge on Windows");
    expect(browserName("Mozilla/5.0 (Linux; Android 15) Chrome/140 Mobile Safari/537")).toBe("Chrome on Android");
    expect(browserName("Mozilla/5.0 (Macintosh; Intel Mac OS X 15) Version/19 Safari/605")).toBe("Safari on Mac");
    await recordThisBrowser("u1", true);
    expect(mocks.calls[0].data).not.toHaveProperty("messageDeviceId");
    mocks.store.set("message-keys:u1", {});
    await recordThisBrowser("u1", true);
    expect(mocks.calls[1].data).toMatchObject({ messageDeviceId: "chat-key-of-browser", platform: "WEB" });
    expect(mocks.calls[1].data.deviceId).toBe(mocks.calls[0].data.deviceId);
  });

  it("registers this browser first when the list does not know it", async () => {
    let known = false;
    mocks.answers.set("accountDevices", () => ({ devices: known ? [{ thisDevice: true }] : [] }));
    mocks.answers.set("recordDeviceSignIn", () => { known = true; });
    expect(await listDevices()).toEqual([{ thisDevice: true }]);
    expect(names()).toEqual(["accountDevices", "recordDeviceSignIn", "accountDevices"]);
  });

  it("removes with a fresh password and signs this browser in again at once", async () => {
    await removeDevice("d2", "Pass123!");
    expect(mocks.reauth).toHaveBeenCalledTimes(1);
    expect(names()).toEqual(["accountDeviceRemove", "accountDevices"]);
    expect(mocks.signIn).toHaveBeenCalledWith(expect.anything(), "one@users.olive.invalid", "Pass123!");
  });

  it("changes nothing after a wrong password", async () => {
    mocks.reauth.mockRejectedValue(fail("auth/invalid-credential"));
    await expect(removeDevice("d2", "wrong")).rejects.toThrow("Nothing was removed");
    expect(names()).toEqual([]);
    expect(mocks.signIn).not.toHaveBeenCalled();
  });

  it("says so when this browser could not sign in again", async () => {
    mocks.signIn.mockRejectedValue(fail("auth/network-request-failed"));
    const failure = await removeDevice("d2", "Pass123!").catch((error: unknown) => error);
    expect(failure).toBeInstanceOf(SignedOutError);
    expect((failure as SignedOutError).removed).toBe(true);
  });

  it("signs in again even when the answer to the removal was lost, and reports it as unfinished", async () => {
    mocks.answers.set("accountDeviceRemove", () => { throw fail("functions/internal"); });
    await expect(removeDevice("d2", "Pass123!")).rejects.toThrow("did not finish");
    expect(mocks.signIn).toHaveBeenCalledTimes(1);
  });

  it("does not sign in again when the server refused before changing anything", async () => {
    mocks.answers.set("accountDeviceRemove", () => { throw fail("functions/not-found"); });
    await expect(removeDevice("d2", "Pass123!")).rejects.toThrow();
    expect(mocks.signIn).not.toHaveBeenCalled();
  });
});
