// Who an encrypted safety plan section is for, and what is published beside it (issue #32).
// Android follows the same rules in SafetyPlanSealing.kt.
import { doc, getDocFromServer } from "firebase/firestore";
import { accountKeysetSession, firebase } from "./AccountService";
import { pinKey } from "./KeyPins";
import { readSafetyChecklist } from "./SafetyChecklistCodec";
import { sealText } from "./SafetyPlanSeal";

export type PlanReader = {
  uid: string;
  accountKeyset: { keyId: string; epoch: number } | null;
  /** Set while the server's key differs from the remembered one and is not accepted. accountKeyset is the old one. */
  changed?: { keyId: string; epoch: number; viewerUid: string };
};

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

/** Keeps a reader on the remembered key until the person accepts a new one (KeyPins.ts). */
function pinned(viewerUid: string, reader: PlanReader): PlanReader {
  const result = pinKey(viewerUid, reader.uid, reader.accountKeyset, accountKeysetSession.current(viewerUid));
  if (!result?.changed) return reader;
  const { keyId, epoch } = reader.accountKeyset!;
  return { uid: reader.uid, accountKeyset: { ...reader.accountKeyset, ...result.key },
    changed: { keyId, epoch, viewerUid } };
}

/** A reader without password recovery has no account key. A failed lookup throws, so nobody is left out by mistake. */
export async function loadReaders(uids: string[]): Promise<PlanReader[]> {
  const { db, auth } = await firebase();
  const viewerUid = auth.currentUser?.uid ?? "";
  return Promise.all(uids.map(async (uid) => {
    const snapshot = await getDocFromServer(doc(db, "accountKeyDirectories", uid));
    return pinned(viewerUid,
      { uid, accountKeyset: snapshot.exists() ? snapshot.data() as PlanReader["accountKeyset"] : null });
  }));
}

/** Whether the stored text is wrapped for exactly the readers that have a key now. */
export function sealedFor(stored: string, readers: PlanReader[]) {
  try {
    const keys = (JSON.parse(stored) as { keys?: Record<string, { keyId?: string; epoch?: number }> }).keys ?? {};
    const wanted = readers.filter((reader) => reader.accountKeyset);
    // A wrapper for a changed key that was accepted on another device is left alone, so devices do not undo each other.
    return Object.keys(keys).length === wanted.length && wanted.every(({ uid, accountKeyset, changed }) =>
      [accountKeyset!, ...(changed ? [changed] : [])]
        .some((key) => keys[uid]?.keyId === key.keyId && keys[uid]?.epoch === key.epoch));
  } catch {
    return false;
  }
}

/** The encrypted value, with the two things the server needs but cannot read from it. */
export async function sealedChange(ownerUid: string, key: string, text: string, readers: PlanReader[]) {
  // Staff must not replace the owner's text with something only the owner's old key can open.
  if (readers.some(({ uid, changed }) => uid === ownerUid && changed && changed.viewerUid !== ownerUid)) {
    throw new Error("The plan owner's encryption key has changed. Nothing was saved. " +
      "Review the warning on this page before saving.");
  }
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
