// Web safe-app users: keeps an unsent emergency alert in this browser and retries it with the same id.
import { firebase } from "./AccountService";
import { database } from "./LocalDataStore";
import { submitEmergencyAlert, type EmergencyProgress } from "./EmergencyResponseService";
import type { Entry, Identity, Profile } from "../domain/DomainModels";

// An alert older than this is never sent automatically, because a late one would be a false alarm.
export const SOS_AUTO_SEND_LIMIT_MS = 30 * 60 * 1000;
const retryDelays = [2_000, 5_000, 15_000, 30_000, 60_000];

// Only ids, times and finished steps are stored. No names, places or report contents.
export interface PendingEmergency {
  id: string;
  uid: string;
  createdAt: number;
  // Time of the latest press on an unsent alert. Pressing again is a new request for help, so it restarts the limit.
  requestedAt?: number;
  alert: "pending" | "sent";
  // True once a request may have reached the server, so it cannot be called "not sent".
  attempted: boolean;
  refused?: boolean;
  // The person tapped the PIN screen's leaf again while this was unsent.
  again?: boolean;
  adminCount?: number;
  location: "pending" | "sent" | "unavailable" | "failed";
  pdf: "pending" | "sent" | "failed";
  // The safety plan copy for administrators. Left out when the server does not ask for one.
  plan?: "pending" | "sent" | "failed";
}

export interface SosStatus {
  id: string;
  alert: "waiting" | "sent" | "refused" | "expired";
  unconfirmed: boolean;
  adminCount?: number;
  location: PendingEmergency["location"];
  pdf: PendingEmergency["pdf"];
}

export interface EmergencyMaterial {
  identity: Identity;
  profile: Profile;
  entries: Entry[];
  stillOpen: () => boolean;
}

interface Account {
  record?: PendingEmergency;
  persisted: boolean;
  last: SosStatus | null;
  listeners: Set<(status: SosStatus | null) => void>;
  material?: () => EmergencyMaterial;
  running: Map<string, Promise<void>>;
  timer?: ReturnType<typeof setTimeout>;
  tries: number;
  // The latest alert raised from the PIN screen.
  raised?: { id: string; at: number };
  // Called once, when the server has accepted that alert.
  onSent?: () => void;
}

const accountStates = new Map<string, Account>();
const logged = new Set<string>();
// Alerts that arrived although their reply was lost, and that administrators have already resolved.
const closed = new Set<string>();
const cancelled = new Error("Emergency attempt cancelled.");
const key = (uid: string) => `pending-emergency:${uid}`;
const limitStart = (record: PendingEmergency) => record.requestedAt ?? record.createdAt;
const expired = (record: PendingEmergency) => Date.now() - limitStart(record) > SOS_AUTO_SEND_LIMIT_MS;

function account(uid: string) {
  let state = accountStates.get(uid);
  if (!state) {
    state = { persisted: false, last: null, listeners: new Set(), running: new Map(), tries: 0 };
    accountStates.set(uid, state);
  }
  return state;
}

// Storage is read each time so another tab's progress or sign-out is seen. Sending never depends on it.
async function load(uid: string): Promise<PendingEmergency | undefined> {
  const state = account(uid);
  try {
    const value = await (await database).get("device", key(uid)) as PendingEmergency | undefined;
    if (value?.uid === uid && typeof value.id === "string" && typeof value.createdAt === "number") {
      state.record = value;
      state.persisted = true;
    } else if (state.persisted) {
      state.record = undefined;
    }
  } catch {
    // The copy in memory is used.
  }
  return state.record;
}

async function save(record: PendingEmergency) {
  const state = account(record.uid);
  state.record = record;
  try {
    await (await database).put("device", record, key(record.uid));
    state.persisted = true;
  } catch {
    state.persisted = false;
  }
}

