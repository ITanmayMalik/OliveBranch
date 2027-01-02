// Check-in timer: if a person does not say "I'm OK" in time, the messages their phone already locked are delivered to
// the people they chose. This runs on the server, so it works when the phone is off, lost or broken.
// The server never sees the words or the place. It holds only ciphertext, who to tell, and when.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {auth, db, messaging, FieldValue} = require("./firebaseAdminClient");
const {safetyCaller, currentCaller} = require("./safetyPlanAccess");
const {EMAIL_SECRETS, buildEmail, sendEmailOnce, resolveEmailRecipient, SWEPT_LEASE_MS} = require("./emailService");

const MINUTE = 60_000;
const MIN_MINUTES = 15;
const MAX_MINUTES = 24 * 60;
const MAX_PEOPLE = 10;
const MAX_CIPHERTEXT = 12_000;
// Two reminders, because a missed reminder means a false alarm.
const REMINDERS_BEFORE = [10 * MINUTE, 3 * MINUTE];
const MAX_PUSH_TRIES = 5;
const BATCH = 20;
const PER_RUN = 500;
const DEAD_TOKENS = ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"];

const runtime = {now: () => Date.now()};
const options = {enforceAppCheck: true, invoker: "public"};
const validId = value => typeof value === "string" &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const locked = value => typeof value === "string" && value.length > 0 && value.length <= MAX_CIPHERTEXT;
// The reason lets the app show its own translated sentence.
const refuse = (code, reason, message, extra = {}) => new HttpsError(code, message, {reason, ...extra});
const timer = uid => db.collection("checkIns").doc(uid);

/** The next moment the server must act: a reminder that is still ahead, or the end of the timer. */
function nextEvent(dueAt, now) {
  return REMINDERS_BEFORE.map(before => dueAt - before).find(time => time > now) ?? dueAt;
}

function view(data) {
  return {
    id: data.id, state: data.state, dueAt: data.dueAt || 0, sentAt: data.sentAt || 0,
    recipientUids: data.recipientUids || [], sentTo: data.sentTo || [], missed: data.missed || [],
    ...(data.results ? {results: data.results} : {}),
    // Set when a connection ended while the timer was running.
    ...(data.removedUids ? {removedUids: data.removedUids} : {}), ...(data.nobodyLeft ? {nobodyLeft: true} : {}),
  };
}

function minutesFrom(value) {
  if (!Number.isInteger(value) || value < 1) throw refuse("invalid-argument", "time", "Choose how long the timer runs.");
  return value;
}

function peopleFrom(value, ownerUid) {
  if (!Array.isArray(value) || !value.length || value.length > MAX_PEOPLE) {
    throw refuse("invalid-argument", "people", `Choose 1 to ${MAX_PEOPLE} people.`);
  }
  const people = value.map(row => {
    const uid = row?.uid;
    // Older friendships may name the pair in either order.
    const chats = [`${ownerUid}--${uid}`, `${uid}--${ownerUid}`];
    if (typeof uid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(uid) || uid === ownerUid ||
      !chats.includes(row.conversationId) || !locked(row.alert) || (row.place && !locked(row.place))) {
      throw refuse("invalid-argument", "message", "A message for one of these people is not valid.");
    }
    return {uid, conversationId: row.conversationId, alert: row.alert, place: row.place || ""};
  });
  if (new Set(people.map(person => person.uid)).size !== people.length) {
    throw refuse("invalid-argument", "people", "Each person can be chosen once.");
  }
  return people;
}

/** Reads the private chat with each person and says whether an alert can be delivered into it now. */
async function readChats(tx, ownerUid, people) {
  const rows = await Promise.all(people.map(async person => {
    const [friendship, chat] = await Promise.all([
      tx.get(db.collection("friendships").doc(person.conversationId)),
      tx.get(db.collection("conversations").doc(person.conversationId)),
    ]);
    const members = chat.exists ? chat.get("participantIds") || [] : [];
    return {
      person, chat,
      connected: friendship.exists && chat.exists && members.includes(ownerUid) && members.includes(person.uid),
    };
  }));
  return rows;
}

