// Who answers an emergency, and the alarm that repeats until somebody does. The clock is controlled by the test.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const MIN = 60_000;
const START = 1_800_000_000_000;
const id = "11111111-1111-4111-8111-111111111111";
const other = "22222222-2222-4222-8222-222222222222";

function setup(admins = ["ana", "ben", "cat"]) {
  const f = fixture({_params: {SMTP_USER: "donotreply@yourolivebranch.ca", SMTP_PASS: "secret-pass"}});
  const pushes = [], mails = [], failing = new Set(), failingMail = new Set();
  Object.assign(f.services["./firebaseAdminClient"], {
    messaging: {sendEachForMulticast: async message => {
      pushes.push(message);
      return {responses: message.tokens.map(token => failing.has(token) ?
        {success: false, error: {code: "messaging/internal-error"}} : {success: true})};
    }},
    database: {ref: () => ({child: () => ({get: async () => ({exists: () => false}), set: async () => {}, transaction: async () => {}})})},
  });
  f.load("emailService")._test._setTransportFactory(() => ({sendMail: async mail => {
    if (failingMail.has(mail.to)) throw new Error("SMTP unavailable");
    mails.push(mail);
    return {messageId: "sent"};
  }}));
  const clock = {now: START};
  const response = f.load("emergencyResponse"), reports = f.load("emergencyReports");
  response._test.setNow(() => clock.now);
  const addAdmin = uid => {
    f.users.set(uid, {uid, displayName: uid, customClaims: {role: "ADMIN"}});
    f.profiles.set(uid, {username: uid, role: "ADMIN", email: `${uid}@example.org`});
    f.records.set(`notificationTokens/${uid}/devices/phone`, {token: `token-${uid}`});
  };
  admins.forEach(addAdmin);
  f.users.set("owner", {uid: "owner", displayName: "Maya Lee", customClaims: {role: "USER"}});
  const as = (uid, call, target = id) => {
    f.setCaller({uid, role: f.users.get(uid).customClaims.role, name: uid});
    return call({data: {id: target}});
  };
  return {
    ...f, response, reports, pushes, mails, failing, failingMail, clock, as, addAdmin,
    start: (target = id) => as("owner", reports.emergencyStart, target),
    // Runs the sweep every minute, as on the server.
    minutes: async count => { for (let index = 0; index < count; index++) { clock.now += MIN; await response._test.sweep(); } },
    state: (target = id) => f.records.get(`emergencyResponses/${target}`),
    events: () => [...f.records].filter(([key]) => key.startsWith(`emergencyResponses/${id}/events/`)).map(([, row]) => row.action),
    // Everything sent since the last call.
    sent: () => {
      const found = {
        rang: pushes.filter(row => row.data.type === "emergency").map(row => row.data.recipientId).sort(),
        asked: pushes.filter(row => row.data.type === "emergency_check_up").map(row => row.data.recipientId),
        mailed: mails.map(mail => mail.to.split("@")[0]).sort(),
      };
      pushes.length = mails.length = 0;
      return found;
    },
  };
}
const everyone = ["ana", "ben", "cat"];
const nobody = {rang: [], asked: [], mailed: []};
const all = {rang: everyone, asked: [], mailed: everyone};

test("nobody taking it alerts every admin again every 5 minutes, by push and email, until somebody does", async () => {
  const f = setup();
  await f.start();
  await f.minutes(4);
  assert.deepEqual(f.sent(), nobody);
  for (let round = 0; round < 4; round++) {
    await f.minutes(1);
    assert.deepEqual(f.sent(), all, `round ${round}`);
    await f.minutes(4);
    assert.deepEqual(f.sent(), nobody);
  }
  await f.as("ben", f.response.emergencyTake);
  await f.minutes(20);
  assert.deepEqual(f.sent(), nobody);
});

test("a sweep that starts late keeps the 5 minute rhythm and a long gap sends one alert, not several", async () => {
  const f = setup();
  await f.start();
  f.clock.now += 5 * MIN + 20_000;
  await f.response._test.sweep();
  f.clock.now = START + 10 * MIN + 5_000;
  f.sent();
  await f.response._test.sweep();
  assert.deepEqual(f.sent(), all);
  f.clock.now += 60 * MIN;
  await f.response._test.sweep();
  await f.response._test.sweep();
  assert.deepEqual(f.sent(), all);
  await f.minutes(3);
  assert.deepEqual(f.sent(), nobody);
});

