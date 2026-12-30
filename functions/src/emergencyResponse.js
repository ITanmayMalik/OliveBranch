// Admins: who is answering an emergency, and the alarm that repeats until somebody is.
// Everything here lives in emergencyResponses, which only admins can read. The person who asked for help can read their
// own emergencyReports document, so no admin name and no timer is ever written there.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {auth, db, messaging, FieldValue} = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
const {EMAIL_SECRETS, buildEmail, sendEmailOnce, resolveEmailRecipient} = require("./emailService");

const MINUTE = 60_000;
/** The only place these times are set. Apps show the resulting times and never calculate them. */
const TIMES = {
  // Nobody has taken the emergency: every admin is alerted again this often.
  ALERT_AGAIN: 5 * MINUTE,
  // Somebody took it and it is still open: they are asked whether they are still working on it.
  CHECK_UP: 30 * MINUTE,
  // They did not answer: every admin is told and somebody else may take it.
  ANSWER: 10 * MINUTE,
};
// While one run is sending, no other run sends the same alert. A run that crashed is repeated after this.
const LEASE = 2 * MINUTE;
const MAX_TRIES = 4;
const BATCH = 20;
const PER_RUN = 500;
// Requests from before this feature get a timer only when they are this new, so old open ones do not ring every phone.
const ADOPT_WITHIN = 24 * 60 * MINUTE;
const DEAD_TOKENS = new Set([
  "messaging/registration-token-not-registered", "messaging/invalid-registration-token",
]);

const runtime = {now: () => Date.now()};
const options = {enforceAppCheck: true, invoker: "public"};
const validId = value => typeof value === "string" &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
const responseRef = id => db.collection("emergencyResponses").doc(id);
const reportRef = id => db.collection("emergencyReports").doc(id);
// The reason lets the app show its own translated sentence.
const refuse = (reason, message, extra = {}) => new HttpsError("failed-precondition", message, {reason, ...extra});
const logFailure = (event, error) =>
  console.error(JSON.stringify({event, code: error?.code || error?.name || "unknown"}));

const FREE = {assignedUid: "", assignedName: "", assignedAt: 0, held: false, askedAt: 0, answerBy: 0, unanswered: false};
const CLOSED = {open: false, held: false, pending: null, nextAt: null, timerAt: 0, askedAt: 0, answerBy: 0, unanswered: false};

/** The first alert is sent by notifyEmergency when the report is created, so this starts by waiting. */
function newResponse(ownerUid) {
  const timerAt = runtime.now() + TIMES.ALERT_AGAIN;
  return {ownerUid, open: true, round: 1, wave: 1, pending: null, timerAt, nextAt: timerAt, ...FREE};
}

/**
 * Plans one more delivery. It stays pending until it was sent, so a crash repeats it instead of losing it.
 * round counts the alerts to every admin, so an app can show an alert again that was dismissed earlier.
 */
function plan(saved, kind, now, timerAt) {
  return {
    wave: saved.wave + 1, round: saved.round + (kind === "alert" ? 1 : 0),
    pending: {wave: saved.wave + 1, kind, tries: 0}, timerAt, nextAt: now,
  };
}

function take(saved, caller, now) {
  const timerAt = now + TIMES.CHECK_UP;
  return {
    ...FREE, assignedUid: caller.uid, assignedName: caller.name || "Administrator", held: true,
    assignedAt: saved.assignedUid === caller.uid ? saved.assignedAt : now, pending: null, timerAt, nextAt: timerAt,
  };
}

/** What happens when the timer runs out. */
function advance(saved, now) {
  if (!saved.assignedUid || saved.unanswered) {
    // Keeps the rhythm when the sweep is a little late, and never sends two alerts together after a long gap.
    const next = Math.max(saved.timerAt + TIMES.ALERT_AGAIN, now + TIMES.ALERT_AGAIN - MINUTE);
    return ["alerted_again", plan(saved, "alert", now, next)];
  }
  if (saved.askedAt) return ["no_answer", {...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN), unanswered: true}];
  const answerBy = now + TIMES.ANSWER;
  return ["asked", {...plan(saved, "check", now, answerBy), askedAt: now, answerBy}];
}

const view = (id, saved) => ({
  id, assignedUid: saved.assignedUid, assignedName: saved.assignedName, assignedAt: saved.assignedAt,
  askedAt: saved.askedAt, answerBy: saved.answerBy, unanswered: saved.unanswered,
});

