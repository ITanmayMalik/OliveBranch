// Safe-app users: writes one private note or incident, with its tools fixed at the bottom.
import { useEffect, useRef, useState } from "react";
import { ListChecks, NotebookPen, Paperclip, ShieldAlert, Upload } from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { useKeptWhileLocked } from "../../../session/useKeptWhileLocked";
import { Button, Field, Form, Modal, shakeNamedFields } from "../../../components/SharedComponents";
import { DateField, TimeField } from "../../../components/DateField";
import type { Entry } from "../../../domain/DomainModels";
import { accounts } from "../../../services/AccountService";
import {
  listBrowserDocuments,
  setBrowserDocumentEvidence,
  uploadBrowserDocument,
  type BrowserDocument,
} from "../../../services/MediaService";
import { BlurredDocumentPreview, NoteAttachmentPreviewGrid } from "../../../components/BlurredDocumentPreview";
import { IncidentLocationPicker } from "./IncidentLocationPicker";
import { NoteChecklistEditor } from "./NoteChecklistEditor";
import {
  hasChecklist,
  isBlankNote,
  toChecklist,
  withoutCheckboxes,
  withoutTrailingBlankChecks,
} from "./noteChecklist";

// Lists what the user changed, for the entry's edit history.
function changesBetween(before: Entry, after: Entry) {
  return ([
    ["Title", before.title, after.title],
    ["Body", before.body, after.body],
    ["Kind", before.kind ?? "", after.kind],
    ["Incident date", before.incidentDate ?? "", after.incidentDate ?? ""],
    ["Approximate time", before.incidentTime ?? "", after.incidentTime ?? ""],
    ["Incident location", before.incidentLocation ?? "", after.incidentLocation ?? ""],
    ["Attachments", (before.attachmentIds ?? []).join(","), (after.attachmentIds ?? []).join(",")],
  ] as const)
    .filter(([, was, is]) => was !== is)
    .map(([field, was, is]) => ({ field, before: was, after: is }));
}

