// Safe-app users: adds, opens, shares and saves private files.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Download, Eye, FileText, FileVideo2, Image, LayoutGrid, MoreVertical, Plus, RefreshCw, Share2 } from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { Button, Empty, Modal } from "../../../components/SharedComponents";
import { BlurredDocumentPreview } from "../../../components/BlurredDocumentPreview";
import { accounts } from "../../../services/AccountService";
import {
  listBrowserDocuments,
  observeBrowserDocuments,
  openBrowserDocument,
  setBrowserDocumentEvidence,
  uploadBrowserDocument,
  type BrowserDocument,
} from "../../../services/MediaService";
import { SafeMediaViewer } from "../../shared/safe_app/SafeMediaViewer";
import { DocumentShareDialog } from "./DocumentShareDialog";

const FILTERS = [
  { id: "all", label: "All", icon: LayoutGrid },
  { id: "photos", label: "Photos", icon: Image },
  { id: "videos", label: "Videos", icon: FileVideo2 },
  { id: "files", label: "Files", icon: FileText },
] as const;
type Filter = (typeof FILTERS)[number]["id"];

function filterOf(document: BrowserDocument): Filter {
  const type = document.mimeType.toLowerCase();
  if (type.startsWith("image/")) return "photos";
  return type.startsWith("video/") ? "videos" : "files";
}

const messageOf = (failure: unknown, fallback: string) => (failure instanceof Error ? failure.message : fallback);

