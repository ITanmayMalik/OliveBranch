const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const quiet = async (work) => {
  const error = console.error;
  console.error = () => {};
  try { return await work(); } finally { console.error = error; }
};

/** A small Realtime Database, so paths are checked by what is left and not by which calls were made. */
function realtime(values) {
  const get = (path) => {
    if (values.has(path)) return values.get(path);
    const children = [...values].filter(([key]) => key.startsWith(`${path}/`));
    return children.length ? Object.fromEntries(children.map(([key, value]) => [key.slice(path.length + 1), value])) : null;
  };
  const set = (path, value) => {
    for (const key of [...values.keys()]) if (key === path || key.startsWith(`${path}/`)) values.delete(key);
    if (value !== null) values.set(path, value);
  };
  const ref = (path = "") => ({
    child: (name) => ref(path ? `${path}/${name}` : name),
    get: async () => ({val: () => get(path), exists: () => get(path) !== null}),
    set: async (value) => set(path, value),
    update: async (change) => { for (const [key, value] of Object.entries(change)) set(path ? `${path}/${key}` : key, value); },
  });
  return {ref};
}

function setup(role = "USER") {
  const f = fixture(), places = new Map(), stored = new Set(), removedObjects = [];
  const services = f.services["./firebaseAdminClient"];
  services.database = realtime(places);
  services.bucket = {
    deleteFiles: async ({prefix}) => { for (const name of [...stored]) if (name.startsWith(prefix)) stored.delete(name); },
    getFiles: async ({prefix}) => [[...stored].filter((name) => name.startsWith(prefix))
      .map((name) => ({name, delete: async () => { stored.delete(name); }}))],
    file: (name) => ({delete: async () => { stored.delete(name); }}),
  };
  // The real lookup returns a new record each time.
  services.auth.getUser = async (uid) => {
    if (!f.users.has(uid)) throw Object.assign(new Error("No user"), {code: "auth/user-not-found"});
    return {...f.users.get(uid)};
  };
  f.services["./accountStorage"].requireAdmin = async (request) => ({caller: await services.auth.getUser(request.auth.uid)});
  f.users.set("admin", {uid: "admin", customClaims: {role: "ADMIN"}});
  f.users.set("friend", {uid: "friend", customClaims: {role: "USER"}});
  f.users.set("target", {uid: "target", displayName: "somebody_else", customClaims: {role}});
  f.records.set("accountDirectory/target_name", {uid: "target", username: "target_name", role});
  const store = f.load("mediaTickets").objectStore;
  store.remove = async (key) => { removedObjects.push(key); };
  store.abort = async (key) => { removedObjects.push(`abort ${key}`); };
  const api = f.load("accountDeletion");
  const request = (data = {}, by = "admin") => quiet(() => api.adminDeleteAccount({
    auth: {uid: by}, data: {uid: "target", confirmUsername: "target_name", ...data},
  }));
  const restore = (by = "admin") => quiet(() => api.adminRestoreAccount({auth: {uid: by}, data: {uid: "target"}}));
  const sweep = () => quiet(() => api._test.eraseDueAccounts());
  // Requests the deletion and then erases without the wait, for the tests of the erasure itself.
  const remove = async (data = {}, by = "admin") => {
    const result = await request(data, by);
    if (!result.scheduled) return result;
    const key = `accountDeletions/${data.uid || "target"}`;
    f.records.set(key, {...f.records.get(key), erasing: true});
    return request(data, by);
  };
  const add = (rows) => { for (const [key, value] of Object.entries(rows)) f.records.set(key, value); };
  return {...f, services, places, stored, removedObjects, api, remove, request, restore, sweep, add};
}

