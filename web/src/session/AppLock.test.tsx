// @vitest-environment happy-dom
// Safe Contacts, Staff and Admins: the app lock with the real account and PIN code, on a browser store kept in memory.
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks } from "../test-utils/domTestHarness";
import { emptyHistory, emptyProfile, type Enrollment, type Role } from "../domain/DomainModels";

const store = vi.hoisted(() => ({ device: new Map<string, unknown>() }));
vi.mock("../services/LocalDataStore", () => ({
  loginLocal: vi.fn(async (username: string, _password: string, role: Role) => ({
    identity: { uid: `uid-${username}`, username, role }, raw: new Uint8Array(32).fill(7),
  })),
  createLocal: vi.fn(),
  changeLocalPassword: vi.fn(),
  readLocal: vi.fn(async (uid: string) => {
    const username = uid.slice(4);
    const role = username.split("_")[0].toUpperCase().replace("CONTACT", "SAFE_CONTACT") as Role;
    return { profile: { ...emptyProfile(username, role), fullName: "Private Name", dob: "1990-01-01" }, history: emptyHistory() };
  }),
  writeLocal: vi.fn(async () => {}),
  database: Promise.resolve({
    get: vi.fn(async (_store: string, key: string) => {
      const value = store.device.get(key);
      return value && structuredClone(value);
    }),
    put: vi.fn(async (_store: string, value: unknown, key: string) => { store.device.set(key, structuredClone(value)); }),
    delete: vi.fn(async (_store: string, key: string) => { store.device.delete(key); }),
  }),
}));

import { accounts } from "../services/AccountService";
import { AppLockPage, AppLockSetup } from "../users/shared/auth/AppLockPages";
import { useSession } from "./SessionContext";
import { SessionProvider } from "./SessionProvider";
import { useKeptWhileLocked } from "./useKeptWhileLocked";
import { appLockHiddenMs, appLockIdleMs } from "./useSessionSecurity";

let latest!: ReturnType<typeof useSession>;
let hidden = false;
let clock = 0;

function Workspace() {
  const [draft, setDraft] = useKeptWhileLocked("test-draft", "");
  return <label>{latest.profile?.fullName}<input aria-label="Draft" value={draft} onChange={(event) => setDraft(event.target.value)} /></label>;
}
function Pages() {
  latest = useSession();
  if (latest.phase === "lock") return <AppLockPage />;
  if (latest.phase === "lock-setup") return <AppLockSetup />;
  return latest.phase === "safe" || latest.phase === "portal" ? <Workspace /> : <p>Sign in page</p>;
}

const people = [
  ["SAFE_CONTACT", "contact_one", "user", "safe"],
  ["STAFF", "staff_one", "admin", "portal"],
  ["ADMIN", "admin_one", "admin", "portal"],
] as const;

async function signIn(role: Role, username: string, mode: "user" | "admin") {
  render(<SessionProvider mode={mode}><Pages /></SessionProvider>);
  await act(async () => { await latest.perform(() => latest.authenticate(username, "Pass123!", role, false)); });
}
const typePin = (pin: string) => fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: pin } });
async function choosePin(pin: string) {
  typePin(pin);
  fireEvent.click(screen.getByRole("button", { name: "Continue" }));
  fireEvent.change(screen.getByLabelText("Confirm PIN"), { target: { value: pin } });
  await act(async () => { fireEvent.click(screen.getByRole("button", { name: "Save PIN" })); });
  await waitFor(() => expect(["safe", "portal"]).toContain(latest.phase));
}
function setHidden(value: boolean) {
  hidden = value;
  act(() => { document.dispatchEvent(new Event("visibilitychange")); });
}
function awayFor(ms: number) {
  setHidden(true);
  clock += ms;
  setHidden(false);
}
async function unlock(pin: string) {
  await screen.findByRole("heading", { name: "Enter PIN" });
  typePin(pin);
  // The page that just opened leaves a hidden copy behind for a moment, so only the real button counts.
  if (latest.phase === "lock") {
    const button = screen.queryByRole("button", { name: "Unlock" });
    if (button) await act(async () => { fireEvent.click(button); });
  }
}

