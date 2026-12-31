const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const sealed = require("./test-support/sealed.cjs");
const change = (value, revision, mutationId, extra = {}) =>
  ({key: "primary_travel", value, revision, mutationId, ...extra});
const DAY = 24 * 60 * 60 * 1000;

function prepared(settings = {}, value = "Readable") {
  const f = fixture();
  f.records.set("serverSettings/encryption", settings);
  f.records.set("safetyPlans/owner", {ownerUid: "owner", staffUid: "staff", consultationRequested: true,
    safeContactUids: ["friend"], fields: {primary_travel: {value, revision: 1, mutationId: "first"}}});
  const api = f.load("safetyPlans");
  const sync = (data) => api.safetyPlanSync({data: {ownerUid: "owner", ...data}});
  const copies = () => f.records.get("safetyPlanReadableCopies/owner")?.fields;
  return {...f, api, sync, copies};
}

test("the readable text is kept when a section is first encrypted, and only its owner gets it back", async () => {
  const f = prepared();
  const first = await f.sync({changes: [change(sealed("one"), 1, "seal", {deviceMerges: true})], readableCopies: true});
  assert.deepEqual(first.readableCopies, {primary_travel: {value: "Readable", revision: 2}});
  await f.sync({changes: [change(sealed("two"), 2, "edit", {deviceMerges: true})]});
  assert.equal(f.copies().primary_travel.value, "Readable");
  f.setCaller({uid: "friend", role: "SAFE_CONTACT"});
  assert.equal((await f.sync({readableCopies: true})).readableCopies, undefined);
});

test("readable copies are removed only after a check, 30 days, another check and both switches", async () => {
  for (const settings of [{}, {cleanupReadable: true}, {cleanupReadable: true, refuseReadable: true}]) {
    const f = prepared(settings);
    await f.sync({changes: [change(sealed("one"), 1, "seal")]});
    await f.sync({verified: [{key: "primary_travel", revision: 1}]});
    assert.equal(f.copies().primary_travel.verifiedAt, undefined, "an older revision does not count");
    await f.sync({verified: [{key: "primary_travel", revision: 2}], readableCopies: true});
    assert.ok(f.copies().primary_travel.verifiedAt);
    await f.sync({readableCopies: true});
    assert.ok(f.copies().primary_travel, "not before 30 days");
    f.copies().primary_travel.verifiedAt -= 31 * DAY;
    const listed = await f.sync({readableCopies: true});
    assert.equal(listed.readableCopies.primary_travel.value, "Readable", "asking alone removes nothing");
    await f.sync({verified: [{key: "primary_travel", revision: 1}]});
    assert.ok(f.copies().primary_travel, "a device that opens an older revision removes nothing");
    await f.sync({verified: [{key: "primary_travel", revision: 2}]});
    assert.equal(Boolean(f.copies().primary_travel), !settings.refuseReadable);
  }
});

test("readable text is kept even when someone else encrypts the section, and is never confirmed by them", async () => {
  const f = prepared();
  f.setCaller({uid: "staff", role: "STAFF"});
  const staff = await f.sync({changes: [change(sealed("one"), 1, "seal", {deviceMerges: true})], readableCopies: true});
  assert.equal(staff.readableCopies, undefined);
  assert.equal(f.copies().primary_travel.value, "Readable");
  await f.sync({verified: [{key: "primary_travel", revision: 2}]});
  assert.equal(f.copies().primary_travel.verifiedAt, undefined);
});

test("converting again and verifying in the same request changes nothing early", async () => {
  const f = prepared({cleanupReadable: true, refuseReadable: true});
  const seal = {changes: [change(sealed("one"), 1, "seal")], verified: [{key: "primary_travel", revision: 2}]};
  await f.sync(seal);
  assert.equal(f.copies().primary_travel.verifiedAt, undefined);
  await f.sync(seal);
  assert.equal(f.records.get("safetyPlans/owner").fields.primary_travel.revision, 2);
  assert.equal(f.copies().primary_travel.value, "Readable");
});

test("a later edit is not overwritten by a conversion that started before it", async () => {
  const f = prepared();
  await f.sync({changes: [change("Later edit", 1, "edit")]});
  const result = await f.sync({changes: [change(sealed("stale"), 1, "seal", {deviceMerges: true})]});
  assert.deepEqual(result.conflicts, ["primary_travel"]);
  assert.equal(f.records.get("safetyPlans/owner").fields.primary_travel.value, "Later edit");
  assert.equal(f.copies(), undefined);
});

