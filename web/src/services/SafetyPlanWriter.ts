// Saves safety plan sections, encrypting them on this device when switched on (issue #32).
import { accountKeysetSession, firebase } from "./AccountService";
import { encryptionSwitches } from "./EncryptionSwitches";
import { keyPinsRevision } from "./KeyPins";
import { mergeChecklist } from "./SafetyChecklistMerge";
import { openSealed } from "./SafetyPlanSeal";
import { loadReaders, readerUids, sealedChange, sealedFor, type PlanReader } from "./SafetyPlanSealing";
import { openPlan, type SafetyField, type SafetyPlan } from "./SafetyPlanOpening";

const SWITCH_CACHE_MS = 5 * 60_000;
const MERGE_ATTEMPTS = 3;
export const lockedSectionMessage =
  "This section is encrypted and cannot be opened here. Nothing was saved. " +
  "Unlock encrypted access with your account password, then try again.";

const writerId = crypto.randomUUID();
let clientSequence = 0;

type SyncResult = {
  plan: SafetyPlan;
  conflicts: string[];
  conflictValues?: Record<string, string>;
  /** Owner only, when asked for: the readable text the server still keeps for encrypted sections. */
  readableCopies?: Record<string, { value: string; revision: number }>;
};
export type SaveResult = Pick<SyncResult, "plan" | "conflicts" | "conflictValues">;

async function sync(data: Record<string, unknown>): Promise<SyncResult> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, "safetyPlanSync")(data)).data as SyncResult;
}

let switches: { value: ReturnType<typeof encryptionSwitches>; at: number } | null = null;
async function encryptPlansOn() {
  if (!switches || Date.now() - switches.at > SWITCH_CACHE_MS) {
    switches = { value: encryptionSwitches(), at: Date.now() };
  }
  const value = await switches.value;
  if (!value) switches = null;
  return value?.encryptPlans === true;
}

async function signedIn() {
  return (await firebase()).auth.currentUser?.uid ?? "";
}

// Background conversion waits for acceptance. Explicit edits use remembered keys.
const canConvert = (reader: PlanReader) => Boolean(reader.accountKeyset) && !reader.changed;

// Opened on this device before it is uploaded, so text that cannot be read here never replaces text that can.
async function checkedChange(ownerUid: string, key: string, text: string, readers: PlanReader[]) {
  const change = await sealedChange(ownerUid, key, text, readers);
  // Staff can open their own copy even if wrapping for the owner failed.
  if (!Object.hasOwn(JSON.parse(change.value).keys, ownerUid)) throw new Error(lockedSectionMessage);
  const viewer = await signedIn();
  if (await openSealed(ownerUid, key, change.value, viewer, accountKeysetSession.current(viewer)) !== text) {
    throw new Error(lockedSectionMessage);
  }
  return change;
}

// Only the owner turns a readable section into an encrypted one, and only when every reader can still open it.
async function readersForNewEncryption(plan: SafetyPlan): Promise<PlanReader[] | null> {
  const viewer = await signedIn();
  if (viewer !== plan.ownerUid || !accountKeysetSession.current(viewer) || !await encryptPlansOn()) return null;
  const readers = await loadReaders(readerUids(plan));
  if (readers.every(reader => reader.accountKeyset)) return readers;
  if (readers.some(reader => reader.changed)) throw new Error("Missing encryption key. Nothing was saved.");
  return null;
}

/**
 * Saves one section without overwriting a newer edit. An encrypted section stays encrypted, and a conflict in it is
 * merged here because the server cannot read it.
 */
export async function savePlanSection(
  plan: SafetyPlan, key: string, value: string, revision?: number, baseValue?: string, changedOnly = false,
): Promise<SaveResult> {
  let current: SafetyField = plan.fields[key] ?? { value: "", revision: 0 };
  if (current.locked) throw new Error(lockedSectionMessage);
  let base = baseValue ?? current.value;
  let expected = revision ?? current.revision;
  const request = (change: Record<string, unknown>) => sync({
    ownerUid: plan.ownerUid, defaults: {}, ...(changedOnly ? { changedOnly } : {}),
    changes: [{ key, ...change }],
  });
  // Reserve the edit's order before any lookup or encryption. Retries belong to this same edit.
  const sequence = ++clientSequence;
  const writer = () => ({ mutationId: crypto.randomUUID(), writerId, clientSequence: sequence });
  let readers = current.sealed ? null : await readersForNewEncryption(plan);
  if (!current.sealed && !readers) {
    const result = await request({ value, revision: expected, baseValue: base, ...writer() });
    const opened = await openPlan(result.plan);
    const stored = opened.fields[key];
    // Another device encrypted this section meanwhile, so the edit is sent again in that form.
    if (!result.conflicts.includes(key) || !stored?.sealed) return { ...result, plan: opened };
    if (stored.locked) throw new Error(lockedSectionMessage);
    plan = { ...plan, ...opened, fields: { ...plan.fields, ...opened.fields } };
    current = stored;
    expected = revision ?? expected;
  }
  readers ??= await loadReaders(readerUids(plan));
  let text = value;
  for (let attempt = 0; ; attempt++) {
    const result = await request({
      ...await checkedChange(plan.ownerUid, key, text, readers), revision: expected, deviceMerges: true, ...writer(),
    });
    const opened = await openPlan(result.plan);
    if (!result.conflicts.includes(key)) return { plan: opened, conflicts: [] };
    const theirs = opened.fields[key];
    if (!theirs || theirs.locked) throw new Error(lockedSectionMessage);
    // A conversion or a new reader changes only the revision. The edit then applies as it is, free text too.
    const merged = theirs.value === base
      ? { localValue: text, remoteValue: text, conflicted: false }
      : mergeChecklist(base, text, theirs.value);
    if (merged && !merged.conflicted && attempt < MERGE_ATTEMPTS) {
      text = merged.localValue;
      base = theirs.value;
      expected = theirs.revision;
      continue;
    }
    const mine = merged?.localValue ?? text;
    const conflict = { conflicts: [key], conflictValues: { [key]: mine } };
    if (await signedIn() === plan.ownerUid) {
      // What did not collide is saved. The owner then chooses between the two versions of the rest.
      if (merged && merged.remoteValue !== theirs.value) {
        const saved = await request({
          ...await checkedChange(plan.ownerUid, key, merged.remoteValue, readers),
          revision: theirs.revision, deviceMerges: true, ...writer(),
        });
        return { plan: await openPlan(saved.plan), ...conflict };
      }
      return { plan: opened, ...conflict };
    }
    // Staff leave a proposal for the owner. An older revision makes the server keep it beside the current text.
    const proposed = await request({
      ...await checkedChange(plan.ownerUid, key, mine, readers),
      revision: Math.max(theirs.revision - 1, 0), mutationId: crypto.randomUUID(),
    });
    return { plan: await openPlan(proposed.plan), ...conflict };
  }
}

