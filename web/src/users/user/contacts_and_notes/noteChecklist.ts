// Safe-app users: keeps note checklists as plain "[ ] item" lines, the same way the phone app stores them.
export type NoteBlock =
  | { kind: "words"; text: string }
  | { kind: "check"; text: string; done: boolean };

const OPEN_BOX = "[ ] ";
const DONE_BOX = "[x] ";

function checkLine(line: string): Extract<NoteBlock, { kind: "check" }> | null {
  if (line.startsWith(OPEN_BOX)) return { kind: "check", text: line.slice(OPEN_BOX.length), done: false };
  if (line.toLowerCase().startsWith(DONE_BOX)) return { kind: "check", text: line.slice(DONE_BOX.length), done: true };
  return null;
}

// Splits a body into checklist lines and the text between them.
export function noteBlocks(body: string): NoteBlock[] {
  const blocks: NoteBlock[] = [];
  let words: string[] = [];
  const flush = () => {
    if (words.length) blocks.push({ kind: "words", text: words.join("\n") });
    words = [];
  };
  for (const line of body.split("\n")) {
    const check = checkLine(line);
    if (!check) words.push(line);
    else {
      flush();
      blocks.push(check);
    }
  }
  flush();
  return blocks;
}

// Writes blocks back to the plain text that is stored.
export const noteBody = (blocks: NoteBlock[]) =>
  blocks
    .map((block) => (block.kind === "words" ? block.text : (block.done ? DONE_BOX : OPEN_BOX) + block.text))
    .join("\n");

export const hasChecklist = (body: string) => body.split("\n").some((line) => checkLine(line) !== null);

// Turns every written line into a checklist line.
export function toChecklist(body: string) {
  const lines = body.split("\n").filter((line) => line.trim());
  return lines.length ? lines.map((line) => (checkLine(line) ? line : OPEN_BOX + line)).join("\n") : OPEN_BOX;
}

// Removes the checkboxes and keeps the words.
export const withoutCheckboxes = (body: string) =>
  body.split("\n").map((line) => checkLine(line)?.text ?? line).join("\n");

const isBlankCheck = (line: string) => checkLine(line)?.text.trim() === "";

// An untouched checklist still counts as an empty note.
export const isBlankNote = (body: string) =>
  !body.split("\n").filter((line) => !isBlankCheck(line)).join("\n").trim();

// Drops only the empty rows left at the end of a list.
export function withoutTrailingBlankChecks(body: string) {
  const lines = body.split("\n");
  while (lines.length && isBlankCheck(lines[lines.length - 1]!)) lines.pop();
  return lines.join("\n");
}
