// @vitest-environment happy-dom
import { act, cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { pinKey } from "../../../services/KeyPins";
import { emptyProfile } from "../../../domain/DomainModels";
import type { BrowserDocument } from "../../../services/MediaService";
import type { Friend } from "../../../services/MessagingService";
import { writeSafetyChecklist, type PlanAccessEntry, type SafetyPlan as Plan } from "../../../services/SafetyPlanService";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  identity: { uid: "uid-1", username: "user_one", role: "USER" as const } as {
    uid: string;
    username: string;
    role: "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
  },
  cloudMode: true,
  loadPlan: vi.fn(async (..._args: unknown[]): Promise<Plan> => makePlan()),
  observePlan: vi.fn(async (..._args: unknown[]) => () => {}),
  openPlanSection: vi.fn(async (..._args: unknown[]): Promise<Plan> => makePlan()),
  loadPlanAccess: vi.fn(async (..._args: unknown[]): Promise<PlanAccessEntry[]> => []),
  observeSafetyAccess: vi.fn(async (..._args: unknown[]) => () => {}),
  saveField: vi.fn(async (..._args: unknown[]): Promise<{ plan: Plan; conflicts: string[]; conflictValues?: Record<string, string> }> => ({ plan: makePlan(), conflicts: [] })),
  consultation: vi.fn(async (..._args: unknown[]): Promise<Plan> => makePlan()),
  sharedPlans: vi.fn(async () => []),
  sharePlanWithContacts: vi.fn(async (..._args: unknown[]): Promise<Plan> => makePlan()),
  resolvePlanConflict: vi.fn(async (..._args: unknown[]): Promise<Plan> => makePlan()),
  planMediaRecipients: vi.fn(async () => ["uid-staff"]),
  observeBrowserDocuments: vi.fn(async (..._args: unknown[]) => () => {}),
  observeDocumentRecipientDevices: vi.fn(async (..._args: unknown[]) => () => {}),
  listBrowserDocuments: vi.fn(async (..._args: unknown[]): Promise<BrowserDocument[]> => []),
  openBrowserDocument: vi.fn(async (..._args: unknown[]) => "blob:doc-open"),
  shareBrowserPlanDocument: vi.fn(async (..._args: unknown[]) => {}),
  uploadBrowserDocument: vi.fn(async (..._args: unknown[]) => "doc-uploaded"),
  setBrowserDocumentEvidence: vi.fn(async (..._args: unknown[]) => {}),
  subscribeSocial: vi.fn(async (..._args: unknown[]) => () => {}),
  prepareSupportTickets: vi.fn(async () => {}),
  subscribeConversations: vi.fn(async (..._args: unknown[]) => () => {}),
  callableMock: vi.fn(),
}));

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

vi.mock("../../../services/AccountService", () => ({
  get cloudMode() {
    return mocks.cloudMode;
  },
  accounts: {
    get identity() {
      return mocks.identity;
    },
  },
  firebase: vi.fn(async () => ({ functions: {} })),
}));

vi.mock("firebase/functions", () => ({
  httpsCallable: () => mocks.callableMock,
}));

vi.mock("../../../services/SafetyPlanService", async () => {
  const actual = await vi.importActual<typeof import("../../../services/SafetyPlanService")>("../../../services/SafetyPlanService");
  return {
    ...actual,
    loadPlan: (...args: unknown[]) => mocks.loadPlan(...args),
    observePlan: (...args: unknown[]) => mocks.observePlan(...args),
    openPlanSection: (...args: unknown[]) => mocks.openPlanSection(...args),
    loadPlanAccess: (...args: unknown[]) => mocks.loadPlanAccess(...args),
    observeSafetyAccess: (...args: unknown[]) => mocks.observeSafetyAccess(...args),
    saveField: (...args: unknown[]) => mocks.saveField(...args),
    consultation: (...args: unknown[]) => mocks.consultation(...args),
    sharedPlans: () => mocks.sharedPlans(),
    sharePlanWithContacts: (...args: unknown[]) => mocks.sharePlanWithContacts(...args),
    resolvePlanConflict: (...args: unknown[]) => mocks.resolvePlanConflict(...args),
    planMediaRecipients: () => mocks.planMediaRecipients(),
  };
});

