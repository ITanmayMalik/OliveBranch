// All safe-app roles: loads and saves shared safety plans.
import { accountKeysetSession, firebase } from "./AccountService";
import { isSealed, openSealed } from "./SafetyPlanSeal";
import { collection, doc, getDocsFromServer, limit, onSnapshot, orderBy, query, where } from "firebase/firestore";
import { olderSafetySections, safetySections, writeSafetyChecklist } from "./SafetyChecklistCodec";
import type { Friend } from "./MessagingService";
export {
  olderSafetySections,
  readSafetyChecklist,
  safetySectionLabels,
  safetySections,
  safetyChecklistConflictPreview,
  safetyChecklistText,
  writeSafetyChecklist,
} from "./SafetyChecklistCodec";
export type { SafetyChecklistItem } from "./SafetyChecklistCodec";

export type SafetyField = {
  value: string;
  revision: number;
  mutationId?: string;
  writerId?: string;
  clientSequence?: number;
  /** Stored encrypted. This build shows it but cannot change it. */
  sealed?: boolean;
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
  safeContactUids: string[];
  safeContactNames: Record<string, string>;
  updatedAt?: number;
  consultationConversationId?: string;
  ticketNumber?: number;
  plansCompletedAt?: number;
  pendingConflicts?: Record<string, { value: string; mutationId: string }>;
  /** Staff and administrators only: older sections that still hold something. */
  olderSections?: string[];
  /** Set while an administrator who is not assigned reads the plan in an emergency. The plan is then read only. */
  emergencyUntil?: number;
};

const starterItems: Record<string, string[]> = {
  destination: [
    "Choose a safe place to go.",
    "Write down the address and how to find it.",
    "Check when you can arrive.",
  ],
  travel: [
    "Decide how you will get there.",
    "Confirm who can help with transport, if needed.",
    "Prepare keys, fare or fuel when it is safe to do so.",
  ],
  contacts: [
    "Write a trusted person’s name and safe contact details.",
    "Ask whether you can stay with them and for how long.",
    "Agree on a safe way to check in or ask for help.",
  ],
  aftercare: [
    "Let a trusted person know you arrived, when safe.",
    "Plan essentials for the first few days: shelter, food and medication.",
    "Identify support services you may want to contact.",
  ],
  finances: [
    "List money and payment methods you can access independently.",
    "Plan how to pay for transport, a temporary place to stay, and essentials.",
    "Note who you can ask about financial support or joint accounts.",
  ],
  documents: [
    "Driver’s licence / government-issued photo ID",
    "Birth certificates",
    "Passport / citizenship / immigration documents",
    "Health card",
    "Prescriptions",
    "Medical records, if needed",
    "Social Insurance Number (SIN)",
    "Court orders / protection orders",
    "Marriage / parenting / custody documents, if applicable",
    "Banking / insurance / housing records, if needed",
  ],
  grab: [
    "House and vehicle keys",
    "Phone and charger",
    "Cash and bank cards",
    "Essential medicines",
    "Basic clothes and toiletries",
    "Children’s or pets’ essentials, if applicable",
  ],
};

const safetyWriterId = crypto.randomUUID();
let safetyClientSequence = 0;

function initialDefaults(hasAffectedPeople: boolean) {
  return Object.fromEntries(
    ["primary", "backup"].flatMap((kind) =>
      [...safetySections, ...olderSafetySections].map((section) => {
        const prompts = starterItems[section] ?? [];
        const tailored = section === "documents" && hasAffectedPeople
          ? [...prompts, "Gather identification and any applicable school or care records for people leaving with you."]
          : prompts;
        const items = tailored.map((text) => ({
          id: crypto.randomUUID(),
          text,
          checked: false,
        }));
        return [`${kind}_${section}`, writeSafetyChecklist(items)];
      }),
    ),
  );
}

// Sends a signed-in safety-plan request to the protected Cloud Function.
async function call<T>(name: string, data: unknown = {}): Promise<T> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, name)(data)).data as T;
}
const protectedSection = "This section is encrypted. This version can show it but cannot change it.";

/** Shown under an encrypted section. */
export const sealedNotice = (field?: SafetyField) => field?.locked
  ? "This section is encrypted and cannot be opened here. Nothing was removed. Unlock encrypted access with your account password, then open this page again."
  : "This section is encrypted. You can read it here but cannot change it in this version.";

const hasSealed = (plan: SafetyPlan) =>
  Object.values(plan.fields ?? {}).some((field) => isSealed(field?.value)) ||
  Object.values(plan.pendingConflicts ?? {}).some((proposal) => isSealed(proposal?.value));

