// Gallery only: three made-up documents that open from memory.
import type { BrowserDocument } from "../../../src/services/MediaService";
import { DAY, NOW, identity } from "./data";
export * from "../../../src/services/MediaService";

const file = (id: string, name: string, mimeType: string, age: number, evidence = false): BrowserDocument => ({
  id, name, mimeType, ownerUid: identity.uid, createdAt: NOW - age * DAY, approved: true, approvalMessage: "",
  ciphertextSize: 184_000, ciphertextSha256: "", evidence, key: {} as CryptoKey,
});
const documents = [file("photo", "Front door.png", "image/png", 1, true), file("id", "Passport copy.png", "image/png", 3), file("letter", "Lease notes.txt", "text/plain", 8)];

// A flat drawing stands in for a photo.
const picture = `<svg xmlns="http://www.w3.org/2000/svg" width="900" height="650"><rect width="900" height="650" fill="#dfe3e8"/><rect x="290" y="140" width="320" height="510" rx="8" fill="#8b6f57"/><circle cx="565" cy="400" r="16" fill="#e8d28a"/><text x="450" y="80" font-family="sans-serif" font-size="40" text-anchor="middle" fill="#333">Sample image</text></svg>`;

export async function observeBrowserDocuments(_identity: unknown, update: (rows: BrowserDocument[]) => void) {
  update([...documents]);
  return () => {};
}
export async function listBrowserDocuments() { return [...documents]; }
export async function loadBrowserDocumentById(_identity: unknown, id: string) {
  return documents.find((item) => item.id === id) ?? documents[0];
}
export async function openBrowserDocument(document: BrowserDocument) {
  return URL.createObjectURL(document.mimeType.startsWith("image/")
    ? new Blob([picture], { type: "image/svg+xml" })
    : new Blob(["Sample text file. Nothing here is real."], { type: "text/plain" }));
}
export async function uploadBrowserDocument() { return "photo"; }
export async function shareBrowserPlanDocument() {}
export async function observeDocumentRecipientDevices() { return () => {}; }
export async function setBrowserDocumentEvidence() {}
