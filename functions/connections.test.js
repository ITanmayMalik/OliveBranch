// Tests that removing or blocking someone ends every shared thing both ways, can be repeated after a failure, and
// never touches anyone else.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const NOW = 1_800_000_000_000;
const HOUR = 3_600_000;
const PAIR = "ann--bob";
const user = (uid, role) => [uid, {uid, displayName: uid, email: `${uid}@users.olive.invalid`, customClaims: {role}}];

/** The few Realtime Database calls that are used, held in memory. */
function realtime(data) {
  const steps = path => path.split("/").filter(Boolean);
  const get = path => steps(path).reduce((value, key) => value?.[key], data) ?? null;
  const set = (path, value) => {
    const keys = steps(path), last = keys.pop();
    let node = data;
    for (const key of keys) {
      if (node[key] === undefined && value === null) return;
      node = node[key] ??= {};
    }
    if (value === null) delete node[last]; else node[last] = value;
    // An empty node does not exist.
    if (value === null && keys.length && !Object.keys(node).length) set(keys.join("/"), null);
  };
  const hooks = {update: () => {}};
  return {hooks, ref: (path = "") => ({
    get: async () => ({val: () => structuredClone(get(path))}),
    update: async changes => {
      hooks.update(changes);
      for (const [key, value] of Object.entries(changes)) set(`${path}/${key}`, value);
    },
    remove: async () => set(path, null),
    transaction: async action => {
      // The real client first asks with a local value it does not have.
      action(null);
      const next = action(structuredClone(get(path)));
      if (next !== undefined) set(path, next);
      return {committed: next !== undefined};
    },
  })};
}

function setup({databaseData = {}} = {}) {
  const f = fixture({_params: {}});
  const sent = [], metadata = [], hooks = {push: () => true};
  const database = realtime(databaseData);
  Object.assign(f.services["./firebaseAdminClient"], {
    database, bucket: {file: path => ({setMetadata: async value => { metadata.push([path, value]); }})},
    messaging: {sendEachForMulticast: async message => {
      sent.push(message);
      return {responses: message.tokens.map(() => ({success: hooks.push()}))};
    }},
  });
  f.users.set(...user("ann", "USER")); f.users.set(...user("bob", "SAFE_CONTACT"));
  f.users.set(...user("cat", "USER")); f.users.set(...user("sam", "STAFF"));
  const names = {ann: "ann_a", bob: "bob_b"};
  const chat = (participantIds, extra) => ({participantIds, participantUsernames:
    Object.fromEntries(participantIds.map(uid => [uid, names[uid] || uid])), lastMessageId: "m1", roomKeys:
    Object.fromEntries(participantIds.map(uid => [uid, "k"])), ...extra});
  for (const [path, value] of Object.entries({
    [`friendships/${PAIR}`]: {participantIds: ["ann", "bob"], participantUsernames: names},
    [`friendLists/ann/friends/${PAIR}`]: {friendUid: "bob", friendUsername: "bob_b"},
    [`friendLists/bob/friends/${PAIR}`]: {friendUid: "ann", friendUsername: "ann_a"},
    "friendships/ann--cat": {participantIds: ["ann", "cat"], participantUsernames: {ann: "ann_a", cat: "cat"}},
    "friendLists/ann/friends/ann--cat": {friendUid: "cat", friendUsername: "cat"},
    [`conversations/${PAIR}`]: chat(["ann", "bob"], {type: "DIRECT"}),
    "conversations/ann--cat": chat(["ann", "cat"], {type: "DIRECT"}),
    "conversations/group": chat(["ann", "bob", "cat"], {type: "GROUP", ownerUid: "cat"}),
    "accountDirectory/ann_a": {uid: "ann", username: "ann_a"}, "accountDirectory/bob_b": {uid: "bob", username: "bob_b"},
    "accountDirectory/cat": {uid: "cat", username: "cat"},
  })) f.records.set(path, value);
  const api = f.load("connections");
  api._test.setNow(() => NOW);
  f.load("checkIns")._test.setNow(() => NOW);
  const as = (uid, role = "USER") => f.setCaller({uid, role, name: uid});
  as("ann");
  const call = (name, uid = "bob", by = "ann") => api[name]({auth: {uid: by, token: {}}, data: {uid}});
  return {...f, api, call, as, sent, metadata, hooks, database, rtdb: databaseData};
}

