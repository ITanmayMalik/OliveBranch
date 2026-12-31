const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const ID = "11111111-1111-4111-8111-111111111111";
const OTHER_ID = "22222222-2222-4222-8222-222222222222";
const START = 1_800_000_000_000;
const MINUTE = 60_000;

function setup() {
  const f = fixture({_params: {SMTP_USER: "donotreply@yourolivebranch.ca", SMTP_PASS: "secret-pass"}});
  const pushes = [], mails = [];
  let failPush = false, failMail = false, now = START;
  f.services["./firebaseAdminClient"].messaging = {sendEachForMulticast: async message => {
    pushes.push(message);
    return {responses: message.tokens.map(() => failPush ? {success: false, error: {code: "messaging/internal-error"}} : {success: true})};
  }};
  f.load("emailService")._test._setTransportFactory(() => ({sendMail: async mail => {
    if (failMail) throw new Error("Synthetic mail failure");
    mails.push(mail);
    return {};
  }}));
  for (const [uid, role] of [["owner", "USER"], ["friend", "USER"], ["contact", "SAFE_CONTACT"]]) {
    f.users.set(uid, {uid, displayName: uid, customClaims: {role}});
    f.records.set(`notificationTokens/${uid}/devices/phone`, {token: `token-${uid}`});
  }
  f.profiles.set("contact", {username: "contact", email: "contact@example.com", emailCommunicationConsent: true, emailNotificationsEnabled: false});
  for (const uid of ["friend", "contact"]) {
    const id = [uid, "owner"].sort().join("--");
    f.records.set(`friendships/${id}`, {participantIds: [uid, "owner"]});
    f.records.set(`conversations/${id}`, {
      participantIds: [uid, "owner"], participantUsernames: {owner: "owner_name", [uid]: uid},
      lastMessageId: "earlier", roomKeys: {owner: "k", [uid]: "k"},
    });
  }
  const api = f.load("checkIns");
  api._test.setNow(() => now);
  const call = data => api.checkIn({auth: {uid: "owner"}, data: {id: ID, ...data}});
  const people = [
    {uid: "friend", conversationId: "friend--owner", alert: "locked-friend", place: "place-friend"},
    {uid: "contact", conversationId: "contact--owner", alert: "locked-contact"},
  ];
  return {
    ...f, api, call, people, pushes, mails,
    start: (data = {}) => call({action: "start", minutes: 60, people, ...data}),
    sweepAt: minutes => { now = START + minutes * MINUTE; return api.checkInSweep(); },
    at: minutes => { now = START + minutes * MINUTE; },
    failPushes: value => { failPush = value; },
    failMails: value => { failMail = value; },
    timer: () => f.records.get("checkIns/owner"),
    sent: () => [...f.records.keys()].filter(key => key.includes("/messages/")),
    types: () => pushes.map(push => `${push.data.type}:${push.data.recipientId}`),
  };
}

test("an unanswered timer reminds twice, then delivers the locked messages once to each chosen person", async () => {
  const f = setup();
  const started = await f.start();
  assert.deepEqual(started, {id: ID, state: "ACTIVE", dueAt: START + 60 * MINUTE, sentAt: 0, recipientUids: ["friend", "contact"], sentTo: [], missed: []});
  await f.sweepAt(49);
  assert.deepEqual(f.pushes, []);
  await f.sweepAt(50);
  await f.sweepAt(51);
  await f.sweepAt(57);
  assert.deepEqual(f.types(), ["check_in_reminder:owner", "check_in_reminder:owner"]);
  assert.deepEqual(f.sent(), []);

  await f.sweepAt(60);
  await f.sweepAt(61);
  await f.sweepAt(600);
  assert.deepEqual(f.sent().sort(), [
    `conversations/contact--owner/messages/${ID}-1`,
    `conversations/friend--owner/messages/${ID}-1`, `conversations/friend--owner/messages/${ID}-2`,
  ]);
  const message = f.records.get(`conversations/friend--owner/messages/${ID}-1`);
  assert.equal(message.ciphertext, "locked-friend");
  assert.equal(message.senderUid, "owner");
  assert.equal(message.senderUsername, "owner_name");
  assert.equal(f.records.get(`conversations/friend--owner/messages/${ID}-2`).ciphertext, "place-friend");
  assert.equal(f.records.get("conversations/friend--owner").lastMessageId, `${ID}-2`);
  assert.deepEqual(f.types().slice(2).sort(), ["check_in_alert:contact", "check_in_alert:friend", "check_in_sent:owner"]);
  assert.ok(f.pushes.every(push => push.android.priority === "high"));
  assert.equal(f.timer().state, "SENT");
  assert.deepEqual(f.timer().sentTo, ["friend", "contact"]);
  assert.equal("messages" in f.timer(), false);
  assert.equal("nextAt" in f.timer(), false);
});