/** Owner: chooses between the current section and the proposal waiting beside it. */
export async function resolvePlanProposal(plan: SafetyPlan, key: string, useIncoming: boolean): Promise<SafetyPlan> {
  const proposal = plan.pendingConflicts?.[key];
  if (!proposal) throw new Error("This conflict has already been resolved.");
  const field = plan.fields[key];
  if (field?.locked || (useIncoming && proposal.locked)) throw new Error(lockedSectionMessage);
  let revision = field?.revision;
  // The server cannot encrypt a proposal from an older app, so this device writes the chosen text itself.
  if (field?.sealed && useIncoming) {
    const saved = await savePlanSection(plan, key, proposal.value);
    if (saved.conflicts.length) return saved.plan;
    revision = saved.plan.fields[key]?.revision;
    useIncoming = false;
  }
  return openPlan((await sync({
    ownerUid: plan.ownerUid,
    resolution: { key, revision, mutationId: proposal.mutationId, useIncoming },
  })).plan);
}

const checkedOwners = new Set<string>();
let upkeep: Promise<unknown> = Promise.resolve();
let lastSeen = "";

async function keepSealed(plan: SafetyPlan): Promise<SafetyPlan | null> {
  const viewer = await signedIn();
  if (viewer !== plan.ownerUid || !accountKeysetSession.current(viewer)) return null;
  const sealed = Object.values(plan.fields).some((field) => field.sealed);
  const encrypt = await encryptPlansOn();
  if (!sealed && !encrypt) return null;
  const uids = readerUids(plan);
  const signature = JSON.stringify([uids, keyPinsRevision(),
    Object.entries(plan.fields).map(([key, field]) => [key, field.revision, field.locked === true])]);
  if (signature === lastSeen) return null;
  const readers = await loadReaders(uids);
  const convert = encrypt && readers.every(canConvert);
  const changes = [];
  for (const [key, field] of Object.entries(plan.fields)) {
    if (field.locked) continue;
    // A change of readers gets a new key. What a removed reader already saw cannot be taken back.
    if (field.sealed ? sealedFor(field.stored ?? "", readers) : !convert) continue;
    changes.push({
      key, ...await checkedChange(plan.ownerUid, key, field.value, readers),
      revision: field.revision, mutationId: crypto.randomUUID(), deviceMerges: true,
    });
  }
  if (!changes.length && (!sealed || checkedOwners.has(viewer))) {
    lastSeen = signature;
    return null;
  }
  if (changes.length) await sync({ ownerUid: plan.ownerUid, defaults: {}, changes });
  // Downloaded again by a second request, opened here, and compared with the readable text where that is still the
  // same version. Nothing is recorded as checked unless this succeeds, and it is safe to repeat.
  const result = await sync({ ownerUid: plan.ownerUid, defaults: {}, changes: [], readableCopies: true });
  const opened = await openPlan(result.plan);
  const verified = Object.entries(result.readableCopies ?? {}).flatMap(([key, copy]) => {
    const field = opened.fields[key];
    return field?.sealed && !field.locked && field.revision === copy.revision && field.value === copy.value
      ? [{ key, revision: field.revision }] : [];
  });
  if (verified.length) await sync({ ownerUid: plan.ownerUid, verified });
  checkedOwners.add(viewer);
  lastSeen = signature;
  return opened;
}

/**
 * Owner: encrypts readable sections when switched on, wraps encrypted ones for the current readers and confirms
 * that new copies open. Returns the newer plan, or null when nothing was sent. It never throws: the plan stays as
 * it is and the next change tries again.
 */
export function keepPlanSealed(plan: SafetyPlan): Promise<SafetyPlan | null> {
  const next = upkeep.then(() => keepSealed(plan)).catch(() => null);
  upkeep = next;
  return next;
}
