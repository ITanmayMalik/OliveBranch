// Item 26: preserve established chat keys while removing only the departing contact.
const test = require("node:test"), assert = require("node:assert/strict"), fixture = require("./test-support/runtime.cjs");
function setup() {
  const f = fixture();
  for (const [uid, role] of [["owner", "USER"], ["staff", "STAFF"], ["friend", "SAFE_CONTACT"], ["other", "SAFE_CONTACT"]]) {
    f.users.set(uid, {uid, customClaims: {role}}); f.profiles.set(uid, {username: `${uid}_name`, role, fullName: uid});
  }
  for (const uid of ["friend", "other"]) f.records.set(`friendLists/owner/friends/${uid}`, {friendUid: uid, friendUsername: `${uid}_name`});
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", consultationRequested: true, consultationConversationId: "chat",
    safeContactUids: ["friend", "other"], supportSafeContactUid: "friend", ticketNumber: 7});
  const keys = {owner: "k1", staff: "k2", friend: "k3"};
  f.records.set("conversations/chat", {type: "SUPPORT", ownerUid: "owner", staffUid: "staff", adminUid: "", participantIds: ["owner", "staff", "friend"],
    participantUsernames: {}, lastMessageId: "m1", roomKeys: {...keys}, participantPublicKeys: {...keys}, accountRoomKeys: {...keys}});
  for (const uid of Object.keys(keys)) f.records.set(`conversations/chat/deviceKeys/${uid}--phone`, {uid});
  return {...f, api: f.load("supportGroups"), chat: () => f.records.get("conversations/chat")};
}
for (const [name, next] of [["removing", ""], ["switching", "other"]]) test(`${name} the plan's safe contact keeps the remaining participants keys`, async () => {
  const f = setup();
  await f.api.safetySupportContact({data: {safeContactUid: next}});
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) assert.deepEqual(f.chat()[field], {owner: "k1", staff: "k2"});
  assert.equal(f.chat().lastMessageId, "m1");
  assert.equal(f.chat().keyGeneration, 1);
  assert.equal(f.records.has("conversations/chat/deviceKeys/friend--phone"), false);
  assert.ok(f.records.has("conversations/chat/deviceKeys/owner--phone"));
});
test("choosing a safe contact keeps a friend added in Chat Info and every key copy", async () => {
  const f = setup();
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "other"}});
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) f.chat()[field].other = "friend-key";
  f.records.set("conversations/chat/deviceKeys/other--phone", {uid: "other"});
  await f.api.safetySupportContact({data: {safeContactUid: "friend"}});
  assert.deepEqual(new Set(f.chat().participantIds), new Set(["owner", "staff", "other", "friend"]));
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
    assert.deepEqual(f.chat()[field], {owner: "k1", staff: "k2", friend: "k3", other: "friend-key"});
  }
  assert.ok(f.records.has("conversations/chat/deviceKeys/other--phone"));
});

test("switching a safe contact leaves an independently added friend and their keys in place", async () => {
  const f = setup();
  f.users.set("pal", {uid: "pal", customClaims: {role: "USER"}});
  f.profiles.set("pal", {username: "pal_name", role: "USER"});
  f.records.set("friendLists/owner/friends/pal", {friendUid: "pal", friendUsername: "pal_name"});
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "pal"}});
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) f.chat()[field].pal = "pal-key";
  f.records.set("conversations/chat/deviceKeys/pal--phone", {uid: "pal"});
  await f.api.safetySupportContact({data: {safeContactUid: "other"}});
  assert.deepEqual(new Set(f.chat().participantIds), new Set(["owner", "staff", "pal", "other"]));
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
    assert.deepEqual(f.chat()[field], {owner: "k1", staff: "k2", pal: "pal-key"});
  }
  assert.ok(f.records.has("conversations/chat/deviceKeys/pal--phone"));
  assert.equal(f.records.has("conversations/chat/deviceKeys/friend--phone"), false);
});

test("the normal remove action keeps everybody else's key", async () => {
  const f = setup(); await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "other"}});
  await f.api.conversationRemoveParticipant({data: {conversationId: "chat", participantUid: "other"}});
  assert.deepEqual(f.chat().roomKeys, {owner: "k1", staff: "k2", friend: "k3"});
});

test("repeating the consultation request preserves Chat Info friends and all established keys", async () => {
  const f = setup();
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "other"}});
  const before = {...f.chat()};
  await f.load("safetyConsultations").safetyPlanConsult({data: {action: "request"}});
  assert.deepEqual(new Set(f.chat().participantIds), new Set(before.participantIds));
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) assert.deepEqual(f.chat()[field], before[field]);
});

test("removal deletes every departing device and a retry never resurrects them", async () => {
  const f = setup();
  f.records.set("conversations/chat/deviceKeys/friend--browser", {uid: "friend"});
  await f.api.safetySupportContact({data: {safeContactUid: ""}});
  await f.api.safetySupportContact({data: {safeContactUid: ""}});
  assert.deepEqual(f.chat().participantIds, ["owner", "staff"]);
  assert.equal(f.chat().keyGeneration, 1, "a retry is not another departure");
  assert.equal([...f.records.keys()].some(path => path.includes("/deviceKeys/friend--")), false);
  assert.ok(f.records.has("conversations/chat/deviceKeys/staff--phone"));
});

test("a removed Chat Info friend is not re-added from stale plan personal participants", async () => {
  const f = setup();
  f.records.get("safetyPlans/owner").personalParticipantUids = ["other"];
  await f.api.safetySupportContact({data: {safeContactUid: "friend"}});
  assert.deepEqual(f.chat().participantIds, ["owner", "staff", "friend"]);
});
