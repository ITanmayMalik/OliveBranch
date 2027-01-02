const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
const now = () => Math.floor(Date.now() / 1000);

function setup() {
  const f = fixture();
  for (const [uid, role] of [["staff", "STAFF"], ["admin", "ADMIN"], ["owner", "USER"]]) {
    f.users.set(uid, {uid, displayName: `${uid}_name`, customClaims: {role}});
    f.profiles.set(uid, {username: `${uid}_name`, role});
    f.records.set(`accountDirectory/${uid}_name`, {uid, username: `${uid}_name`, role});
  }
  f.records.set("safetyStaff/staff", {available: true, activeCount: 2});
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", consultationRequested: true});
  const ticket = {type: "SUPPORT", ownerUid: "owner", staffUid: "staff", adminUid: "", participantIds: ["owner", "staff"],
    participantUsernames: {owner: "o", staff: "s"}};
  f.records.set("conversations/open", {...ticket});
  f.records.set("conversations/done", {...ticket, closedAt: 1});
  f.records.set("conversations/own", {type: "SUPPORT", ownerUid: "staff", staffUid: "", participantIds: ["staff"]});
  // The real check, instead of the caller that other tests set.
  const {safetyCaller} = f.load("safetyPlanAccess");
  const as = (uid, role, authTime) => safetyCaller({auth: {uid, token: {role, auth_time: authTime}}});
  return {...f, as, sweep: () => f.load("removedStaff").removedStaffSweep()};
}

// Requests the deletion and then erases without the wait, for the tests of the erasure itself.
async function erase(f, api, request) {
  const result = await api.adminDeleteAccount(request);
  if (!result.scheduled) return result;
  const key = `accountDeletions/${request.data.uid}`;
  f.records.set(key, {...f.records.get(key), erasing: true});
  return api.adminDeleteAccount(request);
}

test("nothing happens to staff and admins who are as the directory says", async () => {
  const f = setup();
  await f.sweep();
  assert.equal(f.records.has("endedAccounts/staff"), false);
  assert.deepEqual(f.revoked, []);
  assert.equal((await f.as("staff", "STAFF", now() - 60)).role, "STAFF");
});

for (const [reason, remove] of [
  ["disabled", (f) => { f.users.get("staff").disabled = true; }],
  ["role", (f) => { f.users.get("staff").customClaims = {role: "USER"}; }],
  ["deleted", (f) => { f.users.delete("staff"); }],
]) {
  test(`a staff member who was removed outside the app (${reason}) loses the session and hands on open work once`, async () => {
    const f = setup(), signedInAt = now() - 60;
    remove(f);
    await f.sweep(); await f.sweep();
    assert.deepEqual(f.revoked, ["staff"]);
    assert.ok(f.records.get("accountLoginDevices/staff").validAfter > now() - 5);
    assert.deepEqual(f.databaseWrites.map(([path]) => path), ["endedSessions"]);
    await assert.rejects(f.as("staff", "STAFF", signedInAt), (error) => ["unauthenticated", "permission-denied"].includes(error.code));
    const open = f.records.get("conversations/open");
    assert.deepEqual([open.staffUid, open.participantIds], ["", ["owner"]]);
    assert.equal(f.records.get("safetyPlans/owner").staffUid, "");
    assert.deepEqual(f.records.get("safetyStaff/staff").available, false);
    // Only somebody who can still sign in has to leave closed tickets, and nobody loses their own ticket.
    assert.deepEqual(f.records.get("conversations/done").participantIds, reason === "role" ? ["owner"] : ["owner", "staff"]);
    assert.deepEqual(f.records.get("conversations/own").participantIds, ["staff"]);
  });
}

test("a person who was enabled again can sign in and is watched again", async () => {
  const f = setup();
  f.users.get("staff").disabled = true;
  await f.sweep();
  f.users.get("staff").disabled = false;
  await f.sweep();
  assert.equal(f.records.has("endedAccounts/staff"), false);
  await assert.rejects(f.as("staff", "STAFF", now() - 60), {code: "unauthenticated"});
  assert.equal((await f.as("staff", "STAFF", now() + 5)).role, "STAFF");
});

