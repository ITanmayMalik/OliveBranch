// Admins: who is answering an emergency, and the alarm that repeats until somebody is.
// Everything here lives in emergencyResponses, which only admins can read. The person who asked for help can read their
// own emergencyReports document, so no admin name and no timer is ever written there.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {auth, db, messaging, FieldValue} = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
const {usernameOrBlank} = require("./accountUsername");
const {EMAIL_SECRETS, buildEmail, sendEmailOnce, resolveEmailRecipient, SWEPT_LEASE_MS} = require("./emailService");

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
// A repeat press that joins a ringing alarm rings phones itself only when the person's last alert was this long ago.
const REPEAT_QUIET = MINUTE;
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
const adminName = async user => await usernameOrBlank(user.uid) || "Administrator";
const logFailure = (event, error) =>
  console.error(JSON.stringify({event, code: error?.code || error?.name || "unknown"}));

// grouped means another alarm of the same person is ringing for this one, so this one has no timer of its own.
const UNGROUPED = {grouped: false, groupedInto: "", quiet: false};
const FREE = {assignedUid: "", assignedName: "", assignedAt: 0, held: false, askedAt: 0, answerBy: 0, unanswered: false,
  ...UNGROUPED};
// A suggestion only helps admins to choose. It never counts as a response and never stops the repeated alerts.
const NO_READERS = {readersKnown: false, readersConfirmed: false, readers: [], readerUids: [], suggestedUid: "", suggestedName: ""};
const CLOSED = {open: false, held: false, pending: null, nextAt: null, timerAt: 0, askedAt: 0, answerBy: 0, unanswered: false,
  grouped: false};

/** The first alert is sent by notifyEmergency when the report is created, so this starts by waiting. */
function newResponse(ownerUid) {
  const timerAt = runtime.now() + TIMES.ALERT_AGAIN;
  return {ownerUid, pressedAt: runtime.now(), open: true, round: 1, wave: 1, pending: null, timerAt, nextAt: timerAt,
    ...FREE, ...NO_READERS};
}

// Ringing means that every admin is still being alerted again and again, because nobody is working on it.
const isRinging = saved => saved.open && !saved.grouped && (!saved.assignedUid || saved.unanswered);

const ownedBy = ownerUid => db.collection("emergencyResponses").where("ownerUid", "==", ownerUid).get();

/**
 * The record for a new alert. While an earlier alert of the same person is still ringing, the new one joins it instead
 * of starting a second alarm. The report itself is always kept. Any doubt gives the new alert its own alarm.
 */
async function responseForNewAlert(ownerUid) {
  const fresh = newResponse(ownerUid);
  try {
    const {docs: rows} = await ownedBy(ownerUid);
    const ringing = rows.find(row => isRinging(row.data()));
    if (!ringing) return fresh;
    const quiet = rows.some(row => !row.get("quiet") && runtime.now() - row.get("pressedAt") < REPEAT_QUIET);
    return {...fresh, grouped: true, groupedInto: ringing.id, quiet, timerAt: 0, nextAt: null};
  } catch (error) {
    logFailure("emergency_group_failed", error);
    return fresh;
  }
}

/**
 * Checks the grouping again in the transaction that saves the alert, because an admin may have taken or resolved the
 * ringing alarm since it was looked up. Otherwise the new alert would be saved with nothing left to ring for it.
 */
async function confirmGroup(tx, response) {
  if (!response.grouped) return response;
  try {
    const [report, ringing] = await Promise.all(
      [tx.get(reportRef(response.groupedInto)), tx.get(responseRef(response.groupedInto))]);
    if (ringing.exists && ringing.get("ownerUid") === response.ownerUid && isRinging(ringing.data()) &&
        report.exists && report.get("ownerUid") === response.ownerUid && !report.get("resolvedAt")) return response;
  } catch (error) {
    logFailure("emergency_group_failed", error);
  }
  const timerAt = response.pressedAt + TIMES.ALERT_AGAIN;
  return {...response, ...UNGROUPED, timerAt, nextAt: timerAt};
}

/**
 * Gives an alarm back to alerts whose ringing alarm was resolved or removed. The newest one rings for the others, so
 * each stays open until an admin resolves it.
 */
