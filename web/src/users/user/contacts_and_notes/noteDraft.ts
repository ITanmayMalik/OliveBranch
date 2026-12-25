// Safe-app users: starts a new private note or incident.
import type { Entry } from "../../../domain/DomainModels";

export function blankEntry(kind: Entry["kind"]): Entry {
  const timestamp = Date.now();
  return {
    id: crypto.randomUUID(),
    timestamp,
    updatedAt: timestamp,
    title: "",
    body: "",
    kind,
    pinned: false,
    edits: [],
  };
}
