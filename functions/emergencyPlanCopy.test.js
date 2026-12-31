const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const ID = "11111111-1111-4111-8111-111111111111";
const SEALED = "{\"oliveSealed\":1,\"payload\":\"x\",\"keys\":{}}";
const admin = {uid: "admin", role: "ADMIN", name: "ada_admin"};
const on = {sosPlanCopy: true};

function prepared(settings = on, report = {}) {
  const f = fixture();
  f.records.set("serverSettings/encryption", settings);
  f.records.set(`emergencyReports/${ID}`, {ownerUid: "owner", ...report});
  const module = f.load("emergencyPlanCopy");
  const share = data => module.emergencyPlanShare({data: {id: ID, ...data}});
  const read = () => module.emergencyPlanCopy({data: {id: ID}});
  return {...f, share, read};
}

test("nothing is stored while the switch is off", async () => {
  const f = prepared({});
  assert.deepEqual(await f.share({value: SEALED, complete: true}), {off: true});
  assert.equal(f.records.has(`emergencyPlanCopies/${ID}`), false);
});

test("only the person who raised the alert stores a copy, and only an encrypted one", async () => {
  const f = prepared();
  await assert.rejects(f.share({value: "readable plan"}), {code: "invalid-argument"});
  f.setCaller({uid: "other", role: "USER", name: "other"});
  await assert.rejects(f.share({value: SEALED}), {code: "permission-denied"});
});

test("an incomplete retry never replaces a whole copy", async () => {
  const f = prepared();
  await f.share({value: SEALED, complete: true});
  await f.share({value: SEALED.replace("x", "y"), complete: false});
  assert.equal(f.records.get(`emergencyPlanCopies/${ID}`).value, SEALED);
});

test("an admin reads the copy of an open emergency and the owner sees it in the log", async () => {
  const f = prepared();
  await f.share({value: SEALED, complete: true});
  f.setCaller(admin);
  assert.equal((await f.read()).value, SEALED);
  const log = [...f.records].filter(([key]) => key.startsWith("safetyPlans/owner/accessLog/")).map(([, value]) => value);
  assert.equal(log.length, 1);
  assert.equal(log[0].action, "EMERGENCY_READ");
  f.records.set(`emergencyReports/${ID}`, {ownerUid: "owner", resolvedAt: 1});
  await assert.rejects(f.read(), {code: "failed-precondition"});
});

test("the emergency read of a plan ends only when its switch is on", async () => {
  for (const [settings, reason] of [[on, "REASON_REQUIRED"], [{endAdminPlanRead: true}, "SOS_COPY_ONLY"]]) {
    const f = prepared(settings);
    f.records.set("safetyPlans/owner", {ownerUid: "owner", fields: {}});
    f.setCaller(admin);
    await assert.rejects(f.load("safetyPlanAccessLog").safetyPlanOpen({data: {ownerUid: "owner", section: "primary_travel"}}),
        error => error.details.reason === reason);
  }
});