test("the record of a deleted account goes when no token can be left", async () => {
  const f = setup();
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.records.set("messageDirectory/staff_name", {uid: "staff", publicKey: "key"});
  f.records.set("messageDirectory/123", {uid: "staff", publicKey: "key"});
  await erase(f, f.load("accountDeletion"), {auth: {uid: "admin"}, data: {uid: "staff", confirmUsername: "staff_name"}});
  assert.equal([...f.records.keys()].some((path) => path.startsWith("messageDirectory/")), false);
  await assert.rejects(f.as("staff", "STAFF", now()), {code: "unauthenticated"});
  await f.sweep();
  assert.ok(f.records.get("accountLoginDevices/staff").validAfter);
  f.records.get("endedAccounts/staff").at = Date.now() - 3 * 60 * 60 * 1000;
  await f.sweep();
  assert.equal(f.records.has("accountLoginDevices/staff"), false);
  assert.equal(f.records.has("endedAccounts/staff"), false);
  assert.deepEqual(f.databaseWrites.at(-1), ["endedSessions", {staff: null}]);
});

test("an ended session never stops a User, but a former staff token needs a new sign-in", async () => {
  const f = setup();
  f.records.set("accountLoginDevices/owner", {validAfter: now()});
  assert.equal((await f.as("owner", "USER", now() - 60)).role, "USER");
  await assert.rejects(f.as("owner", "STAFF", now() - 60), {code: "unauthenticated"});
});

test("a removed staff member cannot change shared files with the token that is left", async () => {
  const f = setup();
  f.records.set("accountLoginDevices/staff", {validAfter: now()});
  const media = f.load("mediaTickets");
  const request = (role) => ({auth: {uid: "staff", token: {role, auth_time: now() - 60}}, data: {}});
  for (const name of ["mediaCreateUpload", "mediaUpdateAccess", "mediaShareInChat", "mediaDelete"]) {
    await assert.rejects(media[name](request("STAFF")), {code: "unauthenticated"}, name);
    // Changing who can open a file needs a current session for everyone.
    if (name === "mediaUpdateAccess") continue;
    // The same call by a User gets past the session and fails on its empty data.
    await assert.rejects(media[name](request("USER")), (error) => error.code !== "unauthenticated", name);
  }
});

test("a deletion that stops for an emergency leaves the User signed in, and staff lose their session at the start", async () => {
  const f = setup();
  f.setCaller({uid: "admin", role: "ADMIN"});
  const remove = (uid) => f.load("accountDeletion").adminDeleteAccount({
    auth: {uid: "admin"}, data: {uid, confirmUsername: `${uid}_name`}});
  const original = f.records.set.bind(f.records);
  // The alert arrives after the deletion has started.
  f.records.set = (path, value) => {
    original(path, value);
    if (path === "accountDeletions/owner") original("emergencyReports/late", {ownerUid: "owner"});
    return f.records;
  };
  await assert.rejects(remove("owner"), (error) => error.details.reason === "open_emergency");
  assert.equal(f.records.has("emergencyReports/late"), true);
  assert.equal(f.users.has("owner"), true);
  assert.equal(f.records.get("accountLoginDevices/owner")?.validAfter, undefined);
  assert.deepEqual(f.revoked, []);
  await remove("staff");
  assert.deepEqual(f.revoked, ["staff"]);
});

test("removing an admin keeps a friend and the chat keys in the consultation", async () => {
  const f = setup();
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", adminUid: "admin", adminName: "A",
    consultationRequested: true, consultationConversationId: "open"});
  const people = ["owner", "friend", "staff", "admin"], keys = Object.fromEntries(people.map((uid) => [uid, "k"]));
  f.records.set("conversations/open", {type: "SUPPORT", supportOrigin: "PLAN_CONSULT", supportTag: "NEEDS_ADMIN", ownerUid: "owner",
    staffUid: "staff", adminUid: "admin", participantIds: people, participantUsernames: keys, roomKeys: keys});
  f.users.get("admin").disabled = true;
  await f.sweep();
  const open = f.records.get("conversations/open");
  assert.deepEqual(open.participantIds, ["owner", "friend", "staff"]);
  assert.deepEqual(Object.keys(open.roomKeys), ["owner", "friend", "staff"]);
  assert.deepEqual([open.adminUid, open.supportTag, f.records.get("safetyPlans/owner").adminUid], ["", "PLAN_CONSULT", ""]);
});

test("a person who is removed while a staff member's tickets are handed on does not come back", async () => {
  const f = setup();
  const path = "conversations/open", people = ["owner", "friend", "staff"];
  f.records.set(path, {...f.records.get(path), participantIds: people, roomKeys: {owner: "k", friend: "k", staff: "k"}});
  f.users.get("staff").disabled = true;
  const run = f.db.runTransaction;
  f.db.runTransaction = async (action) => {
    const saved = f.records.get(path);
    if (saved.participantIds.includes("friend")) {
      f.records.set(path, {...saved, participantIds: ["owner", "staff"], roomKeys: {owner: "k", staff: "k"}});
    }
    return run(action);
  };
  await f.sweep();
  assert.deepEqual(f.records.get(path).participantIds, ["owner"]);
  assert.deepEqual(f.records.get(path).roomKeys, {owner: "k"});
});