test("removing ends location, the connection, the chat and access both ways, and nothing of anyone else", async () => {
  const live = {ciphertext: "x", updatedAt: NOW, active: true, expiresAt: NOW + HOUR};
  const f = setup({databaseData: {
    liveLocations: {ann: {...live, authorized: {bob: true, cat: true}}, bob: {...live, authorized: {ann: true}}},
    liveLocationTrails: {ann: {1: {}}, bob: {1: {}}},
    liveLocationAlways: {ann: {bob: {shareId: "a"}, cat: {shareId: "c"}}, bob: {ann: {shareId: "b"}}},
    adminLiveLocations: {ann: {active: true}}, openEmergencies: {ann: true},
  }});
  const add = (path, value) => f.records.set(path, value);
  add("safetyPlans/ann", {safeContactUids: ["bob", "cat"], safeContactNames: {bob: "B", cat: "C"}, supportSafeContactUid: "bob"});
  add("friendRequests/bob--ann", {senderUid: "bob"});
  add("messagingPeerAccess/bob/peers/ann", {conversationId: PAIR});
  add("liveLocationShares/ann/recipients/bob", {}); add("liveLocationShares/ann/recipients/cat", {});
  add("sharedLocations/bob/recipients/ann", {});
  add("liveLocationSessions/ann", {recipientUids: ["bob", "cat"]}); add("liveLocationSessions/bob", {recipientUids: ["ann"]});
  add("friendInviteOwners/ann", {code: "Abc234", codeHash: "hash", claimedBy: "", revokedAt: 0});
  add("privateEntries/n1", {ownerUid: "ann", allowedUsers: ["ann", "bob", "cat"], wrappedKeys: {ann: 1, bob: 1, cat: 1},
    deviceWrappedKeys: {"bob--d": 1, "ann--d": 1}, accountWrappedKeys: {ann: 1, bob: 1}});
  add("privateEntries/n2", {ownerUid: "bob", allowedUsers: ["ann", "bob"], wrappedKeys: {ann: 1, bob: 1}});
  add("privateEntries/n3", {ownerUid: "cat", allowedUsers: ["ann", "bob", "cat"], wrappedKeys: {ann: 1, bob: 1, cat: 1}});
  add("files/f1", {owner_id: "ann", object_key: "o", allowed_users: ["ann", "bob"], wrapped_keys: {ann: 1, bob: 1},
    device_wrapped_keys: {"ann--d": 1, "bob--d": 1}, account_wrapped_keys: {ann: 1, bob: 1}});
  add("safetyPlanMediaGrants/ann/files/f1", {readers: ["bob"], independentReaders: ["bob", "cat"]});
  add("files/f2", {owner_id: "bob", storage_path: "users/bob/media/f2", allowed_users: ["ann", "bob"]});
  add("conversations/support-ann", {type: "SUPPORT", ownerUid: "ann", staffUid: "sam", participantIds: ["ann", "sam", "bob"],
    participantUsernames: {ann: "ann_a", sam: "sam", bob: "bob_b"}, roomKeys: {ann: 1, sam: 1, bob: 1}});
  add("conversations/support-ann/deviceKeys/bob--d", {uid: "bob"});
  add("conversations/support-cat", {type: "SUPPORT", ownerUid: "cat", staffUid: "sam", participantIds: ["ann", "cat", "sam", "bob"]});
  const other = structuredClone(f.records.get("conversations/support-cat"));

  const result = await f.call("connectionRemove");
  assert.deepEqual(result, {done: true, groups: [{conversationId: "group", names: ["bob_b", "cat"]}], checkIn: ""});

  const get = path => f.records.get(path);
  for (const path of [`friendships/${PAIR}`, `friendLists/ann/friends/${PAIR}`, `friendLists/bob/friends/${PAIR}`,
    "friendRequests/bob--ann", "messagingPeerAccess/bob/peers/ann", "liveLocationShares/ann/recipients/bob",
    "sharedLocations/bob/recipients/ann", "liveLocationSessions/bob", "conversations/support-ann/deviceKeys/bob--d",
    "connectionCleanups/ann--bob"]) assert.equal(f.records.has(path), false, path);
  assert.ok(get(`conversations/${PAIR}`).closedAt);
  assert.deepEqual(get(`conversations/${PAIR}`).roomKeys, {ann: "k", bob: "k"});
  assert.deepEqual(get("safetyPlans/ann").safeContactUids, ["cat"]);
  assert.deepEqual(get("safetyPlans/ann").safeContactNames, {cat: "C"});
  assert.equal(get("safetyPlans/ann").supportSafeContactUid, "");
  assert.equal(get("friendInviteOwners/ann").codeHash, "");
  assert.deepEqual(get("liveLocationSessions/ann").recipientUids, ["cat"]);
  assert.deepEqual(get("privateEntries/n1").allowedUsers, ["ann", "cat"]);
  assert.deepEqual(get("privateEntries/n1").wrappedKeys, {ann: 1, cat: 1});
  assert.deepEqual(get("privateEntries/n1").deviceWrappedKeys, {"ann--d": 1});
  assert.deepEqual(get("privateEntries/n1").accountWrappedKeys, {ann: 1});
  assert.deepEqual(get("privateEntries/n2").allowedUsers, ["bob"]);
  assert.deepEqual(get("files/f1").allowed_users, ["ann"]);
  assert.deepEqual(get("files/f1").wrapped_keys, {ann: 1});
  assert.deepEqual(get("files/f1").device_wrapped_keys, {"ann--d": 1});
  assert.deepEqual(get("safetyPlanMediaGrants/ann/files/f1"), {readers: [], independentReaders: ["cat"]});
  assert.deepEqual(get("files/f2").allowed_users, ["bob"]);
  assert.deepEqual(f.metadata, [["users/bob/media/f2", {metadata: {access_ann: null}}]]);
  assert.deepEqual(get("conversations/support-ann").participantIds, ["ann", "sam"]);
  assert.deepEqual(get("conversations/support-ann").roomKeys, {ann: 1, sam: 1});

  // Everyone else, and an SOS, keep what they had.
  assert.ok(f.records.has("friendships/ann--cat"));
  assert.equal(get("conversations/ann--cat").closedAt, undefined);
  assert.equal(get("conversations/group").participantIds.length, 3);
  assert.deepEqual(get("conversations/support-cat"), other);
  assert.equal(get("privateEntries/n3").allowedUsers.length, 3);
  assert.ok(f.records.has("liveLocationShares/ann/recipients/cat"));
  assert.deepEqual(f.rtdb.liveLocations, {ann: {...live, authorized: {cat: true}}});
  assert.deepEqual(f.rtdb.liveLocationTrails, {ann: {1: {}}});
  assert.deepEqual(f.rtdb.liveLocationAlways, {ann: {cat: {shareId: "c"}}});
  assert.deepEqual([f.rtdb.adminLiveLocations, f.rtdb.openEmergencies], [{ann: {active: true}}, {ann: true}]);
  assert.equal(f.rtdb.endedConnections.ann.bob.expiresAt, NOW + HOUR);
  assert.equal(f.rtdb.endedConnections.bob.ann.expiresAt, NOW + HOUR);
  assert.deepEqual(f.sent, []);
  // A second request changes nothing and gives the same answer.
  assert.deepEqual(await f.call("connectionRemove"), result);
});

