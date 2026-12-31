const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
function prepared(type = "SUPPORT") {
  const f = fixture();
  for (const [uid, role] of [["owner", "USER"], ["staff", "STAFF"], ["admin", "ADMIN"], ["friend", "SAFE_CONTACT"]]) {
    f.users.set(uid, {uid, customClaims: {role}}); f.profiles.set(uid, {username: `${uid}_name`, role, fullName: uid});
  }
  f.records.set("conversations/chat", {type, ownerUid: "owner", staffUid: "staff", adminUid: "admin", participantIds: ["owner", "staff", "admin"], participantUsernames: {owner: "owner_name", staff: "staff_name", admin: "admin_name"}, roomKeys: {owner: "owner-key", staff: "staff-key", admin: "admin-key"}});
  f.records.set("friendLists/owner/friends/friendship", {friendUid: "friend", friendUsername: "friend_name"});
  return {...f, api: f.load("supportGroups")};
}
test("ticket add and removal preserve history, remove only the friend's key, and author timeline events", async () => {
  const f = prepared();
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  let conversation = f.records.get("conversations/chat");
  assert.equal(conversation.type, "SUPPORT"); assert.ok(conversation.participantIds.includes("friend"));
  assert.equal(conversation.roomKeys.owner, "owner-key");
  const added = [...f.records.values()].find(v => v.action === "ADDED");
  assert.equal(added.actorUid, "owner"); assert.equal(added.participantName, "friend_name");
  f.records.set("conversations/chat", {...conversation, roomKeys: {...conversation.roomKeys, friend: "friend-key"}, participantPublicKeys: {owner: "owner-public", friend: "friend-public"}});
  f.records.set("conversations/chat/deviceKeys/friend-phone", {uid: "friend"});
  f.records.set("conversations/chat/deviceKeys/owner-phone", {uid: "owner"});
  await f.api.conversationRemoveParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  conversation = f.records.get("conversations/chat");
  assert.ok(!conversation.participantIds.includes("friend")); assert.equal(conversation.roomKeys.friend, undefined);
  assert.equal(conversation.roomKeys.owner, "owner-key"); assert.equal(conversation.participantPublicKeys.owner, "owner-public");
  assert.equal(f.records.has("conversations/chat/deviceKeys/friend-phone"), false);
  assert.equal(f.records.has("conversations/chat/deviceKeys/owner-phone"), true);
  assert.ok([...f.records.values()].some(v => v.action === "REMOVED"));
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  assert.ok(f.records.get("conversations/chat").participantIds.includes("friend"));
});
test("tickets reject removing organization members and friends added by someone else", async () => {
  const f = prepared();
  for (const participantUid of ["staff", "admin"]) await assert.rejects(f.api.conversationRemoveParticipant({data: {conversationId: "chat", participantUid}}), {code: "permission-denied"});
  f.records.get("conversations/chat").participantIds.push("friend");
  await assert.rejects(f.api.conversationRemoveParticipant({data: {conversationId: "chat", participantUid: "friend"}}), {code: "permission-denied"});
  assert.ok(f.records.get("conversations/chat").participantIds.includes("friend"));
});
function preparedDirect() {
  const f = prepared("DIRECT");
  f.users.set("pal", {uid: "pal", customClaims: {role: "USER"}}); f.profiles.set("pal", {username: "pal_name"});
  f.records.set("friendLists/owner/friends/pair", {friendUid: "pal", friendUsername: "pal_name"});
  f.records.set("conversations/chat", {friendshipId: "chat", participantIds: ["owner", "pal"],
    participantUsernames: {owner: "owner_name", pal: "pal_name"}, lastMessageId: "m1",
    roomKeys: {owner: "owner-key", pal: "pal-key"}, participantPublicKeys: {owner: "a", pal: "b"}});
  f.records.set("conversations/chat/messages/m1", {ciphertext: "private words"});
  const add = (participantUid = "friend") => f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid}});
  return {...f, add};
}
test("adding someone to a one to one chat starts a new empty group and never touches the old chat", async () => {
  for (const type of [undefined, "DIRECT"]) {
    const f = preparedDirect();
    if (type) f.records.get("conversations/chat").type = type;
    const before = structuredClone(f.records.get("conversations/chat"));
    // Two taps at the same moment, and one later, all open the same group.
    const [first, second] = await Promise.all([f.add(), f.add()]);
    assert.notEqual(first.conversationId, "chat");
    assert.equal(second.conversationId, first.conversationId);
    assert.deepEqual(await f.add(), first);
    assert.deepEqual(f.records.get("conversations/chat"), before);
    const group = f.records.get(`conversations/${first.conversationId}`);
    assert.equal(group.type, "GROUP"); assert.equal(group.ownerUid, "owner");
    assert.equal(group.friendshipId, first.conversationId);
    assert.deepEqual(group.participantIds, ["owner", "pal", "friend"]);
    assert.deepEqual(group.participantUsernames, {owner: "owner_name", pal: "pal_name", friend: "friend_name"});
    assert.equal(group.lastMessageId, "");
    for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) assert.equal(Object.hasOwn(group, field), false);
    const inside = [...f.records].filter(([key]) => key.startsWith(`conversations/${first.conversationId}/`));
    assert.deepEqual(inside.map(([, event]) => [event.action, event.actorUid, event.participantUid]),
        [["ADDED", "owner", "pal"], ["ADDED", "owner", "friend"]]);
    assert.equal([...f.records.keys()].some(key => key.startsWith("conversations/chat/membershipEvents/")), false);
  }
});
test("a group whose members changed is not reopened by adding the same person again", async () => {
  const f = preparedDirect();
  const first = await f.add();
  await f.api.conversationRemoveParticipant({data: {conversationId: first.conversationId, participantUid: "friend"}});
  const second = await f.add();
  assert.notEqual(second.conversationId, first.conversationId);
  assert.deepEqual(f.records.get(`conversations/${first.conversationId}`).participantIds, ["owner", "pal"]);
  assert.deepEqual(await f.add(), second);
});
test("a one to one chat cannot be used to pull in someone who is no longer connected", async () => {
  const f = preparedDirect();
  f.records.delete("friendLists/owner/friends/pair");
  await assert.rejects(f.add(), {code: "permission-denied"});
  f.setCaller({uid: "friend", role: "USER"});
  await assert.rejects(f.add("owner"), {code: "permission-denied"});
  assert.equal([...f.records.keys()].filter(key => /^conversations\/[^/]+$/.test(key)).length, 1);
});
test("groups keep their chat when someone is added, and closed or untrusted additions fail", async () => {
  const f = prepared("GROUP");
  f.records.get("conversations/chat").ownerUid = "";
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  await f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  const chat = f.records.get("conversations/chat");
  assert.equal(chat.type, "GROUP"); assert.equal(chat.ownerUid, "owner"); assert.equal(chat.participantIds.filter(uid => uid === "friend").length, 1);
  await f.api.conversationRemoveParticipant({data: {conversationId: "chat", participantUid: "friend"}});
  f.records.get("conversations/chat").closedAt = 123;
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}}), {code: "failed-precondition"});
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "missing", participantUid: "friend"}}), {code: "not-found"});
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "owner"}}), {code: "invalid-argument"});
});
test("nonmembers, strangers and staff cannot add personal contacts to ticket chats", async () => {
  const f = prepared();
  f.setCaller({uid: "outsider", role: "USER"});
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}}), {code: "permission-denied"});
  f.setCaller({uid: "owner", role: "USER"}); f.records.delete("friendLists/owner/friends/friendship");
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}}), {code: "permission-denied"});
  f.records.set("friendLists/owner/friends/friendship", {friendUid: "friend"});
  f.users.get("friend").customClaims.role = "STAFF";
  await assert.rejects(f.api.conversationAddParticipant({data: {conversationId: "chat", participantUid: "friend"}}), {code: "permission-denied"});
});
test("support conversation saves preserve ticket numbers and remaining keys when a recipient leaves", async () => {
  const f = prepared();
  await f.api.saveSupportConversation({ownerUid: "owner", staffUid: "staff", adminUid: "admin", conversationId: "chat", ticketNumber: 524});
  assert.equal(f.records.get("conversations/chat").roomKeys.owner, "owner-key");
  assert.equal(f.records.get("conversations/chat").ticketNumber, 524);
  await f.api.saveSupportConversation({ownerUid: "owner", staffUid: "staff", conversationId: "chat", supportOrigin: "PLAN_CONSULT"});
  assert.deepEqual(f.records.get("conversations/chat").roomKeys, {owner: "owner-key", staff: "staff-key"});
  assert.equal(f.records.get("conversations/chat").supportTag, "PLAN_CONSULT");
  await f.api.closeSupportConversation("chat");
  assert.equal(f.records.get("conversations/chat").ticketStatus, "COMPLETED");
  await f.api.closeSupportConversation("chat");
  await assert.rejects(f.api.saveSupportConversation({ownerUid: "owner", conversationId: "chat"}), {code: "failed-precondition"});
});
test("only assigned staff may request admin help and the change creates a shared timeline event", async () => {
  const f = prepared();
  f.records.get("conversations/chat").adminUid = "";
  await assert.rejects(f.api.safetySupportAdmin({data: {conversationId: "chat"}}), {code: "permission-denied"});
  f.setCaller({uid: "staff", role: "STAFF"});
  await f.api.safetySupportAdmin({data: {conversationId: "chat"}});
  assert.equal(f.records.get("conversations/chat").adminUid, "admin");
  assert.equal(f.records.get("conversations/chat").supportTag, "NEEDS_ADMIN");
  assert.ok([...f.records.values()].some(v => v.action === "ADMIN_HELP_REQUESTED"));
});
test("ticket number reservations advance atomically and repair invalid counters", async () => {
  const f = fixture(), {reserveSupportTicketNumber} = f.load("supportTicketNumbers");
  assert.equal(await f.db.runTransaction(reserveSupportTicketNumber), 0);
  assert.equal(await f.db.runTransaction(reserveSupportTicketNumber), 1);
  f.records.set("systemCounters/supportTickets", {nextNumber: -1});
  assert.equal(await f.db.runTransaction(reserveSupportTicketNumber), 0);
});