test("two admins at once give one winner, and the other is told who has it", async () => {
  const f = setup();
  await f.start();
  f.setCaller({uid: "ana", role: "ADMIN", name: "ana"});
  const first = f.response.emergencyTake({data: {id}});
  // The stub reads the caller at once, so both requests are under way before either is saved.
  f.setCaller({uid: "ben", role: "ADMIN", name: "ben"});
  const results = await Promise.allSettled([first, f.response.emergencyTake({data: {id}})]);
  const won = results.filter(row => row.status === "fulfilled"), lost = results.filter(row => row.status === "rejected");
  assert.equal(won.length, 1);
  assert.equal(lost.length, 1);
  const winner = f.state().assignedUid;
  assert.equal(won[0].value.assignedUid, winner);
  assert.equal(lost[0].reason.code, "failed-precondition");
  assert.equal(lost[0].reason.details.reason, "taken");
  assert.equal(lost[0].reason.details.name, winner);
  assert.match(lost[0].reason.message, new RegExp(`Someone else took it first: ${winner}`));
  assert.deepEqual(f.events(), ["took"]);
});

test("a repeated tap keeps the first time and does not restart the 30 minutes", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  f.clock.now += 10 * MIN;
  assert.equal((await f.as("ana", f.response.emergencyTake)).assignedAt, START);
  assert.equal(f.state().timerAt, START + 30 * MIN);
});

test("after 30 minutes only the assigned admin is asked, and 'still working' restarts the 30 minutes", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.minutes(29);
  assert.deepEqual(f.sent(), nobody);
  await f.minutes(1);
  assert.deepEqual(f.sent(), {rang: [], asked: ["ana"], mailed: ["ana"]});
  assert.ok(f.state().askedAt);
  // Being asked does not let anybody else take it yet.
  await assert.rejects(f.as("ben", f.response.emergencyTake), {code: "failed-precondition"});
  await assert.rejects(f.as("ben", f.response.emergencyStillWorking), {code: "failed-precondition"});
  await f.minutes(5);
  const answer = await f.as("ana", f.response.emergencyStillWorking);
  assert.equal(answer.askedAt, 0);
  assert.equal(answer.assignedAt, START);
  await f.minutes(29);
  assert.deepEqual(f.sent(), nobody);
  await f.minutes(1);
  assert.deepEqual(f.sent().asked, ["ana"]);
});

test("no answer within 10 minutes tells every admin, keeps the name, and lets somebody else take it", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.minutes(39);
  f.sent();
  await f.minutes(1);
  assert.deepEqual(f.sent(), all);
  assert.equal(f.state().assignedName, "ana");
  assert.equal(f.state().unanswered, true);
  // It repeats, because it is not certain that anybody is helping.
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
  const taken = await f.as("ben", f.response.emergencyTake);
  assert.equal(taken.assignedName, "ben");
  assert.equal(taken.unanswered, false);
  await f.minutes(10);
  assert.deepEqual(f.sent(), nobody);
  await assert.rejects(f.as("ana", f.response.emergencyStillWorking), error => error.details.reason === "not_yours" && error.details.name === "ben");
  assert.deepEqual(f.events(), ["took", "asked", "no_answer", "alerted_again", "took", "passed_over"]);
});

test("a late answer still counts while nobody else has taken it", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.minutes(41);
  f.sent();
  await f.as("ana", f.response.emergencyStillWorking);
  await f.minutes(20);
  assert.deepEqual(f.sent(), nobody);
  await assert.rejects(f.as("ben", f.response.emergencyTake), {code: "failed-precondition"});
});