// The less used actions for one file, behind three dots.
function DocumentMenu({ name, disabled, children }: { name: string; disabled: boolean; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  return (
    <div className="document-menu"
      onBlur={(event) => { if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setOpen(false); }}>
      <button type="button" className="icon-button document-menu-toggle" aria-label={`More options for ${name}`}
        aria-expanded={open} disabled={disabled} onClick={() => setOpen(!open)}>
        <MoreVertical size={20} aria-hidden="true" />
      </button>
      {open && <div className="document-menu-items" onClick={() => setOpen(false)}>{children}</div>}
    </div>
  );
}

// Lists encrypted account files and opens them in the safe document viewer.
export function DocumentsPage() {
  const session = useSession();
  const uid = accounts.identity?.uid;
  const [documents, setDocuments] = useState<BrowserDocument[]>([]);
  const [filter, setFilter] = useState<Filter>("all");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [viewer, setViewer] = useState<{ document: BrowserDocument; url: string } | null>(null);
  const [sharing, setSharing] = useState<BrowserDocument | null>(null);
  const [saving, setSaving] = useState<BrowserDocument | null>(null);
  const mounted = useRef(true);
  const savedCopies = useRef(new Set<string>());
  // Decrypted copies never outlive this page.
  useEffect(() => {
    const copies = savedCopies.current;
    mounted.current = true;
    return () => {
      mounted.current = false;
      copies.forEach((url) => URL.revokeObjectURL(url));
      copies.clear();
    };
  }, []);
  useEffect(() => {
    if (!viewer) return;
    return () => URL.revokeObjectURL(viewer.url);
  }, [viewer]);
  const refresh = async () => {
    const identity = accounts.identity;
    if (!identity) return;
    setLoading(true);
    setError("");
    try {
      setDocuments(await listBrowserDocuments(identity));
    } catch (failure) {
      setError(messageOf(failure, "Unable to load your files."));
    } finally {
      setLoading(false);
    }
  };
  useEffect(() => {
    const identity = accounts.identity;
    if (!identity) {
      setLoading(false);
      return;
    }
    let active = true;
    let stop: (() => void) | undefined;
    const failed = (failure: unknown) => {
      if (!active) return;
      setError(messageOf(failure, "Unable to load your files."));
      setLoading(false);
    };
    void observeBrowserDocuments(identity, (value) => {
      if (!active) return;
      setDocuments(value);
      setLoading(false);
    }, failed).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    }).catch(failed);
    return () => {
      active = false;
      stop?.();
    };
  }, []);
  // Decrypts one file. Returns nothing if the page closed meanwhile, for example through Quick Exit.
  const decrypt = async (document: BrowserDocument) => {
    const url = await openBrowserDocument(document);
    if (mounted.current) return url;
    URL.revokeObjectURL(url);
    return null;
  };
  const open = (document: BrowserDocument) => void session.perform(async () => {
    setError("");
    try {
      const url = await decrypt(document);
      if (url) setViewer({ document, url });
    } catch (failure) {
      setError(messageOf(failure, "This file could not be opened."));
    }
  });
  const save = (document: BrowserDocument) => void session.perform(async () => {
    setSaving(null);
    setError("");
    setNotice("");
    try {
      const url = await decrypt(document);
      if (!url) return;
      savedCopies.current.add(url);
      const link = window.document.createElement("a");
      link.href = url;
      link.download = document.name;
      link.style.display = "none";
      window.document.body.append(link);
      link.click();
      link.remove();
      window.setTimeout(() => {
        if (savedCopies.current.delete(url)) URL.revokeObjectURL(url);
      }, 60_000);
      setNotice("Your copy is in this browser’s downloads.");
    } catch (failure) {
      setError(messageOf(failure, "The copy could not be saved. Please try again."));
    }
  });
  const upload = (file: File) => void session.perform(async () => {
    setNotice("");
    try {
      if (!accounts.identity) throw new Error("Sign in again before adding files.");
      setError("");
      setUploadProgress(0);
      await uploadBrowserDocument(file, accounts.identity, setUploadProgress);
      await refresh();
    } catch (failure) {
      setError(messageOf(failure, "Unable to upload this file."));
    } finally {
      setUploadProgress(null);
    }
  });
  const uploading = uploadProgress !== null;
  const shown = documents.filter((document) => filter === "all" || filterOf(document) === filter);
  return (
    <section className="safe-feature-page documents-page">
      <div className="documents-actions" data-walkthrough-id="documents-upload">
        <label className={`button documents-add ${session.busy || !uid ? "disabled" : ""}`}>
          <Plus size={19} aria-hidden="true" /> {uploading ? "Adding your file…" : "Add a file"}
          <input
            className="sr-only"
            type="file"
            disabled={session.busy || !uid}
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.target.value = "";
              if (file) upload(file);
            }}
          />
        </label>
        <button type="button" className="icon-button documents-refresh" aria-label="Refresh" title="Refresh"
          disabled={loading} onClick={() => void refresh()}>
          <RefreshCw size={18} aria-hidden="true" />
        </button>
      </div>
      <div className="documents-filters" role="group" aria-label="Filter files">
        {FILTERS.map(({ id, label, icon: Icon }) => (
          <button key={id} type="button" aria-pressed={filter === id} onClick={() => setFilter(id)}>
            <Icon size={22} aria-hidden="true" /> {label}
          </button>
        ))}
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="status-banner" role="status">{notice}</p>}
      {uploading && (
        <progress className="progress-bar" aria-label="Upload progress" max={100} value={Math.round(uploadProgress * 100)} />
      )}
      {loading && documents.length === 0 ? (
        <Empty title="Loading your files…" />
      ) : shown.length === 0 ? (
        <Empty title="No files here yet">Add a file to keep it safe here.</Empty>
      ) : (
        <div className="document-grid">
          {shown.map((document) => {
            const own = document.ownerUid === uid;
            const blocked = !document.approved || session.busy;
            return (
              <article className="panel browser-document" key={document.id}>
                <button
                  type="button"
                  className="browser-document-preview-button"
                  disabled={blocked}
                  onClick={() => open(document)}
                  aria-label={`Preview ${document.name}`}
                >
                  <BlurredDocumentPreview document={document} identity={accounts.identity} showEvidenceBadge />
                </button>
                <div className="browser-document-info">
                  <h3>{document.name}</h3>
                  <p>
                    {!document.approved
                      ? document.approvalMessage
                      : `${new Date(document.createdAt).toLocaleDateString()}${own ? "" : " · Shared with you"}`}
                  </p>
                </div>
                {!document.approved && <p className="document-unavailable">Unavailable on this device</p>}
                <DocumentMenu name={document.name} disabled={blocked}>
                  <button type="button" onClick={() => open(document)}>
                    <Eye size={17} aria-hidden="true" /> Open document
                  </button>
                  {own && <>
                    <button type="button" aria-label={`Share ${document.name}`}
                      onClick={() => { setNotice(""); setSharing(document); }}>
                      <Share2 size={17} aria-hidden="true" /> Share
                    </button>
                    <button type="button" aria-label={`Save ${document.name}`} onClick={() => setSaving(document)}>
                      <Download size={17} aria-hidden="true" /> Save
                    </button>
                  </>}
                </DocumentMenu>
                {own && (
                  <label className="document-evidence-toggle">
                    <input
                      type="checkbox"
                      checked={document.evidence}
                      disabled={session.busy}
                      onChange={(event) => {
                        const evidence = event.target.checked;
                        void session.perform(async () => {
                          await setBrowserDocumentEvidence(document.id, evidence);
                          setDocuments((current) => current.map((item) =>
                            item.id === document.id ? { ...item, evidence } : item,
                          ));
                        });
                      }}
                    />
                    Evidence
                  </label>
                )}
              </article>
            );
          })}
        </div>
      )}
      {sharing && (
        <DocumentShareDialog
          document={sharing}
          onClose={() => setSharing(null)}
          onShared={(message) => {
            setSharing((current) => (current === sharing ? null : current));
            setNotice(message);
            void refresh();
          }}
        />
      )}
      {saving && (
        <Modal title="Save a copy to this device?" onClose={() => setSaving(null)}>
          <p>The copy will be outside your private area. Anyone who can use this device may see it.</p>
          <div className="modal-actions">
            <Button disabled={session.busy} onClick={() => save(saving)}>Save copy</Button>
            <Button variant="outline" onClick={() => setSaving(null)}>Cancel</Button>
          </div>
        </Modal>
      )}
      {viewer && (
        <SafeMediaViewer document={viewer.document} url={viewer.url} onClose={() => setViewer(null)} />
      )}
    </section>
  );
}
