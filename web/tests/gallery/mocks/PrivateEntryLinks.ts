// Gallery only: a sample personal link that opens nothing.
export * from "../../../src/services/PrivateEntryLinks";
const link = () => `${location.origin}/entry#gallery-sample-link-not-a-real-token-000000`;
export async function issueEntryLink() { return link(); }
export async function savedEntryLink() { return link(); }
export async function verifyEntryLink() { return true; }
