const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
const data = {username: "fixture_user", role: "USER", password: "Test-password1!"};
// Requests the deletion and then erases without the wait, for the tests of the erasure itself.
async function erase(f, api, request) {
  const result = await api.adminDeleteAccount(request);
  if (!result.scheduled) return result;
  const key = `accountDeletions/${request.data.uid}`;
  f.records.set(key, {...f.records.get(key), erasing: true});
  return api.adminDeleteAccount(request);
}

test("public account creation normalizes names, sets trusted claims and prevents cross-role duplicates", async () => {
  const f = fixture(), api = f.load("publicAccounts");
  const created = await api.createPublicAccount({data: {...data, username: " FIXTURE_USER "}});
  assert.equal(created.username, "fixture_user");
  assert.equal(f.users.get(created.uid).customClaims.role, "USER");
  assert.equal(f.users.get(created.uid).emailVerified, true);
  await assert.rejects(api.createPublicAccount({data: {...data, role: "SAFE_CONTACT"}}), {code: "invalid-argument", message: "Choose another username."});
  for (const role of ["STAFF", "ADMIN"]) await assert.rejects(api.createPublicAccount({data: {...data, username: "different_name", role}}), {code: "permission-denied"});
  await assert.rejects(api.createPublicAccount({data: {...data, password: "weak"}}), {code: "invalid-argument"});
});
test("legacy staff names, retired names and an Auth collision give the same public response", async () => {
  const f = fixture(), api = f.load("publicAccounts");
  f.records.set("accountDirectory/legacy_staff", {uid: "staff", role: "STAFF"});
  f.records.set("accountDirectory/retired_name", {retiredUsername: "retired_name"});
  f.users.set("race", {email: "race_user@users.olive.invalid"});
  for (const username of ["legacy_staff", "retired_name", "race_user"]) {
    await assert.rejects(api.createPublicAccount({data: {...data, username}}),
      {code: "invalid-argument", message: "Choose another username."});
  }
  // The reservation can appear after the availability check, before Auth reports the collision.
  const auth = f.services["./firebaseAdminClient"].auth;
  auth.createUser = async () => {
    f.records.set("accountDirectory/late_name", {retiredUsername: "late_name"});
    throw Object.assign(new Error("Duplicate"), {code: "auth/email-already-exists"});
  };
  await assert.rejects(api.createPublicAccount({data: {...data, username: "late_name"}}),
    {code: "invalid-argument", message: "Choose another username."});
  assert.equal(f.records.get("accountDirectory/late_name").retiredUsername, "late_name");
  assert.equal(f.records.get("accountDirectory/retired_name").retiredUsername, "retired_name");
  assert.equal(f.users.size, 1);
});
test("failed public creation rolls back only the account made by that operation", async () => {
  const f = fixture(), api = f.load("publicAccounts");
  f.services["./firebaseAdminClient"].auth.setCustomUserClaims = async () => {throw new Error("claims failed");};
  await assert.rejects(api.createPublicAccount({data}), /claims failed/);
  assert.equal(f.users.size, 0); assert.equal(f.records.has("accountDirectory/fixture_user"), false);
});
test("admins create organization accounts with aliases and roll back failed profile writes", async () => {
  const f = fixture(), api = f.load("adminAccounts"); f.setCaller({uid: "admin", role: "ADMIN"});
  const created = await api.adminCreateAccount({data: {...data, username: "org_fixture", role: "STAFF", email: "fixture@example.invalid", fullName: "Test Staff", dob: "1990-01-01"}});
  assert.equal(created.email, "fixture@example.invalid");
  assert.equal(f.users.get(created.uid).customClaims.role, "STAFF");
  assert.equal(f.records.get("accountDirectory/org_fixture").loginAlias, "fixture@example.invalid");
  const broken = fixture(); broken.setCaller({uid: "admin", role: "ADMIN"});
  broken.services["./accountStorage"].writeProfile = async () => {throw new Error("storage unavailable");};
  await assert.rejects(broken.load("adminAccounts").adminCreateAccount({data: {...data, role: "STAFF", username: "org_another"}}), /storage unavailable/);
  assert.equal(broken.users.size, 0);
  assert.equal(f.users.size, 1);
  f.setCaller({uid: "user", role: "USER"});
  await assert.rejects(api.adminCreateAccount({data}), {code: "permission-denied"});
});
test("managed accounts accept external login emails or a username-only login", async () => {
  const f = fixture(), api = f.load("adminAccounts");
  f.setCaller({uid: "admin", role: "ADMIN"});
  const custom = await api.adminCreateAccount({
    data: {...data, username: "org_external", role: "ADMIN", email: " Team+Olive@Example.com "},
  });
  assert.equal(custom.email, "team+olive@example.com");
  assert.equal(f.users.get(custom.uid).customClaims.role, "ADMIN");

  const usernameOnly = await api.adminCreateAccount({
    data: {...data, username: "org_username", role: "STAFF"},
  });
  assert.equal(usernameOnly.email, "org_username@staff.olive.invalid");
  assert.equal(f.profiles.get(usernameOnly.uid).email, "");
  assert.equal(f.records.get("accountDirectory/org_username").loginAlias, usernameOnly.email);

  await assert.rejects(api.adminCreateAccount({
    data: {...data, username: "org_invalid", role: "ADMIN", email: "without-a-domain"},
  }), {code: "invalid-argument"});
});

