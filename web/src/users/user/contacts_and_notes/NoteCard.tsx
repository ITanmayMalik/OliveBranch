// Safe-app users: shows one private entry. Its words and files stay hidden until the user asks to see them.
import type { ReactNode } from "react";
import { Eye, EyeOff, NotebookPen, Paperclip, ShieldAlert } from "lucide-react";
import type { Entry } from "../../../domain/DomainModels";
import type { BrowserDocument } from "../../../services/MediaService";
import { accounts } from "../../../services/AccountService";
import { NoteAttachmentPreviewGrid } from "../../../components/BlurredDocumentPreview";
import { noteBlocks } from "./noteChecklist";

export function NoteCard({
  entry,
  documents,
  revealed,
  onReveal,
  onOpen,
  children,
}: {
  entry: Entry;
  documents: BrowserDocument[];
  revealed: boolean;
  onReveal: () => void;
  onOpen: () => void;
  children: ReactNode;
}) {
  const incident = entry.kind === "Incident";
  const files = entry.attachmentIds?.length ?? 0;
  const title = entry.title || "Untitled thought";
  return (
    <article className={`note-card panel ${incident ? "is-incident" : "is-note"}`}>
      <div className="note-meta">
        <span className="note-kind">
          {incident ? <ShieldAlert size={18} aria-hidden="true" /> : <NotebookPen size={18} aria-hidden="true" />}
          {incident ? "Incident" : "Note"}
        </span>
        {files > 0 && (
          <span className="note-file-count">
            <Paperclip size={14} aria-hidden="true" /> {files} file{files === 1 ? "" : "s"}
          </span>
        )}
        <time dateTime={new Date(entry.updatedAt).toISOString()}>{new Date(entry.updatedAt).toLocaleDateString()}</time>
      </div>
      <button type="button" className="note-open" onClick={onOpen}>
        <h2>{title}</h2>
        {revealed ? (
          <>
            <div className="note-body-preview">
              {noteBlocks(entry.body).map((block, index) => block.kind === "words" ? (
                <p key={index}>{block.text}</p>
              ) : (
                <p key={index} className={block.done ? "note-preview-check done" : "note-preview-check"}>
                  <span className="note-preview-box" aria-hidden="true" />
                  <span className="sr-only">{block.done ? "Done: " : "To do: "}</span>
                  {block.text}
                </p>
              ))}
            </div>
            <NoteAttachmentPreviewGrid
              attachmentIds={entry.attachmentIds}
              documents={documents}
              identity={accounts.identity}
              compact
            />
          </>
        ) : (
          <span className="note-hidden-lines"><span className="sr-only">Text hidden</span></span>
        )}
      </button>
      <button
        type="button"
        className="note-reveal"
        aria-label={`${revealed ? "Hide" : "Show"} ${title}`}
        aria-pressed={revealed}
        onClick={onReveal}
      >
        {revealed ? <EyeOff size={17} aria-hidden="true" /> : <Eye size={17} aria-hidden="true" />}
        {revealed ? "Hide" : "Show"}
      </button>
      <div className="note-actions">{children}</div>
    </article>
  );
}