test("a failed step is reported as not finished, location is already closed, and the scheduled run finishes it", async () => {
  const f = setup({databaseData: {liveLocationAlways: {ann: {bob: {shareId: "a"}}}}});
  f.records.set("files/f2", {owner_id: "ann", storage_path: "p", allowed_users: ["ann", "bob"]});
  const admin = f.services["./firebaseAdminClient"], working = admin.bucket;
  admin.bucket = {file: () => ({setMetadata: async () => { throw Object.assign(new Error("ann bob"), {code: 503}); }})};
  const original = console.error, logs = [];
  console.error = line => logs.push(line);
  try {
    await assert.rejects(f.call("connectionBlock"), error => error.details.reason === "not_finished");
    assert.equal(f.rtdb.liveLocationAlways, undefined);
    assert.equal(f.records.has(`friendships/${PAIR}`), false);
    // The block counts from the first moment.
    assert.equal(f.records.get("connectionBlocks/ann/people/bob").username, "bob_b");
    assert.deepEqual(await f.api._test.sweep(), {handled: 0, failed: 0});
    f.api._test.setNow(() => NOW + 3 * 60_000);
    assert.deepEqual(await f.api._test.sweep(), {handled: 0, failed: 1});
  } finally { console.error = original; }
  assert.ok(logs.every(line => !line.includes("ann")), "logs name nobody");
  admin.bucket = working;
  assert.deepEqual(await f.api._test.sweep(), {handled: 1, failed: 0});
  assert.deepEqual(f.records.get("files/f2").allowed_users, ["ann"]);
  assert.equal(f.records.has("connectionCleanups/ann--bob"), false);
});