test("the organization prefix is refused to the public and required for staff and admins", async () => {
  const f = fixture(), api = f.load("publicAccounts"), admin = f.load("adminAccounts");
  f.records.set("accountDirectory/org_taken1", {uid: "staff", username: "org_taken1", role: "STAFF"});
  const answers = [];
  for (const username of ["org_taken1", " ORG_Unused1 "]) {
    for (const role of ["USER", "SAFE_CONTACT"]) {
      await assert.rejects(api.createPublicAccount({data: {...data, username, role}}), (error) => {
        answers.push(`${error.code} ${error.message}`); return true;
      });
    }
  }
  assert.deepEqual([...new Set(answers)], ["invalid-argument Usernames starting with org_ are reserved for organization accounts."]);
  f.setCaller({uid: "admin", role: "ADMIN"});
  for (const role of ["STAFF", "ADMIN"]) {
    await assert.rejects(admin.adminCreateAccount({data: {...data, username: "plain_name", role}}), {code: "invalid-argument"});
  }
  await assert.rejects(admin.adminCreateAccount({data: {...data, username: "org_person"}}), {code: "invalid-argument"});
  assert.equal(f.users.size, 0);
});

test("admin summaries and workloads count active and completed tickets without downloading profile files", async () => {
  const f = fixture(), api = f.load("adminAccounts"); f.setCaller({uid: "admin", role: "ADMIN"});
  for (const [uid, role] of [["admin", "ADMIN"], ["staff", "STAFF"], ["user", "USER"]]) {
    f.users.set(uid, {uid, customClaims: {role}}); f.records.set(`accountDirectory/${uid}`, {uid, role, username: uid, profileComplete: true});
  }
  f.records.set("conversations/open", {type: "SUPPORT", staffUid: "staff"});
  f.records.set("conversations/closed", {type: "SUPPORT", staffUid: "staff", supportOrigin: "PLAN_CONSULT", ticketStatus: "COMPLETED"});
  f.records.set("safetyStaff/staff", {activeCount: 1});
  const summary = await api.adminListAccounts({auth: {uid: "admin"}, data: {view: "SUMMARY"}});
  assert.equal(summary.counts.USER, 1); assert.deepEqual(summary.tickets, {open: 1, closed: 1});
  const rows = (await api.adminListAccounts({auth: {uid: "admin"}, data: {view: "STAFF"}})).accounts;
  assert.equal(rows.length, 1); assert.equal(rows[0].assignedUsers, 1); assert.equal(rows[0].supportChats, 1); assert.equal(rows[0].completedSafetyPlans, 1);
  assert.deepEqual([rows[0].available, rows[0].shiftEndsAt, rows[0].clockedOutAt], [true, 0, 0]);
  f.records.set("safetyStaff/staff", {activeCount: 1, available: false, shiftEndsAt: 200, clockedOutAt: 100});
  const [offDuty] = (await api.adminListAccounts({auth: {uid: "admin"}, data: {view: "STAFF"}})).accounts;
  assert.deepEqual([offDuty.available, offDuty.shiftEndsAt, offDuty.clockedOutAt], [false, 200, 100]);
  const accounts = (await api.adminListAccounts({auth: {uid: "admin"}, data: {}})).accounts;
  for (const row of accounts.filter(row => row.role !== "STAFF")) {
    for (const field of ["available", "shiftEndsAt", "clockedOutAt"]) assert.equal(Object.hasOwn(row, field), false);
  }
  assert.equal(accounts.find(row => row.uid === "admin").protected, true);
});
test("organization setup preserves protected login aliases while updating contact information", async () => {
  const f = fixture(), api = f.load("organizationAccounts");
  f.users.set("staff", {uid: "staff", email: "old@example.invalid", displayName: "staff_name", customClaims: {role: "STAFF", extra: true}});
  f.profiles.set("staff", {username: "staff_name", role: "STAFF", email: "old@example.invalid"});
  const request = {auth: {uid: "staff"}, data: {fullName: "Test Staff", dob: "1990-01-01", email: "new@example.invalid", phone: "555"}};
  const response = await api.completeOrganizationProfile(request);
  assert.equal(response.profile.email, "new@example.invalid");
  assert.equal(f.users.get("staff").email, "old@example.invalid");
  assert.equal(f.users.get("staff").customClaims.extra, true);
  await assert.rejects(api.completeOrganizationProfile({data: request.data}), {code: "unauthenticated"});
  await assert.rejects(api.completeOrganizationProfile({...request, data: {...request.data, dob: "invalid"}}), {code: "invalid-argument"});
  assert.equal((await api.restoreOrganizationLoginAlias({auth: {uid: "staff"}})).changed, true);
  assert.equal((await api.restoreOrganizationLoginAlias({auth: {uid: "staff"}})).changed, false);
});
test("deleting an ordinary account cleans nested records and incoming references without touching another account", async () => {
  const f = fixture(), api = f.load("accountDeletion");
  const placeRemovals = [];
  f.services["./firebaseAdminClient"].database = {ref: path => ({update: async change => { placeRemovals.push(change); },
    get: async () => ({val: () => path === "endedConnections/target" ? {former: {id: "1"}} : null})})};
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.users.set("target", {uid: "target", displayName: "fixture_user", customClaims: {role: "USER"}});
  f.users.set("other", {uid: "other", customClaims: {role: "USER"}});
  for (const [key, value] of [
    ["safetyPlans/target", {ownerUid: "target"}], ["safetyPlans/target/accessLog/one", {byUid: "staff"}], ["users/target", {}],
    ["friendLists/other/friends/friendship", {friendUid: "target"}],
    ["friendRequests/request", {senderUid: "target", recipientUid: "other"}],
    ["conversations/personal", {participantIds: ["target", "other"]}], ["checkIns/target", {state: "ACTIVE"}],
    ["friendships/other--target", {participantIds: ["other", "target"]}],
    ["liveLocationShares/target/recipients/other", {ownerUid: "target"}],
    ["privateEntries/owned", {ownerUid: "target", allowedUsers: ["target"]}],
    ["accountDirectory/fixture_user", {uid: "target"}],
    ["messageDirectory/fixture_user/devices/key", {uid: "target"}], ["accountLoginDevices/target", {validAfter: 1}],
    ["accountLoginDevices/target/devices/phone", {uid: "target"}], ["accountLoginDevices/target/keys/key", {status: "new"}],
    ["safetyPlans/unrelated", {ownerUid: "unrelated"}],
    ["connectionBlocks/target/people/former", {username: "former"}], ["connectionBlocks/other/people/target", {username: "t"}],
    ["connectionBlocks/other/people/former", {username: "former"}],
    ["connectionCleanups/other--target", {actorUid: "other", otherUid: "target"}],
  ]) f.records.set(key, value);
  await erase(f, api, {auth: {uid: "admin"}, data: {uid: "target", confirmUsername: "fixture_user"}});
  assert.equal(f.users.has("target"), false);
  // A last known place would otherwise stay readable for ever.
  assert.equal(placeRemovals.length, 2);
  assert.deepEqual(placeRemovals[1], placeRemovals[0]);
  assert.deepEqual(placeRemovals[0], {
    "liveLocations/target": null, "liveLocationTrails/target": null, "liveLocationAlways/target": null,
    "adminLiveLocations/target": null, "staffLocationConsent/target": null, "openEmergencies/target": null,
    "users/target": null, "liveLocationAlways/other/target": null, "liveLocations/other/authorized/target": null,
    "endedConnections/target": null, "endedConnections/former/target": null,
  });
  assert.equal(f.records.has("connectionBlocks/other/people/former"), true);
  for (const key of ["connectionBlocks/target/people/former", "connectionBlocks/other/people/target", "connectionCleanups/other--target",
    "liveLocationShares/target/recipients/other", "safetyPlans/target", "safetyPlans/target/accessLog/one", "checkIns/target", "friendLists/other/friends/friendship", "friendRequests/request", "privateEntries/owned", "accountDirectory/fixture_user",
    "messageDirectory/fixture_user/devices/key", "accountLoginDevices/target/devices/phone", "accountLoginDevices/target/keys/key"]) assert.equal(f.records.has(key), false, key);
  // The ended session outlives the account, because an ID token does too.
  assert.ok(f.records.get("accountLoginDevices/target").validAfter > 1);
  assert.equal(f.records.has("safetyPlans/unrelated"), true);
  // The other person keeps the chat they had with the deleted account.
  assert.deepEqual(f.records.get("conversations/personal").participantIds, ["target", "other"]);
});
test("deleting an account keeps other people's groups and tickets", async () => {
  const f = fixture(), api = f.load("accountDeletion");
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.users.set("target", {uid: "target", displayName: "fixture_user", customClaims: {role: "STAFF"}});
  f.users.set("owner", {uid: "owner", customClaims: {role: "USER"}});
  const keys = {target: "a", owner: "b"};
  for (const [key, value] of [
    ["conversations/group", {type: "GROUP", ownerUid: "target", participantIds: ["target", "owner", "friend"],
      participantUsernames: {target: "t", owner: "o", friend: "f"}, roomKeys: keys}],
    ["conversations/group/deviceKeys/target-phone", {uid: "target"}],
    ["conversations/group/deviceKeys/owner-phone", {uid: "owner"}],
    ["conversations/open", {type: "SUPPORT", ownerUid: "owner", staffUid: "target", adminUid: "",
      participantIds: ["owner", "target"], roomKeys: keys, accountRoomKeys: keys}],
    ["conversations/closed", {type: "SUPPORT", ownerUid: "owner", staffUid: "target", closedAt: 1,
      participantIds: ["owner", "target"]}],
    ["conversations/own", {type: "SUPPORT", ownerUid: "target", participantIds: ["target", "owner"]}],
    ["conversations/alone", {type: "GROUP", ownerUid: "target", participantIds: ["target"]}],
    ["supportRequests/owner", {ownerUid: "owner", staffUid: "target"}],
  ]) f.records.set(key, value);
  await erase(f, api, {auth: {uid: "admin"}, data: {uid: "target", confirmUsername: "fixture_user"}});
  const group = f.records.get("conversations/group");
  assert.deepEqual(group.participantIds, ["owner", "friend"]);
  assert.equal(group.ownerUid, "owner");
  assert.deepEqual(group.roomKeys, {owner: "b"});
  assert.equal(f.records.has("conversations/group/deviceKeys/target-phone"), false);
  assert.equal(f.records.has("conversations/group/deviceKeys/owner-phone"), true);
  const open = f.records.get("conversations/open");
  assert.deepEqual(open.participantIds, ["owner"]);
  assert.equal(open.staffUid, "");
  assert.deepEqual(open.accountRoomKeys, {owner: "b"});
  assert.deepEqual(f.records.get("conversations/closed").participantIds, ["owner", "target"]);
  assert.equal(f.records.has("conversations/own"), false);
  assert.equal(f.records.has("conversations/alone"), false);
  assert.equal(f.records.get("supportRequests/owner").staffUid, "");
});
test("admins cannot delete their own or protected accounts", async () => {
  const f = fixture(), api = f.load("accountDeletion"); f.setCaller({uid: "admin", role: "ADMIN"});
  await assert.rejects(api.adminDeleteAccount({data: {uid: "admin"}}), {code: "failed-precondition"});
  f.users.set("protected", {uid: "protected", displayName: "demoAdmin", customClaims: {role: "ADMIN", protected: true}});
  await assert.rejects(api.adminDeleteAccount({data: {uid: "protected"}}), {code: "permission-denied"});
  assert.equal(f.users.has("protected"), true);
});