async function regroup(ownerUid) {
  const promoted = await db.runTransaction(async tx => {
    const rows = await Promise.all((await ownedBy(ownerUid)).docs.map(async row => ({id: row.id, saved: (await tx.get(row.ref)).data()})));
    const open = new Map(rows.filter(row => row.saved?.open).map(row => [row.id, row.saved]));
    const orphans = [...open].filter(([, saved]) => saved.grouped && (!open.has(saved.groupedInto) || open.get(saved.groupedInto).grouped))
      .sort(([, a], [, b]) => b.pressedAt - a.pressedAt);
    if (!orphans.length) return "";
    let ringing = [...open].find(([, saved]) => isRinging(saved))?.[0];
    let started = "";
    if (!ringing) {
      const [id, saved] = orphans.shift();
      const now = runtime.now();
      save(tx, id, saved, {...UNGROUPED, ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)}, "alarm_moved");
      ringing = started = id;
    }
    for (const [id, saved] of orphans) save(tx, id, saved, {groupedInto: ringing});
    return started;
  });
  if (promoted) await runNow(promoted);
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

/** Frees the emergency. Somebody who just gave it back, or left, is not suggested for it again. */
const release = saved => ({
  ...FREE, ...(saved.suggestedUid === saved.assignedUid ? {suggestedUid: "", suggestedName: ""} : {}),
});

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
    return save(tx, id, saved, {...release(saved), ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)}, "handed_back", caller.uid);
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

/** The admins with the fewest open emergencies first, and ties in random order. */
function leastBusyFirst(uids, openCounts, random = Math.random) {
  return uids.map(uid => ({uid, open: openCounts.get(uid) || 0, tie: random()}))
    .sort((a, b) => a.open - b.open || a.tie - b.tie).map(row => row.uid);
}

/** How many open emergencies each admin has. An unknown number must never delay an alert, so it counts as none. */
async function openCounts() {
  const counts = new Map();
  try {
    const held = await db.collection("emergencyResponses").where("held", "==", true).get();
    for (const row of held.docs) counts.set(row.get("assignedUid"), (counts.get(row.get("assignedUid")) || 0) + 1);
  } catch (error) {
    logFailure("emergency_counts_failed", error);
  }
  return counts;
}

const readerFields = (readers, suggested) => ({
  readersKnown: true, readers, readerUids: readers.map(reader => reader.uid),
  suggestedUid: suggested?.uid || "", suggestedName: suggested?.name || "",
});

/** The admins whose keys were already given to the phone for this alert. */
async function savedReaderUids(id) {
  return (await responseRef(id).get()).get("readerUids") || [];
}

/**
 * Remembers who the phone encrypts the report for, the suggested admin first. The first choice stays, because the
 * phone may already have used it. Returns the admins that count.
 */
async function keepReaders(id, readers) {
  return db.runTransaction(async tx => {
    const response = await tx.get(responseRef(id));
    const saved = response.data();
    if (!saved || saved.readersConfirmed || !readers.length && saved.readersKnown) return readers.map(reader => reader.uid);
    // Chosen again only when none of the first ones can open anything any more.
    if (saved.readerUids?.length && saved.readerUids.some(uid => readers.some(reader => reader.uid === uid))) return saved.readerUids;
    save(tx, id, saved, readerFields(readers, readers[0]));
    return readers.map(reader => reader.uid);
  });
}

/** Once the report is attached, the people it was really encrypted for are the truth. */
async function confirmReaders(id, uids) {
  const users = await Promise.all(uids.map(uid => auth.getUser(uid).catch(error => {
    if (error?.code === "auth/user-not-found") return null;
    throw error;
  })));
  const readers = await Promise.all(users.filter(user => user && !user.disabled && user.customClaims?.role === "ADMIN")
    .map(async user => ({uid: user.uid, name: await adminName(user)})));
  const counts = await openCounts();
  await db.runTransaction(async tx => {
    const saved = (await tx.get(responseRef(id))).data();
    if (!saved || saved.readersConfirmed) return;
    const suggestedUid = readers.some(reader => reader.uid === saved.suggestedUid) ?
      saved.suggestedUid : leastBusyFirst(readers.map(reader => reader.uid), counts)[0];
    save(tx, id, saved, {...readerFields(readers, readers.find(reader => reader.uid === suggestedUid)), readersConfirmed: true});
  });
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
      {to: recipient.email, ...mail}, {leaseMs: SWEPT_LEASE_MS});
  }));
  return results.filter(result => result.status === "rejected").length;
}