test("the server checks the typed username, and refuses an older app that does not send one", async () => {
  const f = setup();
  await assert.rejects(f.remove({confirmUsername: undefined}), (error) =>
    error.code === "failed-precondition" && error.details.reason === "update_required" && /Update/.test(error.message));
  // The display name can be edited by the account itself, so it confirms nothing.
  for (const typed of ["", "somebody_else", "target_nam"]) {
    await assert.rejects(f.remove({confirmUsername: typed}), {details: {reason: "username_mismatch"}});
  }
  assert.equal(f.users.has("target"), true);
  assert.deepEqual(await f.remove({confirmUsername: " @Target_Name "}), {deleted: true, uid: "target"});
});

test("an edited profile or display name can neither delete another account's rows nor protect this one", async () => {
  const f = setup("STAFF");
  f.users.get("target").displayName = "olive_admin";
  f.profiles.set("target", {username: "victim_name", email: "victim@example.com"});
  f.add({
    "accountDirectory/victim_name": {uid: "friend", username: "victim_name"},
    "messageDirectory/victim_name": {uid: "friend"}, "messageDirectory/victim_name/devices/key": {uid: "friend"},
    "messageDirectory/target_name": {uid: "target"}, "messageDirectory/target_name/devices/key": {uid: "target"},
    "organizationLoginAliases/victim": {uid: "friend"}, "organizationLoginAliases/own": {uid: "target"},
  });
  await f.remove();
  for (const key of ["accountDirectory/victim_name", "messageDirectory/victim_name", "messageDirectory/victim_name/devices/key",
    "organizationLoginAliases/victim"]) assert.equal(f.records.has(key), true, key);
  for (const key of ["accountDirectory/target_name", "messageDirectory/target_name", "messageDirectory/target_name/devices/key",
    "organizationLoginAliases/own"]) assert.equal(f.records.has(key), false, key);
});

test("a protected directory name is refused whatever the display name says", async () => {
  const f = setup("ADMIN");
  f.records.delete("accountDirectory/target_name");
  f.records.set("accountDirectory/olive_admin", {uid: "target", username: "olive_admin", role: "ADMIN"});
  await assert.rejects(f.remove({confirmUsername: "olive_admin"}), {code: "permission-denied"});
});

test("two admins deleting each other at the same moment leave one of them", async () => {
  const f = setup("ADMIN");
  f.records.set("accountDirectory/admin_name", {uid: "admin", username: "admin_name", role: "ADMIN"});
  const results = await Promise.allSettled([
    f.remove(), f.remove({uid: "admin", confirmUsername: "admin_name"}, "target"),
  ]);
  const left = ["admin", "target"].filter((uid) => f.users.has(uid) && !f.users.get(uid).disabled);
  assert.equal(left.length, 1);
  assert.equal(results.filter((result) => result.status === "fulfilled").length, 1);
  assert.equal(f.records.has("systemLocks/adminRemoval"), false);
});

test("a disabled admin does not count, and a crashed removal blocks others only until its lock ends", async () => {
  const f = setup("ADMIN");
  f.users.get("admin").disabled = true;
  await assert.rejects(f.remove(), {details: {reason: "last_admin"}});
  assert.equal(f.users.get("target").disabled, undefined);
  f.users.get("admin").disabled = false;
  f.records.set("systemLocks/adminRemoval", {token: "crashed", expiresAt: Date.now() + 60_000});
  await assert.rejects(f.remove(), {details: {reason: "admin_busy"}});
  f.records.set("systemLocks/adminRemoval", {token: "crashed", expiresAt: Date.now() - 1});
  assert.equal((await f.remove()).deleted, true);
});

test("resolved emergencies, their files and their history are deleted", async () => {
  const f = setup();
  f.add({
    "emergencyReports/old": {ownerUid: "target", resolvedAt: 1, mediaId: "sos"}, "emergencyReports/other": {ownerUid: "friend"},
    "emergencyResponses/old": {ownerUid: "target", open: false}, "emergencyResponses/old/events/one": {uid: "admin"},
    "emergencyPushes/old": {}, "emergencyUploads/job": {ownerUid: "target", emergencyId: "old"},
    "mediaUploads/job": {ownerUid: "target", status: "complete", objectKey: "users/target/media/sos"},
    "files/sos": {owner_id: "target", object_key: "users/target/media/sos", emergency_id: "old", allowed_users: ["target", "admin"]},
  });
  await f.remove();
  assert.deepEqual([...f.records.keys()].filter((key) => /^(emergency|media|files)/.test(key)), ["emergencyReports/other"]);
  assert.deepEqual(f.removedObjects, ["users/target/media/sos"]);
});

