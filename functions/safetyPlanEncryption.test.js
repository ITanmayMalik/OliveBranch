const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const sealed = (text) => JSON.stringify({oliveSealed: 1, payload: text, keys: {}});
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
  await f.sync({changes: [change("readable", 1, "old-app")]});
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

test("staff get the accounts an edit must be encrypted for", async () => {
  const f = prepared();
  f.setCaller({uid: "staff", role: "STAFF"});
  const result = await f.sync({changedOnly: true, changes: [change("Updated", 1, "staff-edit")]});
  assert.deepEqual(result.plan.readerUids, ["owner", "friend", "staff"]);
});
