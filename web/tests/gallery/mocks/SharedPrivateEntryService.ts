// Gallery only: shared entries come from the sample history.
import { history } from "./data";
export * from "../../../src/services/SharedPrivateEntryService";
export async function loadSharedPrivateEntry(id: string) { return history().private_entries.find((row) => row.id === id) ?? null; }