describe("app lock", () => {
  beforeEach(() => {
    installDomMocks();
    store.device.clear();
    hidden = false;
    clock = Date.now();
    vi.spyOn(Date, "now").mockImplementation(() => clock);
    vi.spyOn(performance, "now").mockImplementation(() => clock);
    vi.spyOn(document, "hidden", "get").mockImplementation(() => hidden);
  });
  afterEach(() => {
    cleanup();
    accounts.lock();
    vi.restoreAllMocks();
  });

  it.each(people)("%s chooses a PIN after the password, and a minute away needs it again", async (role, username, mode, open) => {
    await signIn(role, username, mode);
    expect(latest.phase).toBe("lock-setup");
    expect(screen.queryByText("Private Name")).toBeNull();
    await choosePin("4826");
    expect(latest.phase).toBe(open);
    fireEvent.change(screen.getByLabelText("Draft"), { target: { value: "not sent yet" } });

    awayFor(appLockHiddenMs - 1);
    expect(latest.phase).toBe(open);
    awayFor(appLockHiddenMs);
    // The page is already gone when the tab is seen again.
    expect(latest.phase).toBe("lock");
    expect(screen.queryByText("Private Name")).toBeNull();
    expect(accounts.identity).toBeNull();

    await unlock("1111");
    await screen.findByText("Incorrect PIN. 4 attempts remaining.");
    expect(latest.phase).toBe("lock");
    await unlock("4826");
    await waitFor(() => expect(latest.phase).toBe(open));
    expect(accounts.identity?.uid).toBe(`uid-${username}`);
    expect((screen.getByLabelText("Draft") as HTMLInputElement).value).toBe("not sent yet");
  });

  it("keeps the PIN away from the account key and from a User's private entry", async () => {
    const user = { uid: "uid-user" };
    store.device.set("current", user);
    await signIn("STAFF", "staff_one", "admin");
    await choosePin("4826");
    expect(store.device.get("current")).toEqual(user);
    const saved = store.device.get("app-lock:uid-staff_one") as Enrollment;
    const { unwrapKey } = await import("../services/EncryptionService");
    expect([...await unwrapKey("4826", saved.pinKey)]).not.toEqual([...new Uint8Array(32).fill(7)]);
  });

  it("uses the same lockout as a User and shares it with every tab", async () => {
    await signIn("ADMIN", "admin_one", "admin");
    await choosePin("4826");
    act(() => latest.changeAppLock());
    for (let attempt = 0; attempt < 5; attempt++) await expect(accounts.resume("1111")).rejects.toThrow();
    await expect(accounts.resume("4826")).rejects.toThrow("Try again in 30 seconds.");
    expect((store.device.get("app-lock:uid-admin_one") as Enrollment).lockLeft).toBe(30_000);
    clock += 30_001;
    await accounts.resume("4826");
    expect(accounts.identity?.uid).toBe("uid-admin_one");
  });

  it("locks when nobody uses the tab, and a new sign-in in the same browser needs the password but no new PIN", async () => {
    await signIn("STAFF", "staff_one", "admin");
    await choosePin("4826");
    clock += appLockIdleMs;
    fireEvent.pointerDown(document.body);
    expect(latest.phase).toBe("lock");
    cleanup();
    accounts.lock();
    // A reload keeps nothing in memory, so it starts at the sign-in page.
    await signIn("STAFF", "staff_one", "admin");
    expect(latest.phase).toBe("portal");
  });

  it("asks for the password again when the page that chooses the PIN is left alone", async () => {
    await signIn("STAFF", "staff_one", "admin");
    awayFor(appLockHiddenMs);
    expect(latest.phase).toBe("public");
    expect(accounts.identity).toBeNull();
  });

  it("asks for the current PIN before changing it", async () => {
    await signIn("SAFE_CONTACT", "contact_one", "user");
    await choosePin("4826");
    act(() => latest.changeAppLock());
    await unlock("4826");
    await waitFor(() => expect(latest.phase).toBe("lock-setup"));
    await choosePin("73915");
    awayFor(appLockHiddenMs);
    await unlock("73915");
    await waitFor(() => expect(latest.phase).toBe("safe"));
  });

  it("warns before signing out for a forgotten PIN, removes the PIN, and another locked tab asks for a sign-in", async () => {
    await signIn("STAFF", "staff_one", "admin");
    await choosePin("4826");
    awayFor(appLockHiddenMs);
    fireEvent.click(await screen.findByRole("button", { name: "Forgot your PIN?" }));
    expect(screen.getByText(/will be lost/)).toBeTruthy();
    expect(latest.phase).toBe("lock");
    await act(async () => { fireEvent.click(screen.getByRole("button", { name: "Sign out" })); });
    await waitFor(() => expect(store.device.has("app-lock:uid-staff_one")).toBe(false));
    expect(latest.phase).toBe("public");

    await signIn("STAFF", "staff_one", "admin");
    expect(latest.phase).toBe("lock-setup");
    await choosePin("4826");
    store.device.clear();
    awayFor(appLockHiddenMs);
    expect(await screen.findByRole("heading", { name: "Sign in again" })).toBeTruthy();
    expect(screen.queryByText("Private Name")).toBeNull();
  });
});