/** Saves the change together with a line that says who did what. Names stay out of that history. */
function save(tx, id, saved, change, action, uid = "") {
  const next = {...saved, ...change};
  tx.set(responseRef(id), next);
  if (action) tx.set(responseRef(id).collection("events").doc(), {action, uid, round: next.round, at: FieldValue.serverTimestamp()});
  return next;
}

/** False only when the account is certainly no longer an enabled admin. An outage never takes an emergency away. */
async function stillAdmin(uid) {
  try {
    const user = await auth.getUser(uid);
    return !user.disabled && user.customClaims?.role === "ADMIN";
  } catch (error) {
    if (error?.code === "auth/user-not-found") return false;
    logFailure("emergency_admin_lookup_failed", error);
    return true;
  }
}

/** Runs one admin action on an open emergency. */
async function act(request, action) {
  const caller = await safetyCaller(request);
  if (caller.role !== "ADMIN") throw new HttpsError("permission-denied", "Administrator access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  const holder = (await responseRef(id).get()).get("assignedUid");
  const lapsedUid = holder && holder !== caller.uid && !await stillAdmin(holder) ? holder : "";
  return db.runTransaction(async tx => {
    const [report, response] = await Promise.all([tx.get(reportRef(id)), tx.get(responseRef(id))]);
    if (!report.exists) throw new HttpsError("not-found", "Emergency request not found.");
    if (report.get("resolvedAt")) throw refuse("resolved", "This emergency is already resolved.");
    const saved = response.exists ? response.data() : newResponse(report.get("ownerUid"));
    return view(id, action({tx, id, saved, caller, lapsedUid, now: runtime.now()}));
  });
}

exports.emergencyTake = onCall(options, request => act(request, ({tx, id, saved, caller, lapsedUid, now}) => {
  const holder = saved.assignedUid;
  // A repeated tap changes nothing. After the check-up it is an answer.
  if (holder === caller.uid) return saved.askedAt ? save(tx, id, saved, take(saved, caller, now), "still_working", caller.uid) : saved;
  if (holder && !saved.unanswered && holder !== lapsedUid) {
    throw refuse("taken", `Someone else took it first: ${saved.assignedName}`, {name: saved.assignedName, at: saved.assignedAt});
  }
  const next = save(tx, id, saved, take(saved, caller, now), "took", caller.uid);
  if (holder) save(tx, id, next, {}, "passed_over", holder);
  return next;
}));

function requireHolder(saved, caller) {
  if (saved.assignedUid === caller.uid) return;
  throw refuse("not_yours", saved.assignedName ?
    `This emergency is now with ${saved.assignedName}.` : "This emergency is no longer assigned to you.", {name: saved.assignedName});
}

exports.emergencyStillWorking = onCall(options, request => act(request, ({tx, id, saved, caller, now}) => {
  requireHolder(saved, caller);
  return save(tx, id, saved, take(saved, caller, now), "still_working", caller.uid);
}));

exports.emergencyHandBack = onCall({...options, secrets: EMAIL_SECRETS}, async request => {
  const result = await act(request, ({tx, id, saved, caller, now}) => {
    // The reply to the first tap was lost.
    if (!saved.assignedUid) return saved;
    requireHolder(saved, caller);
    return save(tx, id, saved, {...FREE, ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)}, "handed_back", caller.uid);
  });
  await runNow(result.id);
  return result;
});

/** Part of the transaction that resolves or reopens the report. The response was read before anything was written. */
function settleResponse(tx, id, response, {resolved, ownerUid, callerUid}) {
  const saved = response.exists ? response.data() : newResponse(ownerUid);
  if (resolved) {
    if (response.exists) save(tx, id, saved, CLOSED, "resolved", callerUid);
    return;
  }
  const now = runtime.now();
  save(tx, id, saved, {...FREE, open: true, ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)}, "reopened", callerUid);
}

/**
 * Pushes to the phones of one admin that have not received this alert yet, and returns the phones that were finished.
 * Each phone is named "adminUid/deviceId", so no notification token is copied into a delivery record.
 */
async function pushToAdmin(uid, data, delivered) {
  const devices = await db.collection("notificationTokens").doc(uid).collection("devices").get();
  const waiting = devices.docs
    .map(doc => ({key: `${uid}/${doc.id}`, token: doc.get("token")}))
    .filter(({key, token}) => typeof token === "string" && token && !delivered.has(key));
  const finished = [];
  let failed = 0;
  for (let offset = 0; offset < waiting.length; offset += 500) {
    const batch = waiting.slice(offset, offset + 500);
    try {
      const result = await messaging.sendEachForMulticast({
        tokens: batch.map(device => device.token), data: {...data, recipientId: uid}, android: {priority: "high"},
      });
      result.responses.forEach((response, index) => {
        // A phone that no longer exists can never succeed, so it is not tried again.
        if (response.success || DEAD_TOKENS.has(response.error?.code)) finished.push(batch[index].key);
        else failed++;
      });
    } catch {
      failed += batch.length;
    }
  }
  return {finished, failed};
}