export function NoteEditor({
  entry,
  documents,
  nonModal,
  onDocuments,
  onOpenDocument,
  onClose,
}: {
  entry: Entry;
  documents: BrowserDocument[];
  nonModal: boolean;
  onDocuments: (documents: BrowserDocument[]) => void;
  onOpenDocument: (mediaId: string, document?: BrowserDocument) => void;
  onClose: () => void;
}) {
  const s = useSession();
  const [draft, setDraft] = useKeptWhileLocked<Entry>(`note:${entry.id}`, { ...entry, kind: entry.kind ?? "Note" });
  const [attaching, setAttaching] = useState(false);
  const [progress, setProgress] = useState<number | null>(null);
  const [uploadError, setUploadError] = useState("");
  const [saveError, setSaveError] = useState("");
  const picker = useRef<HTMLDivElement>(null);
  const open = useRef(true);
  useEffect(() => {
    open.current = true;
    return () => { open.current = false; };
  }, []);
  const change = (values: Partial<Entry>) => setDraft((current) => ({ ...current, ...values }));
  const incident = draft.kind === "Incident";
  const checklist = hasChecklist(draft.body);
  const attached = draft.attachmentIds ?? [];
  useEffect(() => {
    if (attaching) picker.current?.scrollIntoView?.({ block: "nearest" });
  }, [attaching]);

  const upload = async (file: File) => {
    const identity = accounts.identity;
    if (!identity) return;
    setUploadError("");
    setSaveError("");
    setProgress(0);
    try {
      const mediaId = await uploadBrowserDocument(file, identity, setProgress);
      setDraft((current) => ({
        ...current,
        attachmentIds: [...new Set([...(current.attachmentIds ?? []), mediaId])],
      }));
      onDocuments(await listBrowserDocuments(identity));
    } catch (failure) {
      setUploadError(failure instanceof Error ? failure.message : "Unable to upload this file.");
    } finally {
      setProgress(null);
    }
  };

  const save = (form: HTMLFormElement) => s.perform(async () => {
    setSaveError("");
    setUploadError("");
    try {
      if (isBlankNote(draft.body)) {
        shakeNamedFields(form, ["body"]);
        throw new Error("Write something before saving.");
      }
      const next: Entry = {
        ...draft,
        title: draft.title.trim(),
        body: withoutTrailingBlankChecks(draft.body).trim(),
        incidentDate: incident ? draft.incidentDate ?? "" : "",
        incidentTime: incident ? draft.incidentTime ?? "" : "",
        incidentLocation: incident ? (draft.incidentLocation ?? "").trim() : "",
        incidentLatitude: incident ? draft.incidentLatitude : undefined,
        incidentLongitude: incident ? draft.incidentLongitude : undefined,
        attachmentIds: attached,
        updatedAt: Date.now(),
      };
      const changes = changesBetween(entry, next);
      await s.saveEntry({
        ...next,
        edits: entry.body && changes.length
          ? [{ id: crypto.randomUUID(), timestamp: Date.now(), changes }, ...entry.edits]
          : entry.edits,
      });
      if (incident) await Promise.all(
        documents.filter((document) => attached.includes(document.id) && !document.evidence)
          .map((document) => setBrowserDocumentEvidence(document.id, true)),
      );
      // This editor may have been closed while saving, and another entry may be open in its place.
      if (open.current) onClose();
    } catch (failure) {
      setSaveError(failure instanceof Error ? failure.message : "This entry could not be saved.");
      throw failure;
    }
  });

  return (
    <Modal title={entry.body ? "Your entry" : "A new thought"} wide nonModal={nonModal} onClose={onClose}>
      <Form
        className={`note-editor ${incident ? "is-incident" : "is-note"}`}
        onSubmit={(_, form) => save(form)}
      >
        <div className="note-editor-top">
          <div className="entry-type-tabs" role="tablist" aria-label="Entry type">
            {(["Note", "Incident"] as const).map((kind) => (
              <button
                key={kind}
                type="button"
                role="tab"
                aria-selected={draft.kind === kind}
                className={draft.kind === kind ? "active" : ""}
                onClick={() => change({ kind })}
              >
                {kind === "Note" ? <NotebookPen size={17} aria-hidden="true" /> : <ShieldAlert size={17} aria-hidden="true" />}
                {kind}
              </button>
            ))}
          </div>
        </div>
        <div className="note-editor-scroll">
          <div className="note-paper">
            <Field
              label="Title (optional)"
              value={draft.title}
              onChange={(event: React.ChangeEvent<HTMLInputElement>) => change({ title: event.target.value })}
              maxLength={160}
            />
            {checklist ? (
              <NoteChecklistEditor body={draft.body} onChange={(body) => change({ body })} />
            ) : (
              <label className="field">
                <span>{incident ? "Incident details (required)" : "Note (required)"}</span>
                <textarea
                  name="body"
                  value={draft.body}
                  onChange={(event) => change({ body: event.target.value })}
                  rows={8}
                  maxLength={20000}
                  required
                  autoFocus
                />
              </label>
            )}
          </div>
          {incident && (
            <div className="note-incident-details">
              <DateField label="Date of incident" value={draft.incidentDate ?? ""}
                onChange={(incidentDate) => change({ incidentDate })} />
              <TimeField label="Approx. time of incident" value={draft.incidentTime ?? ""}
                onChange={(incidentTime) => change({ incidentTime })} />
              <IncidentLocationPicker
                label={draft.incidentLocation ?? ""}
                latitude={draft.incidentLatitude}
                longitude={draft.incidentLongitude}
                onChange={(location) => change({
                  incidentLocation: location.label,
                  incidentLatitude: Number.isFinite(location.latitude) ? location.latitude : undefined,
                  incidentLongitude: Number.isFinite(location.longitude) ? location.longitude : undefined,
                })}
              />
            </div>
          )}
          <NoteAttachmentPreviewGrid
            attachmentIds={attached}
            documents={documents}
            identity={accounts.identity}
            onOpen={onOpenDocument}
          />
          {attaching && (
            <div className="attachment-picker" id="note-attachment-picker" ref={picker}>
              {documents.length === 0 && <p>No saved files yet. Use Upload to add one.</p>}
              <div className="attachment-storage-grid">
                {documents.map((document) => {
                  const checked = attached.includes(document.id);
                  return (
                    <label className={`attachment-storage-card ${checked ? "selected" : ""}`} key={document.id}>
                      <BlurredDocumentPreview document={document} identity={accounts.identity} showEvidenceBadge />
                      <span className="attachment-storage-meta">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={(event) => change({
                            attachmentIds: event.target.checked
                              ? [...new Set([...attached, document.id])]
                              : attached.filter((id) => id !== document.id),
                          })}
                        />
                        <span>{document.name}</span>
                      </span>
                    </label>
                  );
                })}
              </div>
            </div>
          )}
          {incident && attached.length > 0 && <small>Files on an incident are marked as evidence.</small>}
        </div>
        <div className="note-editor-bar">
          {progress !== null && (
            <progress className="progress-bar" aria-label="Upload progress" max={100} value={Math.round(progress * 100)} />
          )}
          {(uploadError || saveError) && <p className="error" role="alert">{uploadError || saveError}</p>}
          <div className="note-tools" role="group" aria-label="Entry tools">
            <button type="button" className="note-tool" aria-expanded={attaching}
              aria-controls={attaching ? "note-attachment-picker" : undefined}
              onClick={() => setAttaching((open) => !open)}>
              <Paperclip size={19} aria-hidden="true" /> Attach
            </button>
            <button type="button" className="note-tool" aria-pressed={checklist}
              onClick={() => change({ body: checklist ? withoutCheckboxes(draft.body) : toChecklist(draft.body) })}>
              <ListChecks size={19} aria-hidden="true" /> Checklist
            </button>
            <label className={`note-tool ${progress !== null || !accounts.identity ? "disabled" : ""}`}>
              <Upload size={19} aria-hidden="true" />
              {progress === null ? "Upload" : `${Math.round(progress * 100)}%`}
              <input
                className="sr-only"
                type="file"
                accept="image/*,video/*,application/pdf,text/*"
                disabled={progress !== null || !accounts.identity}
                onChange={(event) => {
                  const file = event.target.files?.[0];
                  if (file) void upload(file);
                  event.target.value = "";
                }}
              />
            </label>
          </div>
          <Button type="submit" disabled={s.busy || progress !== null}>Save entry</Button>
        </div>
      </Form>
    </Modal>
  );
}