test("requesting staff makes a separate numbered ticket and closing it clears workload only once", async () => {
  const f = prepared("DIRECT");
  f.records.set("conversations/chat", {type: "DIRECT", participantIds: ["owner", "friend"], participantUsernames: {owner: "owner_name", friend: "friend_name"}});
  Object.assign(f.profiles.get("staff"), {email: "staff@example.invalid", dob: "1990-01-01"});
  const before = {...f.records.get("conversations/chat")};
  const result = await f.api.conversationRequestStaff({data: {conversationId: "chat"}});
  assert.deepEqual(f.records.get("conversations/chat"), before);
  assert.ok(result.conversationId.startsWith("support-owner-"));
  assert.equal(f.records.get("conversations/chat").type, "DIRECT");
  const ticket = f.records.get(`conversations/${result.conversationId}`);
  assert.equal(ticket.ticketNumber, 0); assert.ok(ticket.participantIds.includes("staff"));
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 1);
  f.setCaller({uid: "staff", role: "STAFF"});
  await f.api.staffSupportClose({data: {conversationId: result.conversationId}});
  await f.api.staffSupportClose({data: {conversationId: result.conversationId}});
  assert.equal(f.records.get(`conversations/${result.conversationId}`).ticketStatus, "COMPLETED");
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 0);
  assert.deepEqual(f.records.get("conversations/chat"), before);
});

