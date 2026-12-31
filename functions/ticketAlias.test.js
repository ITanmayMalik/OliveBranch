const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const NAME = "real_owner";
function setup() {
  const f = fixture();
  for (const [uid, role, username] of [["owner", "USER", NAME], ["staff", "STAFF", "staff_name"], ["friend", "SAFE_CONTACT", "friend_name"]]) {
    f.users.set(uid, {uid, displayName: username, customClaims: {role}});
    f.profiles.set(uid, {username, role, fullName: uid, email: `${uid}@example.invalid`, dob: "1990-01-01"});
    f.records.set(`messageDirectory/${username}`, {uid, username, publicKey: `key-${uid}`});
  }
  f.records.set(`messageDirectory/${NAME}/devices/phone-1`, {uid: "owner", deviceId: "phone-1", publicKey: "a", platform: "ANDROID"});
  f.records.set("safetyStaff/staff", {available: true, activeCount: 0});
  const alias = f.load("ticketAlias").ticketAlias("owner");
  return {...f, alias};
}
const saved = (f, prefix) => JSON.stringify([...f.records].filter(([path]) => path.startsWith(prefix)).map(([, row]) => row));

test("the replacement name is fixed, valid in the rules and impossible to register", () => {
  const f = setup();
  assert.match(f.alias, /^[0-9]{24}$/);
  assert.equal(f.alias, f.load("ticketAlias").ticketAlias("owner"));
  assert.throws(() => f.load("accountPolicy").normalizedUsername(f.alias), {code: "invalid-argument"});
});

test("a support ticket, a consultation and a chat request never store the owner's username", async () => {
  const f = setup();
  f.setCaller({uid: "owner", role: "USER", name: NAME});
  f.records.set("safetyPlans/owner", {ownerUid: "owner", ownerName: NAME, fields: {}});
  f.records.set("conversations/chat", {type: "DIRECT", participantIds: ["owner", "friend"], participantUsernames: {owner: NAME, friend: "friend_name"}});
  await f.load("supportTickets").staffSupportRequest({data: {action: "request"}});
  await f.load("safetyConsultations").safetyPlanConsult({data: {action: "request"}});
  await f.load("supportGroups").conversationRequestStaff({data: {conversationId: "chat"}});
  const tickets = [...f.records].filter(([path]) => /^conversations\/(support|plan-consult)-/.test(path));
  assert.equal(tickets.length, 3);
  for (const [, row] of tickets) assert.equal(row.participantUsernames.owner, f.alias);
  assert.doesNotMatch(JSON.stringify(tickets), /real_owner/);
  assert.doesNotMatch(saved(f, "supportRequests/"), /real_owner/);
  assert.equal(f.records.get("conversations/chat").participantUsernames.owner, NAME);
  // Staff find the owner's chat keys under the new name.
  assert.equal(f.records.get(`messageDirectory/${f.alias}`).publicKey, "key-owner");
  assert.equal(f.records.get(`messageDirectory/${f.alias}/devices/phone-1`).publicKey, "a");
});

test("staff and admins receive plans without the names of the owner and safe contacts", async () => {
  const f = setup();
  f.records.set("safetyPlans/owner", {ownerUid: "owner", ownerName: NAME, staffUid: "staff", adminUid: "admin", consultationRequested: true,
    consultationConversationId: "plan-consult-owner-1", ticketNumber: 4, safeContactUids: ["friend"], safeContactNames: {friend: "Real Friend"}, fields: {}});
  const plans = f.load("safetyPlans"), {safetyPlanOpen} = f.load("safetyPlanAccessLog");
  const section = f.load("safetyPlanPolicy").FIELD_KEYS[0];
  for (const caller of [{uid: "staff", role: "STAFF"}, {uid: "admin", role: "ADMIN"}]) {
    f.setCaller(caller);
    const answers = [
      await plans.safetyPlanSync({data: {ownerUid: "owner"}}), await plans.safetyPlanConsultations({data: {}}),
      await safetyPlanOpen({data: {ownerUid: "owner", section}}),
    ];
    assert.doesNotMatch(JSON.stringify(answers), /real_owner|Real Friend/, caller.role);
  }
  f.setCaller({uid: "owner", role: "USER"});
  assert.equal((await plans.safetyPlanSync({data: {ownerUid: "owner"}})).plan.safeContactNames.friend, "Real Friend");
  assert.equal(f.records.get("safetyPlans/owner").ownerName, NAME);
});

