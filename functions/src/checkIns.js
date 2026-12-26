// Check-in timer: if a person does not say "I'm OK" in time, the messages their phone already locked are delivered to
// the people they chose. This runs on the server, so it works when the phone is off, lost or broken.
// The server never sees the words or the place. It holds only ciphertext, who to tell, and when.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {db, messaging, FieldValue} = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
const {EMAIL_SECRETS, buildEmail, sendEmailOnce, resolveEmailRecipient} = require("./emailService");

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

const ACTIONS = {start, end, extend, place: updatePlace};

exports.checkIn = onCall(options, async request => {
  const caller = await safetyCaller(request);
  if (caller.role !== "USER") throw refuse("permission-denied", "role", "Only user accounts have a check-in timer.");
  const data = request.data || {};
  const action = Object.hasOwn(ACTIONS, data.action) ? ACTIONS[data.action] : null;
  if (!action || !validId(data.id)) throw refuse("invalid-argument", "request", "This request is not valid.");
  return action(caller, data);
});

/** Puts the locked messages into each chat and marks the timer as sent, all in one step. */
async function deliver(tx, reference, saved, now) {
  const rows = await readChats(tx, saved.ownerUid, saved.messages || []);
  const sentTo = [], chats = {};
  for (const {person, chat, connected} of rows) {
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
    sentTo.push(person.uid);
    chats[person.uid] = person.conversationId;
  }
  const value = {
    id: saved.id, ownerUid: saved.ownerUid, state: "SENT", startedAt: saved.startedAt, dueAt: saved.dueAt, sentAt: now,
    recipientUids: saved.recipientUids, sentTo, chats, missed: saved.recipientUids.filter(uid => !sentTo.includes(uid)),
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

/** Wakes every phone of one account. Returns false when delivery should be tried again. */
async function push(uid, data) {
  const devices = await db.collection("notificationTokens").doc(uid).collection("devices").get();
  const tokens = devices.docs.map(row => row.get("token")).filter(token => typeof token === "string" && token);
  if (!tokens.length) return true;
  const result = await messaging.sendEachForMulticast({
    tokens: tokens.slice(0, 500), data: {...data, recipientId: uid}, android: {priority: "high"},
  });
  return result.responses.every(response => response.success || DEAD_TOKENS.includes(response.error?.code));
}

/** Reaches people who use the website and so have no phone notification. Users get their cover's neutral email. */
async function email(uid, saved) {
  const recipient = await resolveEmailRecipient(uid, ["SAFE_CONTACT", "USER"], {essential: true});
  if (!recipient) return;
  const mail = buildEmail({
    subject: "Olive Branch: Someone missed a check-in",
    heading: "Someone who chose you missed a check-in",
    paragraphs: [
      "They asked us to tell you if they did not check in on time.",
      "Open Olive Branch and read their message now.",
    ],
  });
  await sendEmailOnce(`check-in:${saved.id}:${uid}`, {uid, eventType: "check_in_missed"}, {to: recipient.email, ...mail});
}

async function announce(reference, saved) {
  const results = await Promise.allSettled([
    ...saved.sentTo.map(uid => push(uid, {
      type: "check_in_alert", conversationId: saved.chats[uid], senderUid: saved.ownerUid,
    })),
    push(saved.ownerUid, {type: "check_in_sent", checkInId: saved.id}),
  ]);
  const mails = await Promise.allSettled(saved.sentTo.map(uid => email(uid, saved)));
  const done = [...results, ...mails].every(result => result.status === "fulfilled" && result.value !== false);
  await db.runTransaction(async tx => {
    const current = (await tx.get(reference)).data();
    if (current?.id !== saved.id || current.state !== "SENT") return;
    const pushTries = (current.pushTries || 0) + 1;
    tx.update(reference, done || pushTries >= MAX_PUSH_TRIES
      ? {nextAt: FieldValue.delete(), pushTries} : {nextAt: runtime.now() + MINUTE, pushTries});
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

Object.defineProperty(exports, "_test", {
  value: {nextEvent, sweep, setNow: now => { runtime.now = now; }, MINUTE},
  enumerable: false,
});