test("an open legacy DM can request staff without adding the other person or changing the chat", async () => {
  const f = prepared();
  const conversationId = "friend--owner";
  const sourcePath = `conversations/${conversationId}`;
  const source = {friendshipId: conversationId, participantIds: ["owner", "friend"]};
  Object.assign(f.profiles.get("staff"), {email: "staff@example.invalid", dob: "1990-01-01"});
  f.records.set(sourcePath, {...source, closedAt: 123});
  await assert.rejects(f.api.conversationRequestStaff({data: {conversationId}}), {code: "failed-precondition"});
  f.records.set(sourcePath, {...source, type: "SUPPORT"});
  await assert.rejects(f.api.conversationRequestStaff({data: {conversationId}}), {code: "failed-precondition"});
  f.records.set(sourcePath, {...source, friendshipId: "different"});
  await assert.rejects(f.api.conversationRequestStaff({data: {conversationId}}), {code: "failed-precondition"});
  f.records.set(sourcePath, source);
  const result = await f.api.conversationRequestStaff({data: {conversationId}});
  const ticket = f.records.get(`conversations/${result.conversationId}`);
  assert.equal(ticket.type, "SUPPORT");
  assert.equal(ticket.sourceConversationId, conversationId);
  assert.deepEqual(ticket.participantIds, ["owner", "staff"]);
  const original = f.records.get(sourcePath);
  assert.equal(original.type, undefined);
  assert.deepEqual(original.participantIds, source.participantIds);
  assert.deepEqual(original, source);
  // A link written by an older version is removed on close without moving the chat.
  f.records.set(sourcePath, {...source, supportConversationId: result.conversationId, updatedAt: 5});
  f.setCaller({uid: "staff", role: "STAFF"});
  await f.api.staffSupportClose({data: {conversationId: result.conversationId}});
  assert.deepEqual(f.records.get(sourcePath), {...source, updatedAt: 5});
});

