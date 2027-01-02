// @vitest-environment happy-dom
import { act, render, cleanup, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyProfile } from "../../domain/DomainModels";
import type { ManagedAccount, AdminDashboardSummary } from "./AdminAccountApi";
import type { EmergencyAssignment, EmergencyAssignments } from "../../domain/EmergencyAssignment";
import type { AdminLiveLocation, EmergencyReport } from "../../services/EmergencyResponseService";
import type { BrowserDocument } from "../../services/MediaService";
import { installDomMocks, renderWithSession } from "../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  identity: { uid: "admin-1", username: "admin_one", role: "ADMIN" as const },
  cloudMode: true,
  changePassword: vi.fn(async (..._args: unknown[]) => {}),
  listAccounts: vi.fn(async (): Promise<ManagedAccount[]> => []),
  loadAdminSummary: vi.fn(async (): Promise<AdminDashboardSummary> => ({
    counts: { USER: 3, SAFE_CONTACT: 1, STAFF: 2, ADMIN: 1 },
    tickets: { open: 4, closed: 2 },
  })),
  listStaffWorkloads: vi.fn(async (): Promise<ManagedAccount[]> => []),
  createAccount: vi.fn(async (..._args: unknown[]) => {}),
  deleteAccount: vi.fn(async (..._args: unknown[]) => {}),
  observeEmergencyReports: vi.fn(async (..._args: unknown[]) => () => {}),
  observeEmergencyAssignments: vi.fn(async (..._args: unknown[]) => () => {}),
  respondToEmergency: vi.fn(async (..._args: unknown[]) => {}),
  observeAdminLiveLocations: vi.fn(async (..._args: unknown[]) => () => {}),
  openEmergencyReportPdf: vi.fn(async (..._args: unknown[]): Promise<{ document: BrowserDocument; url: string }> => ({
    document: {
      id: "pdf-1",
      name: "report.pdf",
      mimeType: "application/pdf",
      ownerUid: "u1",
      createdAt: 100,
      approved: true,
      approvalMessage: "",
      ciphertextSize: 100,
      ciphertextSha256: "a".repeat(64),
      evidence: true,
    },
    url: "blob:pdf-1",
  })),
  setEmergencyResolved: vi.fn(async (..._args: unknown[]) => {}),
  saveOrganizationProfile: vi.fn(async (..._args: unknown[]) => {}),
  staffConsultations: vi.fn(async () => ({
    plans: [
      { ownerUid: "u1", ownerName: "Alex", updatedAt: 1000, ticketNumber: 7, staffUid: "s1", staffName: "Staff One", assigned: false },
    ],
  })),
  openPlanSection: vi.fn(async (..._args: unknown[]) => ({
    ownerUid: "u1",
    ownerName: "Alex",
    fields: {},
    consultationRequested: true,
    staffUid: "s1",
    safeContactUids: [],
    pendingConflicts: {},
  })),
}));

vi.mock("../../services/LocalDataStore", () => ({
  database: Promise.resolve({ get: vi.fn(), put: vi.fn(), delete: vi.fn() }),
}));

vi.mock("../../session/SessionProvider", async () => {
  const { useSession } = await import("../../session/SessionContext");
  return { useSession };
});

vi.mock("../../services/AccountService", () => ({
  get cloudMode() {
    return mocks.cloudMode;
  },
  accounts: {
    get identity() {
      return mocks.identity;
    },
    changePassword: (...args: unknown[]) => mocks.changePassword(...args),
  },
}));

vi.mock("./AdminAccountApi", () => ({
  listAccounts: () => mocks.listAccounts(),
  loadAdminSummary: () => mocks.loadAdminSummary(),
  listStaffWorkloads: () => mocks.listStaffWorkloads(),
  createAccount: (...args: unknown[]) => mocks.createAccount(...args),
  deleteAccount: (...args: unknown[]) => mocks.deleteAccount(...args),
}));