async function start(caller, data) {
  const minutes = minutesFrom(data.minutes);
  if (minutes < MIN_MINUTES || minutes > MAX_MINUTES) {
    throw refuse("invalid-argument", "time", "Choose a time from 15 minutes to 24 hours away.");
  }
  const people = peopleFrom(data.people, caller.uid);
  return db.runTransaction(async tx => {
    const saved = (await tx.get(timer(caller.uid))).data();
    // A repeated request never starts a second timer, and one that was cancelled first never starts at all.
    if (saved?.id === data.id) return view(saved);
    if (saved?.state === "ACTIVE") throw refuse("failed-precondition", "running", "A timer is already running.");
    for (const {person, chat, connected} of await readChats(tx, caller.uid, people)) {
      if (!connected) {
        throw refuse("failed-precondition", "not_connected", "One of these people is no longer connected.", {uid: person.uid});
      }
      // The key of an empty chat can still be replaced, which would make the alert unreadable.
      if (!chat.get("lastMessageId") || !chat.get("roomKeys")) {
        throw refuse("failed-precondition", "no_chat", "Send this person a message first.", {uid: person.uid});
      }
    }
    const now = runtime.now();
    const dueAt = now + minutes * MINUTE;
    const value = {
      id: data.id, ownerUid: caller.uid, state: "ACTIVE", startedAt: now, dueAt, nextAt: nextEvent(dueAt, now),
      recipientUids: people.map(person => person.uid), messages: people, updatedAt: FieldValue.serverTimestamp(),
    };
    tx.set(timer(caller.uid), value);
    return view(value);
  });
}

/** Ends the timer. The same transaction that ends it removes the messages, so nothing is left to send. */
async function end(caller, data) {
  const state = data.outcome === "OK" ? "OK" : "CANCELLED";
  return db.runTransaction(async tx => {
    const saved = (await tx.get(timer(caller.uid))).data();
    // "Too late" and "already ended" are both answered with what really happened.
    if (saved && (saved.id === data.id ? saved.state !== "ACTIVE" : saved.state === "ACTIVE")) {
      if (saved.id === data.id) return view(saved);
      throw refuse("failed-precondition", "other_timer", "A different timer is running now.");
    }
    // Also saved when this timer never arrived, so a late start request cannot begin it afterwards.
    const value = {
      id: data.id, ownerUid: caller.uid, state, dueAt: saved?.id === data.id ? saved.dueAt : 0,
      endedAt: runtime.now(), updatedAt: FieldValue.serverTimestamp(),
    };
    tx.set(timer(caller.uid), value);
    return view(value);
  });
}

function requireActive(saved, id) {
  if (!saved || saved.id !== id) throw refuse("failed-precondition", "other_timer", "This timer is no longer the current one.");
  return saved.state === "ACTIVE";
}

async function extend(caller, data) {
  const minutes = minutesFrom(data.minutes);
  return db.runTransaction(async tx => {
    const saved = (await tx.get(timer(caller.uid))).data();
    if (!requireActive(saved, data.id)) return view(saved);
    // A repeated tap or retry names the old end time, so time is added once.
    if (saved.dueAt !== data.dueAt) return view(saved);
    const now = runtime.now();
    const dueAt = Math.max(now, saved.dueAt) + minutes * MINUTE;
    if (dueAt > now + MAX_MINUTES * MINUTE) {
      throw refuse("invalid-argument", "too_long", "A timer can end at most 24 hours from now.");
    }
    const change = {dueAt, nextAt: nextEvent(dueAt, now), updatedAt: FieldValue.serverTimestamp()};
    tx.update(timer(caller.uid), change);
    return view({...saved, ...change});
  });
}

/** Replaces only the locked place, so the alert carries a newer one than when the timer started. */
async function updatePlace(caller, data) {
  if (!Array.isArray(data.places) || data.places.length > MAX_PEOPLE ||
    data.places.some(row => typeof row?.uid !== "string" || !locked(row.place))) {
    throw refuse("invalid-argument", "message", "The new place is not valid.");
  }
  const places = new Map(data.places.map(row => [row.uid, row.place]));
  return db.runTransaction(async tx => {
    const saved = (await tx.get(timer(caller.uid))).data();
    if (!requireActive(saved, data.id)) return view(saved);
    // Someone who was not promised a place is never given one.
    const messages = saved.messages.map(row => row.place && places.has(row.uid) ? {...row, place: places.get(row.uid)} : row);
    tx.update(timer(caller.uid), {messages, updatedAt: FieldValue.serverTimestamp()});
    return view(saved);
  });
}

/** False when the account is gone or disabled, so nobody could open a message sent to it. */
async function accountWorks(uid) {
  try {
    return !(await auth.getUser(uid)).disabled;
  } catch (error) {
    if (error?.code === "auth/user-not-found") return false;
    throw error;
  }
}

async function deviceTokens(uid) {
  const devices = await db.collection("notificationTokens").doc(uid).collection("devices").get();
  return devices.docs.map(row => row.get("token")).filter(token => typeof token === "string" && token);
}

const emailRecipient = uid => resolveEmailRecipient(uid, ["SAFE_CONTACT", "USER"], {essential: true});

/**
 * Says for each connected person whether a notification or an email could be sent to them now. The answer is only yes
 * or no: the reason (no phone, no email, a disabled account) is private to that person.
 */
