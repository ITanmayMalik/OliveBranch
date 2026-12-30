// @vitest-environment happy-dom
import { act, cleanup, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyHistory, emptyProfile, type Event, type Page } from "../../../domain/DomainModels";
import type { BrowserDocument } from "../../../services/MediaService";
import { SessionContext } from "../../../session/SessionContext";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";
import { resetPendingEmergencies } from "../../../services/PendingEmergency";

const mocks = vi.hoisted(() => ({
  identity: { uid: "uid-1", username: "user_one", role: "USER" as const } as {
    uid: string;
    username: string;
    role: "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
  },
  cloudMode: true,
  changePassword: vi.fn(async (_cur: string, _next: string) => {}),
  changePin: vi.fn(async (_cur: string, _next: string, _p: unknown) => {}),
  triggerHash: vi.fn(async (phrase: string) => `hash:${phrase}`),
  observePlan: vi.fn(async (..._args: unknown[]) => () => {}),
  observeEmergencyRead: vi.fn(async (..._args: unknown[]) => () => {}),
  register: vi.fn(async (..._args: unknown[]) => {}),
  sharedEntryLink: vi.fn(async (..._args: unknown[]): Promise<string | null> => "https://yourolivebranch.ca/#savedtoken12345"),
  issueEntryLink: vi.fn(async (..._args: unknown[]) => "https://yourolivebranch.ca/#rotatedtoken12345"),
  getRecoveryStatus: vi.fn(async () => ({ hasKeyset: true, enrolled: false })),
  adminCount: 2 as number | undefined,
  photo: null as string | null,
  photoListeners: new Set<() => void>(),
  submitEmergencyAlert: vi.fn(async (..._args: unknown[]) => ({
    emergencyId: "em-1",
    locationShared: true,
    pdfAttached: true,
  })),
}));

async function submitAndReport(call: { onProgress: (step: object) => Promise<void> }) {
  const result = await mocks.submitEmergencyAlert(call);
  await call.onProgress({ alert: "sent", adminCount: mocks.adminCount });
  await call.onProgress({ location: result.locationShared ? "sent" : "unavailable" });
  await call.onProgress({ pdf: result.pdfAttached ? "sent" : "failed" });
  return result;
}

vi.mock("../../../services/AccountService", () => ({
  firebase: async () => ({}),
  get cloudMode() {
    return mocks.cloudMode;
  },
  accounts: {
    get identity() {
      return mocks.identity;
    },
    changePassword: (...args: [string, string]) => mocks.changePassword(...args),
    changePin: (...args: [string, string, unknown]) => mocks.changePin(...args),
  },
  triggerHash: (...args: [string]) => mocks.triggerHash(...args),
}));

vi.mock("../auth/profilePhotoStore", () => ({
  readPhoto: async () => mocks.photo,
  savePhoto: vi.fn(),
  removePhoto: vi.fn(),
  preparePhoto: vi.fn(),
  onPhotoChange: (listener: () => void) => {
    mocks.photoListeners.add(listener);
    return () => mocks.photoListeners.delete(listener);
  },
}));

vi.mock("../../../services/SafetyPlanService", () => ({
  observePlan: (...args: unknown[]) => mocks.observePlan(...args),
  observeEmergencyRead: (...args: unknown[]) => mocks.observeEmergencyRead(...args),
}));

vi.mock("../../../services/MessagingService", () => ({
  register: (...args: unknown[]) => mocks.register(...args),
}));

vi.mock("../../../services/PrivateEntryLinks", () => ({
  sharedEntryLink: (...args: unknown[]) => mocks.sharedEntryLink(...args),
  issueEntryLink: (...args: unknown[]) => mocks.issueEntryLink(...args),
}));

vi.mock("../../../services/EmergencyResponseService", () => ({
  submitEmergencyAlert: (call: never) => submitAndReport(call),
}));

vi.mock("../../../services/LocalDataStore", () => {
  const rows = new Map<string, unknown>();
  return {
    database: Promise.resolve({
      get: async (_name: string, key: string) => rows.get(key),
      put: async (_name: string, value: unknown, key: string) => { rows.set(key, value); },
      delete: async (_name: string, key: string) => { rows.delete(key); },
    }),
  };
});

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