test("handing back removes the admin and alerts everyone straight away, once", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  f.clock.now += MIN;
  await assert.rejects(f.as("ben", f.response.emergencyHandBack), {code: "failed-precondition"});
  assert.equal((await f.as("ana", f.response.emergencyHandBack)).assignedUid, "");
  assert.deepEqual(f.sent(), all);
  await f.as("ana", f.response.emergencyHandBack);
  await f.response._test.sweep();
  assert.deepEqual(f.sent(), nobody);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
});

test("resolving stops every timer, by any admin", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.as("ben", f.reports.emergencyResolve);
  await f.minutes(60);
  assert.deepEqual(f.sent(), nobody);
  assert.equal(f.state().open, false);
  for (const call of ["emergencyTake", "emergencyStillWorking", "emergencyHandBack"]) {
    await assert.rejects(f.as("ana", f.response[call]), error => error.details.reason === "resolved");
  }
});

test("reopening clears the assignment and rings everyone again, and a repeated tap does not", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.as("ana", f.reports.emergencyResolve);
  await f.as("ben", f.reports.emergencyReopen);
  assert.deepEqual(f.sent(), all);
  assert.equal(f.state().assignedUid, "");
  assert.equal(f.state().round, 2);
  await f.as("ben", f.reports.emergencyReopen);
  assert.deepEqual(f.sent(), nobody);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
});

test("a phone that failed is tried again within the round, and the finished ones are not", async () => {
  const f = setup();
  await f.start();
  f.failing.add("token-ben");
  f.failingMail.add("cat@example.org");
  await f.minutes(5);
  assert.deepEqual(f.sent(), {rang: everyone, asked: [], mailed: ["ana", "ben"]});
  await f.minutes(1);
  assert.deepEqual(f.sent(), {rang: ["ben"], asked: [], mailed: []});
  f.failing.clear();
  f.failingMail.clear();
  await f.minutes(1);
  assert.deepEqual(f.sent(), {rang: ["ben"], asked: [], mailed: ["cat"]});
  await f.minutes(2);
  assert.deepEqual(f.sent(), nobody);
  // The next round rings everyone, on time.
  await f.minutes(1);
  assert.deepEqual(f.sent(), all);
});

test("a delivery that keeps failing never delays the next round", async () => {
  const f = setup();
  await f.start();
  f.failing.add("token-ben");
  await f.minutes(5);
  f.sent();
  await f.minutes(5);
  const {rang} = f.sent();
  assert.deepEqual(rang.filter(uid => uid === "ana"), ["ana"]);
});

test("two sweeps at the same moment send once", async () => {
  const f = setup();
  await f.start();
  f.clock.now += 5 * MIN;
  await Promise.all([f.response._test.sweep(), f.response._test.sweep()]);
  assert.deepEqual(f.sent(), all);
});

test("a run that crashes before or after sending is repeated instead of lost", async () => {
  const f = setup();
  await f.start();
  const list = f.services["./firebaseAdminClient"].auth, listUsers = list.listUsers;
  list.listUsers = async () => { throw new Error("Auth unavailable"); };
  await f.minutes(5);
  assert.deepEqual(f.sent(), nobody);
  list.listUsers = listUsers;
  await f.minutes(1);
  assert.deepEqual(f.sent(), all);

  // The server stops after the pushes went out: nothing after that is saved.
  await f.minutes(3);
  const run = f.db.runTransaction;
  let calls = 0;
  f.db.runTransaction = async action => { if (++calls > 1) throw new Error("Stopped"); return run(action); };
  await f.minutes(1);
  f.db.runTransaction = run;
  assert.deepEqual(f.sent(), all);
  assert.ok(f.state().pending);
  await f.minutes(2);
  assert.equal(f.state().pending, null);
  await f.minutes(3);
  assert.deepEqual(f.sent(), all);
});

test("one failing emergency does not hold back another", async () => {
  const f = setup();
  await f.start();
  // Another person, so each alert has its own alarm.
  f.users.set("second", {uid: "second", displayName: "Second", customClaims: {role: "USER"}});
  await f.as("second", f.reports.emergencyStart, other);
  const damaged = f.records.get(`emergencyResponses/${id}`);
  // A damaged record makes this one fail.
  damaged.pending = {get tries() { throw new Error("Damaged"); }, wave: 1, kind: "alert"};
  damaged.timerAt = START + 60 * MIN;
  damaged.nextAt = START;
  await f.minutes(5);
  assert.deepEqual([...new Set(f.pushes.map(row => row.data.emergencyId))], [other]);
});