test("if location cannot be closed, nothing after it runs and the request is not finished", async () => {
  const f = setup();
  f.database.hooks.update = () => { throw new Error("down"); };
  const original = console.error; console.error = () => {};
  try { await assert.rejects(f.call("connectionRemove"), error => error.details.reason === "not_finished"); }
  finally { console.error = original; }
  assert.ok(f.records.has(`friendships/${PAIR}`));
  assert.ok(f.records.has("connectionCleanups/ann--bob"));
});

const timer = (ownerUid, recipients) => ({
  id: "t", ownerUid, state: "ACTIVE", startedAt: NOW - HOUR, dueAt: NOW + HOUR, nextAt: NOW + HOUR, recipientUids: recipients,
  messages: recipients.map(uid => ({uid, conversationId: `ann--${uid}`, alert: "locked", place: ""})),
});

test("a timer with nobody left is ended, and its owner is told without a name or a reason", async () => {
  const f = setup();
  f.records.set("checkIns/ann", timer("ann", ["bob"]));
  f.records.set("notificationTokens/ann/devices/d", {token: "phone"});
  f.records.set("notificationTokens/bob/devices/d", {token: "other"});
  const result = await f.call("connectionRemove");
  assert.equal(result.checkIn, "nobody");
  const saved = f.records.get("checkIns/ann");
  assert.equal(saved.state, "CANCELLED"); assert.equal(saved.nobodyLeft, true);
  assert.equal(saved.messages, undefined); assert.equal(saved.nextAt, undefined);
  assert.deepEqual(f.sent.map(row => [row.tokens, row.data]), [[["phone"], {type: "check_in_nobody", checkInId: "t", recipientId: "ann"}]]);
  // The answer stays the same when the first one was lost on the way.
  assert.equal((await f.call("connectionRemove")).checkIn, "nobody");
});

test("the notice that nobody will be alerted is sent again when the push service refused it", async () => {
  const f = setup();
  f.records.set("checkIns/ann", timer("ann", ["bob"]));
  f.records.set("notificationTokens/ann/devices/d", {token: "phone"});
  f.hooks.push = () => false;
  await f.call("connectionRemove");
  assert.equal(f.records.get("connectionCleanups/ann--bob").pushTries, 1);
});

