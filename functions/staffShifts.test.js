// Tests staff shifts, clock-out notices, and the ticket owner's choice to wait or change staff.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
const MINUTE = 60 * 1000;
const NOW = 1_800_000_000_000;
const CHAT = "support-owner-one";

// Two ready staff members and one open ticket assigned to "staff", at a fixed time.
function prepared(t, chat = {}) {
  t.mock.timers.enable({apis: ["Date"], now: NOW});
  const f = fixture();
  for (const [uid, role] of [["owner", "USER"], ["friend", "SAFE_CONTACT"], ["staff", "STAFF"], ["backup", "STAFF"]]) {
    f.users.set(uid, {uid, customClaims: {role}});
    f.profiles.set(uid, {username: `${uid}_name`, fullName: `${uid} full`, email: `${uid}@example.invalid`, dob: "1990-01-01"});
    f.records.set(`messageDirectory/${uid}_name`, {uid, publicKey: `${uid}-public`});
  }
  f.records.set("safetyStaff/staff", {available: true, activeCount: 2, shiftEndsAt: NOW + 5 * MINUTE});
  f.records.set("safetyStaff/backup", {available: true, activeCount: 1});
  const keys = () => ({owner: "owner-value", friend: "friend-value", staff: "staff-value"});
  f.records.set(`conversations/${CHAT}`, {
    type: "SUPPORT", ownerUid: "owner", staffUid: "staff", adminUid: "", supportOrigin: "SUPPORT",
    requestSource: "SUPPORT_BUTTON", sourceConversationId: CHAT, participantIds: ["owner", "friend", "staff"],
    participantUsernames: {owner: "owner_name", friend: "friend_name", staff: "staff_name"},
    roomKeys: keys(), participantPublicKeys: keys(), accountRoomKeys: keys(), lastMessageId: "message", ...chat,
  });
  f.records.set(`supportRequests/${CHAT}`, {ownerUid: "owner", conversationId: CHAT, requested: true, staffUid: "staff", staffName: "staff full"});
  f.records.set(`conversations/${CHAT}/deviceKeys/staff--phone`, {uid: "staff"});
  f.records.set(`conversations/${CHAT}/deviceKeys/owner--phone`, {uid: "owner"});
  const api = f.load("staffShifts");
  const as = (uid, role) => f.setCaller({uid, role});
  return {
    ...f, api, as,
    chat: (id = CHAT) => f.records.get(`conversations/${id}`),
    staff: uid => f.records.get(`safetyStaff/${uid}`),
    events: action => [...f.records.entries()].filter(([key, value]) =>
      key.includes("/membershipEvents/") && value.action === action).map(([, value]) => value),
    shift: data => { as("staff", "STAFF"); return api.staffShift({data}); },
    choose: (action, conversationId = CHAT) => { as("owner", "USER"); return api.conversationStaffChoice({data: {conversationId, action}}); },
  };
}

test("shift actions are staff only and reject unknown actions and end times outside the next 16 hours", async t => {
  const f = prepared(t);
  for (const role of ["USER", "SAFE_CONTACT", "ADMIN"]) {
    f.as("someone", role);
    await assert.rejects(f.api.staffShift({data: {action: "status"}}), {code: "permission-denied"});
  }
  for (const data of [undefined, {}, {action: "stop"}, {action: ["start"]}]) {
    await assert.rejects(f.shift(data), {code: "invalid-argument"});
  }
  for (const endsAt of [undefined, "soon", NaN, Infinity, NOW + 0.5, NOW, NOW - 1, NOW + 16 * 60 * MINUTE + 1]) {
    await assert.rejects(f.shift({action: "start", endsAt}), {code: "invalid-argument"});
  }
  assert.equal((await f.shift({action: "start", endsAt: NOW + 16 * 60 * MINUTE})).shiftEndsAt, NOW + 16 * 60 * MINUTE);
});

test("status has safe defaults and counts only open support chats", async t => {
  const f = prepared(t);
  f.records.delete("safetyStaff/staff");
  f.records.set("conversations/closed", {type: "SUPPORT", staffUid: "staff", closedAt: 1});
  f.records.set("conversations/group", {type: "GROUP", staffUid: "staff"});
  assert.deepEqual(await f.shift({action: "status"}), {available: true, shiftEndsAt: 0, clockedOutAt: 0, openChats: 1});
});