// Changes a record only while it still exists, so a sign-out is never undone.
async function update(uid: string, id: string, patch: Partial<PendingEmergency>) {
  const state = account(uid);
  try {
    const transaction = (await database).transaction("device", "readwrite");
    const current = await transaction.store.get(key(uid)) as PendingEmergency | undefined;
    if (current?.id === id) await transaction.store.put({ ...current, ...patch }, key(uid));
    await transaction.done;
    if (current?.id === id) state.record = { ...current, ...patch };
    else if (state.persisted) return;
    else if (state.record?.id === id) state.record = { ...state.record, ...patch };
  } catch {
    if (state.record?.id === id) state.record = { ...state.record, ...patch };
  }
  publish(uid);
}

async function remove(uid: string) {
  const state = account(uid);
  state.record = undefined;
  state.persisted = false;
  clearTimeout(state.timer);
  try {
    await (await database).delete("device", key(uid));
  } catch {
    // Nothing was stored.
  }
}

function statusOf(record: PendingEmergency): SosStatus {
  return {
    id: record.id,
    alert: record.alert === "sent" ? "sent"
      : record.refused ? "refused"
        : expired(record) ? "expired" : "waiting",
    unconfirmed: record.alert === "pending" && record.attempted && !record.refused,
    adminCount: record.adminCount,
    // Nothing is retried after the age limit, so an unfinished step is not still coming.
    location: record.location === "pending" && expired(record) ? "failed" : record.location,
    pdf: record.pdf === "pending" && expired(record) ? "failed" : record.pdf,
  };
}

function publish(uid: string) {
  const state = account(uid);
  if (state.record) state.last = statusOf(state.record);
  state.listeners.forEach((listener) => listener(state.last));
  if (state.last?.alert !== "sent") return;
  const { onSent } = state;
  state.onSent = undefined;
  onSent?.();
}

function withLock(name: string, work: () => Promise<void>) {
  const locks = typeof navigator === "undefined" ? undefined : navigator.locks;
  return locks?.request ? locks.request(name, work) as Promise<void> : work();
}

// Runs one attempt at a time for each alert, in this tab and across tabs.
function run(uid: string, manual = false, material?: EmergencyMaterial): Promise<void> {
  const state = account(uid);
  const id = state.record?.id;
  if (!id) return Promise.resolve();
  const running = state.running.get(id);
  if (running) return running;
  clearTimeout(state.timer);
  const next = withLock(`olive-sos-${id}`, () => attempt(uid, id, manual, material))
    .catch(() => undefined)
    .finally(() => {
      state.running.delete(id);
      schedule(uid);
    });
  state.running.set(id, next);
  return next;
}