test("a timer keeps running for the people who are left and names who was not alerted at the end", async () => {
  const f = setup();
  f.records.set("checkIns/ann", timer("ann", ["bob", "cat"]));
  f.records.set("notificationTokens/cat/devices/d", {token: "phone"});
  assert.equal((await f.call("connectionRemove")).checkIn, "fewer");
  assert.deepEqual(f.records.get("checkIns/ann").recipientUids, ["cat"]);
  assert.deepEqual(f.records.get("checkIns/ann").messages.map(row => row.uid), ["cat"]);
  f.load("checkIns")._test.setNow(() => NOW + 2 * HOUR);
  await f.load("checkIns")._test.sweep();
  assert.deepEqual(f.records.get("checkIns/ann").sentTo, ["cat"]);
  assert.deepEqual(f.records.get("checkIns/ann").missed, ["bob"]);
  assert.equal([...f.records.keys()].some(key => key.startsWith(`conversations/${PAIR}/messages/`)), false);
});

test("a timer of the person who was removed cannot fail in silence either", async () => {
  const f = setup();
  f.users.set(...user("bob", "USER"));
  f.records.set("checkIns/bob", timer("bob", ["ann"]));
  f.records.set("notificationTokens/bob/devices/d", {token: "other"});
  f.hooks.push = () => false;
  assert.equal((await f.call("connectionRemove")).checkIn, "");
  assert.equal(f.records.get("checkIns/bob").nobodyLeft, true);
  assert.equal(f.records.get("connectionCleanups/ann--bob").ended, true);
  f.hooks.push = () => true;
  f.api._test.setNow(() => NOW + 3 * 60_000);
  await f.api._test.sweep();
  assert.equal(f.sent.length, 2);
  assert.equal(f.records.has("connectionCleanups/ann--bob"), false);
});

test("blocks are private, listed, and undone without restoring the connection", async () => {
  const f = setup();
  await f.call("connectionBlock");
  assert.deepEqual((await f.call("connectionBlockedPeople")).people, [{uid: "bob", username: "bob_b", blockedAt: NOW}]);
  f.as("bob", "SAFE_CONTACT");
  assert.deepEqual((await f.call("connectionBlockedPeople", "", "bob")).people, []);
  f.as("ann");
  await f.call("connectionUnblock"); await f.call("connectionUnblock");
  assert.deepEqual((await f.call("connectionBlockedPeople")).people, []);
  assert.equal(f.records.has(`friendships/${PAIR}`), false);
  assert.ok(f.records.get(`conversations/${PAIR}`).closedAt);
});

test("staff, strangers, own account, organization callers and ended sessions are refused", async () => {
  const f = setup();
  f.records.set("conversations/support-ann", {type: "SUPPORT", ownerUid: "ann", staffUid: "sam", participantIds: ["ann", "sam"]});
  await assert.rejects(f.call("connectionBlock", "sam"), {code: "permission-denied"});
  await assert.rejects(f.call("connectionBlock", "ann"), {code: "invalid-argument"});
  await assert.rejects(f.call("connectionBlock", "a/b"), {code: "invalid-argument"});
  await assert.rejects(f.call("connectionBlock", "nobody"), {code: "failed-precondition"});
  assert.deepEqual(await f.call("connectionRemove", "nobody"), {done: true, groups: [], checkIn: ""});
  assert.equal([...f.records.keys()].some(key => key.startsWith("connection")), false);
  f.records.set("accountLoginDevices/ann", {validAfter: 5});
  await assert.rejects(f.call("connectionRemove"), {code: "unauthenticated"});
  f.records.delete("accountLoginDevices/ann");
  f.as("sam", "STAFF");
  await assert.rejects(f.call("connectionRemove", "ann", "sam"), {code: "permission-denied"});
});

/** Lets `claimer` use an invite made by `owner`. */
async function connect(f, owner, claimer) {
  const invites = f.load("friendInvites")._test;
  f.as(owner);
  const {code} = await invites.currentInvite({data: {refresh: true}}, true);
  f.as(claimer);
  const claim = () => invites.claimInvite({auth: {uid: claimer}, data: {code}});
  return {claim};
}