test("an active shift can be extended but not shortened", async t => {
  const f = prepared(t);
  await assert.rejects(f.shift({action: "start", endsAt: NOW + MINUTE}), {code: "failed-precondition"});
  assert.equal((await f.shift({action: "start", endsAt: NOW + 60 * MINUTE})).shiftEndsAt, NOW + 60 * MINUTE);
  assert.equal(f.staff("staff").activeCount, 2);
});

for (const [name, offset, allowed] of [
  ["one millisecond before the window", 10 * MINUTE + 1, false], ["at the start of the window", 10 * MINUTE, true],
  ["at the end of the shift", 0, true], ["after the shift", -60 * MINUTE, true],
]) test(`clocking out ${name} is ${allowed ? "allowed" : "refused"}`, async t => {
  const f = prepared(t);
  f.staff("staff").shiftEndsAt = NOW + offset;
  if (allowed) {
    assert.deepEqual(await f.shift({action: "clockOut"}),
        {available: false, shiftEndsAt: NOW + offset, clockedOutAt: NOW, openChats: 1});
    assert.equal(f.chat().staffClockedOutAt, NOW);
  } else {
    await assert.rejects(f.shift({action: "clockOut"}), {code: "failed-precondition"});
    assert.equal(f.staff("staff").available, true);
    assert.equal(f.chat().staffClockedOutAt, undefined);
  }
});

test("clocking out without a shift is refused", async t => {
  const f = prepared(t);
  f.staff("staff").shiftEndsAt = 0;
  await assert.rejects(f.shift({action: "clockOut"}), {code: "failed-precondition"});
});

test("clock-out flags only the caller's open tickets, once, without exposing a staff username", async t => {
  const f = prepared(t);
  f.records.set("conversations/closed", {type: "SUPPORT", staffUid: "staff", closedAt: 1});
  f.records.set("conversations/other", {type: "SUPPORT", staffUid: "backup"});
  await f.shift({action: "clockOut"});
  t.mock.timers.tick(MINUTE);
  assert.equal((await f.shift({action: "clockOut"})).clockedOutAt, NOW);
  assert.equal(f.chat().staffClockedOutAt, NOW);
  assert.equal(f.chat().staffHandoverChoice, "");
  assert.equal(f.chat("closed").staffClockedOutAt, undefined);
  assert.equal(f.chat("other").staffClockedOutAt, undefined);
  const events = f.events("STAFF_CLOCKED_OUT");
  assert.equal(events.length, 1);
  const {createdAt, ...event} = events[0];
  assert.ok(createdAt);
  assert.deepEqual(event, {action: "STAFF_CLOCKED_OUT", actorUid: "staff", participantUid: "staff", actorName: "", participantName: ""});
});

test("a failed chat does not stop the others and repeating the clock-out finishes the work", async t => {
  const f = prepared(t);
  f.records.set("conversations/support-owner-two", {...f.chat()});
  const run = f.db.runTransaction;
  let calls = 0;
  f.db.runTransaction = action => ++calls === 2 ? Promise.reject(new Error("offline")) : run(action);
  await assert.rejects(f.shift({action: "clockOut"}), {code: "unavailable"});
  assert.equal(f.chat("support-owner-two").staffClockedOutAt, NOW);
  assert.equal(f.chat().staffClockedOutAt, undefined);
  await f.shift({action: "clockOut"});
  assert.equal(f.chat().staffClockedOutAt, NOW);
  assert.equal(f.events("STAFF_CLOCKED_OUT").length, 2);
});

test("a chat that closes or changes staff during clock-out is left alone", async t => {
  for (const change of [{closedAt: 1}, {staffUid: "backup"}]) {
    const f = prepared(t);
    const run = f.db.runTransaction;
    let calls = 0;
    f.db.runTransaction = action => { if (++calls === 2) Object.assign(f.chat(), change); return run(action); };
    await f.shift({action: "clockOut"});
    assert.equal(f.chat().staffClockedOutAt, undefined);
    assert.equal(f.events("STAFF_CLOCKED_OUT").length, 0);
    t.mock.timers.reset();
  }
});

test("status repairs an interrupted clock-out and preserves the owner's choice on repeated refreshes", async t => {
  const f = prepared(t);
  const run = f.db.runTransaction;
  let calls = 0;
  f.db.runTransaction = action => ++calls === 2 ? Promise.reject(new Error("interrupted")) : run(action);
  await assert.rejects(f.shift({action: "clockOut"}), {code: "unavailable"});
  assert.equal(f.chat().staffClockedOutAt, undefined);
  await f.shift({action: "status"});
  assert.equal(f.chat().staffClockedOutAt, NOW);
  await f.choose("wait");
  await f.shift({action: "status"});
  assert.equal(f.chat().staffHandoverChoice, "WAIT");
  assert.equal(f.events("STAFF_CLOCKED_OUT").length, 1);
});

