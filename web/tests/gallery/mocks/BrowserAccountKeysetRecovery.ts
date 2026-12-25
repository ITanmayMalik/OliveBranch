// Gallery only: recovery is already on.
export * from "../../../src/services/BrowserAccountKeysetRecovery";
export async function getBrowserPasswordRecoveryStatus() { return { hasKeyset: true, enrolled: true }; }