test("an open emergency blocks the deletion before anything is removed", async () => {
  const f = setup();
  f.add({"emergencyReports/open": {ownerUid: "target"}, "emergencyResponses/open": {ownerUid: "target", open: true}, "safetyPlans/target": {}});
  const before = JSON.stringify([...f.records]);
  await assert.rejects(f.remove(), {details: {reason: "open_emergency"}});
  assert.equal(JSON.stringify([...f.records]), before);
  assert.equal(f.places.get("openEmergencies/target"), true);
});

test("an SOS that starts during the deletion stops it, keeps its alarm and gets its location mark back", async () => {
  const f = setup();
  const update = f.services.database.ref().update;
  const ref = f.services.database.ref;
  let started = false;
  f.services.database.ref = (path) => path ? ref(path) : {...ref(), update: async (change) => {
    if (!started && "openEmergencies/target" in change) {
      started = true;
      f.add({"emergencyReports/new": {ownerUid: "target"}, "emergencyResponses/new": {ownerUid: "target", open: true}});
    }
    return update(change);
  }};
  await assert.rejects(f.remove(), {details: {reason: "open_emergency"}});
  assert.equal(f.users.has("target"), true);
  assert.equal(f.records.has("emergencyReports/new"), true);
  assert.equal(f.records.get("emergencyResponses/new").open, true);
  assert.equal(f.places.get("openEmergencies/target"), true);
  f.records.get("emergencyReports/new").resolvedAt = 1;
  assert.equal((await f.remove()).deleted, true);
  assert.equal(f.records.has("emergencyReports/new"), false);
});

test("files go with the account, except those shared in a chat that somebody else is still in", async () => {
  const f = setup();
  const file = (id, readers) => ({owner_id: "target", object_key: `users/target/media/${id}`, allowed_users: ["target", ...readers],
    wrapped_keys: Object.fromEntries(["target", ...readers].map((uid) => [uid, "k"])),
    device_wrapped_keys: Object.fromEntries(readers.map((uid) => [`${uid}--phone`, "k"]))});
  f.add({
    "conversations/friend--target": {participantIds: ["friend", "target"]},
    "conversations/support-target": {type: "SUPPORT", ownerUid: "target", participantIds: ["target", "staff"]},
    "files/private": file("private", []), "files/chat": file("chat", ["friend", "staff"]),
    "files/ticket": file("ticket", ["staff"]), "files/plan": file("plan", ["friend"]),
    "safetyPlanMediaGrants/target/files/plan": {readers: ["friend"], independentReaders: []},
    "mediaUploads/unfinished": {ownerUid: "target", status: "pending", uploadId: "u", objectKey: "users/target/media/unfinished"},
    "files/legacy": {owner_id: "target", storage_path: "users/target/media/legacy", allowed_users: ["target"]},
    "files/theirs": {owner_id: "friend", object_key: "users/friend/media/theirs", allowed_users: ["friend", "target"], wrapped_keys: {friend: "k", target: "k"}},
  });
  f.stored.add("users/target/media/legacy").add("users/target/media/no-record").add("users/friend/media/x").add("accounts/target/profile.json");
  await f.remove();
  assert.deepEqual([...f.records.keys()].filter((key) => /^(files|media|safetyPlanMedia)/.test(key)).sort(), ["files/chat", "files/theirs"]);
  assert.deepEqual(f.records.get("files/chat").allowed_users, ["target", "friend"]);
  assert.deepEqual(f.records.get("files/chat").device_wrapped_keys, {"friend--phone": "k"});
  assert.deepEqual(f.records.get("files/theirs").allowed_users, ["friend"]);
  assert.deepEqual(f.records.get("files/theirs").wrapped_keys, {friend: "k"});
  assert.deepEqual([...f.stored], ["users/friend/media/x"]);
  assert.deepEqual([...f.removedObjects].sort(), ["abort users/target/media/unfinished", "users/target/media/plan", "users/target/media/private",
    "users/target/media/ticket", "users/target/media/unfinished"]);
});