/** Tries every enabled admin before reporting a failure, so one bad phone never holds back another admin. */
async function pushToEveryAdmin(emergencyId, delivered) {
  const uids = [], finished = [];
  let failed = 0, error = null, pageToken;
  do {
    let page;
    try {
      // Auth records determine recipients, including admins absent from the directory cache.
      page = await auth.listUsers(1000, pageToken);
    } catch (failure) {
      error = failure;
      break;
    }
    const admins = page.users.filter(user => !user.disabled && user.customClaims?.role === "ADMIN").map(user => user.uid);
    uids.push(...admins);
    const results = await Promise.allSettled(admins.map(uid => pushToAdmin(uid, {type: "emergency", emergencyId}, delivered)));
    for (const result of results) {
      if (result.status === "rejected") {
        failed++;
        continue;
      }
      finished.push(...result.value.finished);
      failed += result.value.failed;
    }
    pageToken = page.pageToken;
  } while (pageToken);
  return {uids, finished, failed, error};
}

/** Emails say nothing about the person, the place or what happened, because they also appear on lock screens. */
async function emailAdmins(uids, key, kind = "alert") {
  const check = kind === "check";
  const heading = check ? "Are you still working on this?" : "An alert needs a response";
  const mail = buildEmail({
    subject: heading, heading,
    paragraphs: [check ? "Sign in to answer. If you do not answer, someone else can take over." : "Sign in to see it."],
    footerNote: "This email leaves out all details on purpose.",
  });
  const results = await Promise.allSettled(uids.map(async uid => {
    const recipient = await resolveEmailRecipient(uid, ["ADMIN"]);
    if (!recipient) return;
    await sendEmailOnce(`${key}:${uid}`, {uid, eventType: check ? "emergency_check_up" : "emergency_response_needed"},
      {to: recipient.email, ...mail});
  }));
  return results.filter(result => result.status === "rejected").length;
}

/** Decides from the current records, inside a transaction, so two runs can never send the same alert at once. */
async function claim(id, lapsedUid) {
  return db.runTransaction(async tx => {
    const [report, response] = await Promise.all([tx.get(reportRef(id)), tx.get(responseRef(id))]);
    const saved = response.data();
    if (!saved?.open) return null;
    if (!report.exists || report.get("resolvedAt")) {
      save(tx, id, saved, CLOSED);
      return null;
    }
    const now = runtime.now();
    const lapsed = lapsedUid && saved.assignedUid === lapsedUid;
    if (!lapsed && !(saved.nextAt <= now)) return null;
    let action = "", change = {};
    if (lapsed) {
      action = "released";
      change = {...FREE, ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)};
    } else if (saved.timerAt <= now) [action, change] = advance(saved, now);
    const pending = change.pending || saved.pending;
    if (!pending) {
      save(tx, id, saved, {nextAt: saved.timerAt});
      return null;
    }
    const timerAt = change.timerAt || saved.timerAt;
    return save(tx, id, saved, {
      ...change, pending: {...pending, tries: pending.tries + 1}, nextAt: Math.min(now + LEASE, timerAt),
    }, action, lapsed ? lapsedUid : saved.assignedUid);
  });
}

async function deliver(id, saved) {
  const {wave, kind, tries} = saved.pending;
  const record = responseRef(id).collection("deliveries").doc(String(wave));
  const before = await record.get();
  const delivered = new Set((before.exists && before.get("delivered")) || []);
  const result = kind === "check" ?
    {uids: [saved.assignedUid], ...await pushToAdmin(saved.assignedUid, {type: "emergency_check_up", emergencyId: id}, delivered)} :
    await pushToEveryAdmin(id, delivered);
  // If this is not saved, phones may ring twice, which is safer than not at all.
  await record.set({delivered: [...delivered, ...result.finished]}).catch(error => logFailure("emergency_delivery_save_failed", error));
  if (result.error) logFailure("emergency_admin_list_failed", result.error);
  const unsentEmails = await emailAdmins(result.uids, `emergency:${id}:${wave}`, kind);
  const done = !result.failed && !result.error && !unsentEmails;
  await db.runTransaction(async tx => {
    const current = (await tx.get(responseRef(id))).data();
    if (!current?.open || current.pending?.wave !== wave) return;
    save(tx, id, current, done || tries >= MAX_TRIES ? {pending: null, nextAt: current.timerAt} :
      {nextAt: Math.min(runtime.now() + MINUTE, current.timerAt)});
  });
}