vi.mock("../../../services/MediaService", () => ({
  observeBrowserDocuments: (...args: unknown[]) => mocks.observeBrowserDocuments(...args),
  observeDocumentRecipientDevices: (...args: unknown[]) => mocks.observeDocumentRecipientDevices(...args),
  listBrowserDocuments: (...args: unknown[]) => mocks.listBrowserDocuments(...args),
  openBrowserDocument: (...args: unknown[]) => mocks.openBrowserDocument(...args),
  shareBrowserPlanDocument: (...args: unknown[]) => mocks.shareBrowserPlanDocument(...args),
  uploadBrowserDocument: (...args: unknown[]) => mocks.uploadBrowserDocument(...args),
  setBrowserDocumentEvidence: (...args: unknown[]) => mocks.setBrowserDocumentEvidence(...args),
}));

vi.mock("../../../services/MessagingService", () => ({
  subscribeSocial: (...args: unknown[]) => mocks.subscribeSocial(...args),
  prepareSupportTickets: () => mocks.prepareSupportTickets(),
  subscribeConversations: (...args: unknown[]) => mocks.subscribeConversations(...args),
}));

vi.mock("../FadedMap", () => ({
  FadedMap: ({ label, current }: { label: string; current?: { latitude: number; longitude: number } }) => (
    <div data-testid="faded-map-stub">{label}:{current?.latitude},{current?.longitude}</div>
  ),
}));

vi.mock("../../../components/BlurredDocumentPreview", () => ({
  BlurredDocumentPreview: ({ document }: { document: BrowserDocument }) => (
    <div data-testid={`blurred-${document.id}`}>{document.name}</div>
  ),
}));

import HotlinesPage from "./HotlinesPage";
import SafetyPlanEditor from "../../staff/StaffSafetyPlanEditor";
import SafetyPlan from "./SafetyPlanPage";
import { WalkthroughActionContext } from "./WalkthroughCoachmark";
import { DocumentsPage, LocationPage, StaffHelpPage } from "./SupportAndLocationPages";

const docFixture: BrowserDocument = {
  id: "doc-1",
  name: "id-scan.jpg",
  mimeType: "image/jpeg",
  ownerUid: "uid-1",
  createdAt: 1000,
  approved: true,
  approvalMessage: "",
  ciphertextSize: 120,
  ciphertextSha256: "a".repeat(64),
  evidence: false,
};

function makePlan(): Plan {
  return {
    ownerUid: "uid-1",
    ownerName: "Alex",
    safeContactUids: ["friend-1"],
    staffUid: "staff-1",
    consultationRequested: false,
    consultationConversationId: "ticket-1",
    plansCompletedAt: 500,
    fields: {
      primary_documents: {
        value: writeSafetyChecklist([{ id: "step-1", text: "Passport", checked: false, attachmentIds: ["doc-1"] }]),
        revision: 1,
        updatedAt: 100,
      },
      primary_grab: {
        value: writeSafetyChecklist([{ id: "trusted-contact:1", text: "Call friend", checked: true }]),
        revision: 1,
        updatedAt: 100,
      },
    },
    pendingConflicts: {},
  } as unknown as Plan;
}