// Decrypts on this device. A section that cannot be opened is marked, so it is never taken for an empty one.
async function opened(plan: SafetyPlan): Promise<SafetyPlan> {
  if (!hasSealed(plan)) return plan;
  const viewer = (await firebase()).auth.currentUser?.uid ?? "";
  const keyset = accountKeysetSession.current(viewer);
  const open = (key: string, value: string) => openSealed(plan.ownerUid, key, value, viewer, keyset);
  const fields = await Promise.all(Object.entries(plan.fields ?? {}).map(async ([key, field]) => {
    if (!isSealed(field.value)) return [key, field] as const;
    const value = await open(key, field.value);
    return [key, { ...field, value: value ?? "", sealed: true, ...(value === null ? { locked: true } : {}) }] as const;
  }));
  const proposals = await Promise.all(Object.entries(plan.pendingConflicts ?? {}).map(async ([key, proposal]) =>
    [key, isSealed(proposal.value) ? { ...proposal, value: await open(key, proposal.value) ?? "" } : proposal] as const));
  return { ...plan, fields: Object.fromEntries(fields),
    ...(plan.pendingConflicts ? { pendingConflicts: Object.fromEntries(proposals) } : {}) };
}

// Loads one user's safety plan through the protected cloud function.
export async function loadPlan(ownerUid: string, hasAffectedPeople = false) {
  return opened((
    await call<{ plan: SafetyPlan }>("safetyPlanSync", {
      ownerUid,
      defaults: initialDefaults(hasAffectedPeople),
      changes: [],
    })
  ).plan);
}

// Staff and administrators: opens one section. The server records the opening, then returns the section.
export async function openPlanSection(ownerUid: string, section: string, reason?: string): Promise<SafetyPlan> {
  const result = await call<{ plan: SafetyPlan; olderSections: string[]; emergency: boolean; expiresAt?: number }>(
    "safetyPlanOpen", { ownerUid, section, ...(reason ? { reason } : {}) });
  return opened({ ...result.plan, olderSections: result.olderSections,
    ...(result.emergency ? { emergencyUntil: result.expiresAt } : {}) });
}

/** Whether the server asks an administrator who is not assigned for a reason. */
export function planReasonRequired(error: unknown) {
  return (error as { details?: { reason?: string } } | null)?.details?.reason === "REASON_REQUIRED";
}

/** Whether the server refused the plan itself, unlike a lost connection. */
export function planAccessEnded(error: unknown) {
  return /(permission-denied|failed-precondition|not-found|unauthenticated)$/.test(
    String((error as { code?: string } | null)?.code ?? ""));
}

export type PlanAccessEntry = {
  id: string;
  name: string;
  role: string;
  action: string;
  sections: string[];
  reason: string;
  at: number;
};

function accessEntry(id: string, data: Record<string, unknown>): PlanAccessEntry {
  return {
    id, name: String(data.byName ?? ""), role: String(data.byRole ?? ""), action: String(data.action ?? ""),
    sections: Array.isArray(data.sections) ? data.sections.map(String) : [], reason: String(data.reason ?? ""),
    at: (data.at as { toMillis?: () => number } | null)?.toMillis?.() ?? 0,
  };
}

// Plan owner: loads the newest entries of the list of people who opened the plan.
export async function loadPlanAccess(ownerUid: string, count: number) {
  const { db } = await firebase();
  const rows = await getDocsFromServer(query(collection(db, "safetyPlans", ownerUid, "accessLog"),
    orderBy("at", "desc"), limit(count)));
  return rows.docs.map((row) => accessEntry(row.id, row.data()));
}

// Plan owner: reports the newest time an administrator read the plan during an emergency.
export async function observeEmergencyRead(ownerUid: string, onUpdate: (entry: PlanAccessEntry) => void) {
  const { db } = await firebase();
  return onSnapshot(query(collection(db, "safetyPlans", ownerUid, "accessLog"),
    where("action", "==", "EMERGENCY_READ")), (snapshot) => {
    const newest = snapshot.docs.map((row) => accessEntry(row.id, row.data())).sort((a, b) => b.at - a.at)[0];
    if (newest) onUpdate(newest);
  }, () => undefined);
}

