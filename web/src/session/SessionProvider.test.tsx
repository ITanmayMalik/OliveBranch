// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, renderHook, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks } from "../test-utils/domTestHarness";
import { emptyHistory, emptyProfile, type Enrollment, type Profile } from "../domain/DomainModels";
import Settings from "../users/shared/safe_app/AccountSettingsPage";
import { Setup } from "../users/shared/auth/AccountSetup";
import { useSession } from "./SessionContext";
import { extendIdleTimeoutOptions } from "./useSessionSecurity";

const mocks = vi.hoisted(() => ({
  mockDeviceStore: new Map<string, unknown>(),
  readDevice: vi.fn(),
  mockAccounts: {
    identity: { uid: "uid-1", username: "user_one", role: "USER" as const } as {
      uid: string;
      username: string;
      role: "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
    } | null,
    changePin: vi.fn(),
    authenticate: vi.fn(),
    load: vi.fn(),
    unlock: vi.fn(),
    appLock: vi.fn(),
    saveAppLock: vi.fn(),
    suspend: vi.fn(),
    resume: vi.fn(),
    lockedIdentity: null,
    lock: vi.fn(),
    saveProfile: vi.fn(),
    saveRecord: vi.fn(),
    enroll: vi.fn(),
    signOut: vi.fn(),
  },
  mockAuthStateReady: vi.fn(async () => {}),
  authCurrentUid: "uid-1" as string | null,
  mockObserveAccountChanges: vi.fn(),
  mockSavedEntryLink: vi.fn(),
  mockEnsureBrowserEntry: vi.fn(),
  mockVerifyEntryLink: vi.fn(),
  mockClearPreviewCache: vi.fn(),
  mockGetRecoveryStatus: vi.fn(),
  mockEnrollRecovery: vi.fn(),
  mockRecoverKeyset: vi.fn(),
  keysetCurrent: null as CryptoKey | null,
}));

vi.mock("../services/LocalDataStore", () => ({
  database: Promise.resolve({
    get: mocks.readDevice,
    put: vi.fn(async (_store: string, value: unknown, key: string) => {
      mocks.mockDeviceStore.set(key, value);
    }),
    delete: vi.fn(async (_store: string, key: string) => {
      mocks.mockDeviceStore.delete(key);
    }),
  }),
}));

vi.mock("../services/AccountService", () => ({
  accounts: mocks.mockAccounts,
  cloudMode: true,
  firebase: vi.fn(async () => ({
    auth: {
      authStateReady: mocks.mockAuthStateReady,
      get currentUser() {
        return mocks.authCurrentUid ? { uid: mocks.authCurrentUid } : null;
      },
    },
  })),
  observeAccountChanges: (...args: unknown[]) => mocks.mockObserveAccountChanges(...args),
  protectBrowserStorage: vi.fn(async () => {}),
  accountKeysetSession: {
    current: () => mocks.keysetCurrent,
  },
}));

vi.mock("../services/PrivateEntryLinks", () => ({
  sharedEntryLink: async () => null,
  ensureBrowserEntry: (...args: unknown[]) => mocks.mockEnsureBrowserEntry(...args),
  savedEntryLink: (...args: unknown[]) => mocks.mockSavedEntryLink(...args),
  verifyEntryLink: (...args: unknown[]) => mocks.mockVerifyEntryLink(...args),
  validEntryToken: (token: string) => /^[A-Za-z0-9_-]{8,128}$/.test(token),
}));

vi.mock("../services/DocumentPreviewCache", () => ({
  clearDocumentPreviewCache: () => mocks.mockClearPreviewCache(),
}));

vi.mock("../services/BrowserAccountKeysetRecovery", () => ({
  getBrowserPasswordRecoveryStatus: (...args: unknown[]) => mocks.mockGetRecoveryStatus(...args),
  enrollBrowserAccountRecovery: (...args: unknown[]) => mocks.mockEnrollRecovery(...args),
  recoverBrowserAccountKeyset: (...args: unknown[]) => mocks.mockRecoverKeyset(...args),
}));

import { SessionProvider } from "./SessionProvider";

