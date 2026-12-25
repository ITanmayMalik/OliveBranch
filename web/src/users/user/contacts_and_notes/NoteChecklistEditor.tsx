// Safe-app users: edits a note's checklist lines as real checkboxes.
import { useEffect, useRef } from "react";
import { Plus, X } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { noteBlocks, noteBody, type NoteBlock } from "./noteChecklist";

export function NoteChecklistEditor({ body, onChange }: { body: string; onChange: (body: string) => void }) {
  const root = useRef<HTMLDivElement>(null);
  const focusRow = useRef<number | null>(null);
  const blocks = noteBlocks(body);
  useEffect(() => {
    if (focusRow.current === null) return;
    root.current?.querySelector<HTMLInputElement>(`[data-row="${focusRow.current}"]`)?.focus();
    focusRow.current = null;
  }, [body]);
  const replace = (index: number, block: NoteBlock) =>
    onChange(noteBody(blocks.map((item, at) => (at === index ? block : item))));
  const addAfter = (index: number) => {
    focusRow.current = index + 1;
    onChange(noteBody([...blocks.slice(0, index + 1), { kind: "check", text: "", done: false }, ...blocks.slice(index + 1)]));
  };
  let item = 0;
  return (
    <div className="note-checklist" ref={root}>
      {blocks.map((block, index) => {
        if (block.kind === "words") return (
          <textarea key={index} name="body" aria-label="Note text" rows={3} value={block.text}
            onChange={(event) => replace(index, { kind: "words", text: event.target.value })} />
        );
        item += 1;
        return (
          <div className={`note-check-row ${block.done ? "done" : ""}`} key={index}>
            <label className="note-check-box">
              <input type="checkbox" checked={block.done} aria-label={`Item ${item} done`}
                onChange={(event) => replace(index, { ...block, done: event.target.checked })} />
            </label>
            <input
              name="body"
              data-row={index}
              aria-label={`Item ${item}`}
              value={block.text}
              onChange={(event) => replace(index, { ...block, text: event.target.value })}
              onKeyDown={(event) => {
                if (event.key !== "Enter" || event.nativeEvent.isComposing) return;
                event.preventDefault();
                addAfter(index);
              }}
            />
            <button type="button" className="icon-button" aria-label={`Remove item ${item}`}
              onClick={() => onChange(noteBody(blocks.filter((_, at) => at !== index)))}>
              <X size={18} aria-hidden="true" />
            </button>
          </div>
        );
      })}
      <Button variant="quiet" onClick={() => addAfter(blocks.length - 1)}>
        <Plus size={17} aria-hidden="true" /> Add item
      </Button>
    </div>
  );
}