test("removing an admin keeps the consultation with its staff member", async () => {
  const f = fixture();
  const api = f.load("accountDeletion");
  f.setCaller({uid: "acting-admin", role: "ADMIN"});
  const request = {auth: {uid: "acting-admin"}, data: {uid: "departing-admin", confirmUsername: "departing_admin"}};
  f.users.set("departing-admin", {
    uid: "departing-admin", displayName: "departing_admin", customClaims: {role: "ADMIN"},
  });
  await assert.rejects(api.adminDeleteAccount(request), {code: "failed-precondition"});
  assert.equal(f.users.has("departing-admin"), true);

  f.users.set("acting-admin", {uid: "acting-admin", customClaims: {role: "ADMIN"}});
  f.records.set("safetyPlans/owner", {
    ownerUid: "owner", staffUid: "staff", adminUid: "departing-admin", adminName: "Departing admin",
    consultationConversationId: "consult-room", supportSafeContactUid: "trusted-contact",
  });
  assert.deepEqual(await erase(f, api, request), {deleted: true, uid: "departing-admin"});
  assert.equal(f.records.get("safetyPlans/owner").adminUid, "");
  assert.equal(f.records.get("safetyPlans/owner").adminName, "");
  assert.equal(f.records.get("safetyPlans/owner").staffUid, "staff");
  assert.equal(f.users.has("acting-admin"), true);
});