vi.mock("../../services/EmergencyResponseService", () => ({
  observeEmergencyReports: (...args: unknown[]) => mocks.observeEmergencyReports(...args),
  observeEmergencyAssignments: (...args: unknown[]) => mocks.observeEmergencyAssignments(...args),
  respondToEmergency: (...args: unknown[]) => mocks.respondToEmergency(...args),
  observeAdminLiveLocations: (...args: unknown[]) => mocks.observeAdminLiveLocations(...args),
  openEmergencyReportPdf: (...args: unknown[]) => mocks.openEmergencyReportPdf(...args),
  setEmergencyResolved: (...args: unknown[]) => mocks.setEmergencyResolved(...args),
}));

vi.mock("../../services/OrganizationProfileService", () => ({
  saveOrganizationProfile: (...args: unknown[]) => mocks.saveOrganizationProfile(...args),
}));

vi.mock("../../services/SafetyPlanService", () => ({
  staffConsultations: () => mocks.staffConsultations(),
  openPlanSection: (...args: unknown[]) => mocks.openPlanSection(...args),
  planReasonRequired: (error: { details?: { reason?: string } }) => error.details?.reason === "REASON_REQUIRED",
}));

vi.mock("../shared/OrganizationLiveMap", () => ({
  OrganizationLiveMap: ({ initialFollowUid }: { initialFollowUid?: string | null }) => (
    <div data-testid="org-live-map-stub">Follow:{initialFollowUid ?? "none"}</div>
  ),
}));

vi.mock("../shared/OrganizationSupportInbox", () => ({
  default: () => <div data-testid="org-inbox-stub">InboxStub</div>,
}));

vi.mock("../staff/ConsultationWorkspace", () => ({
  ConsultationWorkspace: ({ items, onOpen }: { items: Array<{ ownerUid: string; ticketNumber: number }>; onOpen: (uid: string) => void }) => (
    <div>
      {items.map((item) => (
        <button key={item.ownerUid} type="button" onClick={() => onOpen(item.ownerUid)}>
          Consult #{item.ticketNumber}
        </button>
      ))}
    </div>
  ),
}));

import AdminPortal from "./AdminDashboardPage";
import { AdminEmergencyAssignment } from "./AdminEmergencyAssignment";
import { AdminEmergencyResponsePanel } from "./AdminEmergencyResponsePanel";
import { StaffAccountSettingsPanel } from "../shared/StaffAccountSettingsPanel";

const sampleAccounts: ManagedAccount[] = [
  { uid: "admin-1", username: "admin_one", role: "ADMIN", fullName: "Admin One", email: "a@org.ca", phone: "", profileComplete: true, protected: true },
  { uid: "staff-1", username: "staff_one", role: "STAFF", fullName: "Staff One", email: "s@org.ca", phone: "", profileComplete: true, protected: false, assignedUsers: 2, safetyPlans: 3, completedSafetyPlans: 1, supportChats: 4, closedSupportChats: 2 },
  { uid: "user-1", username: "user_one", role: "USER", fullName: "Alex Rivera", email: "", phone: "", profileComplete: false, protected: false },
];

const alertsFixture: EmergencyReport[] = [
  { id: "e1", ownerUid: "user-1", ownerName: "Alex Rivera", mediaId: "pdf-1", status: "ACTIVE", resolvedBy: "", createdAt: 1700000000000, resolvedAt: 0 },
  { id: "e2", ownerUid: "user-2", ownerName: "Sam Lee", mediaId: "", status: "RESOLVED", resolvedBy: "admin-1", createdAt: 1699900000000, resolvedAt: 1700005000000 },
];

const locationsFixture: Record<string, AdminLiveLocation> = {
  "user-1": { uid: "user-1", name: "Alex Rivera", latitude: 53.54, longitude: -113.49, accuracy: 12, active: true, updatedAt: Date.now() },
};