for (const [change, apply] of [
  ["disabled", f => { f.users.get("ana").disabled = true; }],
  ["demoted", f => { f.users.get("ana").customClaims.role = "STAFF"; }],
  ["deleted", f => { f.users.delete("ana"); }],
]) test(`an assigned admin who is ${change} is removed within a minute and the others are alerted`, async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  apply(f);
  await f.minutes(1);
  assert.deepEqual(f.sent(), {rang: ["ben", "cat"], asked: [], mailed: ["ben", "cat"]});
  assert.equal(f.state().assignedUid, "");
  await f.as("ben", f.response.emergencyTake);
});

test("an account lookup that fails does not take the emergency away from its admin", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  f.services["./firebaseAdminClient"].auth.getUser = async () => { throw new Error("Auth unavailable"); };
  await f.minutes(2);
  assert.equal(f.state().assignedUid, "ana");
});

test("only enabled admins can use the actions, and only on a real open emergency", async () => {
  const f = setup();
  await f.start();
  f.users.set("sam", {uid: "sam", customClaims: {role: "STAFF"}});
  for (const call of ["emergencyTake", "emergencyStillWorking", "emergencyHandBack"]) {
    for (const uid of ["owner", "sam"]) await assert.rejects(f.as(uid, f.response[call]), {code: "permission-denied"});
    await assert.rejects(f.as("ana", f.response[call], "../bad"), {code: "invalid-argument"});
    await assert.rejects(f.as("ana", f.response[call], other), {code: "not-found"});
  }
});

test("what the person can read never says who is working on it, and messages carry no details", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.minutes(45);
  const readable = JSON.stringify(f.records.get(`emergencyReports/${id}`));
  assert.doesNotMatch(readable, /ana|assigned|timer|nextAt|round/i);
  for (const {data} of f.pushes) assert.deepEqual(Object.keys(data).sort(), ["emergencyId", "recipientId", "type"]);
  assert.ok(f.mails.length);
  for (const mail of f.mails) {
    assert.doesNotMatch([mail.subject, mail.text, mail.html].join(" "), /maya|lee|ana\b|emergency|location|safety|abuse|help/i);
  }
  const history = [...f.records].filter(([key]) => key.includes("/events/")).map(([, row]) => Object.keys(row).sort());
  assert.ok(history.every(keys => keys.join() === "action,at,round,uid"));
});

test("open requests from before this feature get a timer only when they are recent", async () => {
  const f = setup();
  const at = time => ({toMillis: () => time});
  f.records.set(`emergencyReports/${id}`, {ownerUid: "owner", createdAt: at(START - 60 * MIN)});
  f.records.set(`emergencyReports/${other}`, {ownerUid: "owner", createdAt: at(START - 48 * 60 * MIN)});
  f.records.set("emergencyReports/finished", {ownerUid: "owner", createdAt: at(START), resolvedAt: at(START)});
  f.records.set("emergencyReports/gone", {ownerUid: "deleted-person", createdAt: at(START)});
  await f.response._test.sweep();
  assert.deepEqual(f.sent(), nobody);
  await f.minutes(5);
  assert.deepEqual(f.pushes.map(row => row.data.emergencyId), [id, id, id]);
  for (const key of [other, "finished", "gone"]) assert.equal(f.state(key), undefined);
  // An old one can still be taken by hand, and is then followed up like any other.
  f.sent();
  await f.as("ana", f.response.emergencyTake, other);
  await f.minutes(30);
  assert.deepEqual(f.sent().asked, ["ana"]);
});

test("a request that an older server version resolved is closed without an alert", async () => {
  const f = setup();
  await f.start();
  f.records.get(`emergencyReports/${id}`).resolvedAt = 1;
  await f.minutes(6);
  assert.deepEqual(f.sent(), nobody);
  assert.equal(f.state().open, false);
});

