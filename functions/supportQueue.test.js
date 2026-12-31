// Tests the queue of tickets that wait for staff, and the automatic end of shifts.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
const MINUTE = 60 * 1000;
const NOW = 1_800_000_000_000;

// Two staff who are not working, and three waiting tickets: 5 is the oldest, then 6 (a consultation), then 7.
function prepared(t) {
  t.mock.timers.enable({apis: ["Date"], now: NOW});
  const f = fixture();
  for (const [uid, role] of [["ann", "USER"], ["ben", "USER"], ["cat", "USER"], ["staff", "STAFF"], ["backup", "STAFF"]]) {
    f.users.set(uid, {uid, customClaims: {role}});
    f.profiles.set(uid, {username: `${uid}_name`, fullName: `${uid} full`, email: `${uid}@example.invalid`, dob: "1990-01-01"});
    f.records.set(`messageDirectory/${uid}_name`, {uid, publicKey: `${uid}-public`});
  }
  for (const uid of ["staff", "backup"]) f.records.set(`safetyStaff/${uid}`, {available: false, activeCount: 0});
  const chat = (ownerUid, ticketNumber, extra) => ({
    type: "SUPPORT", ownerUid, staffUid: "", adminUid: "", supportOrigin: "SUPPORT", ticketNumber,
    participantIds: [ownerUid], participantUsernames: {[ownerUid]: `${ownerUid}_name`}, updatedAt: "earlier", ...extra,
  });
  const request = (ownerUid, ticketNumber) => {
    const id = `support-${ownerUid}-one`;
    f.records.set(`supportRequests/${id}`, {ownerUid, conversationId: id, requested: true, staffUid: "", staffName: "", ticketNumber});
    f.records.set(`conversations/${id}`, chat(ownerUid, ticketNumber, {requestSource: "SUPPORT_BUTTON", sourceConversationId: id}));
  };
  request("cat", 7);
  request("ann", 5);
  f.records.set("safetyPlans/ben", {ownerUid: "ben", consultationRequested: true, staffUid: "", ticketNumber: 6,
    consultationConversationId: "plan-consult-ben-one"});
  f.records.set("conversations/plan-consult-ben-one", chat("ben", 6, {supportOrigin: "PLAN_CONSULT"}));
  const api = f.load("supportQueue");
  return {
    ...f, api, queue: api._test,
    staff: uid => f.records.get(`safetyStaff/${uid}`),
    chat: id => f.records.get(`conversations/${id}`),
    work: (uid, extra) => f.records.set(`safetyStaff/${uid}`, {available: true, activeCount: 0, ...extra}),
    assigned: () => ["support-ann-one", "plan-consult-ben-one", "support-cat-one"].map(id => f.records.get(`conversations/${id}`).staffUid),
  };
}

test("tickets keep waiting while nobody works, and are given out oldest first", async t => {
  const f = prepared(t);
  assert.equal(await f.queue.assignWaitingTickets(), 0);
  assert.deepEqual(f.assigned(), ["", "", ""]);
  assert.deepEqual(await f.queue.waitingTickets(), ["support-ann-one", "plan-consult-ben-one", "support-cat-one"]);

  f.work("staff");
  const order = [];
  const run = f.db.runTransaction;
  f.db.runTransaction = async action => {
    const before = f.assigned(), result = await run(action);
    f.assigned().forEach((uid, index) => { if (uid && !before[index]) order.push(index); });
    return result;
  };
  assert.equal(await f.queue.assignWaitingTickets(), 3);
  assert.deepEqual(order, [0, 1, 2]);
  assert.equal(f.staff("staff").activeCount, 3);
});

test("an assignment updates the chat and its request, and keeps the staff name away from the plan", async t => {
  const f = prepared(t);
  f.work("staff");
  await f.queue.assignWaitingTickets();
  const chat = f.chat("support-ann-one");
  assert.deepEqual([chat.staffUid, chat.participantIds, chat.participantUsernames, chat.updatedAt],
      ["staff", ["ann", "staff"], {ann: "ann_name", staff: "staff_name"}, "earlier"]);
  assert.equal(f.records.get("supportRequests/support-ann-one").staffUid, "staff");
  assert.equal(f.records.get("supportRequests/support-ann-one").staffName, "staff_name");
  assert.equal(f.records.get("safetyPlans/ben").staffUid, "staff");
  assert.equal(f.records.get("safetyPlans/ben").staffName, "");
});

test("runs at the same time never give one ticket to two people and share the work evenly", async t => {
  const f = prepared(t);
  f.work("staff");
  f.work("backup");
  const results = await Promise.all([1, 2, 3].map(() => f.queue.assignWaitingTickets()));
  assert.equal(results.reduce((sum, value) => sum + value), 3);
  assert.equal(f.staff("staff").activeCount + f.staff("backup").activeCount, 3);
  assert.ok(Math.abs(f.staff("staff").activeCount - f.staff("backup").activeCount) <= 1);
  for (const id of ["support-ann-one", "plan-consult-ben-one", "support-cat-one"]) {
    assert.equal(f.chat(id).participantIds.length, 2);
  }
});