async function reach(caller, data) {
  const uids = data.people;
  if (!Array.isArray(uids) || !uids.length || uids.length > MAX_PEOPLE ||
    uids.some(uid => typeof uid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(uid) || uid === caller.uid)) {
    throw refuse("invalid-argument", "people", `Choose 1 to ${MAX_PEOPLE} people.`);
  }
  const plain = {get: reference => reference.get()};
  const answers = await Promise.all([...new Set(uids)].map(async uid => {
    const pairs = [`${caller.uid}--${uid}`, `${uid}--${caller.uid}`].map(conversationId => ({uid, conversationId}));
    if (!(await readChats(plain, caller.uid, pairs)).some(row => row.connected)) {
      throw refuse("failed-precondition", "not_connected", "One of these people is no longer connected.", {uid});
    }
    return [uid, await accountWorks(uid) && ((await deviceTokens(uid)).length > 0 || Boolean(await emailRecipient(uid)))];
  }));
  return {reach: Object.fromEntries(answers)};
}

const ACTIONS = {start, end, extend, place: updatePlace, reach};
// Only asking for help stays open to an ended session. A removed device must not silence or delay the alert.
const FOR_ANY_SESSION = ["start", "reach"];

exports.checkIn = onCall(options, async request => {
  const caller = await (FOR_ANY_SESSION.includes(request.data?.action) ? safetyCaller : currentCaller)(request);
  if (caller.role !== "USER") throw refuse("permission-denied", "role", "Only user accounts have a check-in timer.");
  const data = request.data || {};
  const action = Object.hasOwn(ACTIONS, data.action) ? ACTIONS[data.action] : null;
  if (!action || !validId(data.id)) throw refuse("invalid-argument", "request", "This request is not valid.");
  return action(caller, data);
});

/** Puts the locked messages into each chat and marks the timer as sent, all in one step. */
async function deliver(tx, reference, saved, now) {
  const rows = await readChats(tx, saved.ownerUid, saved.messages || []);
  const chats = {};
  // Someone whose connection ended during the timer is named too, so nobody believes they were alerted.
  const results = Object.fromEntries((saved.removedUids || []).map(uid => [uid, "not_connected"]));
  for (const {person, chat, connected} of rows) {
    results[person.uid] = connected ? "trying" : "not_connected";
    if (!connected) continue;
    const parts = [person.alert, person.place].filter(Boolean);
    parts.forEach((ciphertext, index) => tx.create(chat.ref.collection("messages").doc(`${saved.id}-${index + 1}`), {
      senderUid: saved.ownerUid, senderUsername: chat.get("participantUsernames")?.[saved.ownerUid] || "",
      ciphertext, deleted: false, sentAt: FieldValue.serverTimestamp(), clientSentAt: now + index,
    }));
    tx.update(chat.ref, {
      lastMessage: "Secure message", lastMessageId: `${saved.id}-${parts.length}`,
      lastSenderUid: saved.ownerUid, updatedAt: FieldValue.serverTimestamp(),
    });
    chats[person.uid] = person.conversationId;
  }
  const value = {
    id: saved.id, ownerUid: saved.ownerUid, state: "SENT", startedAt: saved.startedAt, dueAt: saved.dueAt, sentAt: now,
    // Nobody counts as alerted before a notification or an email was accepted for them.
    recipientUids: saved.recipientUids, sentTo: [], chats, results, missed: Object.keys(results).filter(uid => !chats[uid]),
    // Kept until the notifications are out, so a crash here is picked up by the next run.
    nextAt: now, pushTries: 0, updatedAt: FieldValue.serverTimestamp(),
  };
  tx.set(reference, value);
  return value;
}

/** Decides from the current record, inside a transaction, so it can never act on a timer that was just ended. */
async function claim(reference) {
  return db.runTransaction(async tx => {
    const saved = (await tx.get(reference)).data();
    const now = runtime.now();
    if (!saved || !(saved.nextAt <= now)) return null;
    if (saved.state === "SENT") return {kind: "alert", saved};
    if (saved.state !== "ACTIVE") return null;
    if (saved.dueAt <= now) return {kind: "alert", saved: await deliver(tx, reference, saved, now)};
    tx.update(reference, {nextAt: nextEvent(saved.dueAt, now)});
    return {kind: "reminder", saved};
  });
}

/**
 * Wakes every phone of one account. "sent" means the push service accepted it for at least one phone, not that anybody
 * saw it. "again" is true when delivery should be tried again.
 */
async function push(uid, data) {
  const tokens = await deviceTokens(uid);
  if (!tokens.length) return {result: "none", again: false};
  const {responses} = await messaging.sendEachForMulticast({
    tokens: tokens.slice(0, 500), data: {...data, recipientId: uid}, android: {priority: "high"},
  });
  const again = !responses.every(response => response.success || DEAD_TOKENS.includes(response.error?.code));
  return {result: responses.some(response => response.success) ? "sent" : again ? "failed" : "none", again};
}