test("an email reaches a safe contact who uses the website, without the person's name", async () => {
  const f = setup();
  await f.start();
  await f.sweepAt(60);
  assert.equal(f.mails.length, 1);
  assert.equal(f.mails[0].to, "contact@example.com");
  assert.doesNotMatch(`${f.mails[0].subject} ${f.mails[0].text}`, /owner/);
});

test("saying I'm OK or cancelling removes the messages and nothing is ever sent", async () => {
  for (const outcome of ["OK", "CANCELLED"]) {
    const f = setup();
    await f.start();
    // Still in time when the end has passed but the server has not acted on it yet.
    f.at(60.5);
    assert.equal((await f.call({action: "end", outcome})).state, outcome);
    assert.equal(JSON.stringify(f.timer()).includes("locked"), false);
    await f.sweepAt(61);
    await f.sweepAt(5000);
    assert.deepEqual(f.sent(), []);
    assert.deepEqual(f.pushes, []);
    assert.equal((await f.call({action: "end", outcome: "OK"})).state, outcome);
  }
});

test("ending a timer after the alert went out says so instead of pretending", async () => {
  const f = setup();
  await f.start();
  await f.sweepAt(60);
  const result = await f.call({action: "end", outcome: "OK"});
  assert.equal(result.state, "SENT");
  assert.deepEqual(result.sentTo, ["friend", "contact"]);
});

test("a start request that arrives after it was cancelled never begins", async () => {
  const f = setup();
  assert.equal((await f.call({action: "end", outcome: "CANCELLED"})).state, "CANCELLED");
  assert.equal((await f.start()).state, "CANCELLED");
  await f.sweepAt(100);
  assert.deepEqual(f.sent(), []);
});

test("a repeated start keeps the first end time, and a second timer is refused", async () => {
  const f = setup();
  const first = await f.start();
  f.at(10);
  assert.deepEqual(await f.start(), first);
  await assert.rejects(f.start({id: OTHER_ID}), {code: "failed-precondition", details: {reason: "running"}});
  await assert.rejects(f.call({action: "end", id: OTHER_ID}), {details: {reason: "other_timer"}});
  assert.equal(f.timer().state, "ACTIVE");
});

test("more time is added once per tap, reminds again, and stops at 24 hours", async () => {
  const f = setup();
  const {dueAt} = await f.start();
  await f.sweepAt(50);
  const later = await f.call({action: "extend", minutes: 30, dueAt});
  assert.equal(later.dueAt, START + 90 * MINUTE);
  assert.equal((await f.call({action: "extend", minutes: 30, dueAt})).dueAt, later.dueAt);
  await f.sweepAt(60);
  assert.deepEqual(f.sent(), []);
  await f.sweepAt(80);
  assert.deepEqual(f.types(), ["check_in_reminder:owner", "check_in_reminder:owner"]);
  await assert.rejects(f.call({action: "extend", minutes: 24 * 60, dueAt: later.dueAt}), {details: {reason: "too_long"}});
  await f.sweepAt(90);
  assert.equal(f.sent().length, 3);
  assert.equal((await f.call({action: "extend", minutes: 30, dueAt: later.dueAt})).state, "SENT");
});