test("a failure half way is reported, keeps the account in the list, and the next run finishes", async () => {
  const f = setup();
  f.add({
    "friendships/friend--target": {participantIds: ["friend", "target"]},
    "conversations/group": {type: "GROUP", ownerUid: "friend", participantIds: ["friend", "target"]},
    "files/chat": {owner_id: "target", object_key: "k", allowed_users: ["target", "friend"], wrapped_keys: {target: "k", friend: "k"}},
    "sharedLocations/friend/recipients/target": {},
  });
  f.places.set("liveLocationAlways/friend/target", {active: true}).set("liveLocations/friend/authorized/target", true);
  const {auth} = f.services, deleteUser = auth.deleteUser;
  auth.deleteUser = async () => { throw Object.assign(new Error("down"), {code: "auth/internal-error"}); };
  await assert.rejects(f.remove(), {code: "unavailable", details: {reason: "incomplete"}});
  assert.equal(f.records.has("accountDirectory/target_name"), true);
  auth.deleteUser = deleteUser;
  // The sign-in is gone but its rows are not: the account can still be deleted again.
  f.services.bucket.deleteFiles = async () => { throw new Error("down"); };
  await assert.rejects(f.remove(), {details: {reason: "incomplete"}});
  assert.equal(f.users.has("target"), false);
  f.services.bucket.deleteFiles = async () => {};
  assert.equal((await f.remove()).deleted, true);
  assert.equal(f.records.has("accountDirectory/target_name"), false);
  // The group no longer names the account, so only the saved list says that its files are still in use.
  assert.equal(f.records.has("files/chat"), true);
  assert.equal(f.records.has("sharedLocations/friend/recipients/target"), false);
  assert.deepEqual([...f.places.keys()], []);
  await assert.rejects(f.remove(), {code: "not-found"});
});

test("a leftover of any kind stops the success message", async () => {
  const f = setup();
  const recursiveDelete = f.db.recursiveDelete;
  f.db.recursiveDelete = async (reference) => {
    if (reference.path === "notificationTokens/target") throw new Error("down");
    return recursiveDelete(reference);
  };
  await assert.rejects(f.remove(), {details: {reason: "incomplete"}});
  assert.equal(f.users.has("target"), true);
});

test("places, push addresses and calls are deleted, and again once an old session can no longer write", async () => {
  const f = setup();
  f.places.set("users/target/fcmTokens/phone", "token").set("callIdsByUser/target/one", 1).set("callIdsByUser/target/two", 1)
    .set("callIdsByUser/friend/two", 1).set("calls/one", {callerId: "target", participants: {gone: {}}})
    .set("calls/two", {callerId: "friend", participants: {target: {}}});
  f.add({"users/target/fitness/day": {}, "webEntryLinks/target": {}, "syncInvalidations/target": {}, "accountSync/target": {},
    "safetyPlans/friend": {safeContactUids: ["target", "x"], safeContactNames: {target: "T", x: "X"}, supportSafeContactUid: "target"}});
  await f.remove();
  assert.deepEqual([...f.places.keys()].sort(), ["callIdsByUser/friend/two", "calls/two"]);
  assert.deepEqual(f.records.get("safetyPlans/friend"), {safeContactUids: ["x"], safeContactNames: {x: "X"}, supportSafeContactUid: ""});
  assert.deepEqual([...f.records.keys()].filter((key) => key.includes("target")).sort(), ["accountDeletions/target", "accountLoginDevices/target"]);

  // A phone that kept sharing with its old token.
  f.places.set("liveLocations/target", {active: true}).set("liveLocationAlways/target/friend", {active: true});
  await f.api.accountDeletionSweep();
  assert.equal(f.places.has("liveLocations/target"), true);
  f.api._test.setNow(() => Date.now() + f.api._test.LATE_WRITES);
  f.records.set("emergencyReports/late", {ownerUid: "target"});
  await f.api.accountDeletionSweep();
  assert.equal(f.records.has("emergencyReports/late"), true);
  f.records.get("emergencyReports/late").resolvedAt = 1;
  await f.api.accountDeletionSweep();
  assert.deepEqual([...f.places.keys()].sort(), ["callIdsByUser/friend/two", "calls/two"]);
  assert.deepEqual([...f.records.keys()].filter((key) => /target|late/.test(key)), []);
});

