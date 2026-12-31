// Safety plan data, and the decryption of its encrypted sections on this device (issue #32).
import { accountKeysetSession, firebase } from "./AccountService";
import { isSealed, openSealed } from "./SafetyPlanSeal";

export type SafetyField = {
  value: string;
  revision: number;
  mutationId?: string;
  writerId?: string;
  clientSequence?: number;
  /** Stored encrypted. */
  sealed?: boolean;
  /** The encrypted value as stored, which names the accounts that can open it. */
  stored?: string;
  /** Encrypted and not readable here. The value is empty only because it cannot be shown. */
  locked?: boolean;
};
export type SafetyPlan = {
  ownerUid: string;
  ownerName: string;
  fields: Record<string, SafetyField>;
  staffUid: string;
  staffName: string;
  consultationRequested: boolean;
  adminUid?: string;
  /** Staff and administrators: the accounts an encrypted section must be wrapped for. */
  readerUids?: string[];
  safeContactUids: string[];
  safeContactNames: Record<string, string>;
  updatedAt?: number;
  consultationConversationId?: string;
  ticketNumber?: number;
  plansCompletedAt?: number;
  pendingConflicts?: Record<string, { value: string; mutationId: string; locked?: boolean }>;
  /** Staff and administrators only: older sections that still hold something. */
  olderSections?: string[];
  /** Set while an administrator who is not assigned reads the plan in an emergency. The plan is then read only. */
  emergencyUntil?: number;
};

export const hasSealed = (plan: SafetyPlan) =>
  Object.values(plan.fields ?? {}).some((field) => isSealed(field?.value)) ||
  Object.values(plan.pendingConflicts ?? {}).some((proposal) => isSealed(proposal?.value));

// A section that cannot be opened is marked, so it is never taken for an empty one.
export async function openPlan(plan: SafetyPlan): Promise<SafetyPlan> {
  if (!hasSealed(plan)) return plan;
  const viewer = (await firebase()).auth.currentUser?.uid ?? "";
  const keyset = accountKeysetSession.current(viewer);
  const open = (key: string, value: string) => openSealed(plan.ownerUid, key, value, viewer, keyset);
  const fields = await Promise.all(Object.entries(plan.fields ?? {}).map(async ([key, field]) => {
    if (!isSealed(field.value)) return [key, field] as const;
    const value = await open(key, field.value);
    return [key, { ...field, value: value ?? "", stored: field.value, sealed: true,
      ...(value === null ? { locked: true } : {}) }] as const;
  }));
  const proposals = await Promise.all(Object.entries(plan.pendingConflicts ?? {}).map(async ([key, proposal]) => {
    if (!isSealed(proposal.value)) return [key, proposal] as const;
    const value = await open(key, proposal.value);
    return [key, { ...proposal, value: value ?? "", ...(value === null ? { locked: true } : {}) }] as const;
  }));
  return { ...plan, fields: Object.fromEntries(fields),
    ...(plan.pendingConflicts ? { pendingConflicts: Object.fromEntries(proposals) } : {}) };
}