test("a blocked person gets the answer for any used code, and the blocker is told to unblock first", async () => {
  const f = setup();
  await f.call("connectionBlock");
  const blocked = await connect(f, "ann", "bob");
  const unknown = await f.load("friendInvites")._test.claimInvite({auth: {uid: "bob"}, data: {code: "Zzz999"}}).catch(error => error);
  const refused = await blocked.claim().catch(error => error);
  assert.deepEqual([refused.code, refused.message, refused.details], [unknown.code, unknown.message, undefined]);
  const own = await connect(f, "bob", "ann");
  await assert.rejects(own.claim(), error => error.details.reason === "blocked_by_you");
  assert.equal(f.records.has(`friendships/${PAIR}`), false);
});

test("connecting again reopens the chat but never an old location share", async () => {
  const f = setup({databaseData: {
    liveLocations: {ann: {ciphertext: "x", expiresAt: NOW + HOUR, authorized: {bob: true}}},
    liveLocationAlways: {ann: {bob: {shareId: "old"}}},
  }});
  await f.call("connectionRemove");
  // A phone that has not heard of the removal writes its old share again.
  f.rtdb.liveLocations = {ann: {ciphertext: "y", expiresAt: NOW + HOUR, authorized: {bob: true, cat: true}}};
  const {claim} = await connect(f, "ann", "bob");
  await claim();
  assert.ok(f.records.has(`friendships/${PAIR}`));
  assert.equal(f.records.get(`conversations/${PAIR}`).closedAt, undefined);
  assert.equal(f.rtdb.liveLocationAlways, undefined);
  assert.deepEqual(f.rtdb.liveLocations.ann.authorized, {cat: true});
  // Only the share that was running stays closed. The next one works.
  assert.deepEqual(f.rtdb.endedConnections, {ann: {bob: {expiresAt: NOW + HOUR}}});
  // A repeated claim succeeds while connected, and never says "connected" after a removal.
  await claim();
  f.as("ann");
  await f.call("connectionRemove");
  f.as("bob");
  await assert.rejects(claim(), {code: "failed-precondition"});
});

test("an interrupted removal is finished before the two people connect again", async () => {
  const f = setup();
  f.records.set("connectionCleanups/ann--bob", {id: "1", actorUid: "ann", otherUid: "bob", startedAt: NOW});
  f.records.set("safetyPlans/ann", {safeContactUids: ["bob"]});
  const {claim} = await connect(f, "ann", "bob");
  f.as("bob");
  // Finishing the removal also ended the invite, so a new one is needed.
  await assert.rejects(claim(), {code: "failed-precondition"});
  assert.deepEqual(f.records.get("safetyPlans/ann").safeContactUids, []);
  await (await connect(f, "ann", "bob")).claim();
  assert.ok(f.records.has(`friendships/${PAIR}`));
  assert.deepEqual(f.records.get("safetyPlans/ann").safeContactUids, []);
});

test("nobody is put in a chat with a person who blocked them, and closed chats give no key access", async () => {
  const f = setup();
  f.records.set("friendships/bob--cat", {participantIds: ["bob", "cat"]});
  f.records.set("friendLists/cat/friends/ann--cat", {friendUid: "ann", friendUsername: "ann_a"});
  f.records.set("friendLists/cat/friends/bob--cat", {friendUid: "bob", friendUsername: "bob_b"});
  f.records.set("messageDirectory/ann_a", {uid: "ann"});
  f.records.delete("conversations/group");
  await f.call("connectionBlock");
  f.as("cat");
  const add = f.load("supportGroups").conversationAddParticipant;
  await assert.rejects(add({data: {conversationId: "ann--cat", participantUid: "bob"}}),
    {code: "failed-precondition", message: "This conversation cannot add another person."});
  f.as("bob", "SAFE_CONTACT");
  await assert.rejects(f.load("messagingPeerAccess").messagingAuthorizePeer({data: {username: "ann_a"}}), {code: "permission-denied"});
});