test("consultations reuse active ticket numbers and reserve new numbers after stopping", async () => {
  const f = prepared(), api = f.load("safetyConsultations");
  f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}, consultationRequested: false});
  Object.assign(f.profiles.get("staff"), {email: "staff@example.invalid", dob: "1990-01-01"});
  const first = (await api.safetyPlanConsult({data: {action: "request"}})).plan;
  const retry = (await api.safetyPlanConsult({data: {action: "request"}})).plan;
  assert.equal(first.ticketNumber, retry.ticketNumber);
  assert.equal(first.consultationConversationId, retry.consultationConversationId);
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 1);
  await api.safetyPlanConsult({data: {action: "stop"}});
  assert.equal(f.records.get(`conversations/${first.consultationConversationId}`).ticketStatus, "COMPLETED");
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 0);
  const next = (await api.safetyPlanConsult({data: {action: "request"}})).plan;
  assert.equal(next.ticketNumber, first.ticketNumber + 1);
  assert.notEqual(next.consultationConversationId, first.consultationConversationId);
});
test("consultation request assigns the available staff member with the lowest active consult tickets", async () => {
  const f = prepared(), api = f.load("safetyConsultations");
  f.users.set("staff2", {uid: "staff2", customClaims: {role: "STAFF"}});
  for (const id of ["staff", "staff2"]) {
    f.profiles.set(id, Object.assign(f.profiles.get(id) || {}, {username: `${id}_name`, role: "STAFF", fullName: id, email: `${id}@example.invalid`, dob: "1990-01-01"}));
  }
  f.records.set("safetyStaff/staff", {available: true, activeCount: 1});
  f.records.set("safetyStaff/staff2", {available: true, activeCount: 4});
  f.records.set("safetyPlans/existing-owner", {ownerUid: "existing-owner", staffUid: "staff", consultationRequested: true, consultationConversationId: "plan-consult-existing"});
  f.records.set("conversations/plan-consult-existing", {type: "SUPPORT", supportOrigin: "PLAN_CONSULT", staffUid: "staff"});
  f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}, consultationRequested: false});
  const assigned = (await api.safetyPlanConsult({data: {action: "request"}})).plan;
  assert.equal(assigned.staffUid, "staff2");
});
test("support closing rejects personal and unrelated organization accounts", async () => {
  const f = prepared();
  const id = "support-owner-fixture";
  f.records.set(`conversations/${id}`, f.records.get("conversations/chat"));
  await assert.rejects(f.api.staffSupportClose({data: {conversationId: id}}), {code: "permission-denied"});
  f.setCaller({uid: "outsider", role: "ADMIN"});
  await assert.rejects(f.api.staffSupportClose({data: {conversationId: id}}), {code: "permission-denied"});
  await assert.rejects(f.api.staffSupportClose({data: {conversationId: "invalid"}}), {code: "invalid-argument"});
});