async function attempt(uid: string, id: string, manual: boolean, given?: EmergencyMaterial) {
  const state = account(uid);
  let record = await load(uid);
  // Deleted elsewhere (sign-out, or finished in another tab): stop showing a state nothing is working on.
  if (!record) state.last = null;
  if (record?.id !== id || (record.refused && !manual)) return publish(uid);
  if (expired(record)) {
    if (record.alert === "sent") {
      publish(uid);
      return remove(uid);
    }
    if (!manual) return publish(uid);
    await update(uid, id, { requestedAt: Date.now() });
    record = state.record!;
  }
  const material = given ?? state.material?.();
  const needsLocation = record.location === "pending" || record.location === "failed";
  const needsPdf = record.pdf !== "sent" && Boolean(material);
  if (record.alert === "sent" && !needsLocation && !needsPdf && !needsPlan(record)) return publish(uid);

  const progress = async (step: EmergencyProgress) => {
    if (step.alert === "sending") {
      // Never send under another account, after sign-out, or once the alert is too old.
      const { auth } = await firebase();
      await auth?.authStateReady?.();
      if (auth && auth.currentUser?.uid !== uid) throw cancelled;
      const current = await load(uid);
      if (current?.id !== id || (current.alert !== "sent" && expired(current))) throw cancelled;
      if (current.refused) await update(uid, id, { refused: false });
      if (typeof navigator === "undefined" || navigator.onLine !== false)
        await update(uid, id, { attempted: true });
      return;
    }
    if (step.closed) {
      closed.add(id);
      state.last = null;
      const previous = state.record;
      // A restarted limit gives an alert that was already sent no extra time to raise another one.
      const again = previous?.again &&
        (previous.alert !== "sent" || Date.now() - previous.createdAt <= SOS_AUTO_SEND_LIMIT_MS);
      await remove(uid);
      publish(uid);
      // The new tap joined an alert that was already dealt with, so it needs its own.
      if (again) {
        await begin(uid);
        void run(uid);
      }
      return;
    }
    const patch: Partial<PendingEmergency> = {};
    if (step.alert === "sent") {
      const plan = step.planCopy ? (state.record?.plan === "sent" ? "sent" : "pending") : undefined;
      Object.assign(patch, { alert: "sent", adminCount: step.adminCount, plan });
    }
    if (step.plan) patch.plan = step.plan;
    if (step.location) patch.location = step.location;
    if (step.pdf) patch.pdf = step.pdf;
    await update(uid, id, patch);
    // A location answer can arrive after the rest of the attempt has finished.
    if (step.location || step.plan) await finish(uid, id);
  };

  try {
    await submitEmergencyAlert({
      identity: material?.identity ?? { uid, username: uid, role: "USER" },
      profile: material?.profile,
      entries: record.pdf === "sent" ? undefined : material?.entries,
      cloudMode: true,
      stillOpen: material?.stillOpen ?? (() => false),
      emergencyId: id,
      locationSent: !needsLocation,
      planSent: record.plan === "sent",
      onProgress: progress,
    });
  } catch (error) {
    const code = String((error as { code?: unknown })?.code ?? "").replace("functions/", "");
    if (error !== cancelled && (code === "permission-denied" || code === "invalid-argument")) {
      if (state.record?.alert === "sent") return remove(uid);
      await update(uid, id, { refused: true });
    }
    return publish(uid);
  }
  await finish(uid, id);
}

const needsPlan = (record: PendingEmergency) => record.plan === "pending" || record.plan === "failed";

// Forgets an alert once every step is done. The last status stays on screen.
async function finish(uid: string, id: string) {
  const record = account(uid).record;
  if (record?.id !== id) return;
  if (record.alert === "sent" && record.pdf === "sent" && !needsPlan(record) &&
    (record.location === "sent" || record.location === "unavailable")) {
    publish(uid);
    await remove(uid);
  }
}

// Plans the next retry with a growing, capped delay. Nothing is planned after the age limit.
function schedule(uid: string) {
  const state = account(uid);
  clearTimeout(state.timer);
  const record = state.record;
  publish(uid);
  if (!record || record.refused) return;
  const needed = record.alert === "pending" || record.location === "pending" ||
    record.location === "failed" || needsPlan(record) || (record.pdf !== "sent" && Boolean(state.material));
  if (!needed || expired(record)) return;
  const remaining = limitStart(record) + SOS_AUTO_SEND_LIMIT_MS - Date.now();
  const delay = retryDelays[Math.min(state.tries++, retryDelays.length - 1)];
  state.timer = setTimeout(() => void run(uid), Math.min(delay, remaining + 1));
}

async function begin(uid: string) {
  const record: PendingEmergency = {
    id: crypto.randomUUID(), uid, createdAt: Date.now(), alert: "pending",
    attempted: false, location: "pending", pdf: "pending",
  };
  account(uid).persisted = false;
  await save(record);
  return record;
}

// Saves a new alert, or reuses the unsent one, and resolves after the first attempt.
export async function sendEmergency(material: EmergencyMaterial): Promise<SosStatus> {
  const { uid } = material.identity;
  const state = account(uid);
  let record = await load(uid);
  if (!record || record.alert === "sent" || record.refused || expired(record)) record = await begin(uid);
  else await update(uid, record.id, { requestedAt: Date.now() });
  state.tries = 0;
  await run(uid, false, material);
  // The person is asking for help now, so an alert that was already dealt with is replaced by a new one.
  if (closed.has(record.id)) {
    await begin(uid);
    await run(uid, false, material);
  }
  return state.last!;
}