test("an entry shared with the deleted account stays valid for the rules", async () => {
  const f = setup();
  f.add({"privateEntries/one": {ownerUid: "friend", allowedUsers: ["friend", "target"], wrappedKeys: {friend: "a", target: "b"},
    accountWrappedKeys: {friend: {}, target: {}}, deviceWrappedKeys: {"friend--p": "a", "target--p": "b"}}});
  await f.remove();
  const {updatedAt, ...entry} = f.records.get("privateEntries/one");
  assert.deepEqual(entry, {ownerUid: "friend", allowedUsers: ["friend"], wrappedKeys: {friend: "a"},
    accountWrappedKeys: {friend: {}}, deviceWrappedKeys: {"friend--p": "a"}});
});

test("a file shared with the deleted account loses every access field of that account and stays with its owner", async () => {
  const f = setup();
  f.add({"files/shared": {owner_id: "friend", object_key: "users/friend/media/shared", allowed_users: ["friend", "target"],
    wrapped_keys: {friend: "a", target: "b"}, account_wrapped_keys: {friend: {}, target: {}},
    device_wrapped_keys: {"friend--p": "a", "target--p": "b", "target--q": "c"}}});
  await f.remove();
  assert.deepEqual(f.records.get("files/shared"), {owner_id: "friend", object_key: "users/friend/media/shared",
    allowed_users: ["friend"], wrapped_keys: {friend: "a"}, account_wrapped_keys: {friend: {}},
    device_wrapped_keys: {"friend--p": "a"}});
});


test("retired coaching account records are erased without an external billing client", async () => {
  const f = setup();
  f.records.set("fitnessAiBilling/target", {customerId: "retired-fixture"});
  f.records.set("fitnessAiLimits/user-target", {count: 2});
  await f.remove();
  assert.equal(f.records.has("fitnessAiBilling/target"), false);
  assert.equal(f.records.has("fitnessAiLimits/user-target"), false);
});

test("a deletion locks the account at once and erases it only after 7 days", async () => {
  const f = setup();
  let now = 1000;
  f.api._test.setNow(() => now);
  const eraseAt = 1000 + f.api._test.DELETE_DELAY;
  assert.deepEqual(await f.request(), {deleted: false, scheduled: true, uid: "target", eraseAt});
  assert.equal(f.users.get("target").disabled, true);
  now = eraseAt - 1;
  // Asking again never moves the date.
  assert.equal((await f.request()).eraseAt, eraseAt);
  await f.sweep();
  assert.equal(f.records.has("accountDirectory/target_name"), true);
  now = eraseAt;
  await f.sweep();
  assert.equal(f.users.has("target"), false);
  assert.equal(f.records.has("accountDirectory/target_name"), false);
});

test("losing the sign-in cannot skip the waiting period or start an immediate erasure", async () => {
  const f = setup();
  const user = f.users.get("target");
  f.users.delete("target");
  await assert.rejects(f.request(), {code: "failed-precondition"});
  f.users.set("target", user);
  const scheduled = await f.request();
  f.users.delete("target");
  assert.deepEqual(await f.request(), scheduled);
  assert.equal(f.records.has("accountDirectory/target_name"), true);
  assert.equal(f.records.get("accountDeletions/target").startedAt, undefined);
});

