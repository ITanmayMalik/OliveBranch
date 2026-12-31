// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createMockSession, installDomMocks } from "../test-utils/domTestHarness";
import { emptyProfile } from "../domain/DomainModels";
import { SessionContext, type SessionValue } from "../session/SessionContext";

const mockGetCached = vi.fn();
const mockLoadPreview = vi.fn();
const mockLoadPreviewById = vi.fn();
let mockCurrentSession!: SessionValue;

vi.mock("../services/DocumentPreviewCache", () => ({
  getCachedDocumentPreview: (...args: unknown[]) => mockGetCached(...args),
  loadDocumentPreview: (...args: unknown[]) => mockLoadPreview(...args),
  loadDocumentPreviewById: (...args: unknown[]) => mockLoadPreviewById(...args),
}));

// One shared context survives module resets, so dialogs read the session as they do in the real app.
vi.mock("../session/SessionContext", async (original) => ({ ...await original<typeof import("../session/SessionContext")>() }));
vi.mock("../session/SessionProvider", async () => {
  const { SessionContext } = await import("../session/SessionContext");
  return {
    SessionProvider: ({ children }: { children: React.ReactNode }) => (
      <SessionContext.Provider value={mockCurrentSession}>
        <div data-testid="session-provider">{children}</div>
      </SessionContext.Provider>
    ),
    useSession: () => mockCurrentSession,
  };
});

vi.mock("../public/PublicCoverPage", () => ({
  default: ({ onPrivateEntry }: { onPrivateEntry: () => void }) => (
    <button type="button" onClick={onPrivateEntry}>PublicCoverMock</button>
  ),
}));
vi.mock("../public/AppDownloadInstructions", () => ({
  default: () => <div>DownloadMock</div>,
}));
vi.mock("../users/shared/auth/AccountEntryPage", () => ({
  AuthPage: ({ organizationOnly }: { organizationOnly?: boolean }) => <div>{organizationOnly ? "OrgAuthMock" : "AuthMock"}</div>,
  Setup: () => <div>SetupMock</div>,
}));
vi.mock("../users/shared/auth/BrowserPinGate", () => ({ default: () => <div>PinGateMock</div> }));
vi.mock("../users/shared/auth/AppLockPages", () => ({ AppLockPage: () => <div>AppLockMock</div>, AppLockSetup: () => <div>AppLockSetupMock</div> }));
vi.mock("../users/shared/safe_app/SafeAppLayout", () => ({ default: () => <div>SafeAppMock</div> }));
vi.mock("../users/shared/AccountDevices", () => ({ NewDeviceWarning: () => null }));
vi.mock("../users/admin/AdminDashboardPage", () => ({ default: () => <div>AdminPortalMock</div> }));
vi.mock("../users/staff/StaffDashboardPage", () => ({ default: () => <div>StaffPortalMock</div> }));

import { BirthdayField } from "./BirthdayField";
import { Branch, Button, Empty, External, Field, Form, Forward, Logo, Modal, StepProgress } from "./SharedComponents";
import { BlurredDocumentPreview, NoteAttachmentPreviewGrid } from "./BlurredDocumentPreview";