// A second three taps this soon is the same call for help, even if the server already has the first.
const SOS_REPEAT_MS = 10_000;

// Raises an alert from the PIN screen, where there is no profile or notes. It is saved and sent at once; this
// resolves once it is saved, without waiting for the server. An unsent one is joined and tried again.
// `onSent` is called only if the server accepts it, which may be after a later retry.
export async function raiseLockedEmergency(uid: string, onSent?: () => void): Promise<void> {
  const state = account(uid);
  const saved = await load(uid);
  state.tries = 0;
  if (saved && saved.alert !== "sent" && !saved.refused && !expired(saved)) {
    state.onSent = onSent;
    await update(uid, saved.id, { again: true, requestedAt: Date.now() });
    // An attempt already under way has read the flag or will; otherwise this starts one at once.
    void run(uid);
    return;
  }
  const { raised, last } = state;
  if (raised && Date.now() - raised.at < SOS_REPEAT_MS && last?.id === raised.id && last.alert === "sent") return onSent?.();
  const { id } = await begin(uid);
  state.raised = { id, at: Date.now() };
  state.onSent = onSent;
  void run(uid).then(async () => {
    // The alert had already been dealt with, so the person's new request needs its own.
    if (closed.has(id)) {
      await begin(uid);
      await run(uid);
    }
  });
}

// "Try again" and "Send now": the person asked, so the age limit is restarted.
export async function retryEmergency(uid: string) {
  account(uid).tries = 0;
  const record = await load(uid);
  if (record && record.alert !== "sent") await update(uid, record.id, { requestedAt: Date.now() });
  await run(uid, true);
  if (record && closed.has(record.id)) {
    await begin(uid);
    await run(uid, true);
  }
}

// Continues a saved alert after a reload, an unlock, or a returning connection.
export async function resumeEmergency(uid: string) {
  account(uid).tries = 0;
  if (!await load(uid)) return;
  publish(uid);
  await run(uid);
}

// Continues every alert saved in this browser after a reload. It does not need the PIN enrollment, which can be gone.
export async function resumeSavedEmergencies() {
  try {
    const prefix = key("");
    for (const name of await (await database).getAllKeys("device"))
      if (typeof name === "string" && name.startsWith(prefix)) void resumeEmergency(name.slice(prefix.length));
  } catch {
    // Storage is unavailable, so nothing was saved.
  }
}

export async function discardEmergency(uid: string) {
  await remove(uid);
  const state = account(uid);
  state.last = null;
  state.onSent = undefined;
  publish(uid);
}

// Gives retries the unlocked profile and notes needed for the PDF. Call the result when locked.
export function attachEmergencyMaterial(uid: string, material: () => EmergencyMaterial) {
  const state = account(uid);
  state.material = material;
  void resumeEmergency(uid);
  return () => {
    if (state.material === material) state.material = undefined;
  };
}

export function observeEmergency(uid: string, listener: (status: SosStatus | null) => void) {
  const state = account(uid);
  state.listeners.add(listener);
  listener(state.last);
  return () => { state.listeners.delete(listener); };
}

// True the first time only, so account history records a sent alert once.
export function claimEmergencyLog(id: string) {
  if (logged.has(id)) return false;
  logged.add(id);
  return true;
}

export function resetPendingEmergencies() {
  accountStates.forEach((state) => clearTimeout(state.timer));
  accountStates.clear();
  logged.clear();
  closed.clear();
}

if (typeof window !== "undefined") {
  window.addEventListener?.("online", () => {
    accountStates.forEach((state, uid) => {
      if (state.record) void resumeEmergency(uid);
    });
  });
}