test("a newer place replaces only the place of people who were promised one", async () => {
  const f = setup();
  await f.start();
  await f.call({action: "place", places: [{uid: "friend", place: "new-place"}, {uid: "contact", place: "not-promised"}]});
  assert.deepEqual(f.timer().messages.map(({alert, place}) => [alert, place]), [["locked-friend", "new-place"], ["locked-contact", ""]]);
  await f.call({action: "end", outcome: "OK"});
  assert.equal((await f.call({action: "place", places: [{uid: "friend", place: "late"}]})).state, "OK");
  assert.equal(JSON.stringify(f.timer()).includes("late"), false);
});

test("someone who is no longer connected is left out and named as missed", async () => {
  const f = setup();
  await f.start();
  f.records.delete("friendships/friend--owner");
  await f.sweepAt(60);
  assert.deepEqual(f.timer().sentTo, ["contact"]);
  assert.deepEqual(f.timer().missed, ["friend"]);
  assert.deepEqual(f.sent(), [`conversations/contact--owner/messages/${ID}-1`]);
});

test("failed notifications are tried again without repeating the messages, then stop", async () => {
  const f = setup();
  await f.start();
  f.failPushes(true);
  for (let minute = 60; minute < 75; minute++) await f.sweepAt(minute);
  assert.equal(f.sent().length, 3);
  assert.equal(f.types().filter(type => type === "check_in_alert:friend").length, 5);
  assert.equal("nextAt" in f.timer(), false);
});

test("one failing timer does not hold back another", async () => {
  const f = setup();
  await f.start();
  f.records.set("checkIns/aaa", {id: OTHER_ID, state: "ACTIVE", ownerUid: "aaa", dueAt: 1, nextAt: 1, messages: [{conversationId: null}]});
  const error = console.error;
  console.error = () => {};
  try { await f.sweepAt(60); } finally { console.error = error; }
  assert.equal(f.timer().state, "SENT");
});

test("only a user may start, for connected people with an existing chat, within the time limits", async () => {
  const f = setup();
  const reasons = async (data, reason) => assert.rejects(f.start(data), error => error.details?.reason === reason);
  await reasons({minutes: 14}, "time");
  await reasons({minutes: 24 * 60 + 1}, "time");
  await reasons({minutes: 1.5}, "time");
  await reasons({people: []}, "people");
  await reasons({people: [f.people[0], f.people[0]]}, "people");
  await reasons({people: [{...f.people[0], alert: ""}]}, "message");
  await reasons({people: [{...f.people[0], conversationId: "contact--owner"}]}, "message");
  await reasons({people: [{uid: "owner", conversationId: "owner--owner", alert: "x"}]}, "message");
  await reasons({people: [{uid: "stranger", conversationId: "owner--stranger", alert: "x"}]}, "not_connected");
  await reasons({id: "bad"}, "request");
  await assert.rejects(f.call({action: "constructor"}), {details: {reason: "request"}});
  f.records.get("conversations/friend--owner").lastMessageId = "";
  await assert.rejects(f.start(), {details: {reason: "no_chat", uid: "friend"}});
  f.setCaller({uid: "contact", role: "SAFE_CONTACT"});
  await reasons({}, "role");
  assert.equal(f.timer(), undefined);
});

test("each person's result says what was really sent to them", async () => {
  const f = setup();
  f.records.delete("notificationTokens/contact/devices/phone");
  await f.start();
  await f.sweepAt(60);
  assert.deepEqual(f.timer().results, {friend: "push", contact: "email"});
  assert.deepEqual(f.timer().sentTo, ["friend", "contact"]);
  const answer = await f.call({action: "end", outcome: "OK"});
  assert.deepEqual(answer.results, {friend: "push", contact: "email"});
});

test("a person with no phone and no email is never listed as alerted, but the message still waits in the chat", async () => {
  const f = setup();
  f.records.delete("notificationTokens/friend/devices/phone");
  await f.start();
  await f.sweepAt(60);
  assert.deepEqual(f.timer().results, {friend: "none", contact: "both"});
  assert.deepEqual(f.timer().sentTo, ["contact"]);
  assert.deepEqual(f.timer().missed, ["friend"]);
  assert.ok(f.sent().includes(`conversations/friend--owner/messages/${ID}-1`));
});