describe("AdminDashboardPage, AdminEmergencyResponsePanel, StaffAccountSettingsPanel, and OrganizationWorkspace", () => {
  beforeEach(() => {
    installDomMocks();
    window.localStorage.clear();
    vi.clearAllMocks();
    mocks.cloudMode = true;
    mocks.listAccounts.mockResolvedValue(sampleAccounts);
    mocks.listStaffWorkloads.mockResolvedValue([sampleAccounts[1]]);
    mocks.observeEmergencyReports.mockImplementation(async (onData) => {
      (onData as (r: EmergencyReport[]) => void)(alertsFixture);
      return () => {};
    });
    mocks.observeAdminLiveLocations.mockImplementation(async (onData) => {
      (onData as (l: Record<string, AdminLiveLocation>) => void)(locationsFixture);
      return () => {};
    });
  });

  afterEach(() => {
    cleanup();
  });

  it("drives StaffAccountSettingsPanel profile validation, cloud/local saves, and password changes", async () => {
    const refresh = vi.fn(async () => {});
    const saveProfile = vi.fn(async () => {});
    const clearMessage = vi.fn();

    const emptyView = renderWithSession(<StaffAccountSettingsPanel />, { profile: null });
    expect(screen.getByText("Account details unavailable")).toBeTruthy();
    emptyView.unmount();

    const adminProfile = {
      ...emptyProfile("admin_one", "ADMIN"),
      fullName: "Admin One",
      dob: "1990-01-01",
      email: "admin@example.com",
    };

    renderWithSession(<StaffAccountSettingsPanel />, { profile: adminProfile, refresh, saveProfile, clearMessage });

    expect(screen.getByLabelText("Contact email").closest(".staff-account-settings")).toBeTruthy();
    // Invalid email triggers validation shake, valid email saves in cloudMode.
    fireEvent.change(screen.getByLabelText("Contact email"), { target: { value: "bad" } });
    fireEvent.submit(screen.getByRole("button", { name: /Save profile/i }).closest("form")!);
    fireEvent.change(screen.getByLabelText("Contact email"), { target: { value: "admin@olive.org" } });
    fireEvent.submit(screen.getByRole("button", { name: /Save profile/i }).closest("form")!);
    await waitFor(() => expect(mocks.saveOrganizationProfile).toHaveBeenCalled());
    await waitFor(() => expect(screen.getByText("Profile details updated.")).toBeTruthy());

    // Local mode save branch.
    mocks.cloudMode = false;
    fireEvent.submit(screen.getByRole("button", { name: /Save profile/i }).closest("form")!);
    await waitFor(() => expect(saveProfile).toHaveBeenCalled());

    // Password change error + success.
    const pwdForm = screen.getByRole("button", { name: "Change password" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Current password"), { target: { value: "OldPass1!" } });
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "admin_one1!" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "admin_one1!" } });
    fireEvent.submit(pwdForm); // contains username

    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "ValidNew1!" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "ValidNew1!" } });
    mocks.changePassword.mockRejectedValueOnce(new Error("Wrong current password"));
    fireEvent.submit(pwdForm);
    await waitFor(() => expect(mocks.changePassword).toHaveBeenCalledTimes(1));

    fireEvent.change(screen.getByLabelText("Current password"), { target: { value: "OldPass1!" } });
    fireEvent.change(screen.getByLabelText("New password"), { target: { value: "ValidNew1!" } });
    fireEvent.change(screen.getByLabelText("Confirm new password"), { target: { value: "ValidNew1!" } });
    fireEvent.submit(pwdForm);
    await waitFor(() => expect(screen.getByText("Password updated.")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
  });

  it("drops an emergency report that finishes opening after the page closes", async () => {
    const revoke = vi.spyOn(URL, "revokeObjectURL");
    let finish!: (opened: { document: BrowserDocument; url: string }) => void;
    mocks.openEmergencyReportPdf.mockReturnValueOnce(new Promise((resolve) => { finish = resolve; }));
    const { unmount } = renderWithSession(
      <AdminEmergencyResponsePanel alerts={alertsFixture} locations={locationsFixture} loading={false} error="" />,
    );
    fireEvent.click(screen.getByRole("button", { name: /Open report PDF/i }));
    unmount();
    finish({ document: {} as BrowserDocument, url: "blob:late-report" });
    await waitFor(() => expect(revoke).toHaveBeenCalledWith("blob:late-report"));
    revoke.mockRestore();
  });

  it("drives AdminEmergencyResponsePanel active/resolved tabs, PDF open/error, inline tracking, and resolve toggle", async () => {
    renderWithSession(
      <AdminEmergencyResponsePanel
        alerts={alertsFixture}
        locations={locationsFixture}
        loading={false}
        error="Minor warning"
      />,
    );

    expect(screen.getByText("Minor warning")).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Alex Rivera" })).toBeTruthy();

    // Open PDF failure then success, toggle inline live tracking, mark resolved.
    mocks.openEmergencyReportPdf.mockRejectedValueOnce(new Error("PDF locked"));
    fireEvent.click(screen.getByRole("button", { name: /Open report PDF/i }));
    await waitFor(() => expect(screen.getByText("PDF locked")).toBeTruthy());

    fireEvent.click(screen.getByRole("button", { name: /Open report PDF/i }));
    await waitFor(() => expect(screen.getByTitle("report.pdf")).toBeTruthy());
    // The DOM emulator can mark native dialogs hidden even when their contents have rendered.
    const viewerDialog = screen.getByTitle("report.pdf").closest("dialog")!;
    await waitFor(() => expect(viewerDialog.open).toBe(true));
    fireEvent.click(within(viewerDialog).getByRole("button", { name: "Close dialog", hidden: true }));
    expect(screen.queryByTitle("report.pdf")).toBeNull();

    fireEvent.click(screen.getByRole("button", { name: /Track live location/i }));
    expect(screen.getByText(/Live sharing active/i)).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: /Mark as resolved/i }));
    await waitFor(() => expect(mocks.setEmergencyResolved).toHaveBeenCalledWith("e1", true));

    // Switch to Resolved tab and reopen alert.
    fireEvent.click(screen.getByRole("tab", { name: /Resolved \(1\)/i }));
    expect(screen.getByText("Sam Lee")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: /Reopen/i }));
    await waitFor(() => expect(mocks.setEmergencyResolved).toHaveBeenCalledWith("e2", false));
  });

  it("drives AdminDashboardPage views, account create/delete modals, workloads, consultations, map, and settings", async () => {
    const signOut = vi.fn(async () => {});
    const profile = { ...emptyProfile("admin_one", "ADMIN"), fullName: "Admin One", dob: "1990-01-01", email: "a@b.ca" };

    renderWithSession(<AdminPortal />, { profile, signOut, message: "Portal notice" });
    await waitFor(() => expect(screen.getByText("Open tickets")).toBeTruthy());
    expect(screen.getByTestId("admin-emergency-alert-modal")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByTestId("admin-emergency-alert-modal")).toBeNull();
    expect(screen.getByText(/1 active emergency alert awaiting review/i)).toBeTruthy();

    // Navigate Emergencies -> Track on map -> live map follows user-1.
    fireEvent.click(screen.getByRole("button", { name: /Open emergency response/i }));
    fireEvent.click(screen.getAllByRole("button", { name: /Track live location/i })[0]);
    expect(screen.getByTestId("org-live-map-stub").textContent).toBe("Follow:user-1");

    // Navigate Accounts: filter, toggle groups, create managed Staff account (error + success), delete account.
    fireEvent.click(screen.getByRole("button", { name: "Accounts" }));
    await waitFor(() => expect(screen.getByText("@user_one")).toBeTruthy());
    fireEvent.change(screen.getByLabelText("Profile status"), { target: { value: "required" } });
    fireEvent.change(screen.getByLabelText("Profile status"), { target: { value: "all" } });
    fireEvent.click(screen.getByRole("button", { name: "Collapse all" }));
    fireEvent.click(screen.getByRole("button", { name: "Expand all" }));

    fireEvent.click(screen.getByRole("button", { name: /Create account/i }));
    fireEvent.change(screen.getByLabelText("Role"), { target: { value: "STAFF" } });
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "new_staff_1" } });
    fireEvent.change(screen.getByLabelText("Temporary password"), { target: { value: "TempPass1!" } });
    mocks.createAccount.mockRejectedValueOnce(new Error("Invalid email address"));
    fireEvent.submit(screen.getAllByRole("button", { name: "Create account" }).at(-1)!.closest("form")!);
    await waitFor(() => expect(mocks.createAccount).toHaveBeenCalledTimes(1));

    const modalCreateBtn = screen.getAllByRole("button", { name: "Create account" }).at(-1)!;
    fireEvent.submit(modalCreateBtn.closest("form")!);
    await waitFor(() => expect(mocks.createAccount).toHaveBeenCalledTimes(2));

    // Row actions live in a menu; protected accounts cannot be deleted.
    fireEvent.click(screen.getByRole("button", { name: "Actions for @admin_one" }));
    expect((screen.getByRole("button", { name: "Delete" }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: "Actions for @user_one" }));
    fireEvent.click(screen.getByRole("button", { name: "Delete" }));
    await waitFor(() => expect(screen.getByText("Delete this account?")).toBeTruthy());
    const deleteButton = screen.getByRole("button", { name: "Delete @user_one" }) as HTMLButtonElement;
    expect(deleteButton.disabled).toBe(true);
    const typed = screen.getByLabelText("Type user_one to confirm");
    fireEvent.change(typed, { target: { value: "user_two" } });
    expect(deleteButton.disabled).toBe(true);
    fireEvent.submit(typed.closest("form")!);
    expect(mocks.deleteAccount).not.toHaveBeenCalled();
    fireEvent.change(typed, { target: { value: "@User_One" } });
    expect(deleteButton.disabled).toBe(false);
    fireEvent.submit(typed.closest("form")!);
    await waitFor(() => expect(mocks.deleteAccount).toHaveBeenCalledWith("user-1", "@User_One"));

    // Staff workloads view, Consultations view, Escalation inbox view, Settings view, Sign out.
    fireEvent.click(screen.getByRole("button", { name: "Staff management" }));
    await waitFor(() => expect(screen.getByText("Safety-plan tasks")).toBeTruthy());

    fireEvent.click(screen.getByRole("button", { name: "Consultations" }));
    fireEvent.click(screen.getByRole("button", { name: "Consult #7" }));
    await waitFor(() => expect(mocks.openPlanSection).toHaveBeenCalledWith("u1", "primary_documents"));

    fireEvent.click(screen.getByRole("button", { name: "Escalation chats" }));
    expect(screen.getByTestId("org-inbox-stub")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Settings" }));
    expect(screen.getByText("Profile details")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: /Sign out/i }));
    expect(signOut).toHaveBeenCalled();

    // Error observers + summary fallback + local-mode fallback branches.
    cleanup();
    mocks.loadAdminSummary.mockRejectedValueOnce(new Error("Summary unavailable"));
    mocks.observeEmergencyReports.mockImplementationOnce(async (_onData, onErr) => {
      (onErr as (m: string) => void)("Alerts stream paused");
      return () => {};
    });
    mocks.observeAdminLiveLocations.mockImplementationOnce(async (_onData, onErr) => {
      (onErr as (m: string) => void)("Locations stream paused");
      return () => {};
    });
    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(screen.getByText("Organization overview")).toBeTruthy());

    cleanup();
    mocks.cloudMode = false;
    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(screen.getByText("Open tickets")).toBeTruthy());
  });

  it("does not offer an unassigned administrator the safety plan", async () => {
    renderWithSession(<AdminPortal />, { profile: emptyProfile("admin_one", "ADMIN") });
    fireEvent.click(await screen.findByRole("button", { name: /Open emergency response/i }));
    await waitFor(() => expect(mocks.staffConsultations).toHaveBeenCalled());
    expect(screen.queryByRole("button", { name: "Read safety plan" })).toBeNull();
  });

  it("asks for a reason before reading a plan when the server requires one", async () => {
    mocks.staffConsultations.mockResolvedValue({ plans: [{ ownerUid: "user-1", ownerName: "", updatedAt: 1, ticketNumber: 1, staffUid: "", staffName: "", assigned: true }] });
    mocks.openPlanSection.mockRejectedValueOnce(Object.assign(new Error("Give a reason"), { details: { reason: "REASON_REQUIRED" } }));
    renderWithSession(<AdminPortal />, { profile: emptyProfile("admin_one", "ADMIN") });
    fireEvent.click(await screen.findByRole("button", { name: /Open emergency response/i }));
    fireEvent.click(await screen.findByRole("button", { name: "Read safety plan" }));
    const field = await screen.findByLabelText("Reason (10 to 300 characters)");
    const submit = screen.getByRole("button", { name: "Read plan" }) as HTMLButtonElement;
    fireEvent.change(field, { target: { value: "  short  " } });
    expect(submit.disabled).toBe(true);
    fireEvent.change(field, { target: { value: "Checking the safe place" } });
    mocks.openPlanSection.mockRejectedValueOnce(new Error("No open emergency"));
    fireEvent.click(submit);
    await screen.findByText("No open emergency");
    fireEvent.click(submit);
    await waitFor(() => expect(mocks.openPlanSection).toHaveBeenLastCalledWith("user-1", "primary_documents", "Checking the safe place"));
    expect(await screen.findByRole("heading", { name: "Consultation queue" })).toBeTruthy();
    expect(screen.queryByLabelText("Reason (10 to 300 characters)")).toBeNull();
  });

  it("marks active emergencies in the navigation and closes the small-screen menu after a choice", async () => {
    const profile = { ...emptyProfile("admin_one", "ADMIN"), fullName: "Admin One", dob: "1990-01-01", email: "a@b.ca" };
    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(screen.getByTestId("admin-emergency-alert-modal")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));

    const navigation = within(screen.getByRole("navigation", { name: "Administrator workspace" }));
    expect(navigation.getByRole("button", { name: /^Emergencies/ }).textContent).toContain("1 active");
    expect(navigation.getByRole("button", { name: "Accounts" })).toBeTruthy();

    const menu = screen.getByRole("button", { name: "Menu" });
    expect(menu.getAttribute("aria-expanded")).toBe("false");
    fireEvent.click(menu);
    expect(menu.getAttribute("aria-expanded")).toBe("true");
    fireEvent.keyDown(menu, { key: "Escape" });
    expect(menu.getAttribute("aria-expanded")).toBe("false");

    fireEvent.click(menu);
    fireEvent.click(navigation.getByRole("button", { name: "Accounts" }));
    expect(menu.getAttribute("aria-expanded")).toBe("false");
    expect(document.activeElement).toBe(screen.getByRole("heading", { level: 1, name: "Accounts" }));
    expect(screen.getByRole("table", { name: "Users managed accounts" })).toBeTruthy();
  });

  it("opens the admin emergency popup for unacknowledged alerts and supports Dismiss, Track, and Review actions", async () => {
    const profile = { ...emptyProfile("admin_one", "ADMIN"), fullName: "Admin One", dob: "1990-01-01", email: "a@b.ca" };
    let emitAlerts: ((r: EmergencyReport[]) => void) | null = null;
    mocks.observeEmergencyReports.mockImplementation(async (onData) => {
      emitAlerts = onData as (r: EmergencyReport[]) => void;
      emitAlerts(alertsFixture);
      return () => {};
    });

    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(screen.getByTestId("admin-emergency-alert-modal")).toBeTruthy());
    const modal = screen.getByTestId("admin-emergency-alert-modal");
    expect(modal.textContent).toContain("Alex Rivera");
    expect(modal.textContent).toContain("53.54000, -113.49000");

    // Dismiss persists acknowledgement across remounts.
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
    await waitFor(() => expect(screen.queryByTestId("admin-emergency-alert-modal")).toBeNull());
    cleanup();

    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(screen.getByText("Open tickets")).toBeTruthy());
    expect(screen.queryByTestId("admin-emergency-alert-modal")).toBeNull();

    // New unacknowledged alert opens popup again; Track navigates to map following that user.
    const alert3: EmergencyReport = {
      id: "e3",
      ownerUid: "user-1",
      ownerName: "Alex Rivera",
      mediaId: "pdf-3",
      status: "ACTIVE",
      resolvedBy: "",
      createdAt: 1700010000000,
      resolvedAt: 0,
    };
    act(() => {
      emitAlerts?.([alert3, ...alertsFixture]);
    });
    await waitFor(() => expect(screen.getByTestId("admin-emergency-alert-modal")).toBeTruthy());
    fireEvent.click(
      within(screen.getByTestId("admin-emergency-alert-modal")).getByText(/Track live location/i).closest("button")!,
    );
    await waitFor(() => expect(screen.getByTestId("org-live-map-stub").textContent).toBe("Follow:user-1"));

    // Another new alert pops up on map view; Review emergency response opens Emergencies.
    const alert4: EmergencyReport = {
      id: "e4",
      ownerUid: "user-2",
      ownerName: "Sam Lee",
      mediaId: "pdf-4",
      status: "ACTIVE",
      resolvedBy: "",
      createdAt: 1700020000000,
      resolvedAt: 0,
    };
    act(() => {
      emitAlerts?.([alert4, alert3, ...alertsFixture]);
    });
    await waitFor(() => expect(screen.getByTestId("admin-emergency-alert-modal")).toBeTruthy());
    fireEvent.click(
      within(screen.getByTestId("admin-emergency-alert-modal")).getByText(/Review emergency response/i).closest("button")!,
    );
    await waitFor(() => expect(screen.getByText("Emergency alerts")).toBeTruthy());
    expect(screen.queryByTestId("admin-emergency-alert-modal")).toBeNull();
  });

  const profile = { ...emptyProfile("admin_one", "ADMIN"), fullName: "Admin One", dob: "1990-01-01", email: "a@b.ca" };
  const assigned = (id: string, value: Partial<EmergencyAssignment> = {}): EmergencyAssignment =>
    ({ id, round: 1, uid: "", name: "", since: 0, askedAt: 0, answerBy: 0, unanswered: false,
      suggestedUid: "", suggestedName: "", readers: null, ...value });
  const popup = () => screen.queryByTestId("admin-emergency-alert-modal");

  // Shows two open alerts and returns a way to change who is working on them.
  async function openPortal() {
    mocks.observeEmergencyReports.mockImplementation(async (onData) => {
      (onData as (r: EmergencyReport[]) => void)([
        { ...alertsFixture[0], id: "new", ownerName: "Sam Lee" }, alertsFixture[0],
      ]);
      return () => {};
    });
    let emit: (rows: NonNullable<EmergencyAssignments>) => void = () => {};
    mocks.observeEmergencyAssignments.mockImplementation(async (onData) => {
      emit = onData as typeof emit;
      return () => {};
    });
    renderWithSession(<AdminPortal />, { profile });
    await waitFor(() => expect(popup()).toBeTruthy());
    return (...rows: EmergencyAssignment[]) => act(() => emit(Object.fromEntries(rows.map((row) => [row.id, row]))));
  }

  it("reviewing one alert closes only that one, so the other still interrupts", async () => {
    await openPortal();
    expect(popup()!.textContent).toContain("Sam Lee");
    fireEvent.click(within(popup()!).getByRole("button", { name: /Review emergency response/i }));
    expect(popup()).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /^Overview/ }));
    await waitFor(() => expect(popup()!.textContent).toContain("Alex Rivera"));
  });

  it("shows an alert again in a new round, and asks the assigned admin in the popup", async () => {
    const emit = await openPortal();
    fireEvent.click(within(popup()!).getByRole("button", { name: "Dismiss" }));
    fireEvent.click(within(popup()!).getByRole("button", { name: "Dismiss" }));
    expect(popup()).toBeNull();
    // Dismissing never told the server anything.
    expect(mocks.respondToEmergency).not.toHaveBeenCalled();

    emit(assigned("new"), assigned("e1", { round: 2 }));
    expect(popup()!.textContent).toContain("Alex Rivera");
    fireEvent.click(within(popup()!).getByRole("button", { name: "Dismiss" }));
    expect(popup()).toBeNull();

    emit(assigned("new"), assigned("e1", { round: 2, uid: "admin-1", name: "admin_one", since: 5 }));
    expect(popup()).toBeNull();
    emit(assigned("new"), assigned("e1", { round: 2, uid: "admin-1", name: "admin_one", since: 5, askedAt: 9, answerBy: 10 }));
    expect(popup()!.textContent).toContain("Are you still working on this?");
    fireEvent.click(within(popup()!).getByRole("button", { name: /Mark as resolved/ }));
    await waitFor(() => expect(mocks.setEmergencyResolved).toHaveBeenCalledWith("e1", true));
    fireEvent.click(within(popup()!).getByRole("button", { name: /Still working on it/ }));
    await waitFor(() => expect(mocks.respondToEmergency).toHaveBeenCalledWith("e1", "emergencyStillWorking"));
  });

  it("taking an alert in the popup opens Emergencies, and a refusal says who was first", async () => {
    const emit = await openPortal();
    emit();
    mocks.respondToEmergency.mockRejectedValueOnce(
      Object.assign(new Error("Someone else took it first: Ana"), { details: { reason: "taken" } }),
    );
    fireEvent.click(within(popup()!).getByRole("button", { name: /Assign to me/ }));
    await waitFor(() => expect(popup()!.textContent).toContain("Someone else took it first: Ana"));
    fireEvent.click(within(popup()!).getByRole("button", { name: /Assign to me/ }));
    await waitFor(() => expect(screen.getByText("Emergency alerts")).toBeTruthy());
  });

  it("shows each administrator only the actions they can use", () => {
    const panel = (assignments: EmergencyAssignments, failed = false) => (
      <AdminEmergencyAssignment alertId="e1" assignments={assignments} failed={failed} />
    );
    const buttons = () => within(screen.getByTestId("emergency-assignment")).queryAllByRole("button").map((row) => row.textContent?.trim());
    const status = () => screen.getByTestId("emergency-assignment").textContent;
    const view = render(panel(null));
    expect(status()).toContain("Checking who is working on this");
    const show = (value?: Partial<EmergencyAssignment>) => view.rerender(panel(value ? { e1: assigned("e1", value) } : {}));

    show();
    expect(status()).toContain("Nobody is working on this yet.");
    expect(buttons()).toEqual(["Assign to me"]);
    show({ uid: "x", name: "Ana", since: 5 });
    expect(status()).toContain("Ana has been working on this since");
    expect(buttons()).toEqual([]);
    show({ uid: "x", name: "Ana", since: 5, askedAt: 6 });
    expect(status()).toContain("Asked if they are still working on this");
    expect(buttons()).toEqual([]);
    show({ uid: "x", name: "Ana", since: 5, askedAt: 6, unanswered: true });
    expect(status()).toContain("Ana has not answered");
    expect(buttons()).toEqual(["Assign to me"]);
    show({ uid: "admin-1", name: "admin_one", since: 5 });
    expect(buttons()).toEqual(["Hand it back"]);
    show({ uid: "admin-1", name: "admin_one", since: 5, askedAt: 6, answerBy: 7 });
    expect(buttons()).toEqual(["Still working on it", "Hand it back"]);
    view.rerender(panel(null, true));
    expect(status()).toContain("Could not load who is working on this.");
    expect(buttons()).toEqual(["Assign to me"]);
  });

  it("shows a suggestion as no response, and warns before taking an alert whose report cannot be opened", async () => {
    const onTaken = vi.fn();
    const panel = (value: Partial<EmergencyAssignment>) => (
      <AdminEmergencyAssignment alertId="e1" assignments={{ e1: assigned("e1", value) }} onTaken={onTaken} />
    );
    const readers = [{ uid: "b", name: "Ben" }, { uid: "c", name: "Cat" }];
    const status = () => screen.getByTestId("emergency-assignment").textContent;
    const view = render(panel({ suggestedUid: "b", suggestedName: "Ben", readers }));
    expect(status()).toContain("Nobody is working on this yet.");
    expect(status()).toContain("Suggested: Ben. This is not a response.");
    expect(status()).toContain("These administrators can: Ben, Cat");

    fireEvent.click(screen.getByRole("button", { name: /Assign to me/ }));
    expect(mocks.respondToEmergency).not.toHaveBeenCalled();
    expect(screen.getByRole("alert").textContent).toContain("Take it anyway?");
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    fireEvent.click(screen.getByRole("button", { name: /Assign to me/ }));
    fireEvent.click(screen.getByRole("button", { name: /Take it anyway/ }));
    await waitFor(() => expect(onTaken).toHaveBeenCalled());
    expect(mocks.respondToEmergency).toHaveBeenCalledWith("e1", "emergencyTake");

    // Somebody who can open it takes it with one tap. An unknown list claims nothing.
    view.rerender(panel({ suggestedUid: "admin-1", suggestedName: "admin_one", readers: [{ uid: "admin-1", name: "admin_one" }] }));
    expect(status()).toContain("Suggested: you.");
    expect(status()).not.toContain("cannot open");
    view.rerender(panel({ readers: [] }));
    expect(status()).toContain("No administrator can open the report");
    view.rerender(panel({}));
    expect(status()).not.toContain("open the report");
  });
});
