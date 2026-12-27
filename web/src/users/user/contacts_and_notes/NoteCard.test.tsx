// @vitest-environment happy-dom
import { useState } from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Entry } from "../../../domain/DomainModels";
import { NoteCard } from "./NoteCard";

const { getCachedDocumentPreview } = vi.hoisted(() => ({
  getCachedDocumentPreview: vi.fn(() => ({ kind: "text", text: "Private attachment contents" })),
}));
vi.mock("../../../services/AccountService", () => ({ accounts: { identity: { uid: "owner" } } }));
vi.mock("../../../services/DocumentPreviewCache", () => ({
  getCachedDocumentPreview,
  loadDocumentPreview: vi.fn(),
  loadDocumentPreviewById: vi.fn(),
}));

const entry: Entry = {
  id: "entry-one", kind: "Incident", title: "Afternoon entry",
  body: "Private incident details\n[x] Called a friend\n[ ] Write a follow-up",
  timestamp: 1, updatedAt: 1, pinned: false, edits: [], attachmentIds: ["attachment-one"],
};

describe("note card", () => {
  afterEach(() => { cleanup(); getCachedDocumentPreview.mockClear(); });

  it("keeps private words and attachments out of the card until shown and removes them again when hidden", () => {
    const onOpen = vi.fn();
    function Card() {
      const [revealed, setRevealed] = useState(false);
      return (
        <NoteCard entry={entry} documents={[]} revealed={revealed}
          onReveal={() => setRevealed((shown) => !shown)} onOpen={onOpen}>
          <button type="button">Pin entry</button>
        </NoteCard>
      );
    }
    const { container } = render(<Card />);
    expect(screen.getByText("Incident")).toBeTruthy();
    expect(screen.getByText("1 file")).toBeTruthy();
    expect(screen.getByText("Text hidden")).toBeTruthy();
    expect(container.textContent).not.toMatch(/Private incident details|Called a friend|Write a follow-up|Private attachment contents/);
    expect(getCachedDocumentPreview).not.toHaveBeenCalled();

    const show = screen.getByRole("button", { name: "Show Afternoon entry" });
    expect(show.getAttribute("aria-pressed")).toBe("false");
    fireEvent.click(show);
    expect(onOpen).not.toHaveBeenCalled();
    const hide = screen.getByRole("button", { name: "Hide Afternoon entry" });
    expect(hide.getAttribute("aria-pressed")).toBe("true");
    expect(screen.getByText("Private incident details")).toBeTruthy();
    expect(screen.getByText("Done:", { exact: false }).closest("p")?.textContent).toBe("Done: Called a friend");
    expect(screen.getByText("To do:", { exact: false }).closest("p")?.textContent).toBe("To do: Write a follow-up");
    expect(screen.getByText("Private attachment contents").getAttribute("aria-hidden")).toBe("true");

    fireEvent.click(hide);
    expect(screen.getByText("Text hidden")).toBeTruthy();
    expect(container.textContent).not.toMatch(/Private incident details|Called a friend|Write a follow-up|Private attachment contents/);
  });

  it("opens an untitled note and keeps its separate card actions available", () => {
    const onOpen = vi.fn();
    const onReveal = vi.fn();
    const onPin = vi.fn();
    render(
      <NoteCard entry={{ ...entry, kind: "Note", title: "", attachmentIds: [] }} documents={[]}
        revealed={false} onReveal={onReveal} onOpen={onOpen}>
        <button type="button" onClick={onPin}>Pin entry</button>
      </NoteCard>,
    );

    expect(screen.getByText("Note")).toBeTruthy();
    expect(screen.queryByText(/\d+ files?/)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Untitled thought Text hidden/ }));
    expect(onOpen).toHaveBeenCalledTimes(1);
    expect(onReveal).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Pin entry" }));
    expect(onPin).toHaveBeenCalledTimes(1);
    expect(onOpen).toHaveBeenCalledTimes(1);
  });
});