vi.mock("./FriendsAndMessagesPage", () => ({ default: () => <div>FriendsMock</div> }));
vi.mock("./SafetyPlanPage", () => ({ default: () => <div>SafetyPlanMock</div> }));
vi.mock("./SupportAndLocationPages", () => ({
  DocumentsPage: () => <div>DocsMock</div>,
  LocationPage: () => <div>LocationMock</div>,
  StaffHelpPage: () => <div>StaffHelpMock</div>,
}));
vi.mock("../../user/contacts_and_notes/UserNotesPage", () => ({ default: () => <div>NotesMock</div> }));
vi.mock("../../user/contacts_and_notes/UserContactsPage", () => ({ default: () => <div>ContactsMock</div> }));

import SafeApp from "./SafeAppLayout";
import Home from "./SafeAppDashboard";
import Profile from "./AccountProfilePage";
import Settings from "./AccountSettingsPage";
import Activity, { formatDateTime, inDays } from "./ActivityHistoryPage";
import HotlinesPage from "./HotlinesPage";
import { SafeMediaViewer } from "./SafeMediaViewer";
import WalkthroughPage from "./WalkthroughPage";
import { WalkthroughActionContext, WalkthroughCoachmark } from "./WalkthroughCoachmark";

describe("SafeApp core pages, layout, settings, hotlines, media viewer, and walkthrough", () => {
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    resetPendingEmergencies();
    mocks.adminCount = 2;
    mocks.identity = { uid: "uid-1", username: "user_one", role: "USER" };
    mocks.cloudMode = true;
    window.localStorage.clear();
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn(async () => {}) },
    });
    mocks.observeEmergencyRead.mockImplementation(async () => () => {});
    mocks.observePlan.mockImplementation(async (_uid, cb) => {
      (cb as (p: { consultationRequested: boolean; plansCompletedAt: number }) => void)({
        consultationRequested: false,
        plansCompletedAt: 100,
      });
      return () => {};
    });
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("hides the link and copy action when this browser only has its own token", async () => {
    mocks.sharedEntryLink.mockResolvedValueOnce(null);
    await act(async () => {
      renderWithSession(<Settings />);
    });
    expect(mocks.sharedEntryLink).toHaveBeenCalledWith("uid-1");
    expect(screen.queryByLabelText("Personal entry link")).toBeNull();
    expect(screen.queryByRole("button", { name: "Copy link" })).toBeNull();
    expect(screen.getByRole("button", { name: "Create a replacement link" })).toBeTruthy();
  });

  it("tells the owner that an administrator read the plan in an emergency until it is dismissed", async () => {
    window.localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    mocks.observeEmergencyRead.mockImplementation(async (_uid, update) => {
      (update as (entry: object) => void)({ name: "ada_admin", reason: "Checking the safe place", at: 5000 });
      return () => {};
    });
    const page = { profile: emptyProfile("user_one", "USER"), page: "Home" as const };
    const view = renderWithSession(<SafeApp />, page);
    expect(await screen.findByText(/An administrator \(ada_admin\) read your safety plan during an emergency/)).toBeTruthy();
    const banner = screen.getByText(/Reason: Checking the safe place/);
    fireEvent.click(within(banner as HTMLElement).getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByText(/Checking the safe place/)).toBeNull();
    view.unmount();
    renderWithSession(<SafeApp />, page);
    await waitFor(() => expect(mocks.observeEmergencyRead).toHaveBeenCalledTimes(2));
    expect(screen.queryByText(/Checking the safe place/)).toBeNull();
  });

  it("renders SafeAppLayout, auto-launches walkthrough, navigates pages, and handles idle warning", async () => {
    const setPage = vi.fn();
    const quickExit = vi.fn();
    const noteInteraction = vi.fn();
    const setIdleTimeoutSeconds = vi.fn(async () => {});
    const clearMessage = vi.fn();
    const signOut = vi.fn(async () => {});

    const userProfile = { ...emptyProfile("user_one", "USER"), fullName: "Alex", dob: "1995-04-12" };
    renderWithSession(<SafeApp />, {
      profile: userProfile,
      page: "Home",
      message: "Saved",
      setPage,
      quickExit,
      noteInteraction,
      setIdleTimeoutSeconds,
      clearMessage,
      signOut,
    });

    await waitFor(() => expect(screen.getByTestId("walkthrough-active-feature")).toBeTruthy());
    expect(screen.getByText(/Your safety plan and backup plan are complete/i)).toBeTruthy();
    // Advance, go back, open contents, and start tour from WalkthroughPage.
    fireEvent.click(screen.getByTestId("walkthrough-tour-next"));
    fireEvent.click(screen.getByTestId("walkthrough-tour-prev"));
    fireEvent.click(screen.getByTestId("walkthrough-tour-toc"));
    expect(setPage).toHaveBeenCalledWith("Walkthrough");

    // Page controls are inert until the tour closes.
    clearMessage.mockClear();
    fireEvent.click(screen.getAllByRole("button", { name: "Dismiss" })[0]);
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(clearMessage).toHaveBeenCalled();

    // Toggle menu, open Settings icon, sign out, and Quick Exit.
    fireEvent.click(screen.getByRole("button", { name: "Navigation" }));
    fireEvent.click(screen.getByRole("button", { name: "Open settings" }));
    expect(setPage).toHaveBeenCalledWith("Settings");
    const exit = screen.getByRole("button", { name: /Quick Exit/i });
    expect(exit.closest("header")?.classList.contains("safe-header")).toBe(true);
    fireEvent.click(exit);
    expect(quickExit).toHaveBeenCalled();

    // Re-render with idle warning modal and extend buttons.
    const idleSessionProps = {
      profile: userProfile,
      page: "Walkthrough" as Page,
      idleSeconds: 10,
      idleTimeoutSeconds: 60,
      setPage,
      quickExit,
      noteInteraction,
      setIdleTimeoutSeconds,
      clearMessage,
      signOut,
    };
    cleanup();
    renderWithSession(<SafeApp />, idleSessionProps);
    await waitFor(() => expect(screen.getByText(/Your Safe Space is about to lock/i)).toBeTruthy());
    fireEvent.click(screen.getByTestId("idle-extend-120"));
    await waitFor(() => expect(setIdleTimeoutSeconds).toHaveBeenCalledWith(120));
    fireEvent.click(screen.getByRole("button", { name: "Stay here" }));
    expect(noteInteraction).toHaveBeenCalled();

    // SAFE_CONTACT navigation mode.
    cleanup();
    const contactProfile = { ...emptyProfile("safe_one", "SAFE_CONTACT"), fullName: "Sam", dob: "1990-01-01" };
    renderWithSession(<SafeApp />, { profile: contactProfile, page: "Home", setPage });
    expect(screen.getByText("Safe contact space")).toBeTruthy();
  });

  it("renders SafeAppDashboard for USER and SAFE_CONTACT and routes shortcut clicks", () => {
    const setPage = vi.fn();
    renderWithSession(<Home />, { profile: emptyProfile("u1", "USER"), setPage });
    fireEvent.click(screen.getByRole("button", { name: /Open safety plan/i }));
    fireEvent.click(within(screen.getByRole("region", { name: "Talk to someone" })).getByRole("button", { name: /Hotlines/i }));
    expect(setPage).toHaveBeenCalledWith("SafetyPlan");
    expect(setPage).toHaveBeenCalledWith("Hotlines");

    cleanup();
    renderWithSession(<Home />, { profile: emptyProfile("s1", "SAFE_CONTACT"), setPage });
    fireEvent.click(screen.getByRole("button", { name: /View shared plans/i }));
    expect(setPage).toHaveBeenCalledWith("SafetyPlan");
  });

  it("drives AccountProfilePage, AccountSettingsPage, and ActivityHistoryPage", async () => {
    const saveProfile = vi.fn(async () => {});
    const record = vi.fn(async () => {});
    const setIdleTimeoutSeconds = vi.fn(async () => {});
    const refresh = vi.fn(async () => {});

    const fullProfile = {
      ...emptyProfile("user_one", "USER"),
      fullName: "Alex Rivera",
      dob: "1995-04-12",
      email: "alex@example.com",
      emailCommunicationConsent: true,
      address: { line1: "1 Main", line2: "", city: "Edmonton", province: "AB", postalCode: "T5J 1N3", country: "Canada" },
    };

    renderWithSession(<Profile />, { profile: fullProfile, saveProfile });
    const profileForm = () => screen.getByRole("button", { name: /Save profile/i }).closest("form")!;

    fireEvent.change(screen.getByLabelText("Email (optional)"), { target: { value: "invalid" } });
    fireEvent.submit(profileForm());

    fireEvent.change(screen.getByLabelText("Email (optional)"), { target: { value: "valid@example.com" } });
    fireEvent.change(screen.getByLabelText("Street"), { target: { value: "2 Jasper Ave" } });
    fireEvent.submit(profileForm());
    await waitFor(() => expect(saveProfile).toHaveBeenCalled());
    expect(saveProfile).toHaveBeenLastCalledWith(expect.objectContaining({
      email: "valid@example.com",
      emailCommunicationConsent: true,
      address: expect.objectContaining({ line1: "2 Jasper Ave" }),
    }));

    // AccountSettingsPage: idle delay, copy/replace link, password, PIN, trigger, and sync.
    cleanup();
    const events: Event[] = [
      {
        id: "e1",
        timestamp: Date.now(),
        area: "Profile",
        action: "Updated profile",
        changes: [{ field: "City", before: "", after: "Edmonton" }],
      },
      { id: "e2", timestamp: Date.now() - 86400_000 * 5, source: "Web", lastResult: "Accepted" },
    ];
    renderWithSession(
      <WalkthroughActionContext.Provider value={{ stepId: "settings-link", action: "settings_open_replace_link" }}>
        <Settings />
      </WalkthroughActionContext.Provider>,
      {
        profile: fullProfile,
        history: { ...emptyHistory(), settings: events, triggers: events },
        idleTimeoutSeconds: 60,
        setIdleTimeoutSeconds,
        saveProfile,
        record,
        refresh,
        passwordRecoveryEnrolled: true,
        hasEncryptedAccess: true,
      },
    );

    await waitFor(() => expect(screen.getByText(/Replace your personal link\?/i)).toBeTruthy());
    expect(await screen.findByDisplayValue("https://yourolivebranch.ca/#savedtoken12345")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Create replacement" }));
    await waitFor(() => expect(mocks.issueEntryLink).toHaveBeenCalledWith("uid-1"));
    expect(screen.getByText("Replacement personal link created.")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Copy link" }));
    await waitFor(() => expect(screen.getByText("Copied")).toBeTruthy());

    // The slider's second stop is two minutes.
    fireEvent.change(screen.getByLabelText("Idle lock delay"), { target: { value: "1" } });
    expect(screen.getByLabelText("Idle lock delay").getAttribute("aria-valuetext")).toBe("2 min (Recommended)");
    await waitFor(() => expect(setIdleTimeoutSeconds).toHaveBeenCalledWith(120));

    // Change password error & success.
    const pwdForm = screen.getByRole("button", { name: "Change password" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Current password"), { target: { value: "OldPass1!" } });
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "weak" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "weak" } });
    fireEvent.submit(pwdForm);
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "USER_ONE1!" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "USER_ONE1!" } });
    fireEvent.submit(pwdForm);
    expect(mocks.changePassword).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "NewPass1!" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "NewPass1!" } });
    fireEvent.submit(pwdForm);
    await waitFor(() => expect(mocks.changePassword).toHaveBeenCalledWith("OldPass1!", "NewPass1!"));

    // Change PIN error & success.
    const pinForm = screen.getByRole("button", { name: "Change PIN" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Current PIN"), { target: { value: "1234" } });
    fireEvent.change(screen.getByLabelText("New PIN"), { target: { value: "12" } });
    fireEvent.change(screen.getByLabelText("Confirm new PIN"), { target: { value: "12" } });
    fireEvent.submit(pinForm);
    fireEvent.change(screen.getByLabelText("New PIN"), { target: { value: "5678" } });
    fireEvent.change(screen.getByLabelText("Confirm new PIN"), { target: { value: "5678" } });
    fireEvent.submit(pinForm);
    await waitFor(() => expect(mocks.changePin).toHaveBeenCalled());

    // Change Android trigger.
    const trigForm = screen.getByRole("button", { name: "Save trigger" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("New trigger phrase"), { target: { value: "ab" } });
    fireEvent.submit(trigForm);
    fireEvent.change(screen.getByLabelText("New trigger phrase"), { target: { value: "newphrase" } });
    fireEvent.submit(trigForm);
    await waitFor(() => expect(mocks.triggerHash).toHaveBeenCalledWith("newphrase"));

    fireEvent.click(screen.getByRole("button", { name: /Refresh account/i }));
    expect(refresh).toHaveBeenCalled();

    // ActivityHistoryPage.
    cleanup();
    expect(formatDateTime(Date.now())).toBeTruthy();
    renderWithSession(<Activity />, {
      history: { ...emptyHistory(), settings: events, triggers: events },
    });
    fireEvent.click(screen.getByRole("button", { name: "Triggers" }));
    expect(screen.queryByText(/A little quiet here/i)).toBeNull();
    // The first two days of an earlier month, before any of the events.
    fireEvent.click(screen.getByLabelText("From date"));
    fireEvent.click(screen.getByRole("button", { name: "Previous month" }));
    for (const day of ["1", "2"]) fireEvent.click(screen.getAllByText(day, { selector: "td > span" })[0]);
    fireEvent.click(screen.getByRole("button", { name: "Done" }));
    expect(screen.getByText(/A little quiet here/i)).toBeTruthy();
  });

  it("counts activity days in local time, from the first second to the last", () => {
    const at = (...parts: [number, number, number, number?, number?, number?]) => new Date(...parts).getTime();
    const day = "2026-12-26";
    expect(inDays(at(2026, 11, 26, 23, 59, 59), day, day)).toBe(true);
    expect(inDays(at(2026, 11, 26), day, day)).toBe(true);
    expect(inDays(at(2026, 11, 25, 23, 59, 59), day, day)).toBe(false);
    expect(inDays(at(2026, 11, 27), day, day)).toBe(false);
    // Clocks go back on this day in most of Canada, so it has 25 hours there.
    expect(inDays(at(2026, 10, 1, 23, 30), "2026-11-01", "2026-11-01")).toBe(true);
    expect(inDays(at(2020, 0, 1), "", "")).toBe(true);
  });

  it("gives every private page one working Quick Exit", () => {
    window.localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    const pages: Page[] = [
      "Home", "Notes", "Messages", "SafetyPlan", "Contacts", "Profile", "Settings", "Activity",
      "Hotlines", "StaffHelp", "Documents", "Location", "Walkthrough",
    ];
    for (const page of pages) {
      const quickExit = vi.fn();
      renderWithSession(<SafeApp />, { profile: emptyProfile("user_one", "USER"), page, quickExit });
      const top = document.querySelector<HTMLElement>("header.safe-header")!;
      fireEvent.click(within(top).getByRole("button", { name: "Quick Exit" }));
      expect(quickExit, page).toHaveBeenCalledOnce();
      cleanup();
    }
  });

  it("shows initials or the picture in the menu, updates it, and stops listening on exit", async () => {
    window.localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    mocks.photo = null;
    const profile = { ...emptyProfile("user_one", "USER"), fullName: "Alex Rivera" };
    const { unmount } = renderWithSession(<SafeApp />, { profile, page: "Home" });
    const avatar = () => document.querySelector(".safe-sidebar-bottom .avatar")!;
    expect(avatar().textContent).toBe("AR");

    mocks.photo = "data:image/jpeg;base64,ZmFjZQ==";
    await act(async () => mocks.photoListeners.forEach((listener) => listener()));
    expect(avatar().querySelector("img")?.getAttribute("src")).toBe(mocks.photo);

    mocks.photo = null;
    await act(async () => mocks.photoListeners.forEach((listener) => listener()));
    expect(avatar().textContent).toBe("AR");

    unmount();
    expect(mocks.photoListeners.size).toBe(0);
  });

  it("saves the email notification switch on and off, and needs a saved address", async () => {
    const saveProfile = vi.fn(async () => {});
    const base = { ...emptyProfile("user_one", "USER"), email: "alex@example.com" };
    const toggle = () => screen.getByRole<HTMLInputElement>("switch", { name: "Email notifications" });

    // Agreed before the switch existed, so a missing value counts as on.
    renderWithSession(<Profile />, { profile: { ...base, emailCommunicationConsent: true }, saveProfile });
    expect(toggle().checked).toBe(true);
    fireEvent.click(toggle());
    await waitFor(() => expect(saveProfile).toHaveBeenLastCalledWith(
      expect.objectContaining({ emailNotificationsEnabled: false, emailCommunicationConsent: true }),
      "Changed email notifications",
    ));

    cleanup();
    renderWithSession(<Profile />, { profile: { ...base, emailNotificationsEnabled: false }, saveProfile });
    expect(toggle().checked).toBe(false);
    fireEvent.click(toggle());
    await waitFor(() => expect(saveProfile).toHaveBeenLastCalledWith(
      expect.objectContaining({ emailNotificationsEnabled: true, emailCommunicationConsent: true }),
      "Changed email notifications",
    ));

    cleanup();
    renderWithSession(<Profile />, { profile: { ...base, email: "" }, saveProfile });
    expect(toggle().disabled).toBe(true);
  });

  it("drives HotlinesPage filters, SafeMediaViewer formats, WalkthroughPage, and WalkthroughCoachmark", async () => {
    const profile = {
      ...emptyProfile("user_one", "USER"),
      address: { ...emptyProfile("user_one", "USER").address, province: "Alberta" },
    };
    renderWithSession(<HotlinesPage />, { profile });
    expect(screen.getByText(/Showing \d+ of \d+ verified resources/i)).toBeTruthy();

    fireEvent.change(screen.getByLabelText("Province or territory"), { target: { value: "AB" } });
    fireEvent.change(screen.getByLabelText("City"), { target: { value: "Edmonton" } });
    fireEvent.click(screen.getByRole("button", { name: "Hotlines" }));
    fireEvent.change(screen.getByLabelText("Search resources"), { target: { value: "zzznomatch999" } });
    expect(screen.getByText("No matching resources")).toBeTruthy();
    fireEvent.click(screen.getAllByRole("button", { name: /Clear filters/i })[0]);

    // SafeMediaViewer image, video, audio, text, and fallback.
    cleanup();
    const origFetch = globalThis.fetch;
    globalThis.fetch = vi.fn().mockResolvedValueOnce({ ok: true, text: async () => "Hello text preview" })
      .mockResolvedValueOnce({ ok: false, text: async () => "" }) as typeof fetch;
    try {
      const baseDoc: BrowserDocument = {
        id: "d1",
        name: "photo.jpg",
        mimeType: "image/jpeg",
        ownerUid: "uid-1",
        createdAt: 1,
        approved: true,
        approvalMessage: "",
        ciphertextSize: 100,
        ciphertextSha256: "a".repeat(64),
        evidence: false,
      };
      const onClose = vi.fn();
      const { rerender } = renderWithSession(<SafeMediaViewer document={baseDoc} url="blob:1" onClose={onClose} />);
      expect(screen.getByAltText("photo.jpg")).toBeTruthy();

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "video/mp4", name: "v.mp4" }} url="blob:2" onClose={onClose} />);
      expect(document.querySelector("video")?.getAttribute("aria-label")).toBe("v.mp4");

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "audio/mp4", name: "a.m4a" }} url="blob:3" onClose={onClose} allowAudioPlayback />);
      expect(document.querySelector("audio")?.getAttribute("aria-label")).toBe("a.m4a");

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "text/plain", name: "t.txt" }} url="blob:4" onClose={onClose} />);
      await waitFor(() => expect(screen.getByText("Hello text preview")).toBeTruthy());

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "text/plain", name: "t2.txt" }} url="blob:5" onClose={onClose} />);
      await waitFor(() => expect(screen.getByText(/Unable to preview this text file/i)).toBeTruthy());

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "application/pdf", name: "doc.pdf" }} url="blob:6" onClose={onClose} />);
      expect(document.querySelector("iframe")?.getAttribute("title")).toBe("doc.pdf");

      rerender(<SafeMediaViewer document={{ ...baseDoc, mimeType: "application/zip", name: "bin.zip" }} url="blob:7" onClose={onClose} />);
      expect(screen.getByText(/cannot be previewed in the browser/i)).toBeTruthy();
    } finally {
      globalThis.fetch = origFetch;
    }

    // WalkthroughPage + WalkthroughCoachmark standalone highlight & placement.
    cleanup();
    const setPage = vi.fn();
    const onStartTour = vi.fn();
    renderWithSession(<WalkthroughPage onStartTour={onStartTour} />, { profile, setPage });
    fireEvent.click(screen.getByTestId("walkthrough-start-tour"));
    expect(onStartTour).toHaveBeenCalled();

    cleanup();
    renderWithSession(<WalkthroughPage />, { profile, setPage });
    fireEvent.click(screen.getByTestId("walkthrough-start-tour"));
    expect(setPage).toHaveBeenCalled();

    // Mount real DOM target with non-zero bounding rect for coachmark measurement.
    cleanup();
    const targetEl = document.createElement("div");
    targetEl.dataset.walkthroughId = "settings-privacy";
    targetEl.getBoundingClientRect = () => ({ left: 20, top: 80, right: 300, bottom: 140, width: 280, height: 60, x: 20, y: 80, toJSON: () => ({}) });
    document.body.appendChild(targetEl);
    const onAdvance = vi.fn();
    renderWithSession(
      <WalkthroughCoachmark
        role="USER"
        activeStepId="settings_privacy_idle"
        onAdvance={onAdvance}
        onOpenContents={vi.fn()}
        onSkip={vi.fn()}
      />,
    );
    expect(screen.getByTestId("walkthrough-target-highlight")).toBeTruthy();
    fireEvent.click(screen.getByTestId("walkthrough-tour-next"));
    expect(onAdvance).toHaveBeenCalled();
    targetEl.remove();
  });

  it("keeps Emergency first and stores Home shortcuts separately for each account", async () => {
    const profile = emptyProfile("user_one", "USER");
    renderWithSession(<Settings />, { profile });
    const group = within(screen.getByRole("region", { name: "Quick menu" }));
    const switches = group.getAllByRole("switch") as HTMLInputElement[];
    await waitFor(() => expect(switches[0].disabled).toBe(false));
    expect(switches.map((input) => input.checked)).toEqual([true, true, true, true, true, false, false, false]);
    switches.slice(0, 5).forEach((input) => fireEvent.click(input));
    fireEvent.click(group.getByRole("switch", { name: "Notes & incidents" }));
    expect(Object.keys(localStorage).some((key) => /^[a-f0-9]{64}$/.test(key) && localStorage.getItem(key) === "64")).toBe(true);
    cleanup();
    const labels = () => within(screen.getByRole("region", { name: "Quick menu" })).getAllByRole("button")
      .map((button) => button.querySelector("strong")?.textContent);
    renderWithSession(<Home />, { profile });
    await waitFor(() => expect(labels()).toEqual(["Emergency", "Notes & incidents"]));
    cleanup();
    mocks.identity.uid = "uid-2";
    renderWithSession(<Settings />, { profile: emptyProfile("second", "USER") });
    const other = within(screen.getByRole("region", { name: "Quick menu" })).getAllByRole("switch") as HTMLInputElement[];
    await waitFor(() => expect(other[0].disabled).toBe(false));
    expect(other.map((input) => input.checked)).toEqual([true, true, true, true, true, false, false, false]);
  });

  function sendEmergency(cloudMode = true) {
    localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    const { session } = renderWithSession(<SafeApp />, {
      profile: emptyProfile("user_one", "USER"), page: "Activity", cloudMode,
    });
    fireEvent.click(screen.getByRole("button", { name: "Emergency" }));
    fireEvent.click(screen.getByRole("button", { name: "Send emergency alert" }));
    return session;
  }

  it("says a failed start is not confirmed and retries the same alert on request", async () => {
    mocks.submitEmergencyAlert.mockRejectedValueOnce({ code: "auth/network-request-failed" });
    const session = sendEmergency();
    const result = within(await screen.findByRole("dialog", { name: "Emergency alert not sent yet" }));
    expect(result.getByText("Not sent yet. Trying again.")).toBeTruthy();
    expect(result.getByText("This does not call 911 or emergency services.")).toBeTruthy();
    expect(result.getByText("Location not sent yet.")).toBeTruthy();
    expect(result.getByRole("button", { name: "OK" })).toBeTruthy();
    expect(result.queryByRole("button", { name: "Open Documents" })).toBeNull();
    expect(session.record).not.toHaveBeenCalled();
    expect(mocks.submitEmergencyAlert).toHaveBeenCalledOnce();
    fireEvent.click(result.getByRole("button", { name: "Try again" }));
    expect(await screen.findByRole("dialog", { name: "Emergency alert sent" })).toBeTruthy();
    expect(mocks.submitEmergencyAlert).toHaveBeenCalledTimes(2);
    const [first, second] = mocks.submitEmergencyAlert.mock.calls.map(([call]) => (call as { emergencyId: string }).emergencyId);
    expect(second).toBe(first);
    await waitFor(() => expect(session.record).toHaveBeenCalledOnce());
  });

  it.each([
    [0, "Emergency alert saved", "Your alert was saved, but there is no administrator to receive it. Contact emergency services or someone you trust."],
    [undefined, "Emergency alert sent", "Alert sent to Olive Branch."],
  ])("claims no administrator was alerted when the count is %s", async (count, title, message) => {
    mocks.adminCount = count;
    sendEmergency();
    const result = within(await screen.findByRole("dialog", { name: title }));
    expect(result.getByText(message)).toBeTruthy();
    expect(result.queryByText(/administrators\./)).toBeNull();
    expect(result.queryByRole("link", { name: "Call 911" }) !== null).toBe(count === 0);
  });

  it("offers only OK in the local preview result", async () => {
    const session = sendEmergency(false);
    const result = within(await screen.findByRole("dialog", { name: "Emergency alert not sent" }));
    expect(result.getByText("Local preview. No alert was sent.")).toBeTruthy();
    expect(result.queryByRole("button", { name: "Try again" })).toBeNull();
    expect(result.queryByRole("button", { name: "Open Documents" })).toBeNull();
    expect(session.record).not.toHaveBeenCalled();
    fireEvent.click(result.getByRole("button", { name: "OK" }));
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it.each(["Quick Exit", "Sign out"])("closes the permission gate immediately on %s and suppresses the result", async (action) => {
    let finish!: (value: Awaited<ReturnType<typeof mocks.submitEmergencyAlert>>) => void;
    mocks.submitEmergencyAlert.mockReturnValueOnce(new Promise((resolve) => { finish = resolve; }));
    const session = sendEmergency();
    await waitFor(() => expect(mocks.submitEmergencyAlert).toHaveBeenCalled());
    const { stillOpen } = mocks.submitEmergencyAlert.mock.calls[0][0] as { stillOpen: () => boolean };
    expect(stillOpen()).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: action }));
    expect(action === "Quick Exit" ? session.quickExit : session.signOut).toHaveBeenCalledOnce();
    expect(stillOpen()).toBe(false);
    await act(async () => finish({ emergencyId: "em-2", locationShared: true, pdfAttached: true }));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(session.record).not.toHaveBeenCalled();
  });

  it("shows an unsaved PDF on another page and restores focus on dismissal", async () => {
    localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    let finish!: (value: Awaited<ReturnType<typeof mocks.submitEmergencyAlert>>) => void;
    mocks.submitEmergencyAlert.mockReturnValueOnce(new Promise((resolve) => { finish = resolve; }));
    const { session, rerender } = renderWithSession(<SafeApp />, { profile: emptyProfile("user_one", "USER"), page: "Activity" });
    const trigger = screen.getByRole("button", { name: "Emergency" });
    trigger.focus();
    fireEvent.click(trigger);
    fireEvent.click(screen.getByRole("button", { name: "Send emergency alert" }));
    expect(screen.queryByRole("dialog")).toBeNull();
    rerender(<SessionContext.Provider value={{ ...session, page: "Notes" }}><SafeApp /></SessionContext.Provider>);
    const heading = screen.getByRole("heading", { name: "Notes & incidents" });
    expect(document.activeElement).toBe(heading);
    finish({ emergencyId: "em-2", locationShared: false, pdfAttached: false });
    const dialog = await screen.findByRole("dialog", { name: "Emergency alert sent" });
    expect(within(dialog).getByText("PDF not saved.")).toBeTruthy();
    expect(within(dialog).getByText("Location not sent.")).toBeTruthy();
    expect(within(dialog).queryByRole("button", { name: "Open Documents" })).toBeNull();
    expect(within(dialog).queryByRole("button", { name: "Try again" })).toBeNull();
    fireEvent.click(within(dialog).getByRole("button", { name: "OK" }));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.activeElement).toBe(heading);
  });

  it("shows the user emergency button with confirmation flow and hides it for safe contacts", async () => {
    window.localStorage.setItem("olive-walkthrough-seen:uid-1", "1");
    const record = vi.fn(async () => {});
    const setPage = vi.fn();
    const profile = { ...emptyProfile("user_one", "USER"), fullName: "Alex Rivera" };

    renderWithSession(<SafeApp />, {
      profile,
      page: "Home",
      cloudMode: true,
      setPage,
      record,
    });

    const emergencyButton = within(screen.getByRole("banner")).getByRole("button", { name: "Emergency" });
    fireEvent.click(emergencyButton);

    await waitFor(() => expect(screen.getByTestId("user-emergency-confirm-modal")).toBeTruthy());
    fireEvent.click(
      within(screen.getByTestId("user-emergency-confirm-modal"))
        .getByText(/Send emergency alert/i)
        .closest("button")!,
    );

    await waitFor(() => expect(mocks.submitEmergencyAlert).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(record).toHaveBeenCalledWith("triggers", expect.objectContaining({ action: "Sent emergency alert" })));
    const result = within(await screen.findByRole("dialog", { name: "Emergency alert sent" }));
    expect(result.getByText("Alert sent to administrators. This doesn't mean anyone has seen it yet.")).toBeTruthy();
    expect(result.getByText("Location sent once. It will not update.")).toBeTruthy();
    expect(result.getByText("PDF saved in Documents.")).toBeTruthy();
    expect(result.getByRole("button", { name: "Quick Exit" })).toBeTruthy();
    expect(result.getByRole("button", { name: "OK" })).toBeTruthy();
    const open = result.getByRole("button", { name: "Open Documents" });
    expect(document.activeElement).toBe(open);
    fireEvent.click(open);
    expect(setPage).toHaveBeenCalledWith("Documents");
    expect(screen.queryByRole("dialog")).toBeNull();

    cleanup();
    mocks.identity = { uid: "uid-2", username: "contact_one", role: "SAFE_CONTACT" };
    window.localStorage.setItem("olive-walkthrough-seen:uid-2", "1");
    renderWithSession(<SafeApp />, {
      profile: emptyProfile("contact_one", "SAFE_CONTACT"),
      page: "Home",
    });
    expect(screen.queryByRole("button", { name: "Emergency" })).toBeNull();
  });
});