test("encrypting a section removes the readable base of a waiting proposal but keeps the proposal", async () => {
  const f = prepared();
  const plan = f.records.get("safetyPlans/owner");
  plan.pendingConflicts = {primary_travel: {value: "Staff idea", mutationId: "staff", baseValue: "Readable"}};
  await f.sync({changes: [change(sealed("one"), 1, "seal", {deviceMerges: true})]});
  assert.deepEqual(f.records.get("safetyPlans/owner").pendingConflicts.primary_travel,
    {value: "Staff idea", mutationId: "staff"});
});

test("a device that merges itself leaves no proposal, and asks for one with a second send", async () => {
  const f = prepared({}, sealed("base"));
  f.setCaller({uid: "staff", role: "STAFF"});
  const first = await f.sync({changes: [change(sealed("mine"), 0, "one", {deviceMerges: true})]});
  assert.deepEqual(first.conflicts, ["primary_travel"]);
  assert.equal(f.records.get("safetyPlans/owner").pendingConflicts, undefined);
  await f.sync({changes: [change(sealed("mine"), 0, "two")]});
  assert.equal(f.records.get("safetyPlans/owner").pendingConflicts.primary_travel.value, sealed("mine"));
});

test("a readable proposal cannot be chosen over an encrypted section", async () => {
  const f = prepared({}, sealed("base"));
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

test("refuseReadable also keeps readable text out of new sections of an encrypted plan", async () => {
  for (const refuseReadable of [false, true]) {
    const f = prepared({refuseReadable}, sealed("base"));
    const added = {key: "backup_travel", value: "readable", revision: 0, mutationId: "new"};
    const result = await f.sync({changes: [added]});
    assert.deepEqual(result.conflicts, refuseReadable ? ["backup_travel"] : []);
  }
});

test("assigned editors cannot replace ciphertext with a damaged envelope or leave it as a proposal", async () => {
  const f = prepared({}, sealed("original"));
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

test("a later revision cannot confirm or delete the original readable copy", async () => {
  for (const checked of [false, true]) {
    const f = prepared({cleanupReadable: true, refuseReadable: true});
    await f.sync({changes: [change(sealed("one"), 1, "seal")]});
    if (checked) f.copies().primary_travel.verifiedAt = Date.now() - 31 * DAY;
    await f.sync({changes: [change(sealed("two"), 2, "rewrap")]});
    await f.sync({verified: [{key: "primary_travel", revision: 3}]});
    assert.equal(f.copies().primary_travel.value, "Readable");
    assert.equal(Boolean(f.copies().primary_travel.verifiedAt), checked);
  }
});

test("refused changes cannot enter through defaults or staff proposals", async () => {
  for (const refuseReadable of [false, true]) {
    const f = prepared({refuseReadable}, sealed("base"));
    const added = {key: "backup_travel", value: "draft", revision: 0, mutationId: "new"};
    const result = await f.sync({changes: [added], defaults: {backup_travel: "draft", backup_grab: "other"}});
    assert.equal(result.plan.fields.backup_travel?.value, refuseReadable ? undefined : "draft");
    assert.equal(result.plan.fields.backup_grab?.value, refuseReadable ? undefined : "other");
    if (refuseReadable) {
      assert.equal(result.conflictValues.backup_travel, "draft");
      f.setCaller({uid: "staff", role: "STAFF"});
      assert.equal((await f.sync({changes: [added]})).conflictValues.backup_travel, "draft");
      assert.equal(f.records.get("safetyPlans/owner").pendingConflicts, undefined);
    }
  }
});

test("defaults cannot add readable sections during the first conversion", async () => {
  const f = prepared({refuseReadable: true});
  const result = await f.sync({changes: [change(sealed("one"), 1, "seal")], defaults: {backup_grab: "draft"}});
  assert.equal(result.plan.fields.backup_grab, undefined);
  assert.equal(f.copies().primary_travel.value, "Readable");
});

test("malformed legacy proposals cannot replace a section during resolution", async () => {
  const f = prepared({}, sealed("original"));
  const plan = f.records.get("safetyPlans/owner");
  plan.pendingConflicts = {primary_travel: {value: '{"oliveSealed":1,', mutationId: "bad"}};
  const resolution = {key: "primary_travel", mutationId: "bad", revision: 1, useIncoming: true};
  await assert.rejects(f.sync({resolution}), {code: "failed-precondition"});
  assert.equal(f.records.get("safetyPlans/owner").fields.primary_travel.value, sealed("original"));
});

test("staff get the accounts an edit must be encrypted for", async () => {
  const f = prepared();
  f.setCaller({uid: "staff", role: "STAFF"});
  const result = await f.sync({changedOnly: true, changes: [change("Updated", 1, "staff-edit")]});
  assert.deepEqual(result.plan.readerUids, ["owner", "friend", "staff"]);
});
