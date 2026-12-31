const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const START = Date.UTC(2026, 0, 5, 12, 0, 0);
const REASON = "Checking where the person planned to go.";
const clock = (t, now = START) => t.mock.timers.enable({apis: ["Date"], now});
const staff = {uid: "staff", role: "STAFF", name: "sam_staff"};
const admin = {uid: "admin", role: "ADMIN", name: "ada_admin"};
const created = millis => ({toMillis: () => millis});
const field = value => ({value, revision: 1, mutationId: `${value}-1`});
const change = (key, value, revision, mutationId) => ({key, value, revision, mutationId});
function prepared(plan = {}) {
  const f = fixture();
  f.records.set("safetyPlans/owner", {
    ownerUid: "owner", ownerName: "Owner", staffUid: "staff", adminUid: "", consultationRequested: true,
    safeContactUids: ["friend"], safeContactNames: {friend: "Friend"},
    fields: {primary_destination: field("Shelter"), primary_travel: field("Bus")}, ...plan,
  });
  const log = () => [...f.records].filter(([key]) => key.startsWith("safetyPlans/owner/accessLog/")).map(([, value]) => value);
  const open = data => f.load("safetyPlanAccessLog").safetyPlanOpen({data: {ownerUid: "owner", section: "primary_destination", ...data}});
  const sync = data => f.load("safetyPlans").safetyPlanSync({data: {ownerUid: "owner", ...data}});
  return {...f, log, open, sync};
}

test("assigned staff receive one section, and the log names it once per opening", async t => {
  clock(t);
  const f = prepared(); f.setCaller(staff);
  const {plan, emergency} = await f.open();
  assert.equal(emergency, false);
  assert.deepEqual(Object.keys(plan.fields), ["primary_destination"]);
  assert.deepEqual(plan.safeContactUids, []);
  await f.open();
  assert.equal(f.log().length, 1);
  const {at, ...entry} = f.log()[0];
  assert.ok(at);
  assert.deepEqual(entry, {byUid: "staff", byName: "sam_staff", byRole: "STAFF", action: "READ",
    sections: ["primary_destination"], reason: ""});
  await f.open({section: "primary_travel"});
  assert.equal(f.log().length, 2);
  t.mock.timers.tick(11 * 60 * 1000);
  await f.open();
  assert.equal(f.log().length, 3);
});

test("older sections are named without their content", async t => {
  clock(t);
  const empty = JSON.stringify({oliveSafetyChecklist: 1, items: []});
  const f = prepared({fields: {primary_destination: field("Shelter"), primary_essentials: field("Medicine"),
    backup_dependants: field(empty), backup_essentials: field("")}});
  f.setCaller(staff);
  const {plan, olderSections} = await f.open();
  assert.deepEqual(olderSections, ["primary_essentials"]);
  assert.deepEqual(Object.keys(plan.fields), ["primary_destination"]);
});

test("an encrypted older section is named unless the writing device marked it empty", async t => {
  clock(t);
  const sealed = "{\"oliveSealed\":1,\"payload\":\"x\",\"keys\":{}}";
  const f = prepared({fields: {primary_destination: field("Shelter"), primary_essentials: field(sealed),
    backup_essentials: {...field(sealed), empty: true}}});
  f.setCaller(staff);
  assert.deepEqual((await f.open()).olderSections, ["primary_essentials"]);
});

test("the plan is not returned when its log entry cannot be saved", async t => {
  clock(t);
  for (const read of [f => f.open(), f => f.sync({})]) {
    const f = prepared(); f.setCaller(staff);
    const run = f.db.runTransaction;
    f.db.runTransaction = action => run(tx => {
      tx.create = () => { throw new Error("log unavailable"); };
      return action(tx);
    });
    await assert.rejects(read(f), /log unavailable/);
  }
});

test("only the assigned staff member and the assigned admin edit, and every edit is recorded", async t => {
  clock(t);
  const f = prepared({adminUid: "admin"});
  for (const [caller, key] of [[staff, "primary_destination"], [admin, "primary_travel"]]) {
    f.setCaller(caller);
    const edit = {changedOnly: true, changes: [change(key, `New ${key}`, 1, `edit-${caller.uid}`)]};
    const {plan} = await f.sync(edit);
    assert.deepEqual(Object.keys(plan.fields), [key]);
    assert.equal(f.records.get("safetyPlans/owner").fields[key].value, `New ${key}`);
    const last = f.log().at(-1);
    assert.deepEqual([last.byUid, last.action, last.sections], [caller.uid, "EDIT", [key]]);
    // A retry changes nothing, so it counts as reading the section it returns.
    await f.sync(edit);
    assert.equal(f.log().at(-1).action, "READ");
  }
  await f.sync({changedOnly: true, changes: [change("primary_travel", "Train", 2, "edit-3")]});
  assert.equal(f.log().filter(entry => entry.action === "EDIT").length, 3);
  const before = f.log().length;
  for (const caller of [{uid: "other-admin", role: "ADMIN"}, {uid: "other-staff", role: "STAFF"}]) {
    f.setCaller(caller);
    await assert.rejects(f.sync({changes: [change("primary_travel", "No", 3, "bad")]}), {code: "permission-denied"});
    await assert.rejects(f.sync({}), {code: "permission-denied"});
  }
  assert.equal(f.log().length, before);
});