test("deleting an account queries many friend lists in parallel batches instead of sequentially", async () => {
  const f = fixture();
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.users.set("target", {uid: "target", displayName: "fixture_user", customClaims: {role: "USER"}});
  for (let i = 0; i < 40; i++) {
    const friendUid = i % 2 === 0 ? "target" : "other";
    f.records.set(`friendLists/owner-${i}/friends/f-${i}`, {friendUid});
  }
  let activeFriendQueries = 0;
  let peakConcurrentFriendQueries = 0;
  const wrapFriendRef = (ref) => {
    const wrapQuery = (q) => ({
      ...q,
      where: (...args) => wrapQuery(q.where(...args)),
      get: async () => {
        activeFriendQueries += 1;
        peakConcurrentFriendQueries = Math.max(peakConcurrentFriendQueries, activeFriendQueries);
        await new Promise((resolve) => setTimeout(resolve, 10));
        try {
          return await q.get();
        } finally {
          activeFriendQueries -= 1;
        }
      },
    });
    return {
      ...ref,
      collection: (sub) => (sub === "friends" ? wrapQuery(ref.collection(sub)) : ref.collection(sub)),
    };
  };
  const originalCollection = f.db.collection.bind(f.db);
  f.db.collection = (name) => {
    const col = originalCollection(name);
    if (name !== "friendLists") return col;
    return {
      ...col,
      listDocuments: async () => (await col.listDocuments()).map(wrapFriendRef),
    };
  };

  const api = f.load("accountDeletion");
  await erase(f, api, {auth: {uid: "admin"}, data: {uid: "target", confirmUsername: "fixture_user"}});

  assert.equal(f.users.has("target"), false);
  for (let i = 0; i < 40; i++) {
    const key = `friendLists/owner-${i}/friends/f-${i}`;
    assert.equal(f.records.has(key), i % 2 !== 0, key);
  }
  assert.ok(
    peakConcurrentFriendQueries > 1,
    `Expected batched concurrent friend queries (> 1), saw peak=${peakConcurrentFriendQueries}`,
  );
});

test("public sign-up is limited per address, also for probing taken names, without locking out other addresses", async () => {
  const f = fixture(), api = f.load("publicAccounts");
  const from = address => ({rawRequest: {headers: {"x-forwarded-for": `198.51.100.9, ${address}`}}});
  await api.createPublicAccount({data, ...from("203.0.113.1")});
  for (let attempt = 1; attempt < 20; attempt++) {
    await assert.rejects(api.createPublicAccount({data, ...from("203.0.113.1")}), {code: "invalid-argument", message: "Choose another username."});
  }
  await assert.rejects(api.createPublicAccount({data, ...from("203.0.113.1")}), {code: "resource-exhausted"});
  await api.createPublicAccount({data: {...data, username: "someone_else"}, ...from("203.0.113.2")});
});