test("status replaces a stale notice from an earlier shift and repairs an interrupted return", async t => {
  const f = prepared(t, {staffClockedOutAt: NOW - 60 * MINUTE, staffHandoverChoice: "WAIT"});
  Object.assign(f.staff("staff"), {available: false, clockedOutAt: NOW});
  await f.shift({action: "status"});
  assert.equal(f.chat().staffClockedOutAt, NOW);
  assert.equal(f.chat().staffHandoverChoice, "");
  assert.equal(f.events("STAFF_CLOCKED_OUT").length, 1);
  Object.assign(f.staff("staff"), {available: true, clockedOutAt: 0});
  await f.shift({action: "status"});
  await f.shift({action: "status"});
  assert.equal(f.chat().staffClockedOutAt, undefined);
  assert.equal(f.chat().staffHandoverChoice, undefined);
  assert.equal(f.events("STAFF_RETURNED").length, 1);
});

test("durable shift events repair missed chats, ignore workload writes, and apply current state on retry", async t => {
  const f = prepared(t);
  const event = (before, after) => f.api.syncStaffShiftNotices({params: {staffUid: "staff"},
    data: {before: {data: () => before}, after: {data: () => after}}});
  const active = {...f.staff("staff")};
  Object.assign(f.staff("staff"), {available: false, clockedOutAt: NOW});
  const away = {...f.staff("staff")};
  await event(active, {...active, activeCount: 3});
  assert.equal(f.chat().staffClockedOutAt, undefined);
  const run = f.db.runTransaction;
  f.db.runTransaction = () => Promise.reject(new Error("transient failure"));
  await assert.rejects(event(active, away), {code: "unavailable"});
  f.db.runTransaction = run;
  await event(active, away);
  await event(active, away);
  assert.equal(f.chat().staffClockedOutAt, NOW);
  assert.equal(f.events("STAFF_CLOCKED_OUT").length, 1);
  f.staff("staff").clockedOutAt = 0;
  // Even a delayed clock-out event uses the staff member's current return state.
  await event(active, away);
  assert.equal(f.chat().staffClockedOutAt, undefined);
  assert.equal(f.events("STAFF_RETURNED").length, 1);
  await event(away, undefined);
  assert.equal(f.events("STAFF_RETURNED").length, 1);
});

test("starting again clears the notice and the wait choice once", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  await f.choose("wait");
  const result = await f.shift({action: "start", endsAt: NOW + MINUTE});
  assert.deepEqual(result, {available: true, shiftEndsAt: NOW + MINUTE, clockedOutAt: 0, openChats: 1});
  await f.shift({action: "start", endsAt: NOW + 2 * MINUTE});
  assert.equal(Object.hasOwn(f.chat(), "staffClockedOutAt"), false);
  assert.equal(Object.hasOwn(f.chat(), "staffHandoverChoice"), false);
  const [event, ...rest] = f.events("STAFF_RETURNED");
  assert.equal(rest.length, 0);
  assert.equal(event.actorUid, "staff"); assert.equal(event.participantUid, "staff");
  assert.equal(event.actorName, ""); assert.equal(event.participantName, ""); assert.ok(event.createdAt);
});

test("shift notices and the wait choice never move a ticket's last activity time", async t => {
  const f = prepared(t, {updatedAt: "last-message"});
  await f.shift({action: "clockOut"});
  await f.choose("wait");
  assert.equal(f.chat().updatedAt, "last-message");
  await f.shift({action: "start", endsAt: NOW + MINUTE});
  assert.equal(f.chat().staffClockedOutAt, undefined);
  assert.equal(f.chat().updatedAt, "last-message");
  // A request made after the return was saved but before the chat caught up.
  Object.assign(f.chat(), {staffClockedOutAt: NOW});
  await f.choose("request");
  assert.equal(f.chat().updatedAt, "last-message");
});