/** Decides from the current records, inside a transaction, so two runs can never send the same alert at once. */
async function claim(id, lapsedUid) {
  return db.runTransaction(async tx => {
    const [report, response] = await Promise.all([tx.get(reportRef(id)), tx.get(responseRef(id))]);
    const saved = response.data();
    if (!saved?.open || saved.grouped) return null;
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
      change = {...release(saved), ...plan(saved, "alert", now, now + TIMES.ALERT_AGAIN)};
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

// Concurrent starts can both see no earlier alarm. Merge their timers in the background,
// never their first deliveries. An assignment, a pending delivery or a missing report wins over grouping.
async function mergeTimers(ownerUid) {
  const candidates = (await ownedBy(ownerUid)).docs.filter(row => isRinging(row.data()) && !row.get("assignedUid"));
  if (candidates.length < 2) return;
  await db.runTransaction(async tx => {
    const rows = await Promise.all(candidates.map(async row => {
      const [response, report] = await Promise.all([tx.get(row.ref), tx.get(reportRef(row.id))]);
      const saved = response.data();
      if (saved?.ownerUid === ownerUid && isRinging(saved) && !saved.assignedUid &&
          report.get("ownerUid") === ownerUid && !report.get("resolvedAt")) return response;
    }));
    const [first, ...rest] = rows.filter(Boolean).sort((a, b) =>
      a.get("pressedAt") - b.get("pressedAt") || a.id.localeCompare(b.id));
    for (const row of rest) {
      if (!row.get("pending")) tx.update(row.ref, {grouped: true, groupedInto: first.id, timerAt: 0, nextAt: null});
    }
  });
}

async function sweep() {
  const now = runtime.now();
  await adoptRecent(now).catch(error => logFailure("emergency_adopt_failed", error));
  const responses = db.collection("emergencyResponses");
  try {
    const grouped = await responses.where("grouped", "==", true).get();
    for (const ownerUid of new Set(grouped.docs.map(row => row.get("ownerUid")))) await regroup(ownerUid);
  } catch (error) {
    logFailure("emergency_regroup_failed", error);
  }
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
  const [owned, assigned, readable] = await Promise.all([
    responses.where("ownerUid", "==", uid).get(), responses.where("assignedUid", "==", uid).get(),
    responses.where("readerUids", "array-contains", uid).get(),
  ]);
  const named = new Map([...assigned.docs, ...readable.docs].map(row => [row.id, row.ref]));
  await Promise.all([
    ...owned.docs.map(async row => {
      // An alert that started a moment ago must keep its timer. The deletion stops for it.
      const report = await reportRef(row.id).get();
      if (report.exists && !report.get("resolvedAt")) return;
      await Promise.all([db.recursiveDelete(row.ref), db.collection("emergencyPushes").doc(row.id).delete()]);
    }),
    ...[...named].map(([id, reference]) => db.runTransaction(async tx => {
      let saved = (await tx.get(reference)).data();
      if (!saved) return;
      if (saved.readerUids?.includes(uid)) {
        const suggested = saved.suggestedUid === uid ? null : {uid: saved.suggestedUid, name: saved.suggestedName};
        saved = save(tx, id, saved, readerFields(saved.readers.filter(reader => reader.uid !== uid), suggested));
      }
      if (saved.assignedUid !== uid) return;
      const now = runtime.now();
      // The next sweep alerts every admin.
      save(tx, id, saved, {...FREE, ...(saved.open ? plan(saved, "alert", now, now + TIMES.ALERT_AGAIN) : {})}, "released", uid);
    })),
  ]);
}

// Used by other server modules. index.js deploys only the functions above.
Object.defineProperty(exports, "internal", {
  value: {responseRef, newResponse, responseForNewAlert, confirmGroup, regroup, mergeTimers, settleResponse, pushToEveryAdmin, emailAdmins, runNow, forgetAccount,
    adminName, leastBusyFirst, openCounts, savedReaderUids, keepReaders, confirmReaders, logFailure},
  enumerable: false,
});
Object.defineProperty(exports, "_test", {
  value: {TIMES, MINUTE, LEASE, sweep, setNow: now => { runtime.now = now; }}, enumerable: false,
});