async function handle(id, holder) {
  const lapsedUid = holder && !await stillAdmin(holder) ? holder : "";
  const due = await claim(id, lapsedUid);
  if (due) await deliver(id, due);
}

/** Sends straight away what an action just planned. If this fails, the next sweep sends it. */
async function runNow(id) {
  try {
    await handle(id, "");
  } catch (error) {
    logFailure("emergency_alert_failed", error);
  }
}

/** Gives a timer to a recent open request that was made before this feature. Somebody may take older ones by hand. */
async function adoptRecent(now) {
  const since = new Date(now - ADOPT_WITHIN);
  const found = await Promise.all(["createdAt", "reopenedAt"]
    .map(field => db.collection("emergencyReports").where(field, ">=", since).get()));
  const open = new Map(found.flatMap(rows => rows.docs).filter(row => !row.get("resolvedAt")).map(row => [row.id, row.get("ownerUid")]));
  await Promise.all([...open].map(async ([id, ownerUid]) => {
    if ((await responseRef(id).get()).exists) return;
    // A deleted account leaves its report behind, but nobody can be helped through it any more.
    const owner = await auth.getUser(ownerUid).catch(error => error?.code === "auth/user-not-found" ? null : {});
    if (!owner) return;
    await db.runTransaction(async tx => {
      const [report, response] = await Promise.all([tx.get(reportRef(id)), tx.get(responseRef(id))]);
      if (!response.exists && report.exists && !report.get("resolvedAt")) save(tx, id, newResponse(ownerUid), {}, "timer_added");
    });
  }));
}

async function sweep() {
  const now = runtime.now();
  await adoptRecent(now).catch(error => logFailure("emergency_adopt_failed", error));
  const responses = db.collection("emergencyResponses");
  const [due, held] = await Promise.all([
    responses.where("nextAt", "<=", now).limit(PER_RUN).get(),
    // Looked at every time: an admin who was disabled or demoted must not keep the alarm quiet.
    responses.where("held", "==", true).get(),
  ]);
  const rows = [...new Map([...due.docs, ...held.docs].map(row => [row.id, row.get("assignedUid")]))];
  let failed = 0;
  for (let index = 0; index < rows.length; index += BATCH) {
    // One failing emergency never holds back another. It stays due, so a later run tries it again.
    const results = await Promise.allSettled(rows.slice(index, index + BATCH).map(([id, holder]) => handle(id, holder)));
    for (const result of results) {
      if (result.status !== "rejected") continue;
      failed++;
      logFailure("emergency_alert_failed", result.reason);
    }
  }
  return {handled: rows.length - failed, failed};
}

exports.emergencySweep = onSchedule(
  {schedule: "every 1 minutes", secrets: EMAIL_SECRETS, timeoutSeconds: 300, maxInstances: 2}, async () => { await sweep(); },
);

/** Account deletion: removes what was kept about a person, and frees the emergencies of a deleted admin. */
async function forgetAccount(uid) {
  const responses = db.collection("emergencyResponses");
  const [owned, assigned] = await Promise.all([
    responses.where("ownerUid", "==", uid).get(), responses.where("assignedUid", "==", uid).get(),
  ]);
  await Promise.all([
    ...owned.docs.flatMap(row => [db.recursiveDelete(row.ref), db.collection("emergencyPushes").doc(row.id).delete()]),
    ...assigned.docs.map(row => db.runTransaction(async tx => {
      const saved = (await tx.get(row.ref)).data();
      if (saved?.assignedUid !== uid) return;
      const now = runtime.now();
      // The next sweep alerts every admin.
      save(tx, row.id, saved, {...FREE, ...(saved.open ? plan(saved, "alert", now, now + TIMES.ALERT_AGAIN) : {})}, "released", uid);
    })),
  ]);
}

// Used by other server modules. index.js deploys only the functions above.
Object.defineProperty(exports, "internal", {
  value: {responseRef, newResponse, settleResponse, pushToEveryAdmin, emailAdmins, runNow, forgetAccount},
  enumerable: false,
});
Object.defineProperty(exports, "_test", {
  value: {TIMES, MINUTE, LEASE, sweep, setNow: now => { runtime.now = now; }}, enumerable: false,
});