describe("Shared components and main.tsx entrypoint", () => {
  beforeEach(() => {
    installDomMocks();
    mockCurrentSession = createMockSession();
    vi.clearAllMocks();
    mockGetCached.mockReturnValue(undefined);
    mockLoadPreview.mockResolvedValue({ kind: "text", text: "Preview snippet" });
    mockLoadPreviewById.mockResolvedValue({
      kind: "image",
      url: "blob:preview-1",
      document: { id: "doc-1", name: "photo.jpg", mimeType: "image/jpeg", approved: true, evidence: true },
    });
  });

  afterEach(() => {
    cleanup();
    document.body.innerHTML = "";
    delete document.documentElement.dataset.olivePublicAds;
    delete document.documentElement.dataset.olivePrivateRedirect;
  });

  describe("BirthdayField", () => {
    const wheel = (name: string) => screen.getByRole("listbox", { name });
    const labels = (name: string) => within(wheel(name)).getAllByRole("option").map((option) => option.textContent);
    const chosen = (name: string) => within(wheel(name)).getByRole("option", { selected: true }).textContent;
    const type = (name: string, keys: string) => [...keys].forEach((key) => fireEvent.keyDown(wheel(name), { key }));
    const dob = () => document.querySelector<HTMLInputElement>('input[name="dob"]')!.value;

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ["Date"] });
      vi.setSystemTime(new Date(2026, 10, 17, 12));
    });
    afterEach(() => { vi.useRealTimers(); });

    it("chooses a date by click, clears it, and shows errors", () => {
      const onChange = vi.fn();
      const { rerender } = render(<BirthdayField defaultValue="1995-04-12" error="" onChange={onChange} />);
      const field = screen.getByRole("button", { name: /1995/i });
      field.focus();
      fireEvent.click(field);
      expect([chosen("Month"), chosen("Day"), chosen("Year")]).toEqual(["April", "12", "1995"]);
      expect(document.activeElement).toBe(wheel("Month"));
      fireEvent.click(screen.getByRole("option", { name: "15" }));
      expect(dob()).toBe("1995-04-12");
      fireEvent.click(screen.getByRole("button", { name: "Done" }));
      expect(dob()).toBe("1995-04-15");
      expect(onChange).toHaveBeenLastCalledWith("1995-04-15");
      expect(document.activeElement).toBe(field);
      fireEvent.click(screen.getByRole("button", { name: /Clear date/i }));
      expect(dob()).toBe("");
      expect(screen.queryByRole("button", { name: /Clear date/i })).toBeNull();

      rerender(<BirthdayField required error="Enter a birthday" shakeTrigger={1} />);
      expect(screen.getByRole("alert").textContent).toBe("Enter a birthday");
      expect(document.querySelector(".birthday-field")!.classList.contains("field-shake")).toBe(true);
    });

    it("starts at an adult year, takes typed dates, and closes without changing", () => {
      render(<BirthdayField required />);
      const open = () => fireEvent.click(screen.getByRole("button", { name: "Choose date of birth" }));
      open();
      expect(chosen("Year")).toBe("2000");
      type("Month", "ma");
      expect(chosen("Month")).toBe("March");
      type("Day", "31");
      type("Year", "1987");
      expect(document.querySelector(".birthday-date")!.textContent).toBe("March 31, 1987");
      fireEvent(screen.getByRole("dialog"), new Event("cancel", { cancelable: true }));
      expect(screen.queryByRole("dialog")).toBeNull();
      expect(dob()).toBe("");
      open();
      type("Month", "12");
      type("Day", "05");
      type("Year", "1960");
      fireEvent.keyDown(wheel("Year"), { key: "Enter" });
      expect(dob()).toBe("1960-12-05");
    });

    it("keeps to real days and the allowed range", () => {
      render(<BirthdayField required defaultValue="2000-02-29" />);
      fireEvent.click(screen.getByRole("button", { name: /2000/ }));
      expect(labels("Day")).toHaveLength(29);
      fireEvent.keyDown(wheel("Year"), { key: "ArrowDown" });
      expect(labels("Day")).toHaveLength(28);
      expect(chosen("Day")).toBe("28");
      fireEvent.keyDown(wheel("Year"), { key: "PageUp" });
      expect(chosen("Year")).toBe("1991");
      fireEvent.keyDown(wheel("Year"), { key: "Home" });
      expect(chosen("Year")).toBe("1927");
      fireEvent.keyDown(wheel("Year"), { key: "End" });
      expect(chosen("Year")).toBe("2026");
      expect(labels("Month").at(-1)).toBe("November");
      type("Month", "dec");
      expect(chosen("Month")).toBe("November");
      expect(labels("Day").at(-1)).toBe("17");
    });
  });

  it("renders FormElements, BrandElements, Modal variants, StepProgress, and Empty", () => {
    const onSubmit = vi.fn();
    const onClose = vi.fn();
    render(
      <div>
        <Branch />
        <Logo small />
        <Forward>Next</Forward>
        <External href="https://example.ca">Guide</External>
        <StepProgress step={1} steps={["One", "Two", "Three"]} />
        <Empty title="Nothing yet" action={<Button onClick={onClose}>Add</Button>}>Details</Empty>
        <Form onSubmit={onSubmit}>
          <Field label="Secret" type="password" hint="Use 8+ chars" />
          <Field label="Email" error="Invalid email" shakeTrigger={1} />
          <Button type="submit">Submit</Button>
        </Form>
        <Modal title="Native modal" onClose={onClose}><p>Body</p></Modal>
        <Modal title="Non modal" nonModal onClose={onClose}><p>Layer</p></Modal>
      </div>,
    );

    fireEvent.click(screen.getByLabelText("Show secret"));
    expect((screen.getByLabelText("Secret") as HTMLInputElement).type).toBe("text");
    fireEvent.click(screen.getByRole("button", { name: "Submit" }));
    expect(onSubmit).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getAllByLabelText("Close dialog")[0]);
    expect(onClose).toHaveBeenCalled();
  });

  it("puts one Quick Exit in every User and Safe contact dialog and leaves Close and Escape alone", () => {
    for (const role of ["USER", "SAFE_CONTACT"] as const) {
      for (const nonModal of [false, true]) {
        const onClose = vi.fn();
        const session = createMockSession({ phase: "safe", profile: { ...emptyProfile("member", role) } });
        const { container, unmount } = render(
          <SessionContext.Provider value={session}>
            <Modal title="Private" nonModal={nonModal} onClose={onClose}><p>Body</p></Modal>
          </SessionContext.Provider>,
        );
        const exit = screen.getByRole("button", { name: "Quick Exit" });
        const close = screen.getByRole("button", { name: "Close dialog" });
        expect(exit.closest(".modal-exit-bar")).toBeTruthy();
        expect(close.compareDocumentPosition(exit) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

        fireEvent.click(close);
        expect(onClose).toHaveBeenCalledTimes(1);
        const dialog = container.querySelector("dialog");
        if (dialog) {
          fireEvent(dialog, new Event("cancel", { cancelable: true }));
          expect(onClose).toHaveBeenCalledTimes(2);
        }
        expect(session.quickExit).not.toHaveBeenCalled();

        onClose.mockClear();
        fireEvent.click(exit);
        expect(session.quickExit).toHaveBeenCalledTimes(1);
        expect(onClose).not.toHaveBeenCalled();
        unmount();
      }
    }
  });

  it("adds no Quick Exit to staff, admin or public dialogs", () => {
    const sessions = [
      createMockSession({ phase: "portal", profile: { ...emptyProfile("staff", "STAFF") } }),
      createMockSession({ phase: "portal", profile: { ...emptyProfile("admin", "ADMIN") } }),
      createMockSession({ phase: "public", profile: null }),
      null,
    ];
    for (const session of sessions) {
      const { unmount } = render(
        <SessionContext.Provider value={session}><Modal title="Other" onClose={vi.fn()}><p>Body</p></Modal></SessionContext.Provider>,
      );
      expect(screen.getByRole("button", { name: "Close dialog" })).toBeTruthy();
      expect(screen.queryByRole("button", { name: "Quick Exit" })).toBeNull();
      unmount();
    }
  });

  it("renders BlurredDocumentPreview and NoteAttachmentPreviewGrid in compact and full modes", async () => {
    const id = { uid: "u1", username: "user_one", role: "USER" as const };
    const onOpen = vi.fn();

    render(
      <div>
        <BlurredDocumentPreview
          identity={id}
          showEvidenceBadge
          document={{
            id: "doc-txt",
            ownerUid: "u1",
            name: "notes.txt",
            mimeType: "text/plain",
            ciphertextSize: 10,
            ciphertextSha256: "a".repeat(64),
            createdAt: 1,
            evidence: true,
            approved: true,
            approvalMessage: "",
          }}
        />
        <NoteAttachmentPreviewGrid attachmentIds={["a1", "a2", "a3", "a4", "a5"]} identity={id} compact />
        <NoteAttachmentPreviewGrid attachmentIds={["doc-1"]} identity={id} onOpen={onOpen} />
      </div>,
    );

    await waitFor(() => expect(screen.getByText("+1")).toBeTruthy());
    await waitFor(() => expect(screen.getByText("photo.jpg")).toBeTruthy());
    fireEvent.click(screen.getByText("photo.jpg").closest("button")!);
    expect(onOpen).toHaveBeenCalledWith("doc-1", expect.objectContaining({ id: "doc-1" }));
  });

  it("mounts main.tsx routes including recovery unlock popup, portals, public cover, and ads fallback", async () => {
    const runMain = async () => {
      document.body.innerHTML = '<div id="root"></div>';
      vi.resetModules();
      await import("../main");
    };

    // Blocking recovery modal when encrypted access is locked.
    mockCurrentSession = createMockSession({
      phase: "safe",
      hasEncryptedAccess: false,
      passwordRecoveryEnrolled: true,
      recoverEncryptedAccess: vi.fn().mockRejectedValueOnce(new Error("Wrong account password")),
    });
    await runMain();
    await waitFor(() => expect(screen.getByText("Unlock encrypted access")).toBeTruthy());
    fireEvent.change(screen.getByLabelText("Account password"), { target: { value: "BadPass1!" } });
    fireEvent.submit(screen.getByRole("button", { name: "Unlock" }).closest("form")!);
    await waitFor(() => expect(screen.getByText("Wrong account password")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Quick Exit" }));
    expect(mockCurrentSession.quickExit).toHaveBeenCalled();

    // Public cover route + private entry trigger.
    mockCurrentSession = createMockSession({ phase: "public", path: "/" });
    await runMain();
    await waitFor(() => expect(screen.getByText("PublicCoverMock")).toBeTruthy());
    fireEvent.click(screen.getByText("PublicCoverMock"));
    expect(mockCurrentSession.perform).toHaveBeenCalled();

    // Public ads document mode + private redirect mode.
    document.documentElement.dataset.olivePublicAds = "true";
    await runMain();
    await waitFor(() => expect(screen.getByText("PublicCoverMock")).toBeTruthy());
    delete document.documentElement.dataset.olivePublicAds;

    document.documentElement.dataset.olivePrivateRedirect = "true";
    await runMain();
    await waitFor(() => expect(screen.getByText("Opening\u2026")).toBeTruthy());
    delete document.documentElement.dataset.olivePrivateRedirect;

    // Account routes across phases.
    for (const [phase, path, text] of [
      ["setup", "/", "SetupMock"],
      ["pin", "/", "PinGateMock"],
      ["public", "/account/sign-in", "AuthMock"],
      ["public", "/get", "DownloadMock"],
    ] as const) {
      mockCurrentSession = createMockSession({
        phase,
        path,
        profile: emptyProfile("user_one", "USER"),
      });
      await runMain();
      await waitFor(() => expect(screen.getByText(text)).toBeTruthy());
    }
  }, 20_000);
});
