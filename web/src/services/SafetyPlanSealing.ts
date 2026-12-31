// Who an encrypted safety plan section is for, and what is published beside it (issue #32).
// Android follows the same rules in SafetyPlanSealing.kt.
import { doc, getDocFromServer } from "firebase/firestore";
import { firebase } from "./AccountService";
import { readSafetyChecklist } from "./SafetyChecklistCodec";
import { sealText } from "./SafetyPlanSeal";

export type PlanReader = { uid: string; accountKeyset: { keyId: string; epoch: number } | null };

type Shared = {
  ownerUid: string; staffUid?: string; adminUid?: string; consultationRequested?: boolean;
  safeContactUids?: string[]; readerUids?: string[];
};

/**
 * The owner, the safe contacts it is shared with and whoever is assigned to an open consultation.
 * Administrators who are not assigned get only the copy sent with SOS.
 */
export function readerUids(plan: Shared): string[] {
  // Staff and administrators are told the accounts, because their view of the plan leaves out the contacts.
  if (plan.readerUids?.length) return plan.readerUids;
  const assigned = plan.consultationRequested ? [plan.staffUid, plan.adminUid] : [];
  return [...new Set([plan.ownerUid, ...(plan.safeContactUids ?? []), ...assigned]
    .filter((uid): uid is string => Boolean(uid)))];
}

/** A reader without password recovery has no account key. A failed lookup throws, so nobody is left out by mistake. */
export async function loadReaders(uids: string[]): Promise<PlanReader[]> {
  const { db } = await firebase();
  return Promise.all(uids.map(async (uid) => {
    const snapshot = await getDocFromServer(doc(db, "accountKeyDirectories", uid));
    return { uid, accountKeyset: snapshot.exists() ? snapshot.data() as PlanReader["accountKeyset"] : null };
  }));
}

/** Whether the stored text is wrapped for exactly the readers that have a key now. */
export function sealedFor(stored: string, readers: PlanReader[]) {
  try {
    const keys = (JSON.parse(stored) as { keys?: Record<string, { keyId?: string; epoch?: number }> }).keys ?? {};
    const wanted = readers.filter((reader) => reader.accountKeyset);
    return Object.keys(keys).length === wanted.length && wanted.every(({ uid, accountKeyset }) =>
      keys[uid]?.keyId === accountKeyset!.keyId && keys[uid]?.epoch === accountKeyset!.epoch);
  } catch {
    return false;
  }
}

/** The encrypted value, with the two things the server needs but cannot read from it. */
export async function sealedChange(ownerUid: string, key: string, text: string, readers: PlanReader[]) {
  const items = readSafetyChecklist(text);
  return {
    value: await sealText(ownerUid, key, text, readers),
    empty: items.length === 0,
    ...(key.endsWith("_documents") ? {
      attachmentIds: [...new Set(items.flatMap((item) => (item.attachmentIds ?? [])
        .filter((id) => !item.excludedAttachmentIds?.includes(id))))].slice(0, 400),
    } : {}),
  };
}
