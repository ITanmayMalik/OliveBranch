const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const sealed = require("./test-support/sealed.cjs");
const change = (value, revision, mutationId, extra = {}) =>
  ({key: "primary_travel", value, revision, mutationId, ...extra});

function prepared(value = sealed("base")) {
  const f = fixture();
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", consultationRequested: true,
    safeContactUids: ["friend"], fields: {primary_travel: {value, revision: 1, mutationId: "first"}}});
  const api = f.load("safetyPlans");
  const sync = (data) => api.safetyPlanSync({data: {ownerUid: "owner", ...data}});
  return {...f, api, sync};
}

test("a device that merges itself leaves no proposal, and asks for one with a second send", async () => {
  const f = prepared(sealed("base"));
  f.setCaller({uid: "staff", role: "STAFF"});
  const first = await f.sync({changes: [change(sealed("mine"), 0, "one", {deviceMerges: true})]});
  assert.deepEqual(first.conflicts, ["primary_travel"]);
  assert.equal(f.records.get("safetyPlans/owner").pendingConflicts, undefined);
  await f.sync({changes: [change(sealed("mine"), 0, "two")]});
  assert.equal(f.records.get("safetyPlans/owner").pendingConflicts.primary_travel.value, sealed("mine"));
});

test("a readable proposal cannot be chosen over an encrypted section", async () => {
  const f = prepared(sealed("base"));
  f.setCaller({uid: "staff", role: "STAFF"});
  const rejected = await f.sync({changes: [change("readable", 1, "old-app")]});
  assert.equal(rejected.conflictValues.primary_travel, "readable");
  assert.equal(f.records.get("safetyPlans/owner").pendingConflicts, undefined);
  // Older servers already stored some of these. Keep testing both resolution choices for them.
  f.records.get("safetyPlans/owner").pendingConflicts = {
    primary_travel: {value: "readable", mutationId: "old-app"},
  };
  f.setCaller({uid: "owner", role: "USER"});
  const resolution = {key: "primary_travel", mutationId: "old-app", revision: 1, useIncoming: true};
  await assert.rejects(f.sync({resolution}), {code: "failed-precondition"});
  await f.sync({resolution: {...resolution, useIncoming: false}});
  assert.equal(f.records.get("safetyPlans/owner").fields.primary_travel.value, sealed("base"));
});

test("readable text is never stored, in a change or in a default", async () => {
  const f = prepared();
  const added = {key: "backup_travel", value: "readable", revision: 0, mutationId: "new"};
  const result = await f.sync({changes: [added], defaults: {backup_travel: "draft", backup_grab: "other", backup_finances: ""}});
  assert.deepEqual(result.conflicts, ["backup_travel"]);
  assert.equal(result.conflictValues.backup_travel, "readable");
  assert.equal(result.plan.fields.backup_travel, undefined);
  assert.equal(result.plan.fields.backup_grab, undefined);
  assert.equal(result.plan.fields.backup_finances.value, "");
  assert.doesNotMatch(JSON.stringify(f.records.get("safetyPlans/owner")), /readable|draft|other/);
  f.setCaller({uid: "staff", role: "STAFF"});
  await f.sync({changes: [added]});
  assert.deepEqual(f.records.get("safetyPlans/owner").pendingConflicts, {});
});

test("assigned editors cannot replace ciphertext with a damaged envelope or leave it as a proposal", async () => {
  const f = prepared(sealed("original"));
  f.setCaller({uid: "staff", role: "STAFF"});
  const valid = JSON.parse(sealed(""));
  const wrap = valid.keys.owner;
  for (const value of ['{"oliveSealed":1,', JSON.stringify({...valid, keys: {staff: wrap}}),
    JSON.stringify({...valid, oliveSafetyChecklist: 1, items: []}),
    JSON.stringify({...valid, payload: Buffer.alloc(27).toString("base64")}),
    JSON.stringify({...valid, payload: valid.payload + "!"}),
    ...[{epoch: 0}, {keyId: "bad"}, {algorithm: "bad"}, {wrappedKey: "AA=="}].map(extra =>
      JSON.stringify({...valid, keys: {owner: {...wrap, ...extra}}}))]) {
    for (const revision of [0, 1]) {
      await assert.rejects(f.sync({changes: [change(value, revision, "bad")]}), {code: "invalid-argument"});
    }
  }
  const plan = f.records.get("safetyPlans/owner");
  assert.equal(plan.fields.primary_travel.value, sealed("original"));
  assert.equal(plan.pendingConflicts, undefined);
  await f.sync({changes: [change(sealed(""), 1, "empty")]});
  assert.deepEqual(f.records.get("safetyPlans/owner/encryptedRevisions/primary_travel-1"), plan.fields.primary_travel);
});

test("malformed legacy proposals cannot replace a section during resolution", async () => {
  const f = prepared(sealed("original"));
  const plan = f.records.get("safetyPlans/owner");
  plan.pendingConflicts = {primary_travel: {value: '{"oliveSealed":1,', mutationId: "bad"}};
  const resolution = {key: "primary_travel", mutationId: "bad", revision: 1, useIncoming: true};
  await assert.rejects(f.sync({resolution}), {code: "failed-precondition"});
  assert.equal(f.records.get("safetyPlans/owner").fields.primary_travel.value, sealed("original"));
});

test("staff get the accounts an edit must be encrypted for", async () => {
  const f = prepared();
  f.setCaller({uid: "staff", role: "STAFF"});
  const result = await f.sync({changedOnly: true, changes: [change(sealed("Updated"), 1, "staff-edit")]});
  assert.deepEqual(result.plan.readerUids, ["owner", "friend", "staff"]);
});