test("the availability switch counts as returning and clears only a past shift end", async t => {
  for (const [elapsed, end] of [[MINUTE, NOW + 5 * MINUTE], [6 * MINUTE, 0]]) {
    const f = prepared(t), plans = f.load("safetyPlans");
    await f.shift({action: "clockOut"});
    await plans.safetyPlanAvailability({data: {available: false}});
    assert.equal(f.staff("staff").clockedOutAt, NOW);
    assert.equal(f.chat().staffClockedOutAt, NOW);
    t.mock.timers.tick(elapsed);
    assert.deepEqual(await plans.safetyPlanAvailability({data: {available: true}}), {available: true});
    assert.equal(f.staff("staff").clockedOutAt, 0);
    assert.equal(f.staff("staff").shiftEndsAt, end);
    assert.equal(f.chat().staffClockedOutAt, undefined);
    assert.equal(f.events("STAFF_RETURNED").length, 1);
    t.mock.timers.reset();
  }
});

test("choices validate input and only the owner of an open support ticket may make them", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  f.as("owner", "USER");
  for (const data of [undefined, {}, {conversationId: CHAT}, {conversationId: CHAT, action: "leave"},
    {conversationId: "../private", action: "wait"}, {conversationId: [CHAT], action: "wait"}]) {
    await assert.rejects(f.api.conversationStaffChoice({data}), {code: "invalid-argument"});
  }
  for (const [uid, role] of [["friend", "SAFE_CONTACT"], ["staff", "STAFF"], ["stranger", "USER"], ["owner", "STAFF"]]) {
    for (const action of ["wait", "request"]) {
      f.as(uid, role);
      await assert.rejects(f.api.conversationStaffChoice({data: {conversationId: CHAT, action}}), {code: "permission-denied"});
    }
  }
  await assert.rejects(f.choose("request", "support-owner-missing"), {code: "permission-denied"});
  f.chat().closedAt = 1;
  for (const action of ["wait", "request"]) await assert.rejects(f.choose(action), {code: "failed-precondition"});
  assert.equal(f.chat().staffUid, "staff");
});

test("the owner can wait, repeat it, and still change their mind later", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  for (let i = 0; i < 2; i++) {
    assert.deepEqual(await f.choose("wait"), {conversationId: CHAT, staffUid: "staff", choice: "WAIT"});
  }
  assert.equal(f.chat().staffHandoverChoice, "WAIT");
  assert.equal((await f.choose("request")).staffUid, "backup");
  assert.equal(f.chat().staffHandoverChoice, undefined);
});

test("waiting changes nothing while staff are on duty and is refused when nobody is assigned", async t => {
  const f = prepared(t);
  await f.choose("wait");
  assert.equal(f.chat().staffHandoverChoice, undefined);
  Object.assign(f.chat(), {staffUid: "", participantIds: ["owner"]});
  await assert.rejects(f.choose("wait"), {code: "failed-precondition"});
});

test("a request replaces staff once, keeps history keys, moves workload, and records both staff IDs", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  for (let i = 0; i < 2; i++) {
    assert.deepEqual(await f.choose("request"), {conversationId: CHAT, staffUid: "backup", choice: ""});
  }
  const chat = f.chat();
  assert.deepEqual(chat.participantIds, ["owner", "friend", "backup"]);
  assert.deepEqual(chat.participantUsernames, {owner: "owner_name", friend: "friend_name", backup: "backup_name"});
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
    assert.deepEqual(chat[field], {owner: "owner-value", friend: "friend-value"});
  }
  assert.equal(chat.lastMessageId, "message");
  assert.equal(chat.staffClockedOutAt, undefined);
  assert.equal(f.records.has(`conversations/${CHAT}/deviceKeys/staff--phone`), false);
  assert.equal(f.records.has(`conversations/${CHAT}/deviceKeys/owner--phone`), true);
  assert.equal(f.staff("staff").activeCount, 1);
  assert.equal(f.staff("backup").activeCount, 2);
  assert.equal(f.records.get(`supportRequests/${CHAT}`).staffUid, "backup");
  assert.equal(f.records.get(`supportRequests/${CHAT}`).staffName, "backup_name");
  const events = f.events("STAFF_REPLACED");
  assert.equal(events.length, 1);
  const {createdAt, ...event} = events[0];
  assert.ok(createdAt);
  assert.deepEqual(event, {action: "STAFF_REPLACED", actorUid: "owner", actorName: "owner_name",
    participantUid: "backup", participantName: "", previousUid: "staff"});
  // The earlier staff member's return must not touch a chat that is no longer theirs.
  await f.shift({action: "start", endsAt: NOW + MINUTE});
  assert.equal(f.events("STAFF_RETURNED").length, 0);
});

