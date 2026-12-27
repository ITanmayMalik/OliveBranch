// @vitest-environment happy-dom
import { act, cleanup, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyHistory, emptyProfile, type Entry } from "../../../domain/DomainModels";
import type { BrowserDocument } from "../../../services/MediaService";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  identity: { uid: "uid-1", username: "user_one", role: "USER" as const },
  listBrowserDocuments: vi.fn(async (..._args: unknown[]): Promise<BrowserDocument[]> => []),
  openBrowserDocument: vi.fn(async (..._args: unknown[]) => "blob:note-doc"),
  setBrowserDocumentEvidence: vi.fn(async (..._args: unknown[]) => {}),
  uploadBrowserDocument: vi.fn(async (..._args: unknown[]) => "doc-new"),
}));

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

vi.mock("../../../services/AccountService", () => ({
  accounts: {
    get identity() {
      return mocks.identity;
    },
  },
}));

vi.mock("../../../services/MediaService", () => ({
  listBrowserDocuments: (...args: unknown[]) => mocks.listBrowserDocuments(...args),
  openBrowserDocument: (...args: unknown[]) => mocks.openBrowserDocument(...args),
  setBrowserDocumentEvidence: (...args: unknown[]) => mocks.setBrowserDocumentEvidence(...args),
  uploadBrowserDocument: (...args: unknown[]) => mocks.uploadBrowserDocument(...args),
}));

vi.mock("../../shared/FadedMap", () => ({
  FadedMap: ({ onSelect }: { onSelect?: (pt: { latitude: number; longitude: number }) => void }) => (
    <button type="button" data-testid="faded-map-drop" onClick={() => onSelect?.({ latitude: 53.54, longitude: -113.49 })}>
      Drop pin
    </button>
  ),
}));

vi.mock("../../../components/BlurredDocumentPreview", () => ({
  BlurredDocumentPreview: ({ document }: { document: BrowserDocument }) => <span>{document.name}</span>,
  NoteAttachmentPreviewGrid: ({ attachmentIds, onOpen }: { attachmentIds?: string[]; onOpen?: (id: string) => void }) => (
    <div>
      {attachmentIds?.map((id) =>
        onOpen ? (
          <button key={id} type="button" onClick={() => onOpen(id)}>
            Preview:{id}
          </button>
        ) : (
          <span key={id}>Preview:{id}</span>
        ),
      )}
    </div>
  ),
}));

import Contacts from "./UserContactsPage";
import Notes from "./UserNotesPage";
import { IncidentLocationPicker } from "./IncidentLocationPicker";
import { WalkthroughActionContext } from "../../shared/safe_app/WalkthroughCoachmark";

const doc1: BrowserDocument = {
  id: "doc-1",
  name: "evidence.jpg",
  mimeType: "image/jpeg",
  ownerUid: "uid-1",
  createdAt: 1000,
  approved: true,
  approvalMessage: "",
  ciphertextSize: 120,
  ciphertextSha256: "a".repeat(64),
  evidence: false,
};

const noteEntry: Entry = {
  id: "n1",
  timestamp: 100,
  updatedAt: 200,
  kind: "Note",
  title: "Morning check",
  body: "All okay",
  pinned: false,
  attachmentIds: ["doc-1"],
  edits: [{ id: "ed1", timestamp: 150, changes: [{ field: "Title", before: "", after: "Morning check" }] }],
};

const trashedEntry: Entry = {
  id: "n2",
  timestamp: 100,
  updatedAt: 200,
  deletedAt: Date.now() - 1000,
  kind: "Incident",
  title: "Old incident",
  body: "Removed detail",
  pinned: false,
  edits: [],
};