test("a late first alert is silent once a later round rang", async () => {
  const f = setup();
  await f.start();
  await f.minutes(5);
  f.sent();
  await f.reports.notifyEmergency({params: {id}});
  await f.load("emailNotifications").emailOnEmergencyCreated({params: {id}});
  assert.deepEqual(f.sent(), nobody);
});

const withKey = (f, ...uids) => uids.forEach(uid => f.records.set(`accountKeyDirectories/${uid}`,
  {ownerUid: uid, keyId: "key", epoch: 1, algorithm: "RSA-OAEP-256", publicKey: `key-${uid}`}));

test("the admin with the fewest open emergencies is suggested, among those who can open the report", async () => {
  const f = setup();
  withKey(f, "ana", "ben");
  await f.start(other);
  const busy = f.state(other).suggestedUid, free = busy === "ana" ? "ben" : "ana";
  await f.as(busy, f.response.emergencyTake, other);
  await f.start();
  // cat has no emergency either, but has no key yet and so could not open the report.
  assert.equal(f.state().suggestedUid, free);
  assert.deepEqual([...f.state().readerUids].sort(), ["ana", "ben"]);
  assert.equal(f.state().readersKnown, true);
  // A resolved emergency no longer counts.
  await f.as(busy, f.reports.emergencyResolve, other);
  assert.equal((await f.response.internal.openCounts()).size, 0);
});

test("ties are decided at random", () => {
  const {leastBusyFirst} = setup().response.internal;
  const counts = new Map([["c", 1]]);
  const draws = values => () => values.shift();
  assert.deepEqual([...leastBusyFirst(["a", "b", "c"], counts, draws([0.9, 0.1, 0]))], ["b", "a", "c"]);
  assert.deepEqual([...leastBusyFirst(["a", "b", "c"], counts, draws([0.1, 0.9, 0]))], ["a", "b", "c"]);
});

test("a suggestion is not a response: every admin is still alerted again after 5 minutes", async () => {
  const f = setup();
  withKey(f, "ana");
  await f.start();
  assert.equal(f.state().suggestedName, "ana");
  assert.equal(f.state().assignedUid, "");
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
  // Anybody may take it, also without being able to open the report.
  assert.equal((await f.as("cat", f.response.emergencyTake)).assignedUid, "cat");
});

test("the 24 readers include the suggested admin, prefer the least busy, and stay the same for a repeated request", async () => {
  const names = Array.from({length: 40}, (_, index) => `admin${index}`);
  const f = setup(names);
  withKey(f, ...names);
  // The first 20 are busy, so all of the other 20 must be chosen.
  names.slice(0, 20).forEach((uid, index) => f.records.set(`emergencyResponses/busy${index}`, {open: true, held: true, assignedUid: uid}));
  const first = await f.start();
  const chosen = first.recipients.map(row => row.uid).sort();
  assert.equal(chosen.length, 24);
  assert.equal(first.adminCount, 40);
  assert.ok(names.slice(20).every(uid => chosen.includes(uid)));
  assert.ok(chosen.includes(f.state().suggestedUid) && !names.slice(0, 20).includes(f.state().suggestedUid));
  const suggested = f.state().suggestedUid;
  for (const [key] of f.records) if (key.startsWith("emergencyResponses/busy")) f.records.delete(key);
  const again = await f.start();
  assert.deepEqual(again.recipients.map(row => row.uid).sort(), chosen);
  assert.equal(f.state().suggestedUid, suggested);
});

test("two requests with the same id at once get the same readers", async () => {
  const names = Array.from({length: 40}, (_, index) => `admin${index}`);
  const f = setup(names);
  withKey(f, ...names);
  const [first, second] = await Promise.all([f.start(), f.start()]);
  assert.deepEqual(first.recipients.map(row => row.uid), second.recipients.map(row => row.uid));
  assert.deepEqual(first.recipients.map(row => row.uid).sort(), [...f.state().readerUids].sort());
});

