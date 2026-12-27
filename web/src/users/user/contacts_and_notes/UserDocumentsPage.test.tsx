// @vitest-environment happy-dom
import { cleanup, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { BrowserDocument } from "../../../services/MediaService";
import type { Friend } from "../../../services/MessagingService";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  documents: [] as BrowserDocument[],
  friends: [] as Friend[],
  cloud: true,
  open: vi.fn(async (..._args: unknown[]) => "blob:file"),
  share: vi.fn(async (..._args: unknown[]): Promise<string[] | null> => ["uid-1", "alex", "staff"]),
  upload: vi.fn(async (..._args: unknown[]) => "new"),
}));

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});
vi.mock("../../../services/AccountService", () => ({
  accounts: { identity: { uid: "uid-1", username: "user_one", role: "USER" } },
  get cloudMode() {
    return mocks.cloud;
  },
}));
vi.mock("../../../services/MediaService", () => ({
  listBrowserDocuments: async () => mocks.documents,
  observeBrowserDocuments: async (_identity: unknown, update: (value: BrowserDocument[]) => void) => {
    update(mocks.documents);
    return () => {};
  },
  openBrowserDocument: (...args: unknown[]) => mocks.open(...args),
  shareBrowserDocument: (...args: unknown[]) => mocks.share(...args),
  setBrowserDocumentEvidence: async () => {},
  uploadBrowserDocument: (...args: unknown[]) => mocks.upload(...args),
}));
vi.mock("../../../services/MessagingService", () => ({
  subscribeSocial: async (_uid: string, update: (value: { friends: Friend[] }) => void) => {
    update({ friends: mocks.friends });
    return () => {};
  },
}));
vi.mock("../../../components/BlurredDocumentPreview", () => ({ BlurredDocumentPreview: () => <span /> }));

import { DocumentsPage, isEmergencyReport } from "./UserDocumentsPage";

const file = (id: string, name: string, mimeType: string, values: Partial<BrowserDocument> = {}): BrowserDocument => ({
  id, name, mimeType, ownerUid: "uid-1", createdAt: 1000, approved: true, approvalMessage: "",
  ciphertextSize: 1, ciphertextSha256: "", evidence: false, allowedUsers: ["uid-1"], ...values,
});

