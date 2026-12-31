// Safe-app users: shows the user private notes and note trash.
import { useEffect, useRef, useState } from "react";
import { NotebookPen, Pin, Plus, RotateCcw, Search, ShieldAlert, Trash2 } from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { useKeptWhileLocked } from "../../../session/useKeptWhileLocked";
import { Button, Empty, Modal } from "../../../components/SharedComponents";
import { purgeEntry, TRASH_RETENTION_MS, type Entry } from "../../../domain/DomainModels";
import { formatDateTime } from "../../shared/safe_app/ActivityHistoryPage";
import { useWalkthroughAction } from "../../shared/safe_app/WalkthroughCoachmark";
import { accounts } from "../../../services/AccountService";
import { listBrowserDocuments, openBrowserDocument, type BrowserDocument } from "../../../services/MediaService";
import { SafeMediaViewer } from "../../shared/safe_app/SafeMediaViewer";
import { NoteCard } from "./NoteCard";
import { NoteEditor } from "./NoteEditor";
import { NoteQuickAdd } from "./NoteQuickAdd";
import { blankEntry } from "./noteDraft";

export default function Notes() {
  const s = useSession();
  const [query, setQuery] = useState("");
  const [kindFilter, setKindFilter] = useState<"all" | "Note" | "Incident">("all");
  const [trash, setTrash] = useState(false);
  const [editing, setEditing] = useKeptWhileLocked<Entry | null>("note-open", null);
  const [revealed, setRevealed] = useState<ReadonlySet<string>>(new Set());
  const [wtPopup, setWtPopup] = useState(false);
  const [wtTrash, setWtTrash] = useState(false);
  const wt = useWalkthroughAction();
  useEffect(() => {
    if (wt.action === "notes_open_incident_editor") {
      setTrash(false);
      setWtTrash(false);
      setEditing((cur) => cur ?? blankEntry("Incident"));
      setWtPopup(true);
    } else if (wt.action === "notes_open_trash") {
      setEditing(null);
      setWtPopup(false);
      setTrash(true);
      setWtTrash(true);
    } else {
      if (wtPopup) {
        setEditing(null);
        setWtPopup(false);
      }
      if (wtTrash) {
        setTrash(false);
        setWtTrash(false);
      }
    }
  }, [wt.stepId, wt.action]);
  const [revisions, setRevisions] = useState<Entry | null>(null);
  const [now, setNow] = useState(Date.now());
  const [documents, setDocuments] = useState<BrowserDocument[]>([]);
  const [viewer, setViewer] = useState<{ document: BrowserDocument; url: string } | null>(null);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  useEffect(() => {
    if (!viewer) return;
    return () => URL.revokeObjectURL(viewer.url);
  }, [viewer]);
  const openAttachedDocument = (mediaId: string, resolvedDoc?: BrowserDocument) =>
    void s.perform(async () => {
      const target = resolvedDoc ?? documents.find((item) => item.id === mediaId);
      if (!target) throw new Error("This attachment is not available yet.");
      const url = await openBrowserDocument(target);
      // The page may have closed through Quick Exit while the file was opening.
      if (mounted.current) setViewer({ document: target, url });
      else URL.revokeObjectURL(url);
    });
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);
  useEffect(() => {
    if (!accounts.identity) return;
    void listBrowserDocuments(accounts.identity).then(setDocuments).catch(() => setDocuments([]));
  }, []);
  const entries = s.history.private_entries.map((e) => purgeEntry(e, now));
  // Permanently removes trashed notes after their retention period ends.
  useEffect(() => {
    const expired = s.history.private_entries.find(
      (e) =>
        e.deletedAt &&
        !e.purgedAt &&
        Date.now() - e.deletedAt >= TRASH_RETENTION_MS,
    );
    if (expired && !s.busy)
      void s.perform(() => s.record("private_entries", purgeEntry(expired)));
  }, [now, s.history.private_entries, s.busy]);
  const filtering = Boolean(query.trim()) || kindFilter !== "all";
  const shown = entries
    .filter(
      (e) =>
        !e.purgedAt &&
        Boolean(e.deletedAt) === trash &&
        (kindFilter === "all" || (e.kind ?? "Note") === kindFilter) &&
        `${e.title} ${e.body}`.toLowerCase().includes(query.toLowerCase()),
    )
    .sort(
      (a, b) =>
        Number(b.pinned) - Number(a.pinned) || b.updatedAt - a.updatedAt,
    );
  const toggleRevealed = (id: string) => setRevealed((current) => {
    const next = new Set(current);
    if (!next.delete(id)) next.add(id);
    return next;
  });
  const record = (entry: Entry) => void s.perform(() => s.record("private_entries", entry));
  return (
    <div className="notes-page">
      {accounts.lockedEntries > 0 && (
        <p role="alert">
          {accounts.lockedEntries} encrypted {accounts.lockedEntries === 1 ? "entry is" : "entries are"} saved
          but locked. Unlock encrypted access with your account password to read {accounts.lockedEntries === 1 ? "it" : "them"}.
        </p>
      )}
      <div className="page-toolbar">
        <div className="notes-bar">
          {!trash && (
            <div className="note-new-actions">
              <Button onClick={() => setEditing(blankEntry("Note"))}>
                <NotebookPen size={18} aria-hidden="true" /> New note
              </Button>
              <Button variant="outline incident-button" onClick={() => setEditing(blankEntry("Incident"))}>
                <ShieldAlert size={18} aria-hidden="true" /> New incident
              </Button>
            </div>
          )}
          <label className="search-field">
            <Search size={17} aria-hidden="true" />
            <span className="sr-only">Search notes</span>
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Find a thought…"
            />
          </label>
          <div className="toolbar-actions">
            {!trash && (
              <div className="entry-type-tabs" role="group" aria-label="Filter entries">
                {(["all", "Note", "Incident"] as const).map((tab) => (
                  <button
                    key={tab}
                    type="button"
                    aria-pressed={kindFilter === tab}
                    className={kindFilter === tab ? "active" : ""}
                    onClick={() => setKindFilter(tab)}
                  >
                    {tab === "all" ? "All" : `${tab}s`}
                  </button>
                ))}
              </div>
            )}
            <Button
              variant="outline"
              data-walkthrough-id="notes-trash-toggle"
              onClick={() => setTrash(!trash)}
            >
              <Trash2 size={17} aria-hidden="true" />
              {trash ? "Back to notes" : "Trash"}
            </Button>
          </div>
        </div>
      </div>
      {trash ? (
        <p className="help-note">Entries in the trash are erased after {TRASH_RETENTION_MS / 1000} seconds.</p>
      ) : <NoteQuickAdd />}
      <div className="notes-grid">
        {shown.map((entry) => (
          <NoteCard
            key={entry.id}
            entry={entry}
            documents={documents}
            revealed={revealed.has(entry.id)}
            onReveal={() => toggleRevealed(entry.id)}
            onOpen={() => setEditing(entry)}
          >
            {trash ? (
              <>
                <small>
                  Expires in{" "}
                  {Math.max(0, Math.ceil((TRASH_RETENTION_MS - (now - entry.deletedAt!)) / 1000))}s
                </small>
                <Button
                  variant="outline"
                  onClick={() =>
                    void s.perform(async () => {
                      const { deletedAt: _, ...rest } = entry;
                      await s.saveEntry({ ...rest, updatedAt: Date.now() });
                    })
                  }
                >
                  <RotateCcw size={16} aria-hidden="true" /> Restore
                </Button>
              </>
            ) : (
              <>
                <button
                  type="button"
                  className="icon-button"
                  aria-label={`${entry.pinned ? "Unpin" : "Pin"} ${entry.title || "entry"}`}
                  aria-pressed={entry.pinned}
                  onClick={() => record({ ...entry, pinned: !entry.pinned })}
                >
                  <Pin size={18} fill={entry.pinned ? "currentColor" : "none"} />
                </button>
                <button type="button" className="text-link" onClick={() => setRevisions(entry)}>
                  Edit history
                </button>
                <button
                  type="button"
                  className="icon-button"
                  aria-label={`Move ${entry.title || "entry"} to trash`}
                  onClick={() => record({ ...entry, deletedAt: Date.now(), updatedAt: Date.now() })}
                >
                  <Trash2 size={18} />
                </button>
              </>
            )}
          </NoteCard>
        ))}
      </div>
      {!shown.length && (
        <Empty
          title={
            filtering
              ? "No entries match your filter."
              : trash
                ? "Nothing in the trash."
                : "A blank page can be a good place to start."
          }
          action={
            filtering ? (
              <Button variant="outline" onClick={() => { setQuery(""); setKindFilter("all"); }}>
                Clear filters
              </Button>
            ) : !trash ? (
              <Button onClick={() => setEditing(blankEntry("Note"))}>
                <Plus size={16} aria-hidden="true" /> Write your first entry
              </Button>
            ) : undefined
          }
        >
          {filtering
            ? "Try another search."
            : trash
              ? "Entries you delete wait here for a moment."
              : "Write a note or record an incident."}
        </Empty>
      )}
      {editing && (
        <NoteEditor
          key={editing.id}
          entry={editing}
          documents={documents}
          nonModal={wtPopup}
          onDocuments={setDocuments}
          onOpenDocument={openAttachedDocument}
          onClose={() => {
            setEditing(null);
            setWtPopup(false);
          }}
        />
      )}
      {revisions && (
        <Modal title="Entry edit history" onClose={() => setRevisions(null)}>
          {revisions.edits.length ? (
            revisions.edits.map((edit) => (
              <div className="revision" key={edit.id}>
                <time>{formatDateTime(edit.timestamp)}</time>
                {edit.changes.map((change) => (
                  <div key={change.field}>
                    <strong>{change.field}</strong>
                    <del>{change.before || "Empty"}</del>
                    <p>{change.after || "Empty"}</p>
                  </div>
                ))}
              </div>
            ))
          ) : (
            <p>No edits have been recorded.</p>
          )}
        </Modal>
      )}
      {viewer && (
        <SafeMediaViewer document={viewer.document} url={viewer.url} onClose={() => setViewer(null)} />
      )}
    </div>
  );
}