/** Reaches people who use the website and so have no phone notification. Users get their cover's neutral email. */
async function email(uid, saved) {
  const recipient = await emailRecipient(uid);
  if (!recipient) return "none";
  const mail = buildEmail({
    subject: "Olive Branch: Someone missed a check-in",
    heading: "Someone who chose you missed a check-in",
    paragraphs: [
      "They asked us to tell you if they did not check in on time.",
      "Open Olive Branch and read their message now.",
    ],
  });
  const answer = await sendEmailOnce(`check-in:${saved.id}:${uid}`, {uid, eventType: "check_in_missed"}, {to: recipient.email, ...mail},
    {leaseMs: SWEPT_LEASE_MS});
  // A duplicate was sent by an earlier try that stopped before it could save the result.
  return answer?.sent || answer?.reason === "duplicate" ? "sent" : "failed";
}

/** What really happened for one person. Something that was sent in an earlier try stays sent. */
function outcome(before, pushed, mailed, works, final) {
  if (!works) return "none";
  const byPush = pushed === "sent" || before === "push" || before === "both";
  const byEmail = mailed === "sent" || before === "email" || before === "both";
  if (byPush && byEmail) return "both";
  if (byPush || byEmail) return byPush ? "push" : "email";
  if (pushed === "none" && mailed === "none") return "none";
  return final ? "failed" : "trying";
}

async function announce(reference, saved) {
  // Records from before the results were stored have the same list of chats.
  const people = Object.keys(saved.chats || {});
  const [pushes, [owner], mails, works] = await Promise.all([
    Promise.allSettled(people.map(uid => push(uid, {
      type: "check_in_alert", conversationId: saved.chats[uid], senderUid: saved.ownerUid,
    }))),
    Promise.allSettled([push(saved.ownerUid, {type: "check_in_sent", checkInId: saved.id})]),
    Promise.allSettled(people.map(uid => email(uid, saved))),
    Promise.allSettled(people.map(accountWorks)),
  ]);
  const done = [...pushes, owner].every(row => row.status === "fulfilled" && !row.value.again) &&
    mails.every(row => row.status === "fulfilled");
  await db.runTransaction(async tx => {
    const current = (await tx.get(reference)).data();
    if (current?.id !== saved.id || current.state !== "SENT") return;
    const pushTries = (current.pushTries || 0) + 1;
    const final = done || pushTries >= MAX_PUSH_TRIES;
    const results = {...current.results};
    people.forEach((uid, index) => {
      results[uid] = outcome(current.results?.[uid], pushes[index].value?.result, mails[index].value,
        works[index].value !== false, final);
    });
    for (const uid of current.recipientUids || []) results[uid] ||= "not_connected";
    // Older apps read only these two lists. They must not say that somebody was alerted who was not.
    const sentTo = people.filter(uid => ["push", "email", "both"].includes(results[uid]));
    const missed = Object.keys(results).filter(uid => !sentTo.includes(uid));
    tx.update(reference, {results, sentTo, missed, pushTries, nextAt: final ? FieldValue.delete() : runtime.now() + MINUTE});
  });
}

async function handle(reference) {
  const event = await claim(reference);
  if (!event) return;
  if (event.kind === "alert") return announce(reference, event.saved);
  await push(event.saved.ownerUid, {
    type: "check_in_reminder", checkInId: event.saved.id, dueAt: String(event.saved.dueAt),
  });
}

async function sweep() {
  const due = await db.collection("checkIns").where("nextAt", "<=", runtime.now()).limit(PER_RUN).get();
  let failed = 0;
  for (let index = 0; index < due.docs.length; index += BATCH) {
    // One person's failure never holds back anyone else. It stays due, so the next run tries it again.
    const results = await Promise.allSettled(due.docs.slice(index, index + BATCH).map(row => handle(row.ref)));
    for (const result of results) {
      if (result.status !== "rejected") continue;
      failed++;
      console.error(JSON.stringify({event: "check_in_failed", code: result.reason?.code || result.reason?.name || "unknown"}));
    }
  }
  return {handled: due.docs.length - failed, failed};
}

exports.checkInSweep = onSchedule(
  {schedule: "every 1 minutes", secrets: EMAIL_SECRETS, timeoutSeconds: 300, maxInstances: 2}, async () => { await sweep(); },
);

Object.defineProperty(exports, "push", {value: push, enumerable: false});
Object.defineProperty(exports, "_test", {
  value: {nextEvent, sweep, setNow: now => { runtime.now = now; }, MINUTE},
  enumerable: false,
});