test("dead phones, disabled accounts and deleted accounts count as not reached", async () => {
  const f = setup();
  await f.start();
  f.services["./firebaseAdminClient"].messaging.sendEachForMulticast = async message => ({
    responses: message.tokens.map(() => ({success: false, error: {code: "messaging/registration-token-not-registered"}})),
  });
  f.users.get("contact").disabled = true;
  await f.sweepAt(60);
  assert.deepEqual(f.timer().results, {friend: "none", contact: "none"});
  assert.deepEqual(f.timer().sentTo, []);

  const other = setup();
  await other.start();
  other.users.delete("friend");
  other.users.get("contact").disabled = true;
  await other.sweepAt(60);
  // The push service took the notification, but nobody can open that account.
  assert.deepEqual(other.timer().results, {friend: "none", contact: "none"});
});

test("a failed try says it is still trying, a later success counts, and the last failure says failed", async () => {
  const f = setup();
  await f.start();
  f.failPushes(true);
  f.failMails(true);
  await f.sweepAt(60);
  assert.deepEqual(f.timer().results, {friend: "trying", contact: "trying"});
  assert.deepEqual(f.timer().sentTo, []);
  f.failMails(false);
  await f.sweepAt(61);
  assert.deepEqual(f.timer().results, {friend: "trying", contact: "email"});
  for (let minute = 62; minute < 70; minute++) await f.sweepAt(minute);
  assert.deepEqual(f.timer().results, {friend: "failed", contact: "email"});
  assert.deepEqual(f.timer().sentTo, ["contact"]);
  assert.equal(f.mails.length, 1);
});

test("a person who is no longer connected gets their own result", async () => {
  const f = setup();
  await f.start();
  f.records.delete("friendships/friend--owner");
  await f.sweepAt(60);
  assert.deepEqual(f.timer().results, {friend: "not_connected", contact: "both"});
});

test("an alert that an older server left half finished still gets its results", async () => {
  const f = setup();
  f.records.set("checkIns/owner", {id: ID, ownerUid: "owner", state: "SENT", dueAt: START, sentAt: START, nextAt: START,
    recipientUids: ["friend", "contact", "gone"], sentTo: ["friend", "contact"], missed: ["gone"], pushTries: 0,
    chats: {friend: "friend--owner", contact: "contact--owner"}});
  await f.sweepAt(1);
  assert.deepEqual(f.timer().results, {friend: "push", contact: "both", gone: "not_connected"});
  assert.deepEqual(f.timer().missed, ["gone"]);
});

test("choosing someone tells only yes or no, only about connected people, and starts nothing", async () => {
  const f = setup();
  const reach = people => f.call({action: "reach", people});
  assert.deepEqual(await reach(["friend", "contact"]), {reach: {friend: true, contact: true}});
  f.records.delete("notificationTokens/friend/devices/phone");
  f.records.delete("notificationTokens/contact/devices/phone");
  assert.deepEqual(await reach(["friend", "contact"]), {reach: {friend: false, contact: true}});
  f.users.get("contact").disabled = true;
  assert.deepEqual(await reach(["contact"]), {reach: {contact: false}});
  f.users.delete("contact");
  assert.deepEqual(await reach(["contact"]), {reach: {contact: false}});
  await assert.rejects(reach(["stranger"]), {details: {reason: "not_connected", uid: "stranger"}});
  for (const people of [undefined, [], ["owner"], ["a/b"], Array(11).fill("friend")]) {
    await assert.rejects(reach(people), {details: {reason: "people"}});
  }
  assert.equal(f.timer(), undefined);
  assert.deepEqual(f.pushes, []);
  assert.deepEqual(f.mails, []);
});

test("an alert email whose run died is sent by a later try, before the timer gives up", async () => {
  const f = setup();
  await f.start();
  const key = f.load("emailService")._test.logDocId(`check-in:${ID}:contact`);
  f.records.set(`emailNotificationLogs/${key}`, {status: "sending", claimedAt: Date.now() - 100_000});
  await f.sweepAt(60);
  assert.deepEqual(f.mails.map(mail => mail.to), ["contact@example.com"]);
  assert.equal(f.timer().results.contact, "both");
});