test("replaying a support request reuses its ticket and never reopens a canceled chat", async () => {
  const f = prepared(), api = f.load("supportTickets");
  Object.assign(f.profiles.get("staff"), {email: "staff@example.invalid", dob: "1990-01-01"});
  const requestKey = "240e6184-6365-443c-beb9-1912a94ef8ab";
  const request = {data: {action: "request", requestKey}};
  const first = (await api.staffSupportRequest(request)).ticket;
  const replay = (await api.staffSupportRequest(request)).ticket;
  assert.equal(replay.conversationId, first.conversationId);
  assert.equal(replay.ticketNumber, first.ticketNumber);
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 1);
  await api.staffSupportRequest({data: {action: "stop", conversationId: first.conversationId}});
  const closed = (await api.staffSupportRequest(request)).ticket;
  assert.equal(closed.requested, false);
  assert.equal(f.records.get("safetyStaff/staff").activeCount, 0);
  const next = (await api.staffSupportRequest({data: {action: "request"}})).ticket;
  assert.notEqual(next.conversationId, first.conversationId);
  assert.equal(next.ticketNumber, first.ticketNumber + 1);
});

test("support, consultation, group escalation, and admin requests prefer key-ready staff and admins", async () => {
  const f = prepared();
  f.users.set("staff2", {uid: "staff2", customClaims: {role: "STAFF"}});
  f.profiles.set("staff", {username: "staff_name", role: "STAFF", fullName: "Unready Staff", email: "s1@example.invalid", dob: "1990-01-01"});
  f.profiles.set("staff2", {username: "staff2_name", role: "STAFF", fullName: "Ready Staff", email: "s2@example.invalid", dob: "1990-01-01"});
  f.users.set("admin2", {uid: "admin2", customClaims: {role: "ADMIN"}});
  f.profiles.set("admin", {username: "admin_name", role: "ADMIN", fullName: "Unready Admin"});
  f.profiles.set("admin2", {username: "admin2_name", role: "ADMIN", fullName: "Ready Admin"});
  f.records.set("safetyStaff/staff", {available: true, activeCount: 0});
  f.records.set("safetyStaff/staff2", {available: true, activeCount: 5});
  f.records.set("messageDirectory/staff2_name", {uid: "staff2", username: "staff2_name", publicKey: "pk-staff2"});
  f.records.set("messageDirectory/admin2_name", {uid: "admin2", username: "admin2_name", publicKey: "pk-admin2"});

  const ticket = (await f.load("supportTickets").staffSupportRequest({data: {action: "request"}})).ticket;
  assert.equal(ticket.staffUid, "staff2");

  f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}, consultationRequested: false});
  const consult = (await f.load("safetyConsultations").safetyPlanConsult({data: {action: "request"}})).plan;
  assert.equal(consult.staffUid, "staff2");

  f.records.set("conversations/direct", {type: "DIRECT", participantIds: ["owner", "friend"], participantUsernames: {owner: "owner_name", friend: "friend_name"}});
  const groupTicket = await f.api.conversationRequestStaff({data: {conversationId: "direct"}});
  assert.equal(groupTicket.staffUid, "staff2");

  f.records.set("conversations/escalate", {type: "SUPPORT", ownerUid: "owner", staffUid: "staff2", adminUid: "", participantIds: ["owner", "staff2"], participantUsernames: {owner: "owner_name", staff2: "staff2_name"}});
  f.setCaller({uid: "staff2", role: "STAFF"});
  const escalated = await f.api.safetySupportAdmin({data: {conversationId: "escalate"}});
  assert.equal(escalated.adminUid, "admin2");
});

