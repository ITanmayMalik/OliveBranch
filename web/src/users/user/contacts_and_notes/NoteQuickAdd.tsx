// Safe-app users: saves a short plain note without opening the editor.
import { useState } from "react";
import { useSession } from "../../../session/SessionProvider";
import { Button } from "../../../components/SharedComponents";
import { blankEntry } from "./noteDraft";

export function NoteQuickAdd() {
  const s = useSession();
  const [text, setText] = useState("");
  return (
    <form
      className="note-quick-add"
      onSubmit={(event) => {
        event.preventDefault();
        const body = text.trim();
        if (!body) return;
        void s.perform(async () => {
          await s.saveEntry({ ...blankEntry("Note"), body });
          // Keeps anything typed while the note was being saved.
          setText((current) => (current === text ? "" : current));
        });
      }}
    >
      <textarea
        aria-label="Quick note"
        placeholder="Take a note…"
        rows={1}
        maxLength={20000}
        value={text}
        onChange={(event) => setText(event.target.value)}
      />
      <Button type="submit" disabled={s.busy || !text.trim()}>Save</Button>
    </form>
  );
}