test("a failed count or note never keeps the keys from the phone", async () => {
  const f = setup();
  withKey(f, "ana", "ben");
  const run = f.db.runTransaction, collection = f.db.collection;
  let calls = 0;
  f.db.runTransaction = action => ++calls > 1 ? Promise.reject(new Error("Unavailable")) : run(action);
  f.db.collection = name => name === "emergencyResponses" ?
    {...collection(name), where: () => { throw new Error("Unavailable"); }} : collection(name);
  const started = await f.start();
  assert.equal(started.recipients.length, 2);
  assert.equal(started.adminCount, 3);
});

test("nobody is suggested when nobody could open the report", async () => {
  const f = setup();
  assert.equal((await f.start()).recipients.length, 0);
  assert.equal(f.state().suggestedUid, "");
  assert.equal(f.state().readersKnown, true);
});

test("after the report is attached, the people it was encrypted for are the truth", async () => {
  const f = setup();
  withKey(f, "ana", "ben");
  await f.start();
  f.records.set("emergencyUploads/job", {emergencyId: id, ownerUid: "owner"});
  f.records.set("mediaUploads/job", {ownerUid: "owner", mediaId: "pdf", status: "complete"});
  // An unknown reader, a former admin and the owner are not admins who can open it.
  f.addAdmin("old");
  f.users.get("old").disabled = true;
  f.records.set("files/pdf", {owner_id: "owner", allowed_users: ["owner", "cat", "old", "stranger"]});
  await f.reports.emergencyUploadCompleted({params: {jobId: "job"}});
  await f.reports.emergencyUploadLinked({params: {jobId: "job"}});
  assert.deepEqual(f.state().readers.map(row => row.name), ["cat"]);
  assert.equal(f.state().suggestedUid, "cat");
  // A late retry of the alert does not replace what is known now.
  await f.start();
  assert.deepEqual([...f.state().readerUids], ["cat"]);
});

test("somebody who handed it back is not suggested again, and a deleted admin is not named any more", async () => {
  const f = setup();
  withKey(f, "ana", "ben");
  await f.start();
  const {suggestedUid} = f.state();
  await f.as(suggestedUid, f.response.emergencyTake);
  await f.as(suggestedUid, f.response.emergencyHandBack);
  assert.equal(f.state().suggestedUid, "");
  await f.response.internal.forgetAccount("ana");
  assert.deepEqual([...f.state().readerUids], ["ben"]);
  assert.doesNotMatch(JSON.stringify(f.state()), /ana/);
});

test("deleting an account removes its emergency data, and frees what a deleted admin was working on", async () => {
  const f = setup();
  await f.start();
  await f.as("ana", f.response.emergencyTake);
  await f.response.internal.forgetAccount("ana");
  f.users.delete("ana");
  assert.equal(f.state().assignedName, "");
  await f.minutes(1);
  assert.deepEqual(f.sent().rang, ["ben", "cat"]);
  f.records.set(`emergencyPushes/${id}`, {delivered: []});
  await f.response.internal.forgetAccount("owner");
  // An open alert keeps its timer. The account cannot be deleted before it is resolved.
  assert.equal(f.state().open, true);
  f.records.delete(`emergencyReports/${id}`);
  await f.response.internal.forgetAccount("owner");
  f.users.delete("owner");
  assert.deepEqual([...f.records.keys()].filter(key => /^emergency(Responses|Pushes)/.test(key)), []);
  await f.minutes(10);
  assert.equal(f.state(), undefined);
});

const third = "33333333-3333-4333-8333-333333333333";
const created = (f, target) => f.reports.notifyEmergency({params: {id: target}});

test("repeat presses keep their report and share one ringing alarm", async () => {
  const f = setup();
  await f.start();
  f.clock.now += 2 * MIN;
  await f.start(other);
  assert.equal(f.records.has(`emergencyReports/${other}`), true);
  assert.equal(f.state(other).groupedInto, id);
  // A press some time after the last one rings at once. One right after it is saved without ringing again.
  await f.reports.notifyEmergency({params: {id: other}});
  assert.deepEqual(f.sent().rang, everyone);
  await f.start(third);
  await created(f, third);
  assert.deepEqual(f.sent(), nobody);
  assert.equal(f.records.has(`emergencyReports/${third}`), true);
  await f.minutes(3);
  assert.deepEqual(f.sent(), all);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
});