beforeEach(() => {
  installDomMocks();
  vi.clearAllMocks();
  mocks.friends = [];
  mocks.cloud = true;
  mocks.documents = [
    file("photo", "door.jpg", "image/jpeg"),
    file("video", "clip.mp4", "video/mp4"),
    file("pdf", "lease.pdf", "application/pdf", { ownerUid: "someone-else" }),
  ];
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

it("filters files and offers one way to add a file", async () => {
  renderWithSession(<DocumentsPage />);
  await screen.findByRole("heading", { name: "door.jpg" });
  expect(document.querySelectorAll('input[type="file"]')).toHaveLength(1);
  const names = () => screen.queryAllByRole("heading", { level: 3 }).map((item) => item.textContent);
  fireEvent.click(screen.getByRole("button", { name: "Photos" }));
  expect(names()).toEqual(["door.jpg"]);
  fireEvent.click(screen.getByRole("button", { name: "Videos" }));
  expect(names()).toEqual(["clip.mp4"]);
  fireEvent.click(screen.getByRole("button", { name: "Files" }));
  expect(names()).toEqual(["lease.pdf"]);
  // A file that belongs to someone else cannot be passed on or copied out.
  fireEvent.click(screen.getByRole("button", { name: "More options for lease.pdf" }));
  expect(screen.getByRole("button", { name: "Open document" })).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Share lease.pdf" })).toBeNull();
  expect(screen.queryByRole("button", { name: "Save lease.pdf" })).toBeNull();
  const input = screen.getByLabelText("Add a file");
  Object.defineProperty(input, "files", { configurable: true, value: [new File(["x"], "x.png")] });
  fireEvent.change(input);
  await waitFor(() => expect(mocks.upload).toHaveBeenCalledOnce());
});

it("tells a browser-only account that files need an online account", () => {
  mocks.cloud = false;
  renderWithSession(<DocumentsPage />);
  expect(screen.getByText("Files need an online account")).toBeTruthy();
  expect((screen.getByLabelText("Add a file") as HTMLInputElement).disabled).toBe(true);
  expect(screen.queryByRole("alert")).toBeNull();
});

// The less used actions sit behind a file's three dots.
async function chooseFromMenu(file: string, action: string) {
  fireEvent.click(await screen.findByRole("button", { name: `More options for ${file}` }));
  fireEvent.click(screen.getByRole("button", { name: action }));
}

it("explains what to do when there is no friend to share with", async () => {
  const setPage = vi.fn();
  renderWithSession(<DocumentsPage />, { setPage });
  await chooseFromMenu("door.jpg", "Share door.jpg");
  expect(await screen.findByText(/You need a friend before you can share/)).toBeTruthy();
  expect(screen.queryByRole("button", { name: "Share" })).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Add a friend" }));
  expect(setPage).toHaveBeenCalledWith("Messages");
});

it("shares with a chosen friend and takes access back from an unchecked one", async () => {
  mocks.friends = [
    { friendshipId: "1", friendUid: "alex", friendUsername: "alex_safe" },
    { friendshipId: "2", friendUid: "maya", friendUsername: "maya_friend" },
  ];
  mocks.documents = [file("photo", "door.jpg", "image/jpeg", { allowedUsers: ["uid-1", "maya", "staff"] })];
  renderWithSession(<DocumentsPage />);
  await chooseFromMenu("door.jpg", "Share door.jpg");
  const share = await screen.findByRole("button", { name: "Share" });
  expect((share as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByLabelText("alex_safe"));
  fireEvent.click(screen.getByLabelText("maya_friend"));
  fireEvent.click(share);
  await waitFor(() => expect(mocks.share).toHaveBeenCalledWith(
    "photo", expect.objectContaining({ uid: "uid-1" }), [{ uid: "alex", username: "alex_safe" }], ["maya"],
  ));
  expect(await screen.findByText("File shared.")).toBeTruthy();
});

it.each([
  [["uid-1", "maya"], "maya_friend can still open this file through your safety plan."],
  [["uid-1", "staff"], "Your friends can no longer open this file. 1 other person still can."],
  [["uid-1"], "This file is no longer shared."],
  [null, "Sharing was updated."],
])("reports who can still open a file after sharing stops: %j", async (allowed, message) => {
  mocks.friends = [{ friendshipId: "2", friendUid: "maya", friendUsername: "maya_friend" }];
  mocks.documents = [file("photo", "door.jpg", "image/jpeg", { allowedUsers: ["uid-1", "maya"] })];
  mocks.share.mockResolvedValueOnce(allowed);
  renderWithSession(<DocumentsPage />);
  await chooseFromMenu("door.jpg", "Share door.jpg");
  fireEvent.click(await screen.findByLabelText("maya_friend"));
  fireEvent.click(screen.getByRole("button", { name: "Stop sharing" }));
  expect(await screen.findByText(message)).toBeTruthy();
});

it("revokes a saved copy as soon as the page closes", async () => {
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
  const revoke = vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
  renderWithSession(<DocumentsPage />);
  await chooseFromMenu("door.jpg", "Save door.jpg");
  fireEvent.click(screen.getByRole("button", { name: "Save copy" }));
  await screen.findByText(/browser’s downloads/);
  expect(revoke).not.toHaveBeenCalled();
  cleanup();
  expect(revoke).toHaveBeenCalledExactlyOnceWith("blob:file");
});

it("warns before saving a copy, then downloads it under its own name", async () => {
  const saved: string[] = [];
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
    saved.push(`${this.getAttribute("href")} ${this.download}`);
  });
  renderWithSession(<DocumentsPage />);
  await chooseFromMenu("door.jpg", "Save door.jpg");
  expect(screen.getByText(/outside your private area/)).toBeTruthy();
  expect(mocks.open).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Save copy" }));
  await waitFor(() => expect(saved).toEqual(["blob:file door.jpg"]));
});

it("drops the decrypted copy if the page closes while it is opening", async () => {
  let finish = (_url: string) => {};
  mocks.open.mockImplementationOnce(() => new Promise<string>((resolve) => { finish = resolve; }));
  const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
  const revoke = vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
  renderWithSession(<DocumentsPage />);
  await chooseFromMenu("door.jpg", "Save door.jpg");
  fireEvent.click(screen.getByRole("button", { name: "Save copy" }));
  await waitFor(() => expect(mocks.open).toHaveBeenCalled());
  cleanup();
  finish("blob:late");
  await waitFor(() => expect(revoke).toHaveBeenCalledWith("blob:late"));
  expect(click).not.toHaveBeenCalled();
});

it.each([
  ["emergency-report-123.pdf", "application/pdf", true],
  ["emergency-report-2026-04-01.pdf", undefined, true],
  ["EMERGENCY-REPORT-99.PDF", "application/pdf", true],
  ["Emergency-Report-Mixed.Pdf", undefined, true],
  ["lease.pdf", "application/pdf", false],
  ["emergency-report.pdf", "application/pdf", false],
  ["copy-emergency-report-1.pdf", "application/pdf", false],
  ["door.jpg", "image/jpeg", false],
  ["emergency-report-123.jpg", "image/jpeg", false],
  ["emergency-report-123.png", "image/png", false],
  ["emergency-report-123.pdf", "image/jpeg", false],
])("classifies emergency report PDFs accurately: %s (%s) -> %s", (name, mimeType, expected) => {
  expect(isEmergencyReport(name, mimeType)).toBe(expected);
});

it("shows a red Emergency PDF label and date-time instead of the Evidence tick box on emergency cards", async () => {
  const previousLang = document.documentElement.lang;
  document.documentElement.lang = "en";
  try {
    const timestamp = Date.UTC(2026, 3, 15, 14, 30);
    const expectedTime = new Date(timestamp).toLocaleString("en", {
      dateStyle: "medium",
      timeStyle: "short",
    });
    mocks.documents = [
      file("emg-own", "emergency-report-2026.pdf", "application/pdf", {
        ownerUid: "uid-1",
        createdAt: timestamp,
        evidence: true,
      }),
      file("emg-shared", "EMERGENCY-REPORT-SHARED.PDF", "application/pdf", {
        ownerUid: "someone-else",
        createdAt: timestamp,
      }),
      file("normal", "door.jpg", "image/jpeg", {
        ownerUid: "uid-1",
        createdAt: timestamp,
      }),
    ];
    renderWithSession(<DocumentsPage />);

    const ownHeading = await screen.findByRole("heading", { name: "emergency-report-2026.pdf" });
    const ownCard = ownHeading.closest("article")!;
    expect(ownCard.classList.contains("is-emergency-pdf")).toBe(true);
    expect(within(ownCard).queryByRole("checkbox")).toBeNull();
    expect(within(ownCard).queryByLabelText("Evidence")).toBeNull();
    const ownLabel = ownCard.querySelector(".file-emergency-label");
    expect(ownLabel?.textContent).toBe("Emergency PDF");
    expect(ownLabel?.querySelector("svg")).not.toBeNull();
    expect(ownCard.querySelector("time")?.textContent).toBe(expectedTime);
    expect(ownCard.querySelector(".file-info")?.textContent).toContain("Emergency PDF");

    const sharedHeading = screen.getByRole("heading", { name: "EMERGENCY-REPORT-SHARED.PDF" });
    const sharedCard = sharedHeading.closest("article")!;
    expect(sharedCard.classList.contains("is-emergency-pdf")).toBe(true);
    expect(within(sharedCard).queryByRole("checkbox")).toBeNull();
    expect(sharedCard.querySelector(".file-emergency-label")?.textContent).toBe("Emergency PDF");
    expect(sharedCard.querySelector(".file-info")?.textContent).toContain("Emergency PDF");
    expect(sharedCard.querySelector(".file-info")?.textContent).toContain("Shared with you");
    expect(sharedCard.querySelector("time")?.textContent).toBe(expectedTime);

    const normalHeading = screen.getByRole("heading", { name: "door.jpg" });
    const normalCard = normalHeading.closest("article")!;
    expect(normalCard.classList.contains("is-emergency-pdf")).toBe(false);
    expect(normalCard.querySelector(".file-emergency-label")).toBeNull();
    expect(within(normalCard).getByLabelText("Evidence")).toBeTruthy();
    expect(within(normalCard).getByRole("checkbox")).toBeTruthy();
  } finally {
    document.documentElement.lang = previousLang;
  }
});