test("a request is refused without changes when no other key-ready staff member is available", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  const before = f.chat();
  const refuse = async () => {
    await assert.rejects(f.choose("request"), {code: "failed-precondition"});
    // Every write stores a new object, so the same object means nothing was written.
    assert.equal(f.chat(), before);
    assert.equal(f.staff("staff").activeCount, 2);
    assert.equal(f.events("STAFF_REPLACED").length, 0);
  };
  f.staff("backup").available = false;
  await refuse();
  f.staff("backup").available = true;
  f.records.delete("messageDirectory/backup_name");
  await refuse();
  f.records.set("messageDirectory/backup_name", {uid: "backup", publicKey: "key"});
  f.users.get("backup").disabled = true;
  await refuse();
});

test("a consultation request moves plan access to the new staff member without naming them", async t => {
  const id = "plan-consult-owner-one";
  const f = prepared(t);
  f.records.set(`conversations/${id}`, {...f.chat(), supportOrigin: "PLAN_CONSULT"});
  f.records.delete(`conversations/${CHAT}`);
  f.records.set("safetyPlans/owner", {ownerUid: "owner", consultationRequested: true, consultationConversationId: id, staffUid: "staff", fields: {a: 1}});
  await f.shift({action: "clockOut"});
  await f.choose("request", id);
  const plan = f.records.get("safetyPlans/owner");
  assert.equal(plan.staffUid, "backup"); assert.equal(plan.staffName, ""); assert.deepEqual(plan.fields, {a: 1});
  assert.equal(f.records.get(`supportRequests/${CHAT}`).staffUid, "staff");
});

test("a source record for a different ticket is never changed, and group tickets have none", async t => {
  for (const chat of [{}, {requestSource: "GROUP_CHAT", sourceConversationId: "group"}]) {
    const f = prepared(t, chat);
    f.records.get(`supportRequests/${CHAT}`).conversationId = chat.requestSource ? CHAT : "support-owner-newer";
    await f.shift({action: "clockOut"});
    assert.equal((await f.choose("request")).staffUid, "backup");
    assert.equal(f.records.get(`supportRequests/${CHAT}`).staffUid, "staff");
    assert.equal(f.records.has("supportRequests/group"), false);
    t.mock.timers.reset();
  }
});

test("a safe contact who owns a waiting ticket without staff can request one", async t => {
  const f = prepared(t, {ownerUid: "friend", staffUid: "", participantIds: ["friend"], participantUsernames: {friend: "friend_name"}});
  f.staff("staff").available = false;
  f.as("friend", "SAFE_CONTACT");
  const result = await f.api.conversationStaffChoice({data: {conversationId: CHAT, action: "request"}});
  assert.equal(result.staffUid, "backup");
  assert.deepEqual(f.chat().participantIds, ["friend", "backup"]);
  assert.equal(f.staff("staff").activeCount, 2);
  assert.equal(f.events("STAFF_REPLACED")[0].previousUid, "");
});

test("a request keeps the original staff member when they return first or are still on duty", async t => {
  const f = prepared(t);
  assert.equal((await f.choose("request")).staffUid, "staff");
  await f.shift({action: "clockOut"});
  // Their return is saved, but the chat notice has not been cleared yet.
  f.staff("staff").clockedOutAt = 0;
  assert.equal((await f.choose("request")).staffUid, "staff");
  assert.equal(f.chat().staffClockedOutAt, undefined);
  assert.equal(f.events("STAFF_RETURNED").length, 1);
  assert.equal(f.events("STAFF_REPLACED").length, 0);
  assert.equal(f.staff("backup").activeCount, 1);
});

test("a request rechecks the ticket after looking for staff", async t => {
  for (const [change, check] of [
    [f => Object.assign(f.chat(), {staffUid: "backup", participantIds: ["owner", "backup"], staffClockedOutAt: undefined}),
      async f => assert.equal((await f.choose("request")).staffUid, "backup")],
    [f => { f.chat().closedAt = 1; }, f => assert.rejects(f.choose("request"), {code: "failed-precondition"})],
    [f => { f.staff("backup").available = false; }, f => assert.rejects(f.choose("request"), {code: "failed-precondition"})],
  ]) {
    const f = prepared(t);
    await f.shift({action: "clockOut"});
    // The transaction starts only after the staff lookup, so this change lands in between.
    const run = f.db.runTransaction;
    f.db.runTransaction = action => { change(f); return run(action); };
    await check(f);
    assert.equal(f.events("STAFF_REPLACED").length, 0);
    t.mock.timers.reset();
  }
});