test("a locked staff member keeps their assignments, is clocked out, and has them again after a restore", async () => {
  const f = setup();
  f.setCaller({uid: "admin", role: "ADMIN"});
  const api = f.load("accountDeletion");
  await api.adminDeleteAccount({auth: {uid: "admin"}, data: {uid: "staff", confirmUsername: "staff_name"}});
  await f.sweep(); await f.sweep();
  assert.equal(f.records.get("conversations/open").staffUid, "staff");
  assert.equal(f.records.get("safetyPlans/owner").staffUid, "staff");
  assert.equal(f.records.get("safetyStaff/staff").available, false);
  assert.ok(f.records.get("safetyStaff/staff").clockedOutAt);
  await api.adminRestoreAccount({auth: {uid: "admin"}, data: {uid: "staff"}});
  await f.sweep();
  assert.deepEqual(f.records.get("conversations/open").participantIds, ["owner", "staff"]);
  assert.equal(f.records.has("endedAccounts/staff"), false);
});

// An admin with an escalation in an open chat, a finished one, a plan and a request, and another admin who is set up.
function escalated(ready = true) {
  const f = setup();
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.users.set("other", {uid: "other", customClaims: {role: "ADMIN"}});
  f.profiles.set("other", {username: "other_name", role: "ADMIN"});
  if (ready) f.records.set("messageDirectory/other_name", {uid: "other", publicKey: "key"});
  f.users.set("locked", {uid: "locked", customClaims: {role: "ADMIN"}});
  f.records.set("accountDirectory/locked_name", {uid: "locked", username: "locked_name", role: "ADMIN"});
  const keys = {owner: "k", staff: "k", locked: "k"};
  const chat = {type: "SUPPORT", ownerUid: "owner", staffUid: "staff", adminUid: "locked", supportTag: "NEEDS_ADMIN",
    participantIds: ["owner", "staff", "locked"], participantUsernames: keys, roomKeys: keys, keyGeneration: 1};
  f.records.set("conversations/open", chat);
  f.records.set("conversations/done", {...chat, closedAt: 1});
  f.records.set("conversations/open/deviceKeys/locked--phone", {uid: "locked"});
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", adminUid: "locked", consultationRequested: true});
  f.records.set("supportRequests/owner", {ownerUid: "owner", adminUid: "locked"});
  const api = f.load("accountDeletion");
  const lock = () => api.adminDeleteAccount({auth: {uid: "admin"}, data: {uid: "locked", confirmUsername: "locked_name"}});
  const restore = () => api.adminRestoreAccount({auth: {uid: "admin"}, data: {uid: "locked"}});
  return {...f, lock, restore, chat};
}

test("a locked admin's open escalations move to another admin at once, and a restore leaves them there", async () => {
  const f = escalated();
  await f.lock();
  const open = f.records.get("conversations/open");
  assert.deepEqual([open.adminUid, open.participantIds, open.keyGeneration], ["other", ["owner", "staff", "other"], 2]);
  assert.deepEqual(open.participantUsernames, {owner: "k", staff: "k", other: "other_name"});
  assert.deepEqual(open.roomKeys, {owner: "k", staff: "k"});
  assert.equal(f.records.has("conversations/open/deviceKeys/locked--phone"), false);
  assert.equal(f.records.get("safetyPlans/owner").adminUid, "other");
  assert.equal(f.records.get("supportRequests/owner").adminUid, "other");
  assert.deepEqual(f.records.get("conversations/done"), {...f.chat, closedAt: 1});
  await f.restore();
  await f.sweep();
  assert.equal(f.users.get("locked").disabled, false);
  assert.equal(f.records.get("conversations/open").adminUid, "other");
});

test("with no other admin set up, the work is held until one is", async () => {
  const f = escalated(false);
  await f.lock();
  await f.sweep();
  assert.deepEqual(f.records.get("conversations/open"), f.chat);
  assert.equal(f.records.get("safetyPlans/owner").adminUid, "locked");
  f.records.set("messageDirectory/other_name", {uid: "other", publicKey: "key"});
  await f.sweep();
  assert.equal(f.records.get("conversations/open").adminUid, "other");
  assert.equal(f.records.get("safetyPlans/owner").adminUid, "other");
});