test("old tickets lose the owner's name everywhere, once, and personal chats keep it", async () => {
  const f = setup(), old = "conversations/support-owner-old";
  f.records.set(old, {type: "SUPPORT", ownerUid: "owner", staffUid: "staff", participantIds: ["owner", "staff", "friend"], closedAt: 1,
    participantUsernames: {owner: NAME, staff: "staff_name", friend: "friend_name"}, lastMessageId: "m1", ticketNumber: 3, supportOrigin: "SUPPORT"});
  f.records.set(`${old}/messages/m1`, {senderUid: "owner", senderUsername: NAME});
  f.records.set(`${old}/messages/m2`, {senderUid: "staff", senderUsername: "staff_name"});
  f.records.set(`${old}/membershipEvents/e1`, {actorUid: "owner", actorName: NAME, participantUid: "friend", participantName: "friend_name"});
  f.records.set("conversations/chat", {type: "DIRECT", participantIds: ["owner", "friend"], participantUsernames: {owner: NAME}});
  const {ticketOwnerNamesSweep} = f.load("supportTicketRepair");
  await ticketOwnerNamesSweep();
  assert.doesNotMatch(saved(f, old), /real_owner/);
  assert.equal(f.records.get(old).participantUsernames.friend, "friend_name");
  assert.equal(f.records.get(old).closedAt, 1);
  assert.equal(f.records.get(`${old}/messages/m2`).senderUsername, "staff_name");
  assert.equal(f.records.get("conversations/chat").participantUsernames.owner, NAME);
  assert.equal(f.records.get("maintenance/ticketOwnerNames").done, true);
});

test("a message from an older app is signed again without the username", async () => {
  const f = setup();
  f.records.set("conversations/support-owner-1", {type: "SUPPORT", ownerUid: "owner"});
  const {hideTicketOwnerName} = f.load("supportTickets");
  const send = async (chat, senderUid, senderUsername) => {
    const reference = f.db.collection("conversations").doc(chat).collection("messages").doc("m");
    await reference.set({senderUid, senderUsername});
    await hideTicketOwnerName({params: {conversationId: chat, messageId: "m"}, data: await reference.get()});
    return (await reference.get()).get("senderUsername");
  };
  assert.equal(await send("support-owner-1", "owner", NAME), f.alias);
  assert.equal(await send("support-owner-1", "friend", "friend_name"), "friend_name");
  assert.equal(await send("friend--owner", "owner", NAME), NAME);
});

test("the copy of the chat keys follows the real ones and is never listed as a device", async () => {
  const f = setup(), {accountDeviceKeyWritten} = f.load("accountDevices");
  const written = (username, deviceId, row) => accountDeviceKeyWritten({params: {username, deviceId},
    data: {before: {exists: false}, after: {exists: Boolean(row), data: () => row}}});
  const second = {uid: "owner", deviceId: "phone-2", publicKey: "b", platform: "ANDROID"};
  f.records.set(`messageDirectory/${NAME}/devices/phone-2`, second);
  await written(NAME, "phone-2", second);
  assert.equal(f.records.has(`messageDirectory/${f.alias}`), false, "no copy without a ticket");
  f.records.set("conversations/support-owner-1", {type: "SUPPORT", ownerUid: "owner"});
  await written(NAME, "phone-2", second);
  assert.ok(f.records.has(`messageDirectory/${f.alias}/devices/phone-2`));
  const listed = [...f.records.keys()].filter((path) => path.startsWith("accountLoginDevices/owner/keys/")).length;
  await written(f.alias, "phone-3", {...second, deviceId: "phone-3", publicKey: "c"});
  assert.equal([...f.records.keys()].filter((path) => path.startsWith("accountLoginDevices/owner/keys/")).length, listed);
  f.records.delete(`messageDirectory/${NAME}/devices/phone-2`);
  await f.load("ticketAlias").syncTicketAlias("owner");
  assert.equal(f.records.has(`messageDirectory/${f.alias}/devices/phone-2`), false);
});
