// A removed device keeps a valid ID token for up to an hour. It may still ask for help, but it may not stop protection
// or change who has access.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const ENDED = 1_700_000_000;
const ID = "11111111-1111-4111-8111-111111111111";
const refused = {code: "unauthenticated", message: "This session has ended. Sign in again."};
const PAIR = "friend--owner";

function setup() {
  const f = fixture();
  for (const [uid, role] of [["owner", "USER"], ["friend", "SAFE_CONTACT"]]) {
    f.users.set(uid, {uid, displayName: uid, customClaims: {role}});
    f.records.set(`accountDirectory/${uid}`, {uid, username: uid, role});
  }
  f.records.set("accountLoginDevices/owner", {validAfter: ENDED});
  f.records.set(`friendships/${PAIR}`, {participantIds: ["friend", "owner"]});
  f.records.set(`conversations/${PAIR}`, {participantIds: ["friend", "owner"], lastMessageId: "earlier", roomKeys: {owner: "k", friend: "k"}});
  const request = (data, authTime) => ({auth: {uid: "owner", token: {role: "USER", auth_time: authTime}}, data});
  return {...f, request, removed: data => request(data, ENDED - 1), current: data => request(data, ENDED)};
}
const people = [{uid: "friend", conversationId: PAIR, alert: "locked", place: "old-place"}];
const start = {action: "start", id: ID, minutes: 60, people};

test("a removed device can start a check-in but cannot end, cancel, extend or move it", async () => {
  const f = setup(), {checkIn} = f.load("checkIns");
  const {dueAt} = await checkIn(f.removed(start));
  assert.ok((await checkIn(f.removed({action: "reach", id: ID, people: ["friend"]}))).reach);
  const saved = JSON.stringify(f.records.get("checkIns/owner"));
  const changes = [
    {action: "extend", id: ID, minutes: 30, dueAt}, {action: "place", id: ID, places: [{uid: "friend", place: "new-place"}]},
    {action: "end", id: ID, outcome: "CANCELLED"}, {action: "end", id: ID, outcome: "OK"},
  ];
  for (const change of changes) await assert.rejects(checkIn(f.removed(change)), refused);
  assert.equal(JSON.stringify(f.records.get("checkIns/owner")), saved);
  // The same person, signed in again on the phone they kept.
  assert.equal((await checkIn(f.current(changes[0]))).dueAt, dueAt + 30 * 60_000);
  await checkIn(f.current(changes[1]));
  assert.equal(f.records.get("checkIns/owner").messages[0].place, "new-place");
  assert.equal((await checkIn(f.current(changes[3]))).state, "OK");
});

test("an account that never removed a device needs nothing new to end a check-in", async () => {
  const f = setup(), {checkIn} = f.load("checkIns");
  f.records.delete("accountLoginDevices/owner");
  await checkIn(f.removed(start));
  assert.equal((await checkIn(f.removed({action: "end", id: ID, outcome: "OK"}))).state, "OK");
});

test("a removed device cannot change who has access", async () => {
  const f = setup();
  f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}, safeContactUids: []});
  const calls = [
    ["friendInvites", "friendInviteCurrent", {}], ["friendInvites", "friendInviteCreate", {}],
    ["friendInvites", "friendInviteClaim", {code: "Abc234"}],
    ["safetyPlans", "safetyPlanShareContacts", {contacts: []}],
    ["supportGroups", "safetySupportContact", {safeContactUid: "friend"}],
    ["supportGroups", "conversationAddParticipant", {conversationId: PAIR, participantUid: "other"}],
    ["supportGroups", "conversationRemoveParticipant", {conversationId: PAIR, participantUid: "friend"}],
    ["supportGroups", "conversationLeave", {conversationId: PAIR}],
    ["connections", "connectionRemove", {uid: "friend"}], ["connections", "connectionBlock", {uid: "friend"}],
    ["connections", "connectionUnblock", {uid: "friend"}],
    ["mediaTickets", "mediaUpdateAccess", {mediaId: "file"}],
    ["safetyConsultations", "safetyPlanConsult", {action: "stop"}],
    ["supportTickets", "staffSupportRequest", {action: "stop"}],
  ];
  const before = JSON.stringify([...f.records]);
  for (const [file, name, data] of calls) await assert.rejects(f.load(file)[name](f.removed(data)), refused, name);
  assert.equal(JSON.stringify([...f.records]), before);
  assert.ok((await f.load("friendInvites").friendInviteCreate(f.current({}))).code);
  assert.deepEqual((await f.load("safetyPlans").safetyPlanShareContacts(f.current({contacts: []}))).plan.safeContactUids, []);
});

test("asking for staff is not refused because a session ended", async () => {
  const f = setup();
  f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}});
  const allowed = async call => assert.notEqual((await call.catch(error => error))?.code, "unauthenticated");
  await allowed(f.load("supportTickets").staffSupportRequest(f.removed({action: "request"})));
  await allowed(f.load("safetyConsultations").safetyPlanConsult(f.removed({action: "request"})));
});

test("the two caller checks differ only for an ended session", async () => {
  const f = setup(), {safetyCaller, currentCaller} = f.load("safetyPlanAccess");
  const expected = await safetyCaller(f.removed({}));
  assert.equal(expected.role, "USER");
  await assert.rejects(currentCaller(f.removed({})), refused);
  assert.deepEqual(await currentCaller(f.current({})), expected);
});