test("new assignments avoid staff whose shift is ending but still use them when nobody else is free", t => {
  const {chooseStaff, chooseConsultStaff} = fixture().load("safetyPlanPolicy");
  const pick = candidates => [chooseStaff, chooseConsultStaff].map(choose => choose(candidates, () => 0, NOW)?.uid);
  const busy = {uid: "busy", activeCount: 9, consultCount: 9};
  for (const left of [10 * MINUTE, 1]) {
    const ending = {uid: "ending", shiftEndsAt: NOW + left};
    assert.deepEqual(pick([ending, busy]), ["busy", "busy"]);
    assert.deepEqual(pick([ending, {...busy, available: false}]), ["ending", "ending"]);
  }
  // A shift that is over, or that was clocked out, never gets a ticket, even when nobody else is free.
  for (const over of [{shiftEndsAt: NOW}, {shiftEndsAt: NOW - MINUTE}, {clockedOutAt: NOW}]) {
    assert.deepEqual(pick([{uid: "over", ...over}]), [undefined, undefined]);
  }
  assert.deepEqual(pick([{uid: "staying", shiftEndsAt: NOW + 10 * MINUTE + 1}, busy]), ["staying", "staying"]);
});

test("automatic ticket repair clears the previous staff member's notice", async t => {
  const f = prepared(t, {lastMessageId: "", roomKeys: {}, staffClockedOutAt: NOW, staffHandoverChoice: "WAIT"});
  f.records.delete("messageDirectory/staff_name");
  await f.load("supportTicketRepair").repairConversation(CHAT);
  assert.equal(f.chat().staffUid, "backup");
  assert.equal(Object.hasOwn(f.chat(), "staffClockedOutAt"), false);
  assert.equal(Object.hasOwn(f.chat(), "staffHandoverChoice"), false);
});

test("a clocked-out or replaced ticket still closes and lowers the right workload", async t => {
  const f = prepared(t);
  await f.shift({action: "clockOut"});
  f.records.set("conversations/support-owner-two", {...f.chat(), sourceConversationId: "support-owner-two"});
  await f.choose("request");
  const {staffSupportClose} = f.load("supportGroups");
  f.as("backup", "STAFF");
  await staffSupportClose({data: {conversationId: CHAT}});
  assert.equal(f.chat().ticketStatus, "COMPLETED");
  assert.equal(f.staff("backup").activeCount, 1); assert.equal(f.staff("staff").activeCount, 1);
  f.as("staff", "STAFF");
  await staffSupportClose({data: {conversationId: "support-owner-two"}});
  assert.equal(f.chat("support-owner-two").ticketStatus, "COMPLETED");
  assert.equal(f.staff("staff").activeCount, 0);
});

test("only the owner is notified, once per clock-out, with generic data", async () => {
  const f = fixture(), sent = [];
  f.services["./firebaseAdminClient"].messaging = {sendEachForMulticast: async message => {
    sent.push(message); return {responses: message.tokens.map(() => ({success: true}))};
  }};
  const api = f.load("supportTickets");
  for (const uid of ["owner", "friend", "staff"]) f.records.set(`notificationTokens/${uid}/devices/phone`, {token: uid});
  const chat = {type: "SUPPORT", ownerUid: "owner", staffUid: "staff", participantIds: ["owner", "friend", "staff"]};
  const out = {...chat, staffClockedOutAt: NOW, staffHandoverChoice: ""};
  const write = (before, after) => api.notifyConversationUpdate({params: {conversationId: CHAT},
    data: {before: {data: () => before}, after: {data: () => after}}});
  await write(chat, out);
  await write(out, {...out, staffHandoverChoice: "WAIT"});
  await write(out, chat);
  await write(out, {...out, staffClockedOutAt: NOW + MINUTE});
  await write(chat, {...out, closedAt: 1});
  const expected = {tokens: ["owner"], data: {type: "safe_update", conversationId: CHAT,
    eventId: "staff-clocked-out", recipientId: "owner"}};
  assert.deepEqual(sent.map(({tokens, data}) => ({tokens, data})), [expected, expected]);
});

test("clock-out and wait changes refresh every member's chat", () => {
  const f = fixture({"./mediaTickets": {reconcilePlanMediaGrants: async () => {}}});
  const {conversationAccessChanged} = f.load("syncInvalidations")._test;
  const chat = {participantIds: ["owner"], staffClockedOutAt: 1, staffHandoverChoice: ""};
  assert.equal(conversationAccessChanged(chat, {...chat}), false);
  assert.equal(conversationAccessChanged(chat, {...chat, staffHandoverChoice: "WAIT"}), true);
  assert.equal(conversationAccessChanged(chat, {participantIds: ["owner"]}), true);
});
