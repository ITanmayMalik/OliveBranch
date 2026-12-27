// @vitest-environment happy-dom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { BrowserDocument } from "../services/MediaService";

vi.mock("../services/DocumentPreviewCache", () => ({
  getCachedDocumentPreview: () => undefined,
  loadDocumentPreview: async () => null,
  loadDocumentPreviewById: async () => null,
}));

import { BlurredDocumentPreview } from "./BlurredDocumentPreview";

const doc = (name: string, mimeType: string, values: Partial<BrowserDocument> = {}): BrowserDocument => ({
  id: "doc-1",
  name,
  mimeType,
  ownerUid: "uid-1",
  createdAt: 1000,
  approved: true,
  approvalMessage: "",
  ciphertextSize: 1,
  ciphertextSha256: "",
  evidence: false,
  ...values,
});

afterEach(() => cleanup());

describe("BlurredDocumentPreview", () => {
  it("labels emergency report PDFs on the preview badge, including uppercase and shared copies", () => {
    const { rerender, container } = render(
      <BlurredDocumentPreview
        document={doc("emergency-report-abc.pdf", "application/pdf", { evidence: true })}
        showEvidenceBadge
      />,
    );
    const badge = container.querySelector(".blurred-preview-badge");
    expect(badge?.textContent).toBe("Emergency PDF");
    expect(badge?.classList.contains("is-emergency")).toBe(true);
    expect(screen.queryByText("Evidence")).toBeNull();

    rerender(
      <BlurredDocumentPreview
        document={doc("EMERGENCY-REPORT-99.PDF", "application/pdf", { ownerUid: "other-user" })}
        showEvidenceBadge
      />,
    );
    expect(container.querySelector(".blurred-preview-badge")?.textContent).toBe("Emergency PDF");
    expect(container.querySelector(".blurred-preview-badge")?.classList.contains("is-emergency")).toBe(true);
  });

  it("keeps standard badges and Evidence labels for normal files", () => {
    const { rerender, container } = render(
      <BlurredDocumentPreview
        document={doc("lease.pdf", "application/pdf", { evidence: true })}
        showEvidenceBadge
      />,
    );
    const pdfBadge = container.querySelector(".blurred-preview-badge");
    expect(pdfBadge?.textContent).toBe("PDF");
    expect(pdfBadge?.classList.contains("is-emergency")).toBe(false);
    expect(screen.getByText("Evidence")).toBeTruthy();

    rerender(
      <BlurredDocumentPreview
        document={doc("door.jpg", "image/jpeg")}
        showEvidenceBadge
      />,
    );
    expect(container.querySelector(".blurred-preview-badge")?.textContent).toBe("Photo");
  });
});