// Safety plan owners and safe contacts: watches callable-written plan data without granting the browser write access.
export async function observePlan(
  ownerUid: string,
  onUpdate: (plan: SafetyPlan) => void,
  onError: (error: Error) => void,
) {
  const { db } = await firebase();
  let latest = 0;
  return onSnapshot(
    doc(db, "safetyPlans", ownerUid),
    { includeMetadataChanges: true },
    (snapshot) => {
      if (!snapshot.exists() || snapshot.metadata.fromCache) return;
      const data = snapshot.data();
      const next: SafetyPlan = {
        ownerUid: String(data.ownerUid ?? ownerUid),
        ownerName: String(data.ownerName ?? ""),
        fields: (data.fields ?? {}) as Record<string, SafetyField>,
        staffUid: String(data.staffUid ?? ""),
        staffName: String(data.staffName ?? ""),
        consultationRequested: data.consultationRequested === true,
        safeContactUids: Array.isArray(data.safeContactUids)
          ? data.safeContactUids.filter((uid: unknown): uid is string => typeof uid === "string")
          : [],
        safeContactNames: (data.safeContactNames ?? {}) as Record<string, string>,
        updatedAt: typeof data.updatedAt === "number" ? data.updatedAt : 0,
        consultationConversationId: data.consultationConversationId,
        ticketNumber: Number.isSafeInteger(data.ticketNumber) ? data.ticketNumber : undefined,
        plansCompletedAt: data.plansCompletedAt,
        pendingConflicts: data.pendingConflicts,
      };
      const revision = ++latest;
      if (!hasSealed(next)) onUpdate(next);
      // Decrypting takes time, so an older snapshot must not arrive after a newer one.
      else void opened(next).then((plan) => { if (revision === latest) onUpdate(plan); }, onError);
    },
    (error) => onError(error),
  );
}

export async function observeSafetyAccess(uid: string, onUpdate: () => void, onError: (error: Error) => void) {
  const { db } = await firebase();
  let revision: number | undefined;
  return onSnapshot(doc(db, "syncInvalidations", uid), { includeMetadataChanges: true }, (snapshot) => {
    if (snapshot.metadata.fromCache) return;
    const next = snapshot.get("safetyRevision") ?? 0;
    if (next === revision) return;
    revision = next;
    onUpdate();
  }, onError);
}
// Saves one safety-plan field without overwriting a newer edit.
export async function saveField(
  plan: SafetyPlan, key: string, value: string, revision?: number, baseValue?: string, changedOnly = false,
) {
  const current: SafetyField = plan.fields[key] ?? { value: "", revision: 0 };
  if (current.sealed) throw new Error(protectedSection);
  const result = (
    await call<{ plan: SafetyPlan; conflicts: string[]; conflictValues?: Record<string, string> }>("safetyPlanSync", {
      ownerUid: plan.ownerUid,
      defaults: {},
      ...(changedOnly ? { changedOnly } : {}),
      changes: [
        {
          key,
          value,
          revision: revision ?? current.revision,
          baseValue: baseValue ?? current.value,
          mutationId: crypto.randomUUID(),
          writerId: safetyWriterId,
          clientSequence: ++safetyClientSequence,
        },
      ],
    })
  );
  return { ...result, plan: await opened(result.plan) };
}

export async function resolvePlanConflict(plan: SafetyPlan, key: string, useIncoming: boolean) {
  const proposal = plan.pendingConflicts?.[key];
  if (!proposal) throw new Error("This conflict has already been resolved.");
  if (plan.fields[key]?.sealed) throw new Error(protectedSection);
  return opened((await call<{ plan: SafetyPlan }>("safetyPlanSync", {
    ownerUid: plan.ownerUid,
    resolution: { key, revision: plan.fields[key]?.revision, mutationId: proposal.mutationId, useIncoming },
  })).plan);
}

export function completePlans(conversationId: string) {
  return call("staffSupportClose", { conversationId, planCompleted: true });
}

export async function planMediaRecipients() {
  return (await call<{ recipients: { uid: string; username: string }[] }>("safetyPlanMediaRecipients")).recipients;
}

export async function sharePlanWithContacts(friends: Friend[]) {
  return opened((await call<{ plan: SafetyPlan }>("safetyPlanShareContacts", {
    contacts: friends.map((friend) => ({
      uid: friend.friendUid, friendshipId: friend.friendshipId, name: friend.friendUsername,
    })),
  })).plan);
}
// Starts or stops a plan consultation for the signed-in user.
export async function consultation(action: "request" | "stop") {
  return opened((await call<{ plan: SafetyPlan }>("safetyPlanConsult", { action }))
    .plan);
}
// Loads the safety plans that other users have shared with this account.
export async function sharedPlans() {
  return (
    await call<{
      plans: { ownerUid: string; ownerName: string; updatedAt: number }[];
    }>("safetyPlansSharedWithMe")
  ).plans;
}
// Loads the plan consultations assigned to the signed-in staff member.
export async function staffConsultations() {
  return call<{
    available: boolean;
    plans: {
      ownerUid: string;
      ownerName: string;
      updatedAt: number;
      ticketNumber: number;
      staffUid?: string;
      staffName?: string;
      conversationId?: string;
    }[];
  }>("safetyPlanConsultations");
}
// Lets the support queue know whether this staff member can take a ticket.
export async function setStaffAvailability(available: boolean) {
  return call<{ available: boolean }>("safetyPlanAvailability", { available });
}