const {
  mockDeviceStore,
  mockAccounts,
  mockObserveAccountChanges,
  mockSavedEntryLink,
  mockEnsureBrowserEntry,
  mockVerifyEntryLink,
  mockClearPreviewCache,
  mockGetRecoveryStatus,
  mockEnrollRecovery,
  mockRecoverKeyset,
} = mocks;

const enrollmentFixture: Enrollment = {
  uid: "uid-1",
  username: "user_one",
  webCover: "GAME",
  role: "USER",
  pinKey: { salt: "s", box: { iv: "i", data: "d" } },
  pinLength: 6,
  failures: 0,
};

const completeUserProfile: Profile = {
  ...emptyProfile("user_one", "USER"),
  fullName: "Alex Example",
  address: { ...emptyProfile("user_one", "USER").address, city: "Calgary" },
  dob: "2000-01-01",
};

describe("SessionProvider, SessionContext, and useSessionSecurity", () => {
  beforeEach(() => {
    installDomMocks();
    mockDeviceStore.clear();
    mocks.readDevice.mockImplementation(async (_store: string, key: string) => mockDeviceStore.get(key));
    mocks.authCurrentUid = "uid-1";
    mockAccounts.identity = { uid: "uid-1", username: "user_one", role: "USER" };
    mocks.keysetCurrent = null;
    vi.clearAllMocks();
    mockObserveAccountChanges.mockResolvedValue(() => {});
    // Safe Contacts, Staff and Admins in these tests already have an app lock.
    mockAccounts.appLock.mockResolvedValue(enrollmentFixture);
    mockSavedEntryLink.mockResolvedValue("https://yourolivebranch.ca/#validtoken12345");
    mockEnsureBrowserEntry.mockResolvedValue("https://yourolivebranch.ca/#newtoken12345");
    mockVerifyEntryLink.mockResolvedValue(true);
    mockGetRecoveryStatus.mockResolvedValue({ hasKeyset: true, enrolled: false });
    mockEnrollRecovery.mockResolvedValue(undefined);
    mockRecoverKeyset.mockResolvedValue(undefined);
    mockAccounts.load.mockResolvedValue({ profile: completeUserProfile, history: emptyHistory() });
    mockAccounts.unlock.mockResolvedValue({ profile: completeUserProfile, history: emptyHistory() });
    mockAccounts.saveProfile.mockImplementation(async (p: Profile) => p);
    mockAccounts.saveRecord.mockResolvedValue(undefined);
    mockAccounts.enroll.mockResolvedValue(enrollmentFixture);
    mockAccounts.signOut.mockResolvedValue(undefined);
    window.history.replaceState({}, "", "/");
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  function session() {
    mockAccounts.authenticate.mockResolvedValue({ profile: completeUserProfile, history: emptyHistory() });
    return renderHook(() => useSession(), { wrapper: SessionProvider }).result;
  }

  function openLink() {
    window.history.replaceState({}, "", "/#validhash12345");
    window.dispatchEvent(new HashChangeEvent("hashchange"));
  }

  it("keeps locked SOS entry after a PIN block without restoring a usable PIN", async () => {
    mockDeviceStore.set("blocked-entry", "uid-1");
    const s = session();
    await waitFor(() => expect(s.current.enrollment?.uid).toBe("uid-1"));
    expect(s.current.phase).toBe("public");
    await act(async () => s.current.beginEntry());
    expect(s.current.phase).toBe("pin");
    await expect(s.current.unlock("123456")).rejects.toThrow("no longer works");
    expect(mockAccounts.unlock).not.toHaveBeenCalled();
    expect(mockDeviceStore.has("current")).toBe(false);
    await act(async () => s.current.signOut());
    expect(mockDeviceStore.has("blocked-entry")).toBe(false);
  });

  it("removes local enrollment before remote sign-out fails and reports the failure", async () => {
    mockDeviceStore.set("current", enrollmentFixture);
    const s = session();
    await waitFor(() => expect(s.current.enrollment).toBeTruthy());
    act(openLink);
    expect(s.current.phase).toBe("pin");
    let enrolledAtSignOut = true;
    mockAccounts.signOut.mockImplementationOnce(async () => {
      enrolledAtSignOut = mockDeviceStore.has("current");
      throw new Error("Sign out failed offline");
    });
    await act(async () => s.current.perform(s.current.signOut));
    expect(enrolledAtSignOut).toBe(false);
    expect(s.current.enrollment).toBeNull();
    expect(s.current.hasEntryToken).toBe(false);
    expect(s.current.phase).toBe("public");
    expect(s.current.path).toBe("/");
    expect(s.current.busy).toBe(false);
    expect(s.current.message).toContain("Sign out failed offline");
  });

  it.each(["link", "device"])("stays public after Quick Exit during %s verification", async (step) => {
    mockDeviceStore.set("current", enrollmentFixture);
    const s = session();
    await waitFor(() => expect(s.current.enrollment).toBeTruthy());
    if (step === "link") {
      act(openLink);
      mockAccounts.authenticate.mockResolvedValueOnce({ profile: null, history: emptyHistory() });
      mockVerifyEntryLink.mockImplementationOnce(async () => {
        s.current.quickExit();
        return true;
      });
    } else {
      mocks.readDevice.mockImplementationOnce(async () => {
        s.current.quickExit();
        return enrollmentFixture;
      });
    }
    await act(async () => s.current.authenticate("user_one", "test", "USER", false));
    expect(s.current.phase).toBe("public");
    expect(s.current.hasEntryToken).toBe(false);
    expect(mockEnsureBrowserEntry).not.toHaveBeenCalled();
  });

  it("signs out the wrong account and allows a retry without the rejected link", async () => {
    const s = session();
    await act(async () => openLink());
    mockVerifyEntryLink.mockResolvedValueOnce(false);
    const login = () => s.current.authenticate("user_one", "test", "USER", false);
    await act(async () => s.current.perform(login));
    expect(mockAccounts.signOut).toHaveBeenCalledOnce();
    expect(s.current.hasEntryToken).toBe(false);
    expect(s.current.message).toContain("another account");
    await act(async () => s.current.perform(login));
    expect(mockVerifyEntryLink).toHaveBeenCalledOnce();
    expect(s.current.phase).toBe("setup");
  });

  it("uses the new PIN length on the next hash entry without a reload", async () => {
    mockDeviceStore.set("current", enrollmentFixture);
    mockAccounts.changePin.mockImplementationOnce(async () => {
      mockDeviceStore.set("current", { ...enrollmentFixture, pinLength: 4 });
    });
    let s!: ReturnType<typeof useSession>;
    function Probe() {
      s = useSession();
      return s.phase === "safe" ? <Settings /> : null;
    }
    render(<SessionProvider><Probe /></SessionProvider>);
    await waitFor(() => expect(s.enrollment?.pinLength).toBe(6));
    act(openLink);
    await act(async () => s.unlock("123456"));
    fireEvent.click(screen.getByText("Browser PIN"));
    for (const [label, value] of [["Current PIN", "123456"], ["New PIN", "4321"], ["Confirm new PIN", "4321"]])
      fireEvent.change(screen.getByLabelText(label), { target: { value } });
    await act(async () => { fireEvent.click(screen.getByRole("button", { name: "Change PIN" })); });
    expect(mockAccounts.changePin).toHaveBeenCalledOnce();
    act(() => s.quickExit());
    act(openLink);
    expect(s.phase).toBe("pin");
    expect(s.enrollment?.pinLength).toBe(4);
  });

  it("ignores a saved link that finishes loading after navigation", async () => {
    vi.resetModules();
    window.history.replaceState({}, "", "/entry#open");
    const provider = await import("./SessionProvider");
    mockDeviceStore.set("current", enrollmentFixture);
    let finish!: (link: string) => void;
    mockSavedEntryLink.mockReturnValueOnce(new Promise<string>((resolve) => { finish = resolve; }));
    const { result } = renderHook(() => provider.useSession(), { wrapper: provider.SessionProvider });
    await waitFor(() => expect(mockSavedEntryLink).toHaveBeenCalledWith("uid-1"));
    act(() => result.current.go("/"));
    await act(async () => finish("https://example.invalid/#validhash12345"));
    expect(result.current.phase).toBe("public");
    expect(result.current.hasEntryToken).toBe(false);
    expect(mocks.mockAuthStateReady).not.toHaveBeenCalled();
  });

  it("throws when useSession is called outside SessionProvider and extends idle timeout options", () => {
    expect(() => renderHook(() => useSession())).toThrow("Missing session");
    expect(extendIdleTimeoutOptions(60)).toEqual([120, 300, 450]);
    expect(extendIdleTimeoutOptions(300)).toEqual([360, 450]);
    expect(extendIdleTimeoutOptions(450)).toEqual([]);
    expect(extendIdleTimeoutOptions(999)).toEqual([]);
  });

  it("does not open private pages when the PIN check ends behind another tab", async () => {
    mockDeviceStore.set("current", enrollmentFixture);
    let latest!: ReturnType<typeof useSession>;
    function Probe() { latest = useSession(); return null; }
    render(<SessionProvider mode="user"><Probe /></SessionProvider>);
    await waitFor(() => expect(latest.enrollment?.uid).toBe("uid-1"));
    await act(async () => { await latest.perform(() => latest.beginEntry()); });
    expect(latest.phase).toBe("pin");
    const hidden = vi.spyOn(document, "hidden", "get").mockReturnValue(true);
    try {
      await act(async () => { await latest.perform(() => latest.unlock("123456")); });
    } finally {
      hidden.mockRestore();
    }
    expect(latest.phase).toBe("public");
    expect(latest.profile).toBeNull();
    expect(mockAccounts.lock).toHaveBeenCalled();
  });

  it("handles full user sign-in, entry link, PIN unlock, password recovery, settings, notes, idle lock, and sign-out", async () => {
    mockDeviceStore.set("current", { ...enrollmentFixture, cover: "legacy" });
    mockAccounts.authenticate.mockResolvedValue({ profile: completeUserProfile, history: emptyHistory() });

    let latest!: ReturnType<typeof useSession>;
    function Probe() {
      latest = useSession();
      return latest.phase === "setup" && latest.onboardingProfile?.fullName ? <Setup /> : null;
    }

    render(
      <SessionProvider mode="user">
        <Probe />
      </SessionProvider>,
    );

    await waitFor(() => expect(latest.enrollment?.uid).toBe("uid-1"));
    expect(mockClearPreviewCache).toHaveBeenCalled();

    // Begin entry loads saved link and moves to PIN gate.
    await act(async () => {
      await latest.perform(() => latest.beginEntry());
    });
    expect(latest.phase).toBe("pin");

    // Unlock enters safe workspace and triggers recovery status + change observer.
    await act(async () => {
      await latest.perform(() => latest.unlock("123456"));
    });
    expect(latest.phase).toBe("safe");
    expect(latest.passwordRecoveryEnrolled).toBe(false);
    expect(mockObserveAccountChanges).toHaveBeenCalled();

    // Password recovery enable and unlock update state.
    mockGetRecoveryStatus.mockResolvedValueOnce({ hasKeyset: true, enrolled: true });
    await act(async () => {
      await latest.enablePasswordRecovery("SecretPass1!");
      await latest.recoverEncryptedAccess("SecretPass1!");
      await latest.refreshPasswordRecoveryStatus();
    });
    expect(latest.passwordRecoveryEnrolled).toBe(true);

    // Profile, entry, refresh, and idle timeout changes.
    await act(async () => {
      await latest.saveProfile(completeUserProfile, "Updated profile");
      await latest.saveEntry({
        id: "note-1",
        timestamp: 100,
        updatedAt: 100,
        kind: "Note",
        title: "Title",
        body: "Body",
        pinned: false,
        edits: [],
      });
      await latest.refresh();
      await latest.setIdleTimeoutSeconds(120);
    });
    expect(latest.idleTimeoutSeconds).toBe(120);

    // Simulate Escape quickExit while in safe phase.
    act(() => {
      window.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    });
    expect(latest.phase).toBe("public");

    // Authenticate into setup when profile is incomplete, then open Home directly.
    mockAccounts.authenticate.mockResolvedValueOnce({
      profile: emptyProfile("user_one", "USER"),
      history: emptyHistory(),
    });
    await act(async () => {
      await latest.perform(() => latest.authenticate("user_one", "Pass123!", "USER", false));
    });
    expect(latest.phase).toBe("setup");

    await act(async () => {
      await latest.perform(() => latest.completeSetup(completeUserProfile, "123456"));
    });
    expect(mockEnsureBrowserEntry).toHaveBeenCalledWith("uid-1");
    expect(latest.phase).toBe("safe");
    expect(latest.page).toBe("Home");
    expect(latest.onboardingProfile).toBeNull();

    // Sign out clears enrollment and returns to public phase.
    await act(async () => {
      await latest.signOut();
    });
    expect(latest.phase).toBe("public");
    expect(mockAccounts.signOut).toHaveBeenCalled();
    expect(mockDeviceStore.has("current")).toBe(false);
    expect(latest.enrollment).toBeNull();

    const secondProfile = { ...completeUserProfile, username: "user_two" };
    mocks.authCurrentUid = "uid-2";
    mockAccounts.identity = { uid: "uid-2", username: "user_two", role: "USER" };
    mockAccounts.authenticate.mockResolvedValueOnce({ profile: secondProfile, history: emptyHistory() });
    await act(async () => {
      await latest.perform(() => latest.authenticate("user_two", "Pass123!", "USER", false));
    });
    expect(latest.phase).toBe("setup");
    expect(latest.onboardingProfile).toEqual(secondProfile);
    expect(screen.getByLabelText("Browser PIN")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Continue" })).toBeTruthy();
    expect(latest.enrollment).toBeNull();
  });

  it("handles navigation, hashchange, popstate, visibilitychange, idle timeout, and organization portal mode", async () => {
    vi.useFakeTimers();
    const staffProfile = { ...emptyProfile("staff_one", "STAFF"), fullName: "Staff One", dob: "1990-01-01" };
    mockAccounts.authenticate.mockResolvedValue({ profile: staffProfile, history: emptyHistory() });

    let latest!: ReturnType<typeof useSession>;
    function Probe() {
      latest = useSession();
      return latest.phase === "setup" ? <Setup /> : null;
    }

    const { rerender } = render(
      <SessionProvider mode="admin">
        <Probe />
      </SessionProvider>,
    );

    // Wrong role on admin site rejects cleanly through perform().
    await act(async () => {
      await latest.perform(() => latest.authenticate("user_one", "Pass123!", "USER", false));
    });
    expect(latest.message).toContain("Staff or Administrator");

    // Staff authentication enters portal phase.
    await act(async () => {
      await latest.perform(() => latest.authenticate("staff_one", "Pass123!", "STAFF", false));
    });
    expect(latest.phase).toBe("portal");

    // Back popstate in organization mode pushes state rather than locking.
    act(() => {
      window.dispatchEvent(new PopStateEvent("popstate"));
    });
    expect(latest.phase).toBe("portal");

    // Safe contact + user security guards on user mode.
    rerender(
      <SessionProvider mode="user">
        <Probe />
      </SessionProvider>,
    );
    mockAccounts.authenticate.mockResolvedValueOnce({
      profile: { ...emptyProfile("safe_one", "SAFE_CONTACT"), fullName: "Safe", dob: "1992-01-01" },
      history: emptyHistory(),
    });
    await act(async () => {
      await latest.perform(() => latest.authenticate("safe_one", "Pass123!", "SAFE_CONTACT", false));
    });
    expect(latest.phase).toBe("safe");

    // Test user-role idle countdown and hash/popstate/visibility listeners.
    mockAccounts.authenticate.mockResolvedValueOnce({
      profile: completeUserProfile,
      history: emptyHistory(),
    });
    mockDeviceStore.set("current", enrollmentFixture);
    await act(async () => {
      latest.go("/account/link");
    });
    await act(async () => {
      await latest.perform(() => latest.authenticate("user_one", "Pass123!", "USER", false));
    });
    expect(latest.phase).toBe("setup");
    expect(latest.onboardingProfile).toEqual(completeUserProfile);
    await act(async () => {
      fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "654321" } });
      fireEvent.change(screen.getByLabelText("Confirm PIN"), { target: { value: "654321" } });
      fireEvent.click(screen.getByRole("button", { name: "Finish" }));
    });
    expect(mockAccounts.enroll).toHaveBeenCalledWith(completeUserProfile, "654321");
    expect(latest.phase).toBe("safe");
    expect(latest.page).toBe("Home");

    await act(async () => {
      window.history.replaceState({}, "", "/#validhash12345");
      window.dispatchEvent(new HashChangeEvent("hashchange"));
    });
    expect(latest.phase).toBe("pin");
    await act(async () => {
      await latest.perform(() => latest.unlock("123456"));
    });
    expect(latest.phase).toBe("safe");

    // Advance clock to trigger idle warning and automatic quickExit.
    act(() => {
      vi.advanceTimersByTime(46_000);
    });
    expect(latest.idleSeconds).not.toBeNull();
    act(() => {
      document.dispatchEvent(new Event("pointerdown"));
    });
    expect(latest.idleSeconds).toBeNull();
    act(() => {
      vi.advanceTimersByTime(61_000);
    });
    expect(latest.phase).toBe("public");

    // Pagehide, popstate, beginEntry failure, invalid pendingEntry link, and account-change observer.
    act(() => {
      window.dispatchEvent(new Event("pagehide"));
      window.dispatchEvent(new PopStateEvent("popstate"));
    });
    expect(latest.phase).toBe("public");

    mockSavedEntryLink.mockResolvedValueOnce(null);
    await act(async () => {
      await latest.perform(() => latest.beginEntry());
    });
    expect(latest.path).toBe("/account/sign-in");

    mockVerifyEntryLink.mockResolvedValueOnce(false);
    await act(async () => {
      window.history.replaceState({}, "", "/#validhash99999");
      window.dispatchEvent(new HashChangeEvent("hashchange"));
    });
    await act(async () => {
      await latest.perform(() => latest.authenticate("user_one", "Pass123!", "USER", false));
    });
    expect(latest.message).toContain("invalid");
  });

  it("covers completeSetup for staff and safe contacts, unlock link guards, and account-change observers", async () => {
    let observedHandler: (() => void) | undefined;
    let observedErr: ((err: unknown) => void) | undefined;
    mockObserveAccountChanges.mockImplementation(((_uid: string, onChanged: () => void, onErr: (err: unknown) => void) => {
      observedHandler = onChanged;
      observedErr = onErr;
      return Promise.resolve(() => {});
    }) as never);
    mockDeviceStore.set("current", enrollmentFixture);

    let latest!: ReturnType<typeof useSession>;
    function Probe() {
      latest = useSession();
      return null;
    }

    render(
      <SessionProvider mode="user">
        <Probe />
      </SessionProvider>,
    );

    await waitFor(() => expect(latest.enrollment?.uid).toBe("uid-1"));

    // Unlock without valid pendingEntry sets message.
    await act(async () => {
      await latest.perform(() => latest.unlock("123456"));
    });
    expect(latest.message).toContain("personal link");

    // Enter safe phase and trigger account-change observer callback (150ms debounce) + error callback.
    await act(async () => {
      await latest.perform(() => latest.beginEntry());
      await latest.perform(() => latest.unlock("123456"));
    });
    expect(latest.phase).toBe("safe");
    await act(async () => {
      observedHandler?.();
      await new Promise((r) => setTimeout(r, 200));
    });
    expect(mockAccounts.load).toHaveBeenCalled();
    act(() => {
      observedErr?.({ code: "permission-denied" });
    });
    expect(latest.message).toContain("signed in");

    // New Staff and Safe Contacts choose an app lock before their pages open.
    await act(async () => {
      await latest.perform(() =>
        latest.completeSetup({ ...emptyProfile("staff_new", "STAFF"), fullName: "S", dob: "1990-01-01" }, "123456"),
      );
    });
    expect(latest.phase).toBe("lock-setup");
    await act(async () => { await latest.perform(() => latest.saveAppLock("4826")); });
    expect(latest.phase).toBe("portal");

    await act(async () => {
      await latest.perform(() =>
        latest.completeSetup({ ...emptyProfile("safe_new", "SAFE_CONTACT"), fullName: "C", dob: "1991-01-01" }, "123456"),
      );
    });
    expect(latest.phase).toBe("lock-setup");
    await act(async () => { await latest.perform(() => latest.saveAppLock("4826")); });
    expect(latest.phase).toBe("safe");

    // beginEntry when device enrollment record was removed resets to sign-in.
    mockDeviceStore.clear();
    await act(async () => {
      await latest.perform(() => latest.beginEntry());
    });
    expect(latest.path).toBe("/account/sign-in");
  });
});
