// SOS (issue #32): sends administrators an encrypted copy of the safety plan, and opens that copy for them.
// Android writes and reads the same format in EmergencyPlanCopy.kt.
import { doc, getDocFromServer } from "firebase/firestore";
import { accountKeysetSession, firebase } from "./AccountService";
import { noteRecipientKeys } from "./KeyPins";
import { isSealed, openSealed, sealText } from "./SafetyPlanSeal";
import type { EmergencyAdminRecipient } from "./MediaService";

export interface PlanCopy {
  fields: Record<string, string>;
  /** Another version of a section that the person has not chosen between yet. */
  conflicts: Record<string, string>;
  /** Sections the sending device could not open. They are not empty. */
  locked: string[];
}
export type OpenedPlanCopy = PlanCopy & { savedAt: number };

const sectionName = (emergencyId: string) => `emergency_${emergencyId}`;

async function call<T>(name: string, data: unknown): Promise<T> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, name)(data)).data as T;
}

/**
 * Sends the plan as the server holds it. Never part of sending the alert itself.
 * Returns false when this should be tried again, for example when a section could not be opened.
 */
export async function shareEmergencyPlanCopy(
  uid: string,
  emergencyId: string,
  recipients: EmergencyAdminRecipient[],
): Promise<boolean> {
  const { db } = await firebase();
  const snapshot = await getDocFromServer(doc(db, "safetyPlans", uid));
  if (!snapshot.exists()) return true;
  const keyset = accountKeysetSession.current(uid);
  const copy: PlanCopy = { fields: {}, conflicts: {}, locked: [] };
  async function readInto(target: Record<string, string>, key: string, value: unknown) {
    if (typeof value !== "string" || !value) return;
    const text = isSealed(value) ? await openSealed(uid, key, value, uid, keyset) : value;
    if (text === null) {
      if (!copy.locked.includes(key)) copy.locked.push(key);
    } else target[key] = text;
  }
  const rows = (name: string) => Object.entries((snapshot.data()[name] ?? {}) as Record<string, { value?: unknown }>);
  for (const [key, field] of rows("fields")) await readInto(copy.fields, key, field?.value);
  for (const [key, proposal] of rows("pendingConflicts")) await readInto(copy.conflicts, key, proposal?.value);
  noteRecipientKeys(uid, recipients);
  const value = await sealText(uid, sectionName(emergencyId), JSON.stringify(copy), recipients);
  const complete = copy.locked.length === 0;
  const result = await call<{ saved?: boolean }>("emergencyPlanShare", { id: emergencyId, value, complete });
  return result.saved !== true || complete;
}

/** Administrators: opens the copy for an open emergency. The server records that it was opened. */
export async function openEmergencyPlanCopy(emergencyId: string, adminUid: string): Promise<OpenedPlanCopy> {
  const result = await call<{ ownerUid: string; value: string; savedAt: number }>(
    "emergencyPlanCopy", { id: emergencyId });
  const text = await openSealed(result.ownerUid, sectionName(emergencyId), result.value, adminUid,
    accountKeysetSession.current(adminUid));
  if (text === null) {
    throw new Error("This copy cannot be opened here. Unlock encrypted access with your password, or ask another administrator.");
  }
  const copy = JSON.parse(text) as Partial<PlanCopy>;
  return { fields: copy.fields ?? {}, conflicts: copy.conflicts ?? {}, locked: copy.locked ?? [], savedAt: result.savedAt };
}