describe("UserNotesPage, UserContactsPage, and IncidentLocationPicker", () => {
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    mocks.listBrowserDocuments.mockResolvedValue([doc1]);
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it("drives UserContactsPage add, validation, edit, remove, and walkthrough trigger", async () => {
    const saveProfile = vi.fn(async () => {});
    const profile = {
      ...emptyProfile("user_one", "USER"),
      contacts: [{ id: "c1", name: "Jordan", details: "555-0100", relationship: "Sister" }],
    };

    renderWithSession(<Contacts />, { profile, saveProfile });
    expect(screen.getByText("Jordan")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Call Jordan" }).getAttribute("href")).toBe("tel:5550100");
    expect(screen.getByRole("link", { name: "Message Jordan" }).getAttribute("href")).toBe("sms:5550100");

    fireEvent.click(screen.getByRole("button", { name: "Remove" }));
    await waitFor(() => expect(saveProfile).toHaveBeenCalled());

    fireEvent.click(screen.getByRole("button", { name: "Edit" }));
    fireEvent.change(screen.getByLabelText("Name (optional)"), { target: { value: "Jordan Updated" } });
    fireEvent.submit(screen.getByRole("button", { name: "Save contact" }).closest("form")!);
    await waitFor(() => expect(saveProfile).toHaveBeenCalledTimes(2));

    // Empty state + add validation + walkthrough modal.
    cleanup();
    renderWithSession(
      <WalkthroughActionContext.Provider value={{ stepId: "c-add", action: "contacts_open_add_modal" }}>
        <Contacts />
      </WalkthroughActionContext.Provider>,
      { profile: emptyProfile("user_one", "USER"), saveProfile },
    );
    expect(screen.getByText(/You don’t have to hold every detail/i)).toBeTruthy();
    const form = screen.getByRole("button", { name: "Save contact" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Name (optional)"), { target: { value: "  " } });
    fireEvent.submit(form); // Every field is empty, so nothing is saved.
    await waitFor(() => expect(screen.getByRole("alert").textContent).toBe("Fill in at least one box."));
    expect(saveProfile).toHaveBeenCalledTimes(2);
    fireEvent.change(screen.getByLabelText(/Phone, email/i), { target: { value: "555-0200" } });
    fireEvent.submit(form);
    await waitFor(() => expect(saveProfile).toHaveBeenCalledTimes(3));
    expect(saveProfile).toHaveBeenLastCalledWith(
      expect.objectContaining({ contacts: [expect.objectContaining({ name: "555-0200", details: "555-0200", relationship: "" })] }),
      "Saved a trusted contact",
    );
  });

  it("updates a title that came from the number, but never a typed name", async () => {
    const saveProfile = vi.fn(async (..._args: unknown[]) => {});
    const edit = async (name: string) => {
      renderWithSession(<Contacts />, {
        profile: { ...emptyProfile("user_one", "USER"), contacts: [{ id: "c1", name, details: "555-0100" }] },
        saveProfile,
      });
      fireEvent.click(screen.getByRole("button", { name: "Edit" }));
      fireEvent.change(screen.getByLabelText(/Phone, email/i), { target: { value: "555-0999" } });
      fireEvent.submit(screen.getByRole("button", { name: "Save contact" }).closest("form")!);
      await waitFor(() => expect(screen.queryByRole("button", { name: "Save contact" })).toBeNull());
      cleanup();
      return saveProfile.mock.lastCall![0];
    };
    expect(await edit("555-0100")).toMatchObject({ contacts: [{ id: "c1", name: "555-0999", details: "555-0999" }] });
    expect(await edit("Jordan")).toMatchObject({ contacts: [{ id: "c1", name: "Jordan", details: "555-0999" }] });
  });

  it("drives IncidentLocationPicker address search, cache, map drop-pin, and geolocation", async () => {
    vi.useFakeTimers();
    const onChange = vi.fn();
    const origFetch = globalThis.fetch;
    const fetchMock = vi.fn().mockImplementation(async (url: string) => {
      if (url.includes("q=fail")) return { ok: false, json: async () => ({ error: "Lookup error" }) };
      if (url.includes("latitude=")) {
        return { ok: true, json: async () => ({ locations: [{ label: "100 Jasper Ave, Edmonton", latitude: 53.54, longitude: -113.49 }] }) };
      }
      return { ok: true, json: async () => ({ locations: [{ label: "Edmonton City Hall", latitude: 53.546, longitude: -113.49 }] }) };
    });
    globalThis.fetch = fetchMock as typeof fetch;
    Object.defineProperty(navigator, "geolocation", {
      configurable: true,
      value: {
        getCurrentPosition: (ok: (pos: { coords: { latitude: number; longitude: number } }) => void) =>
          ok({ coords: { latitude: 53.5, longitude: -113.5 } }),
      },
    });

    try {
      renderWithSession(<IncidentLocationPicker label="" onChange={onChange} />);
      const input = screen.getByLabelText("Location of incident");
      fireEvent.change(input, { target: { value: "City Hall" } });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(80);
      });
      expect(screen.getByRole("button", { name: "Edmonton City Hall" })).toBeTruthy();
      fireEvent.click(screen.getByRole("button", { name: "Edmonton City Hall" }));
      expect(onChange).toHaveBeenCalledWith({ label: "Edmonton City Hall", latitude: 53.546, longitude: -113.49 });

      // Error branch.
      fireEvent.change(input, { target: { value: "fail query" } });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(80);
      });
      expect(screen.getByText(/Lookup error/i)).toBeTruthy();

      // Cached query hit + open map & drop pin + geolocation.
      fireEvent.change(input, { target: { value: "City Hall" } });
      expect(screen.getByRole("button", { name: "Edmonton City Hall" })).toBeTruthy();

      fireEvent.click(screen.getByRole("button", { name: "Choose incident location on map" }));
      fireEvent.click(screen.getByRole("button", { name: "Show my current location" }));
      await act(async () => {
        fireEvent.click(screen.getByTestId("faded-map-drop"));
        await Promise.resolve();
      });
      expect(onChange).toHaveBeenCalled();
    } finally {
      globalThis.fetch = origFetch;
    }
  });

  it("suggests addresses while the parent stores each letter, and drops a late answer", async () => {
    vi.useFakeTimers();
    const origFetch = globalThis.fetch;
    const answers = new Map<string, (label: string) => void>();
    globalThis.fetch = vi.fn((url: string) => new Promise((resolve) => {
      answers.set(decodeURIComponent(url.split("q=")[1]!), (label) =>
        resolve({ ok: true, json: async () => ({ locations: [{ label, latitude: 1, longitude: 2 }] }) }));
    })) as unknown as typeof fetch;
    function Parent() {
      const [label, setLabel] = useState("");
      return <IncidentLocationPicker label={label} onChange={(place) => setLabel(place.label)} />;
    }
    try {
      renderWithSession(<Parent />);
      const type = async (value: string) => {
        fireEvent.change(screen.getByLabelText("Location of incident"), { target: { value } });
        await act(async () => { await vi.advanceTimersByTimeAsync(80); });
      };
      await type("Oak");
      await type("Oak Street");
      await act(async () => { answers.get("Oak Street")!("12 Oak Street"); await vi.advanceTimersByTimeAsync(1); });
      expect(screen.getByRole("button", { name: "12 Oak Street" })).toBeTruthy();
      await act(async () => { answers.get("Oak")!("Oakland"); await vi.advanceTimersByTimeAsync(1); });
      expect(screen.queryByRole("button", { name: "Oakland" })).toBeNull();
      fireEvent.click(screen.getByRole("button", { name: "12 Oak Street" }));
      expect((screen.getByLabelText("Location of incident") as HTMLInputElement).value).toBe("12 Oak Street");
      expect(screen.queryByLabelText("Address suggestions")).toBeNull();
      expect(screen.queryByTestId("faded-map-drop")).toBeNull();
    } finally {
      globalThis.fetch = origFetch;
    }
  });

  it("hides note words and files until Show, and quick adds a plain note", async () => {
    const saveEntry = vi.fn(async (_entry: Entry) => {});
    renderWithSession(<Notes />, {
      history: { ...emptyHistory(), private_entries: [noteEntry] },
      saveEntry,
    });
    expect(screen.queryByText("All okay")).toBeNull();
    expect(screen.queryByText("Preview:doc-1")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Show Morning check" }));
    expect(screen.getByText("All okay")).toBeTruthy();
    expect(screen.getByText("Preview:doc-1")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Hide Morning check" }));
    expect(screen.queryByText("All okay")).toBeNull();

    const quick = screen.getByLabelText("Quick note") as HTMLTextAreaElement;
    expect(within(quick.form!).getAllByRole("button")).toHaveLength(1);
    fireEvent.change(quick, { target: { value: " Call the clinic " } });
    fireEvent.submit(quick.form!);
    await waitFor(() => expect(quick.value).toBe(""));
    const saved = saveEntry.mock.calls[0]![0];
    expect(saved).toMatchObject({ kind: "Note", body: "Call the clinic", title: "" });
    expect(saved.attachmentIds).toBeUndefined();
  });

  it("keeps another open entry, and its typing, when an earlier save finishes late", async () => {
    let finish = () => {};
    const saveEntry = vi.fn(() => new Promise<void>((resolve) => { finish = resolve; }));
    renderWithSession(<Notes />, { history: emptyHistory(), saveEntry });
    fireEvent.click(screen.getByRole("button", { name: "New note" }));
    fireEvent.change(screen.getByLabelText("Note (required)"), { target: { value: "First" } });
    fireEvent.submit(screen.getByRole("button", { name: "Save entry" }).closest("form")!);
    await waitFor(() => expect(saveEntry).toHaveBeenCalledOnce());
    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    fireEvent.click(screen.getByRole("button", { name: "New note" }));
    fireEvent.change(screen.getByLabelText("Note (required)"), { target: { value: "Second" } });
    await act(async () => { finish(); });
    expect((screen.getByLabelText("Note (required)") as HTMLTextAreaElement).value).toBe("Second");
  });

  it("shows why a save failed even after an upload failed", async () => {
    mocks.uploadBrowserDocument.mockRejectedValueOnce(new Error("Upload stopped"));
    const saveEntry = vi.fn(async () => { throw new Error("Save stopped"); });
    renderWithSession(<Notes />, {
      history: emptyHistory(),
      saveEntry,
      perform: async (work: () => Promise<void>) => { await work().catch(() => undefined); },
    });
    fireEvent.click(screen.getByRole("button", { name: "New note" }));
    fireEvent.change(screen.getByLabelText("Note (required)"), { target: { value: "Words" } });
    const upload = document.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(upload, "files", { configurable: true, value: [new File(["x"], "x.png")] });
    fireEvent.change(upload);
    await waitFor(() => expect(screen.getByRole("alert").textContent).toBe("Upload stopped"));
    fireEvent.submit(screen.getByRole("button", { name: "Save entry" }).closest("form")!);
    await waitFor(() => expect(screen.getByRole("alert").textContent).toBe("Save stopped"));
  });

  it("writes a checklist in the phone app's format and refuses an empty one", async () => {
    const saveEntry = vi.fn(async (_entry: Entry) => {});
    renderWithSession(<Notes />, { history: emptyHistory(), saveEntry });
    fireEvent.click(screen.getByRole("button", { name: "New note" }));
    fireEvent.click(screen.getByRole("button", { name: "Checklist" }));
    const form = screen.getByRole("button", { name: "Save entry" }).closest("form")!;
    fireEvent.submit(form);
    await waitFor(() => expect(screen.getByRole("alert").textContent).toBe("Write something before saving."));
    expect(saveEntry).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("Item 1"), { target: { value: "Passport" } });
    fireEvent.keyDown(screen.getByLabelText("Item 1"), { key: "Enter" });
    fireEvent.change(screen.getByLabelText("Item 2"), { target: { value: "Keys" } });
    fireEvent.click(screen.getByLabelText("Item 1 done"));
    fireEvent.click(screen.getByRole("button", { name: "Add item" }));
    fireEvent.submit(form);
    await waitFor(() => expect(saveEntry).toHaveBeenCalledOnce());
    expect(saveEntry.mock.calls[0]![0].body).toBe("[x] Passport\n[ ] Keys");
  });

  it("drives UserNotesPage create, incident attachments, pin, revisions, trash, and restore", async () => {
    const saveEntry = vi.fn(async () => {});
    const record = vi.fn(async () => {});
    const profile = emptyProfile("user_one", "USER");

    renderWithSession(<Notes />, {
      profile,
      history: { ...emptyHistory(), private_entries: [noteEntry, trashedEntry] },
      saveEntry,
      record,
    });

    await waitFor(() => expect(screen.getByText("Morning check")).toBeTruthy());

    // Pin, inspect edit history, search filter + clear filter.
    fireEvent.click(screen.getByRole("button", { name: "Pin Morning check" }));
    expect(record).toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Edit history" }));
    expect(screen.getByText("Entry edit history")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));

    fireEvent.change(screen.getByPlaceholderText(/Find a thought/i), { target: { value: "no-match" } });
    expect(screen.getByText(/No entries match your filter/i)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Clear filters" }));

    // Open Trash -> restore entry -> return to notes.
    fireEvent.click(screen.getByRole("button", { name: "Trash" }));
    expect(screen.getByText("Old incident")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Restore" }));
    await waitFor(() => expect(saveEntry).toHaveBeenCalled());
    fireEvent.click(screen.getByRole("button", { name: "Back to notes" }));

    // Edit existing note -> switch to Incident, attach saved doc, preview doc, upload new attachment, save (marks evidence).
    fireEvent.click(document.querySelector(".note-open")!);
    fireEvent.click(screen.getByRole("tab", { name: "Incident" }));
    fireEvent.click(screen.getByRole("button", { name: "Preview:doc-1" }));
    await waitFor(() => expect(screen.getByAltText("evidence.jpg")).toBeTruthy());
    const viewerDialog = screen.getByAltText("evidence.jpg").closest("dialog")!;
    fireEvent.click(within(viewerDialog).getByRole("button", { name: "Close dialog", hidden: true }));

    const upload = document.querySelector('input[type="file"]') as HTMLInputElement;
    mocks.listBrowserDocuments.mockResolvedValueOnce([doc1, { ...doc1, id: "doc-new", name: "new.png" }]);
    Object.defineProperty(upload, "files", {
      configurable: true,
      value: [new File(["img"], "new.png", { type: "image/png" })],
    });
    fireEvent.change(upload);
    await waitFor(() => expect(mocks.uploadBrowserDocument).toHaveBeenCalled());

    fireEvent.submit(screen.getByRole("button", { name: "Save entry" }).closest("form")!);
    await waitFor(() => expect(saveEntry).toHaveBeenCalledTimes(2));
    expect(mocks.setBrowserDocumentEvidence).toHaveBeenCalledWith("doc-1", true);

    // Move note to trash + walkthrough triggers.
    fireEvent.click(screen.getByRole("button", { name: "Move Morning check to trash" }));
    expect(record).toHaveBeenCalled();

    cleanup();
    renderWithSession(
      <WalkthroughActionContext.Provider value={{ stepId: "n-inc", action: "notes_open_incident_editor" }}>
        <Notes />
      </WalkthroughActionContext.Provider>,
      { profile, history: emptyHistory(), saveEntry, record },
    );
    expect(screen.getByText("A new thought")).toBeTruthy();
  });
});