describe("SafetyPlanPage, StaffHelpPage, LocationPage, and DocumentsPage", () => {
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    mocks.identity = { uid: "uid-1", username: "user_one", role: "USER" };
    mocks.cloudMode = true;
    const plan = makePlan();
    mocks.loadPlan.mockResolvedValue(plan);
    mocks.observePlan.mockImplementation(async (_uid, cb) => {
      (cb as (p: Plan) => void)(plan);
      return () => {};
    });
    mocks.saveField.mockImplementation(async (pArg, keyArg, valArg) => {
      const p = pArg as Plan;
      const key = keyArg as string;
      const value = valArg as string;
      return {
        plan: { ...p, fields: { ...p.fields, [key]: { value, revision: 2, updatedAt: 200 } } },
        conflicts: [],
      };
    });
    mocks.observeBrowserDocuments.mockImplementation(async (_id, cb) => {
      (cb as (docs: BrowserDocument[]) => void)([
        docFixture,
        { ...docFixture, id: "doc-2", name: "lease.pdf", mimeType: "application/pdf", approved: false, approvalMessage: "Pending" },
      ]);
      return () => {};
    });
    mocks.listBrowserDocuments.mockResolvedValue([docFixture]);
    mocks.subscribeSocial.mockImplementation(async (_uid, cb) => {
      (cb as (v: { friends: Friend[] }) => void)({ friends: [{ friendshipId: "f1", friendUid: "friend-1", friendUsername: "sam" }] });
      return () => {};
    });
  });

  afterEach(() => {
    cleanup();
  });

  it("retries the same staff draft after accepting a changed owner key", async () => {
    mocks.identity = { uid: "staff-1", username: "staff", role: "STAFF" };
    const plan = makePlan();
    pinKey("staff-1", plan.ownerUid, { keyId: "old", epoch: 1, publicKey: "old" });
    mocks.saveField.mockImplementationOnce(async () => {
      pinKey("staff-1", plan.ownerUid, { keyId: "new", epoch: 1, publicKey: "new" });
      throw new Error("Owner key changed");
    });
    renderWithSession(<SafetyPlanEditor plan={plan} onChange={vi.fn()} />);
    const input = await screen.findByLabelText("primary documents step");
    fireEvent.change(input, { target: { value: "Updated passport" } });
    const accept = await screen.findByRole("button", { name: "Accept new key" }, { timeout: 2500 });
    expect(mocks.saveField).toHaveBeenCalledTimes(1);
    fireEvent.click(accept);
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(2), { timeout: 2500 });
    expect(mocks.saveField.mock.calls[1]).toEqual(mocks.saveField.mock.calls[0]);
    expect(mocks.saveField.mock.calls[1][2]).toContain("Updated passport");
  });

  it("drives SafetyPlanPage editing, attachments, consultation, sharing, conflicts, and SAFE_CONTACT view", async () => {
    const setPage = vi.fn();
    const setRequestedConversation = vi.fn();
    const profile = { ...emptyProfile("user_one", "USER"), affectedNames: "Child One" };

    const quickExit = vi.fn();
    renderWithSession(<SafetyPlan />, { profile, setPage, setRequestedConversation, quickExit });
    await waitFor(() => expect(screen.getByRole("button", { name: "Important documents step 1: Passport" })).toBeTruthy());

    // Tab switching & jump links.
    const primaryTab = screen.getByRole("tab", { name: "Primary plan" });
    fireEvent.keyDown(primaryTab, { key: "ArrowRight" });
    expect(screen.getByRole("tab", { name: "Backup plan" }).getAttribute("aria-selected")).toBe("true");
    fireEvent.click(primaryTab);
    fireEvent.click(screen.getByRole("button", { name: "Quick-grab" }));
    expect(screen.getByRole("button", { name: "Quick-grab" }).getAttribute("aria-current")).toBe("true");
    expect(screen.getByRole("progressbar", { name: "Plan progress" })).toBeTruthy();

    // A linked trusted contact cannot be opened for editing.
    expect(screen.queryByRole("button", { name: /^Quick-grab essentials step 1/ })).toBeNull();

    // Open a question; Cancel discards the typing.
    const openStep = () => fireEvent.click(screen.getByRole("button", { name: /^Important documents step 1:/ }));
    openStep();
    fireEvent.change(screen.getByLabelText("Your answer"), { target: { value: "Thrown away" } });
    fireEvent.click(screen.getByRole("button", { name: "Cancel", hidden: true }));
    expect(screen.queryByLabelText("Your answer")).toBeNull();
    expect(mocks.saveField).not.toHaveBeenCalled();

    // Save writes the answer in the same stored format, then closes the sheet.
    openStep();
    fireEvent.change(screen.getByLabelText("Your answer"), { target: { value: "Passport & birth certificate" } });
    fireEvent.click(screen.getByRole("button", { name: "Save", hidden: true }));
    await waitFor(() => expect(screen.queryByLabelText("Your answer")).toBeNull());
    expect(mocks.saveField).toHaveBeenCalledTimes(1);
    expect(mocks.saveField.mock.calls[0].slice(1)).toEqual([
      "primary_documents",
      writeSafetyChecklist([{ id: "step-1", text: "Passport & birth certificate", checked: false, attachmentIds: ["doc-1"] }]),
      1,
      makePlan().fields.primary_documents.value,
    ]);

    fireEvent.click(screen.getByLabelText(/Passport & birth certificate, unchecked/i));
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(2));

    // Open document preview in SafeMediaViewer, attach another saved doc, upload new file, remove attachment.
    fireEvent.click(screen.getByRole("button", { name: "id-scan.jpg" }));
    await waitFor(() => expect(screen.getByAltText("id-scan.jpg")).toBeTruthy());
    fireEvent.click(await screen.findByRole("button", { name: "Close dialog" }));

    openStep();
    fireEvent.click(screen.getAllByRole("button", { name: "Quick Exit", hidden: true })[0]);
    expect(quickExit).toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("Attach a saved document to step 1"), { target: { value: "doc-2" } });
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(3));

    const uploadInput = screen.getByLabelText("Upload a document for step 1") as HTMLInputElement;
    const file = new File(["pdf"], "extra.pdf", { type: "application/pdf" });
    Object.defineProperty(uploadInput, "files", { configurable: true, value: [file] });
    fireEvent.change(uploadInput);
    await waitFor(() => expect(mocks.uploadBrowserDocument).toHaveBeenCalled());
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(4));

    fireEvent.click(screen.getByLabelText("Remove attachment id-scan.jpg"));
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(5));
    fireEvent.click(screen.getByRole("button", { name: "Close dialog", hidden: true }));

    // Add & remove step. A new step is only stored once it is saved.
    fireEvent.click(screen.getAllByRole("button", { name: "Add step" })[0]);
    expect((screen.getByRole("button", { name: "Save", hidden: true }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText("Your answer"), { target: { value: "Spare keys" } });
    fireEvent.click(screen.getByRole("button", { name: "Save", hidden: true }));
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(6));
    openStep();
    fireEvent.click(screen.getByRole("button", { name: "Remove step", hidden: true }));
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(7));
    await waitFor(() => expect(screen.queryByLabelText("Your answer")).toBeNull());

    // Share with safe contacts (toggle checkbox + save) & consultation ticket button.
    fireEvent.click(screen.getByLabelText("sam"));
    fireEvent.click(screen.getByLabelText("sam"));
    mocks.sharePlanWithContacts.mockResolvedValueOnce(makePlan());
    fireEvent.click(screen.getByRole("button", { name: "Save sharing" }));
    await waitFor(() => expect(mocks.sharePlanWithContacts).toHaveBeenCalled());

    mocks.consultation.mockResolvedValueOnce({
      ...makePlan(),
      consultationRequested: true,
      consultationConversationId: "ticket-9",
    });
    fireEvent.click(screen.getByRole("button", { name: "Request consultation" }));
    await waitFor(() => expect(setPage).toHaveBeenCalledWith("Messages"));
    const openTicketBtn = screen.queryByRole("button", { name: "Open consultation ticket" });
    if (openTicketBtn) fireEvent.click(openTicketBtn);

    // Local conflict modal: toggle "Your change" and resolve via saveField.
    mocks.saveField.mockResolvedValueOnce({
      plan: makePlan(),
      conflicts: ["primary_documents"],
      conflictValues: { primary_documents: writeSafetyChecklist([{ id: "step-1", text: "My local draft", checked: false }]) },
    });
    openStep();
    fireEvent.change(screen.getByLabelText("Your answer"), { target: { value: "My local draft" } });
    fireEvent.click(screen.getByRole("button", { name: "Save", hidden: true }));
    await waitFor(() => expect(screen.getByText("Conflicts")).toBeTruthy());
    fireEvent.click(screen.getByLabelText(/Your change/i));
    fireEvent.click(screen.getByRole("button", { name: "Keep my change", hidden: true }));
    await waitFor(() => expect(screen.queryByText("Conflicts")).toBeNull());

    // Conflict resolution modal.
    const conflictPlan: Plan = {
      ...makePlan(),
      pendingConflicts: {
        primary_grab: {
          value: writeSafetyChecklist([{ id: "c1", text: "Server item", checked: false }]),
          mutationId: "m1",
          updatedAt: 999,
        } as unknown as NonNullable<Plan["pendingConflicts"]>[string],
      },
    };
    mocks.loadPlan.mockResolvedValueOnce(conflictPlan);
    mocks.observePlan.mockResolvedValueOnce(() => {});
    mocks.resolvePlanConflict.mockResolvedValueOnce(makePlan());
    cleanup();
    renderWithSession(<SafetyPlan />, { profile });
    await waitFor(() => expect(screen.getByText("Conflicts")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: /Use incoming change/i, hidden: true }));
    await waitFor(() => expect(mocks.resolvePlanConflict).toHaveBeenCalled());

    // SAFE_CONTACT read-only view across shared plans.
    cleanup();
    mocks.identity = { uid: "friend-1", username: "sam", role: "SAFE_CONTACT" };
    mocks.sharedPlans.mockResolvedValueOnce([
      { ownerUid: "uid-1", ownerName: "Alex" },
      { ownerUid: "uid-2", ownerName: "Jamie" },
    ] as unknown as never[]);
    mocks.loadPlan.mockResolvedValue(makePlan());
    renderWithSession(<SafetyPlan />, { profile: emptyProfile("friend-1", "SAFE_CONTACT") });
    await waitFor(() => expect(screen.getByText(/Alex’s safety plan/i)).toBeTruthy());
    fireEvent.change(screen.getByLabelText("Choose a shared plan"), { target: { value: "uid-2" } });

    // Error observer, loadPlan rejection, and local-mode empty state.
    cleanup();
    mocks.sharedPlans.mockResolvedValueOnce([{ ownerUid: "uid-1", ownerName: "Alex" }] as unknown as never[]);
    mocks.observePlan.mockImplementationOnce(async (_uid, _cb, onErr) => {
      (onErr as (e: Error) => void)(new Error("Stream interrupted"));
      return () => {};
    });
    renderWithSession(<SafetyPlan />, { profile: emptyProfile("friend-1", "SAFE_CONTACT") });
    await waitFor(() => expect(screen.getByText("Stream interrupted")).toBeTruthy());

    cleanup();
    mocks.sharedPlans.mockResolvedValueOnce([{ ownerUid: "uid-1", ownerName: "Alex" }] as unknown as never[]);
    mocks.loadPlan.mockRejectedValueOnce(new Error("Plan blocked"));
    renderWithSession(<SafetyPlan />, { profile: emptyProfile("friend-1", "SAFE_CONTACT") });
    await waitFor(() => expect(screen.getByText("Plan blocked")).toBeTruthy());

    cleanup();
    mocks.cloudMode = false;
    renderWithSession(<SafetyPlan />, { profile });
    expect(screen.getByText("Safety plans use your shared account.")).toBeTruthy();
  });

  it("drives StaffHelpPage, LocationPage, and DocumentsPage", async () => {
    const setPage = vi.fn();
    const setRequestedConversation = vi.fn();

    // StaffHelpPage: request & cancel & open ticket.
    mocks.subscribeConversations.mockImplementation(async (_uid, cb) => {
      (cb as (convs: unknown[]) => void)([]);
      return () => {};
    });
    mocks.callableMock
      .mockResolvedValueOnce({ data: { ticket: { requested: true, conversationId: "t-1", ticketNumber: 42 } } })
      .mockResolvedValueOnce({ data: { ticket: { requested: false } } });

    renderWithSession(<StaffHelpPage />, { setPage, setRequestedConversation });
    fireEvent.click(screen.getByRole("button", { name: "Request help from staff" }));
    await waitFor(() => expect(screen.getByRole("heading", { name: /Support Ticket #42/i })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: /Support Ticket #42/i }));
    expect(setRequestedConversation).toHaveBeenCalledWith({ id: "t-1", uid: "uid-1" });
    expect(setPage).toHaveBeenCalledWith("Messages");
    fireEvent.click(screen.getByRole("button", { name: "Cancel request" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Request help from staff" })).toBeTruthy());

    // LocationPage: geolocation success & error branches.
    cleanup();
    const getCurrentPosition = vi
      .fn()
      .mockImplementationOnce((ok: (p: { coords: { latitude: number; longitude: number; accuracy: number } }) => void) =>
        ok({ coords: { latitude: 53.5461, longitude: -113.4938, accuracy: 12 } }),
      )
      .mockImplementationOnce((_ok: unknown, err: () => void) => err());
    Object.defineProperty(navigator, "geolocation", {
      configurable: true,
      value: { getCurrentPosition },
    });
    renderWithSession(
      <WalkthroughActionContext.Provider value={{ stepId: "location_map_view", action: null }}>
        <LocationPage />
      </WalkthroughActionContext.Provider>,
    );
    fireEvent.click(screen.getByRole("button", { name: "Update location" }));
    expect(getCurrentPosition).not.toHaveBeenCalled();
    cleanup();
    renderWithSession(<LocationPage />);
    await waitFor(() => expect(screen.getByText(/Accuracy about 12 m/i)).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Update location" }));
    await waitFor(() => expect(screen.getByRole("alert")).toBeTruthy());

    // DocumentsPage: list, upload, toggle evidence, open preview, refresh error.
    cleanup();
    renderWithSession(<DocumentsPage />);
    await waitFor(() => expect(screen.getByRole("heading", { name: "id-scan.jpg" })).toBeTruthy());
    fireEvent.click(screen.getAllByLabelText("Evidence")[0]);
    await waitFor(() => expect(mocks.setBrowserDocumentEvidence).toHaveBeenCalledWith("doc-1", true));

    fireEvent.click(screen.getByRole("button", { name: "More options for id-scan.jpg" }));
    fireEvent.click(screen.getByRole("button", { name: "Open document" }));
    await waitFor(() => expect(screen.getByAltText("id-scan.jpg")).toBeTruthy());
    fireEvent.click(await screen.findByRole("button", { name: "Close dialog" }));

    const docUploadInput = document.querySelector('input[type="file"]') as HTMLInputElement;
    const imgFile = new File(["img"], "snap.png", { type: "image/png" });
    Object.defineProperty(docUploadInput, "files", { configurable: true, value: [imgFile] });
    fireEvent.change(docUploadInput);
    await waitFor(() => expect(mocks.uploadBrowserDocument).toHaveBeenCalled());

    mocks.listBrowserDocuments.mockRejectedValueOnce(new Error("Sync down"));
    fireEvent.click(screen.getByRole("button", { name: "Refresh" }));
    await waitFor(() => expect(screen.getByText("Sync down")).toBeTruthy());
  });

  const deferred = <T,>() => {
    let resolve!: (value: T) => void;
    const promise = new Promise<T>((done) => { resolve = done; });
    return { promise, resolve };
  };
  const twoSections = () => {
    const plan = makePlan();
    plan.fields.primary_destination = {
      value: writeSafetyChecklist([{ id: "d1", text: "Aunt's house", checked: false }]),
      revision: 4,
    } as Plan["fields"][string];
    return plan;
  };
  const openQuestion = async (name: RegExp) =>
    fireEvent.click(await screen.findByRole("button", { name }));
  const type = (value: string) => fireEvent.change(screen.getByLabelText("Your answer"), { target: { value } });
  const answer = () => (screen.getByLabelText("Your answer") as HTMLTextAreaElement).value;
  const press = (name: string) => fireEvent.click(screen.getByRole("button", { name, hidden: true }));
  const saveButton = () => screen.getByRole("button", { name: "Save", hidden: true }) as HTMLButtonElement;
  const upload = () => {
    const input = screen.getByLabelText("Upload a document for step 1") as HTMLInputElement;
    Object.defineProperty(input, "files", { configurable: true, value: [new File(["p"], "extra.pdf")] });
    fireEvent.change(input);
  };
  // Serves a plan and returns a way to deliver a later change made by someone else.
  const livePlan = (plan: Plan) => {
    let push: (next: Plan) => void = () => {};
    mocks.loadPlan.mockResolvedValue(plan);
    mocks.observePlan.mockImplementation(async (_uid, cb) => {
      push = cb as (next: Plan) => void;
      return () => {};
    });
    return async (next: Plan) => {
      await waitFor(() => expect(mocks.observePlan).toHaveBeenCalled());
      act(() => push(next));
    };
  };
  const staffChange = (plan: Plan): Plan => ({
    ...plan,
    fields: { ...plan.fields, primary_documents: {
      value: writeSafetyChecklist([{ id: "step-1", text: "Passport in the blue bag", checked: false, attachmentIds: ["doc-1"] }]),
      revision: 2,
    } as Plan["fields"][string] },
  });

  it("does not let a finished upload write documents over the section opened afterwards", async () => {
    livePlan(twoSections());
    const uploading = deferred<string>();
    mocks.uploadBrowserDocument.mockReturnValueOnce(uploading.promise);
    renderWithSession(<SafetyPlan />);
    await openQuestion(/^Important documents step 1:/);
    upload();
    press("Cancel");
    await openQuestion(/^Safe destination step 1:/);
    type("Cousin's flat");
    await act(async () => uploading.resolve("doc-new"));
    await waitFor(() => expect(saveButton().disabled).toBe(false));
    expect(answer()).toBe("Cousin's flat");
    press("Save");
    await waitFor(() => expect(mocks.saveField).toHaveBeenCalledTimes(2));
    expect(mocks.saveField.mock.calls[1].slice(1)).toEqual([
      "primary_destination",
      writeSafetyChecklist([{ id: "d1", text: "Cousin's flat", checked: false }]),
      4,
      twoSections().fields.primary_destination.value,
    ]);
  });

  it("leaves Quick Exit usable in the sheet while a save is running", async () => {
    livePlan(makePlan());
    const quickExit = vi.fn();
    renderWithSession(<SafetyPlan />, { profile: emptyProfile("user_one", "USER"), quickExit, busy: true });
    await openQuestion(/^Important documents step 1:/);
    expect(saveButton().disabled).toBe(true);
    const exit = screen.getAllByRole("button", { name: "Quick Exit", hidden: true })[0] as HTMLButtonElement;
    expect(exit.disabled).toBe(false);
    fireEvent.click(exit);
    expect(quickExit).toHaveBeenCalled();
  });

  it("keeps a newer sheet open when an earlier save finishes", async () => {
    livePlan(twoSections());
    const saving = deferred<{ plan: Plan; conflicts: string[] }>();
    mocks.saveField.mockReturnValueOnce(saving.promise);
    renderWithSession(<SafetyPlan />);
    await openQuestion(/^Important documents step 1:/);
    type("Passport and keys");
    press("Save");
    press("Cancel");
    await openQuestion(/^Safe destination step 1:/);
    type("Still typing");
    await act(async () => saving.resolve({ plan: twoSections(), conflicts: [] }));
    expect(answer()).toBe("Still typing");
  });

  it("asks before replacing a staff edit made to the step, even after attaching a file", async () => {
    const push = livePlan(makePlan());
    mocks.saveField.mockImplementationOnce(async () => ({ plan: staffChange(makePlan()), conflicts: [] }));
    renderWithSession(<SafetyPlan />);
    await openQuestion(/^Important documents step 1:/);
    type("My own wording");
    await push(staffChange(makePlan()));
    fireEvent.change(screen.getByLabelText("Attach a saved document to step 1"), { target: { value: "doc-2" } });
    await waitFor(() => expect(saveButton().disabled).toBe(false));
    press("Save");
    expect(screen.getByText("Conflicts")).toBeTruthy();
    expect(screen.getByText(/My own wording/)).toBeTruthy();
    expect(mocks.saveField).toHaveBeenCalledTimes(1);
  });

  it("keeps the typed answer when attaching a file conflicts", async () => {
    livePlan(makePlan());
    mocks.saveField.mockResolvedValueOnce({ plan: staffChange(makePlan()), conflicts: ["primary_documents"] });
    renderWithSession(<SafetyPlan />);
    await openQuestion(/^Important documents step 1:/);
    type("My own wording");
    fireEvent.change(screen.getByLabelText("Attach a saved document to step 1"), { target: { value: "doc-2" } });
    await waitFor(() => expect(screen.getByText("Conflicts")).toBeTruthy());
    press("Use incoming change");
    await waitFor(() => expect(screen.queryByText("Conflicts")).toBeNull());
    expect(answer()).toBe("My own wording");
  });

  it("lists who opened the plan with the section, the time and the reason", async () => {
    livePlan(makePlan());
    const entry = (id: string, change: Partial<PlanAccessEntry>): PlanAccessEntry => ({
      id, name: "sam_staff", role: "STAFF", action: "READ", sections: ["primary_travel"], reason: "", at: 1000, ...change,
    });
    mocks.loadPlanAccess.mockResolvedValueOnce([
      entry("4", { name: "ada_admin", role: "ADMIN", action: "EMERGENCY_READ", reason: "Checking the safe place" }),
      entry("3", { action: "EDIT" }), entry("2", { action: "EDIT" }), entry("1", { sections: ["all"] }),
    ]);
    renderWithSession(<SafetyPlan />);
    fireEvent.click(await screen.findByRole("button", { name: "See who opened this plan" }));
    await screen.findByText("ada_admin");
    expect(screen.getByText("Reason: Checking the safe place")).toBeTruthy();
    expect(screen.getByText("Changed: Transportation (primary plan) (2 times)")).toBeTruthy();
    expect(screen.getByText("Opened: Whole plan")).toBeTruthy();
    mocks.loadPlanAccess.mockRejectedValueOnce(new Error("offline"));
    press("Close dialog");
    press("See who opened this plan");
    expect(await screen.findByText("Unable to load the list. Check your connection.")).toBeTruthy();
  });

  it.each([
    ["owner", <SafetyPlan key="owner" />],
    ["staff", <SafetyPlanEditor key="staff" plan={makePlan()} onChange={() => {}} />],
  ])("revokes a document that finishes opening after the %s page closed", async (_name, page) => {
    livePlan(makePlan());
    const opening = deferred<string>();
    mocks.openBrowserDocument.mockReturnValueOnce(opening.promise);
    const revoke = vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
    const view = renderWithSession(page);
    fireEvent.click(await screen.findByRole("button", { name: "id-scan.jpg" }));
    view.unmount();
    await act(async () => opening.resolve("blob:late"));
    expect(revoke).toHaveBeenCalledWith("blob:late");
    revoke.mockRestore();
  });

  it("switches hotlines between the home province and all of Canada, and filters with chips", () => {
    const profile = emptyProfile("user_one", "USER");
    renderWithSession(<HotlinesPage />, { profile: { ...profile, address: { ...profile.address, province: "Alberta" } } });
    const pressed = (name: string) => screen.getByRole("button", { name }).getAttribute("aria-pressed");
    const shown = () => Number(screen.getByRole("status").textContent?.match(/Showing (\d+)/)?.[1]);
    expect(pressed("Alberta")).toBe("true");
    const local = shown();
    fireEvent.click(screen.getByRole("button", { name: "All Canada" }));
    expect(pressed("All Canada")).toBe("true");
    expect(shown()).toBeGreaterThan(local);
    const all = shown();
    fireEvent.click(screen.getByRole("button", { name: "Shelters" }));
    expect(pressed("Shelters")).toBe("true");
    expect(pressed("All")).toBe("false");
    expect(shown()).toBeLessThan(all);
    expect(screen.getAllByRole("link", { name: /^Call / })).toHaveLength(shown());
  });
});