test("a press after somebody took the alarm rings again", async () => {
  const f = setup();
  await f.start();
  await f.as("ben", f.response.emergencyTake);
  await f.start(other);
  assert.equal(f.state(other).grouped, false);
  await created(f, other);
  assert.deepEqual(f.sent().rang, everyone);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
});

test("resolving the ringing alarm moves it to the newest repeat press", async () => {
  const f = setup();
  await f.start();
  await f.start(other);
  f.clock.now += MIN;
  await f.start(third);
  f.sent();
  await f.as("ana", f.reports.emergencyResolve);
  assert.deepEqual(f.sent(), all);
  assert.equal(f.state(third).grouped, false);
  assert.equal(f.state(other).groupedInto, third);
  await f.as("ana", f.reports.emergencyResolve, third);
  assert.deepEqual(f.sent(), all);
  await f.as("ana", f.reports.emergencyResolve, other);
  f.sent();
  await f.minutes(12);
  assert.deepEqual(f.sent(), nobody);
});

test("the sweep gives an alarm to a repeat press that lost its ringing alarm", async () => {
  const f = setup();
  await f.start();
  await f.start(other);
  f.records.delete(`emergencyResponses/${id}`);
  f.records.delete(`emergencyReports/${id}`);
  await f.minutes(1);
  assert.equal(f.state(other).grouped, false);
  assert.deepEqual(f.sent(), all);
});

test("a stalled grouping query cannot delay the first SOS", {timeout: 2000}, async () => {
  const f = setup();
  const collection = f.db.collection;
  f.db.collection = name => {
    const ref = collection(name);
    return name === "emergencyResponses" ? {...ref, where: (...args) => args[0] === "ownerUid" ? {get: () => new Promise(() => {})} : ref.where(...args)} : ref;
  };
  await f.start();
  f.db.collection = collection;
  await created(f, id);
  assert.deepEqual(f.sent().rang, everyone);
});

test("simultaneous starts preserve both reports but repeat only once", async () => {
  const f = setup();
  await Promise.all([f.start(), f.start(other)]);
  assert.ok(f.state().open && f.state(other).open);
  await Promise.all([created(f, id), created(f, other)]);
  assert.ok(f.sent().rang.length >= everyone.length);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
  await f.minutes(5);
  assert.deepEqual(f.sent(), all);
});

test("a failed grouping lookup still saves the alert with its own alarm", async () => {
  const f = setup();
  await f.start();
  const collection = f.db.collection;
  f.db.collection = name => {
    const found = collection(name);
    return name === "emergencyResponses" ? {...found, where: () => ({get: async () => { throw new Error("down"); }})} : found;
  };
  await f.start(other);
  f.db.collection = collection;
  assert.equal(f.state(other).grouped, false);
});

for (const action of ["emergencyTake", "emergencyResolve"]) {
  test(`a second alert rings on its own when ${action} happens while it is being saved`, async () => {
    const f = setup();
    await f.start();
    f.clock.now += 2 * MIN;
    const run = f.db.runTransaction.bind(f.db);
    // The admin acts after the grouping lookup and before the new alert is saved.
    f.db.runTransaction = async change => {
      f.db.runTransaction = run;
      await f.as("ana", action === "emergencyTake" ? f.response.emergencyTake : f.reports.emergencyResolve);
      f.setCaller({uid: "owner", role: "USER", name: "owner"});
      return run(change);
    };
    await f.start(other);
    assert.deepEqual([f.state(other).grouped, f.state(other).quiet], [false, false]);
    f.sent();
    await f.reports.notifyEmergency({params: {id: other}});
    assert.deepEqual(f.sent().rang, everyone);
    await f.minutes(5);
    assert.deepEqual(f.sent().rang, everyone);
  });
}

test("an alert email whose run died is sent by a later try of the same alert", async () => {
  const f = setup(["ana"]);
  await f.start();
  const key = f.load("emailService")._test.logDocId(`emergency:${id}:2:ana`);
  f.records.set(`emailNotificationLogs/${key}`, {status: "sending", claimedAt: Date.now() - 100_000});
  await f.minutes(5);
  assert.deepEqual(f.sent().mailed, ["ana"]);
});