test("an edit that conflicts with the owner is recorded too", async t => {
  clock(t);
  const f = prepared(); f.setCaller(staff);
  const {conflicts} = await f.sync({changedOnly: true, changes: [change("primary_travel", "Taxi", 0, "late")]});
  assert.deepEqual(conflicts, ["primary_travel"]);
  assert.deepEqual(f.log().map(({action, sections}) => [action, sections]), [["EDIT", ["primary_travel"]]]);
});

test("an older staff app still gets the whole plan and the log says so", async t => {
  clock(t);
  const f = prepared(); f.setCaller(staff);
  assert.equal(Object.keys((await f.sync({})).plan.fields).length, 2);
  await f.sync({changes: [change("primary_travel", "Train", 1, "old-app")]});
  assert.deepEqual(f.log().map(({action, sections}) => [action, sections]),
      [["READ", ["all"]], ["EDIT", ["primary_travel"]]]);
});

test("the owner and approved safe contacts are not recorded", async t => {
  clock(t);
  const f = prepared();
  await f.sync({});
  f.setCaller({uid: "friend", role: "SAFE_CONTACT"});
  await f.sync({});
  assert.equal(f.log().length, 0);
  await assert.rejects(f.open(), {code: "permission-denied"});
});

test("an unassigned admin needs an open emergency and a reason, and reads only for a short time", async t => {
  clock(t);
  const f = prepared(); f.setCaller(admin);
  await assert.rejects(f.open({reason: REASON}), error =>
    error.code === "failed-precondition" && error.details.reason === "NO_OPEN_EMERGENCY");
  f.records.set("emergencyReports/one", {ownerUid: "owner", createdAt: created(START), resolvedAt: null});
  await assert.rejects(f.open(), error => error.details?.reason === "REASON_REQUIRED");
  for (const reason of ["too short", `  ${"a".repeat(9)}  `, "a".repeat(301), 5]) {
    await assert.rejects(f.open({reason}), {code: "invalid-argument"});
  }
  assert.equal(f.log().length, 0);
  const {plan, emergency, expiresAt} = await f.open({reason: `  ${REASON} `});
  assert.equal(emergency, true);
  assert.equal(expiresAt, START + 30 * 60 * 1000);
  assert.deepEqual(Object.keys(plan.fields), ["primary_destination"]);
  await f.open({section: "primary_travel"});
  assert.deepEqual(f.log().map(({action, reason, sections}) => [action, reason, sections[0]]), [
    ["EMERGENCY_READ", REASON, "primary_destination"], ["EMERGENCY_READ", REASON, "primary_travel"]]);
  // Reading in an emergency never allows an edit or the older whole-plan request.
  await assert.rejects(f.sync({changes: [change("primary_travel", "No", 1, "bad")]}), {code: "permission-denied"});
  await assert.rejects(f.sync({}), {code: "permission-denied"});
  // The reason belongs to the admin who typed it.
  f.setCaller({uid: "other-admin", role: "ADMIN"});
  await assert.rejects(f.open(), error => error.details?.reason === "REASON_REQUIRED");
  f.setCaller(admin);
  t.mock.timers.tick(30 * 60 * 1000);
  await assert.rejects(f.open(), error => error.details?.reason === "REASON_REQUIRED");
  await f.open({reason: REASON});
  assert.equal(f.log().length, 3);
  f.records.get("emergencyReports/one").resolvedAt = created(START);
  await assert.rejects(f.open(), error => error.details?.reason === "NO_OPEN_EMERGENCY");
});

test("staff cannot use an emergency, and an admin cannot reopen an old one to read a plan", async t => {
  clock(t);
  const f = prepared({staffUid: "someone"});
  const day = 24 * 60 * 60 * 1000;
  f.records.set("emergencyReports/one", {ownerUid: "owner", createdAt: created(START - 2 * day), reopenedBy: "admin"});
  f.setCaller(staff);
  await assert.rejects(f.open({reason: REASON}), {code: "permission-denied"});
  f.setCaller(admin);
  await assert.rejects(f.open({reason: REASON}), error => error.details?.reason === "NO_OPEN_EMERGENCY");
  f.records.get("emergencyReports/one").createdAt = created(START - 1000);
  await f.open({reason: REASON});
  f.records.delete("safetyPlans/owner");
  await assert.rejects(f.open({reason: REASON}), error => error.details?.reason === "NO_PLAN");
});

test("access ends with the consultation", async t => {
  clock(t);
  const f = prepared({adminUid: "admin", consultationRequested: false});
  f.setCaller(staff);
  await assert.rejects(f.open(), {code: "permission-denied"});
  f.setCaller(admin);
  await assert.rejects(f.open(), error => error.details?.reason === "NO_OPEN_EMERGENCY");
  await assert.rejects(f.open({section: "all"}), {code: "invalid-argument"});
});
