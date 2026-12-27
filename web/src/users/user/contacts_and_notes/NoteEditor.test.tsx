// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Entry } from "../../../domain/DomainModels";
import { NoteEditor } from "./NoteEditor";

const session = vi.hoisted(() => ({
  busy: false,
  saveEntry: vi.fn<(entry: Entry) => Promise<void>>(),
  perform: async (work: () => Promise<void>) => {
    try { await work(); } catch { /* The session handles operation errors. */ }
  },
}));

vi.mock("../../../session/SessionProvider", () => ({ useSession: () => session }));
vi.mock("../../../services/AccountService", () => ({ accounts: { identity: null } }));
vi.mock("../../../services/MediaService", () => ({
  listBrowserDocuments: vi.fn(),
  setBrowserDocumentEvidence: vi.fn(),
  uploadBrowserDocument: vi.fn(),
}));
vi.mock("../../../services/DocumentPreviewCache", () => ({
  getCachedDocumentPreview: vi.fn(),
  loadDocumentPreview: vi.fn(),
  loadDocumentPreviewById: vi.fn(),
}));
vi.mock("./IncidentLocationPicker", () => ({ IncidentLocationPicker: () => null }));

const blankEntry: Entry = {
  id: "entry-one", kind: "Note", title: "", body: "", timestamp: 1, updatedAt: 1, pinned: false, edits: [],
};
const incident: Entry = {
  ...blankEntry, kind: "Incident", title: "Afternoon entry", body: "Recorded what happened.",
  incidentDate: "2025-04-12", incidentTime: "15:10", incidentLocation: "Library",
  incidentLatitude: 40, incidentLongitude: -75,
};
const dateButton = () => screen.getByRole("button", { name: /^Date of incident/ });
const timeButton = () => screen.getByRole("button", { name: /^Approx\. time of incident/ });
const saveButton = () => screen.getByRole<HTMLButtonElement>("button", { name: "Save entry" });
const clickSave = async () => { await act(async () => { fireEvent.click(saveButton()); }); };

function openEditor(entry: Entry = blankEntry) {
  const onClose = vi.fn();
  const editor = () => (
    <NoteEditor entry={entry} documents={[]} nonModal={false}
      onDocuments={vi.fn()} onOpenDocument={vi.fn()} onClose={onClose} />
  );
  return { ...render(editor()), editor, onClose };
}

describe("note editor", () => {
  beforeEach(() => {
    session.busy = false;
    session.saveEntry.mockReset().mockResolvedValue(undefined);
  });
  afterEach(cleanup);

  it("refuses a blank checklist, then saves the completed item without its empty trailing row", async () => {
    const { onClose } = openEditor();
    fireEvent.click(screen.getByRole("button", { name: "Checklist" }));
    await clickSave();
    expect(screen.getByRole("alert").textContent).toBe("Write something before saving.");
    expect(session.saveEntry).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.change(screen.getByRole("textbox", { name: "Title (optional)" }), { target: { value: "  Errands  " } });
    fireEvent.change(screen.getByRole("textbox", { name: "Item 1" }), { target: { value: "Return the book" } });
    fireEvent.click(screen.getByRole("checkbox", { name: "Item 1 done" }));
    fireEvent.click(screen.getByRole("button", { name: "Add item" }));
    await clickSave();

    expect(session.saveEntry).toHaveBeenCalledExactlyOnceWith({
      ...blankEntry, title: "Errands", body: "[x] Return the book",
      attachmentIds: [], incidentDate: "", incidentTime: "", incidentLocation: "",
      updatedAt: expect.any(Number),
    });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("saves the selected incident date and time and records both changes", async () => {
    const { onClose } = openEditor(incident);
    fireEvent.click(dateButton());
    const calendar = within(screen.getByRole("dialog", { name: "Choose a date" }));
    const day = new Date(2025, 3, 16).toLocaleDateString(undefined, {
      calendar: "gregory", weekday: "long", year: "numeric", month: "long", day: "numeric",
    });
    fireEvent.click(calendar.getByRole("gridcell", { name: day }));
    fireEvent.click(calendar.getByRole("button", { name: "Done" }));

    fireEvent.click(timeButton());
    const clock = within(screen.getByRole("dialog", { name: "Choose a time" }));
    fireEvent.keyDown(clock.getByRole("listbox", { name: "Hour" }), { key: "ArrowDown" });
    const minute = new Intl.NumberFormat(undefined, { minimumIntegerDigits: 2 }).format(35);
    fireEvent.click(within(clock.getByRole("listbox", { name: "Minute" })).getByRole("option", { name: minute }));
    fireEvent.click(clock.getByRole("button", { name: "Done" }));
    await clickSave();

    expect(session.saveEntry).toHaveBeenCalledExactlyOnceWith({
      ...incident, incidentDate: "2025-04-16", incidentTime: "16:35", attachmentIds: [],
      updatedAt: expect.any(Number),
      edits: [{
        id: expect.any(String), timestamp: expect.any(Number), changes: [
          { field: "Incident date", before: "2025-04-12", after: "2025-04-16" },
          { field: "Approximate time", before: "15:10", after: "16:35" },
        ],
      }],
    });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("clears incident fields from the saved entry when switching to a note", async () => {
    openEditor(incident);
    fireEvent.click(screen.getByRole("tab", { name: "Note" }));
    expect(screen.queryByRole("button", { name: /^Date of incident/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Approx\. time of incident/ })).toBeNull();
    await clickSave();

    const saved = session.saveEntry.mock.calls[0]?.[0];
    expect(saved).toMatchObject({
      kind: "Note", body: incident.body, incidentDate: "", incidentTime: "", incidentLocation: "",
    });
    expect(saved?.incidentLatitude).toBeUndefined();
    expect(saved?.incidentLongitude).toBeUndefined();
  });

  it("disables saving while busy and keeps the draft when a save fails", async () => {
    const view = openEditor();
    const body = screen.getByRole<HTMLTextAreaElement>("textbox", { name: "Note (required)" });
    fireEvent.change(body, { target: { value: "Keep this draft." } });
    session.busy = true;
    view.rerender(view.editor());
    expect(saveButton().disabled).toBe(true);
    fireEvent.click(saveButton());
    expect(session.saveEntry).not.toHaveBeenCalled();

    session.busy = false;
    view.rerender(view.editor());
    session.saveEntry.mockRejectedValueOnce(new Error("Unable to save right now."));
    fireEvent.click(saveButton());
    const error = await screen.findByRole("alert");
    expect(error.textContent).toBe("Unable to save right now.");
    expect(body.value).toBe("Keep this draft.");
    expect(view.onClose).not.toHaveBeenCalled();

    await clickSave();
    await waitFor(() => expect(view.onClose).toHaveBeenCalledTimes(1));
    expect(session.saveEntry).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("alert")).toBeNull();
  });
});