test("a note written by a phone that still lists a removed person loses that person", async () => {
  const f = setup();
  await f.call("connectionRemove");
  const note = {ownerUid: "ann", allowedUsers: ["ann", "bob", "cat"], wrappedKeys: {ann: 1, bob: 1, cat: 1}};
  f.records.set("privateEntries/new", note);
  const after = await f.db.collection("privateEntries").doc("new").get();
  await f.api.connectionNoteReaders({data: {before: undefined, after}});
  assert.deepEqual(f.records.get("privateEntries/new").allowedUsers, ["ann", "cat"]);
});

test("deployment gets the callables and background functions, not the helpers", () => {
  assert.deepEqual(Object.keys(setup().api).sort(), ["connectionBlock", "connectionBlockedPeople", "connectionCleanupSweep",
    "connectionNoteReaders", "connectionRemove", "connectionReopened", "connectionUnblock"]);
});

test("a new staff ticket from a group holds only the requester and staff, whoever asks", async () => {
  for (const [action, asker, left] of [["connectionBlock", "ann", "bob"], ["connectionRemove", "ann", "bob"], ["connectionBlock", "bob", "ann"]]) {
    const f = setup();
    await f.call(action);
    f.users.set(...user("sam", "STAFF"));
    f.profiles.set("sam", {fullName: "Sam", username: "sam", email: "sam@example.invalid", dob: "1990-01-01"});
    f.records.set("safetyStaff/sam", {available: true, activeCount: 0, staffName: "Sam"});
    f.records.set("messageDirectory/sam", {uid: "sam", publicKey: "key"});
    f.as(asker, asker === "bob" ? "SAFE_CONTACT" : "USER");
    const {conversationId} = await f.load("supportGroups").conversationRequestStaff({data: {conversationId: "group"}});
    const ticket = f.records.get(`conversations/${conversationId}`);
    assert.deepEqual([...ticket.participantIds].sort(), [asker, "sam"].sort());
    for (const other of [left, "cat"]) assert.equal(Object.hasOwn(ticket.participantUsernames, other), false);
    assert.equal(f.records.get("conversations/group").participantIds.length, 3);
  }
});

test("deleting a contact ends a timer that only they would receive, and the notice is repeated", async () => {
  const f = setup();
  f.records.set("checkIns/ann", timer("ann", ["bob"]));
  f.records.set("checkIns/cat", timer("cat", ["bob", "ann"]));
  f.records.set("notificationTokens/ann/devices/d", {token: "phone"});
  f.hooks.push = () => false;
  await f.load("connections").endTimersWith("bob");
  assert.equal(f.records.get("checkIns/ann").nobodyLeft, true);
  assert.deepEqual(f.records.get("checkIns/cat").recipientUids, ["ann"]);
  assert.equal(f.records.get("checkIns/cat").state, "ACTIVE");
  assert.equal(f.records.get("connectionCleanups/bob--ann").pushTries, 1);
  f.hooks.push = () => true;
  f.load("connections")._test.setNow(() => NOW + HOUR);
  await f.load("connections")._test.sweep();
  assert.equal(f.sent.at(-1).data.type, "check_in_nobody");
  assert.equal(f.records.has("connectionCleanups/bob--ann"), false);
});

test("a name written in a profile file is not the name other members see", async () => {
  const f = setup();
  f.records.delete("accountDirectory/cat");
  f.records.set("accountDirectory/cat_c", {uid: "cat", username: "cat_c", role: "USER"});
  f.profiles.set("cat", {username: "police_officer"});
  const {accountUsername} = f.load("accountUsername");
  assert.equal(await accountUsername("cat"), "cat_c");
  // Without a directory row the sign-in address is used, never the profile.
  f.users.get("cat").email = "cat_c@users.olive.invalid";
  f.records.delete("accountDirectory/cat_c");
  assert.equal(await accountUsername("cat"), "cat_c");
  f.records.set("friendLists/ann/friends/cat", {friendUid: "cat", friendUsername: "cat_c"});
  f.as("ann", "USER");
  await f.load("supportGroups").conversationAddParticipant({data: {conversationId: "group", participantUid: "cat"}});
  assert.notEqual(f.records.get("conversations/group").participantUsernames.cat, "police_officer");
});