test("a restored account is unlocked and never erased", async () => {
  const f = setup("STAFF");
  await f.request();
  assert.deepEqual(await f.restore(), {restored: true, uid: "target"});
  assert.equal(f.users.get("target").disabled, false);
  assert.equal(f.records.has("accountDeletions/target"), false);
  assert.equal(f.records.has("endedAccounts/target"), false);
  f.api._test.setNow(() => Date.now() + 2 * f.api._test.DELETE_DELAY);
  await f.sweep();
  assert.equal(f.users.has("target"), true);
  await assert.rejects(f.restore(), {details: {reason: "not_restorable"}});
});

test("an emergency that is open when the wait ends keeps the account, which can still be restored", async () => {
  const f = setup();
  await f.request();
  f.add({"emergencyReports/late": {ownerUid: "target"}});
  f.api._test.setNow(() => Date.now() + 2 * f.api._test.DELETE_DELAY);
  await f.sweep();
  assert.equal(f.users.has("target"), true);
  assert.equal(f.records.has("accountDirectory/target_name"), true);
  await f.restore();
  assert.equal(f.users.get("target").disabled, false);
});

test("locking a User keeps their sign-in, so a phone that was offline keeps its data after a restore", async () => {
  const f = setup();
  await f.request();
  assert.deepEqual(f.revoked, []);
  const staff = setup("STAFF");
  await staff.request();
  assert.deepEqual(staff.revoked, ["target"]);
});

test("a phone learns whether its account can come back", async () => {
  const f = setup();
  const state = () => f.api.accountLockState({data: {uid: "target"}});
  assert.deepEqual(await state(), {state: "active"});
  await f.request();
  assert.deepEqual(await state(), {state: "locked"});
  f.api._test.setNow(() => Date.now() + 2 * f.api._test.DELETE_DELAY);
  await f.sweep();
  assert.deepEqual(await state(), {state: "erased"});
  f.users.set("target", {uid: "target", disabled: true});
  f.records.delete("accountDeletions/target");
  assert.deepEqual(await state(), {state: "disabled"});
});

for (const [name, change] of [
  ["became protected", (f) => { f.users.get("target").customClaims.protected = true; }],
  ["was enabled again outside the app", (f) => { f.users.get("target").disabled = false; }],
]) {
  test(`an account that ${name} during the wait is unlocked and not erased`, async () => {
    const f = setup();
    await f.request();
    change(f);
    f.api._test.setNow(() => Date.now() + 2 * f.api._test.DELETE_DELAY);
    await f.sweep();
    assert.equal(f.users.get("target").disabled, false);
    assert.equal(f.records.has("accountDirectory/target_name"), true);
    assert.equal(f.records.has("accountDeletions/target"), false);
  });
}

test("a restore that fails can be repeated, and the account is not erased for a day", async () => {
  const f = setup();
  await f.request();
  let now = Date.now() + 2 * f.api._test.DELETE_DELAY;
  f.api._test.setNow(() => now);
  const auth = f.services.auth, update = auth.updateUser;
  auth.updateUser = async () => { throw new Error("offline"); };
  await assert.rejects(f.restore(), /offline/);
  auth.updateUser = update;
  assert.equal(f.records.get("accountDeletions/target").restoring, false);
  await f.sweep();
  assert.equal(f.users.has("target"), true);
  assert.deepEqual(await f.restore(), {restored: true, uid: "target"});
});

test("accounts that have to wait do not block the ones behind them", async () => {
  const f = setup();
  await f.request();
  for (let index = 0; index < 20; index++) {
    f.add({[`accountDeletions/held${index}`]: {eraseAt: 1, restoring: true, usernames: [], role: "USER"}});
  }
  f.api._test.setNow(() => Date.now() + 2 * f.api._test.DELETE_DELAY);
  await f.sweep();
  await f.sweep();
  assert.equal(f.users.has("target"), false);
});