test("consultation contact requires owner, assigned staff, sharing and accepted friendship", async () => {
  const f = prepared();
  const request = {data: {safeContactUid: "friend"}};
  f.setCaller({uid: "staff", role: "STAFF"});
  await assert.rejects(f.api.safetySupportContact(request), {code: "permission-denied"});
  f.setCaller({uid: "owner", role: "USER"});
  await assert.rejects(f.api.safetySupportContact(request), /Open the safety plan first/);
  const plan = {ownerUid: "owner", safeContactUids: ["friend"]};
  f.records.set("safetyPlans/owner", plan);
  await assert.rejects(f.api.safetySupportContact(request), /Request a plan consultation/);
  Object.assign(plan, {staffUid: "staff", consultationRequested: true});
  await assert.rejects(f.api.safetySupportContact({data: {safeContactUid: "unshared"}}), /Share the safety plan/);
  f.records.delete("friendLists/owner/friends/friendship");
  await assert.rejects(f.api.safetySupportContact(request), /Only an accepted safe contact/);
  f.records.set("friendLists/owner/friends/friendship", {friendUid: "friend", friendUsername: "friend_name"});
  await assert.rejects(f.api.safetySupportContact(request), /Request a new plan consultation/);

  plan.consultationConversationId = "consultation";
  const added = await f.api.safetySupportContact(request);
  assert.deepEqual(added, {conversationId: "consultation", safeContactUid: "friend"});
  assert.deepEqual(f.records.get("conversations/consultation").participantIds.sort(), ["friend", "owner", "staff"]);
  assert.equal(f.records.get("safetyPlans/owner").supportSafeContactUid, "friend");

  const removed = await f.api.safetySupportContact({data: {}});
  assert.deepEqual(removed, {conversationId: "consultation", safeContactUid: ""});
  assert.deepEqual(f.records.get("conversations/consultation").participantIds.sort(), ["owner", "staff"]);
  assert.equal(f.records.get("safetyPlans/owner").supportSafeContactUid, "");
});

test("consultation contact retries against the replacement when a handover commits first", async () => {
  const f = prepared();
  const planPath = "safetyPlans/owner";
  const conversationPath = "conversations/chat";
  const plan = {ownerUid: "owner", staffUid: "staff", adminUid: "admin", safeContactUids: ["friend"],
    consultationRequested: true, consultationConversationId: "chat", supportSafeContactUid: ""};
  f.records.set(planPath, plan);
  const chat = f.records.get(conversationPath);
  const originalRun = f.db.runTransaction;
  const retry = new Error("A handover committed before the contact change");
  f.db.runTransaction = async (action) => {
    try {
      return await originalRun(async transaction => {
        await action(transaction);
        assert.equal(f.records.get(planPath).supportSafeContactUid, "");
        assert.ok(!f.records.get(conversationPath).participantIds.includes("friend"));
        f.records.set(planPath, {...plan, staffUid: "replacement"});
        f.records.set(conversationPath, {...chat, staffUid: "replacement", participantIds: ["owner", "replacement", "admin"],
          roomKeys: {owner: "owner-key", replacement: "replacement-key", admin: "admin-key"}});
        throw retry;
      });
    } catch (error) {
      if (error !== retry) throw error;
      return originalRun(action);
    }
  };

  assert.deepEqual(await f.api.safetySupportContact({data: {safeContactUid: "friend"}}),
      {conversationId: "chat", safeContactUid: "friend"});
  const updated = f.records.get(conversationPath);
  assert.deepEqual(new Set(updated.participantIds), new Set(["owner", "replacement", "friend", "admin"]));
  assert.equal(updated.staffUid, "replacement");
  assert.equal(updated.roomKeys.replacement, "replacement-key");
  assert.equal(f.records.get(planPath).staffUid, "replacement");
  assert.equal(f.records.get(planPath).supportSafeContactUid, "friend");
});

test("consultation contact refuses to restore staff when the plan and chat assignments disagree", async () => {
  const f = prepared();
  const plan = {ownerUid: "owner", staffUid: "previous_staff", adminUid: "admin", safeContactUids: ["friend"],
    consultationRequested: true, consultationConversationId: "chat", supportSafeContactUid: ""};
  f.records.set("safetyPlans/owner", plan);
  const chat = f.records.get("conversations/chat");

  await assert.rejects(f.api.safetySupportContact({data: {safeContactUid: "friend"}}), {code: "failed-precondition"});
  assert.deepEqual(f.records.get("safetyPlans/owner"), plan);
  assert.deepEqual(f.records.get("conversations/chat"), chat);
});

test("admin escalation leaves an assigned chat unchanged when no eligible admin exists", async () => {
  const f = prepared();
  f.setCaller({uid: "staff", role: "STAFF"});
  f.users.get("admin").disabled = true;
  await assert.rejects(f.api.safetySupportAdmin({data: {conversationId: "chat"}}), {
    code: "failed-precondition",
    message: "No administrator is available.",
  });
  assert.deepEqual(f.records.get("conversations/chat").participantIds, ["owner", "staff", "admin"]);
  assert.ok(![...f.records.values()].some(value => value.action === "ADMIN_HELP_REQUESTED"));
});