test("nobody whose shift ran out, who clocked out, or who has no chat key gets a ticket", async t => {
  const f = prepared(t);
  for (const settings of [{shiftEndsAt: NOW}, {shiftEndsAt: NOW - MINUTE}, {clockedOutAt: NOW - MINUTE}]) {
    f.work("staff", settings);
    assert.equal(await f.queue.assignWaitingTickets(), 0);
  }
  f.work("staff", {shiftEndsAt: NOW + MINUTE});
  f.records.delete("messageDirectory/staff_name");
  assert.equal(await f.queue.assignWaitingTickets(), 0);
  assert.deepEqual(f.assigned(), ["", "", ""]);
  f.records.set("messageDirectory/staff_name", {uid: "staff", publicKey: "new"});
  await f.api.supportQueueSweep();
  assert.deepEqual(f.assigned(), ["staff", "staff", "staff"]);
});

test("closed, cancelled and already taken tickets are left alone", async t => {
  const f = prepared(t);
  f.work("staff");
  f.chat("support-ann-one").closedAt = 1;
  f.records.delete("supportRequests/support-cat-one");
  const candidates = [{uid: "staff", username: "staff_name", name: "staff full"}];
  assert.equal(await f.queue.assignTicket("support-ann-one", candidates), "skipped");
  assert.equal(await f.queue.assignTicket("support-cat-one", candidates), "skipped");
  f.records.get("safetyPlans/ben").consultationRequested = false;
  assert.equal(await f.queue.assignTicket("plan-consult-ben-one", candidates), "skipped");
  assert.equal(await f.queue.assignTicket("missing", candidates), "skipped");
  assert.equal(f.staff("staff").activeCount, 0);
});

test("a ticket made from a chat returns to the queue after its staff member was removed", async t => {
  const f = prepared(t);
  f.records.set("conversations/support-ann-group", {type: "SUPPORT", requestSource: "GROUP_CHAT", ownerUid: "ann",
    staffUid: "", sourceConversationId: "private", participantIds: ["ann", "cat"], participantUsernames: {},
    ticketNumber: 1, lastMessageId: "message"});
  f.records.set("conversations/private", {type: "GROUP", participantIds: ["ann", "cat"]});
  f.work("staff");
  await f.queue.assignWaitingTickets();
  assert.equal(f.chat("support-ann-group").staffUid, "staff");
  // The original private chat stays exactly as it was.
  assert.deepEqual(f.chat("private"), {type: "GROUP", participantIds: ["ann", "cat"]});
  const events = [...f.records].filter(([key]) => key.startsWith("conversations/support-ann-group/membershipEvents/"));
  assert.equal(events.length, 1);
  assert.equal(events[0][1].action, "STAFF_REPLACED");
  assert.equal(events[0][1].participantName, "");
});

test("one broken ticket does not hold back the others", async t => {
  const f = prepared(t);
  f.work("staff");
  t.mock.method(console, "error", () => {});
  const run = f.db.runTransaction;
  let calls = 0;
  f.db.runTransaction = action => ++calls === 1 ? Promise.reject(new Error("offline")) : run(action);
  assert.equal(await f.queue.assignWaitingTickets(), 2);
  assert.deepEqual(f.assigned(), ["", "staff", "staff"]);
});

test("clocking in, becoming available and closing a ticket give out tickets at once", async t => {
  const f = prepared(t);
  const {becameFree} = f.queue;
  const free = {available: true, activeCount: 1};
  assert.equal(becameFree(undefined, free), true);
  assert.equal(becameFree({...free, available: false}, free), true);
  assert.equal(becameFree({...free, clockedOutAt: 5}, {...free, clockedOutAt: 0}), true);
  assert.equal(becameFree({...free, activeCount: 2}, free), true);
  assert.equal(becameFree(free, {...free, activeCount: 2}), false);
  assert.equal(becameFree(free, {...free, available: false}), false);
  assert.equal(becameFree(free, undefined), false);
  f.work("staff");
  await f.api.assignSupportQueue({data: {
    before: {data: () => ({available: false})}, after: {data: () => f.staff("staff")},
  }});
  assert.deepEqual(f.assigned(), ["staff", "staff", "staff"]);
});

test("the sweep clocks out ended shifts once and leaves running, extended and open-ended ones", async t => {
  const f = prepared(t);
  f.records.delete("supportRequests/support-cat-one");
  f.work("staff", {shiftEndsAt: NOW - MINUTE, activeCount: 1});
  f.work("backup", {shiftEndsAt: NOW + MINUTE});
  await f.api.supportQueueSweep();
  assert.deepEqual(f.staff("staff"), {available: false, activeCount: 1, shiftEndsAt: NOW - MINUTE, clockedOutAt: NOW});
  assert.equal(f.staff("backup").clockedOutAt, undefined);
  // Its waiting tickets went to the person who is still working.
  assert.deepEqual(f.assigned().slice(0, 2), ["backup", "backup"]);
  t.mock.timers.tick(MINUTE);
  await f.api.supportQueueSweep();
  assert.equal(f.staff("staff").clockedOutAt, NOW);
  assert.equal(f.staff("backup").clockedOutAt, NOW + MINUTE);
});

test("switching back on after the shift ended is not undone by the next sweep", async t => {
  const f = prepared(t);
  f.work("staff", {shiftEndsAt: NOW - MINUTE});
  await f.load("staffShifts").setStaffAvailability("staff", true);
  assert.equal(f.staff("staff").shiftEndsAt, 0);
  await f.api.supportQueueSweep();
  assert.equal(f.staff("staff").available, true);
});
