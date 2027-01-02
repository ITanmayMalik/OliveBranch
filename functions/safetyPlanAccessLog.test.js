const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");
const sealed = require("./test-support/sealed.cjs");

const START = Date.UTC(2026, 0, 5, 12, 0, 0);
const REASON = "Checking where the person planned to go.";
const clock = (t, now = START) => t.mock.timers.enable({apis: ["Date"], now});
const staff = {uid: "staff", role: "STAFF", name: "sam_staff"};
const admin = {uid: "admin", role: "ADMIN", name: "ada_admin"};
const created = millis => ({toMillis: () => millis});
const field = value => ({value, revision: 1, mutationId: `${value}-1`});
// Devices send only sealed text.
const change = (key, value, revision, mutationId) => ({key, value: sealed(value), revision, mutationId});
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
    assert.equal(f.records.get("safetyPlans/owner").fields[key].value, sealed(`New ${key}`));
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

test("an unassigned admin never reads a plan, also during an emergency", async t => {
  clock(t);
  const f = prepared(); f.setCaller(admin);
  f.records.set("emergencyReports/one", {ownerUid: "owner", createdAt: created(START), resolvedAt: null});
  await assert.rejects(f.open({reason: REASON}), error => error.details.reason === "SOS_COPY_ONLY");
  await assert.rejects(f.sync({}), {code: "permission-denied"});
  assert.equal(f.log().length, 0);
});

test("access ends with the consultation", async t => {
  clock(t);
  const f = prepared({adminUid: "admin", consultationRequested: false});
  f.setCaller(staff);
  await assert.rejects(f.open(), {code: "permission-denied"});
  f.setCaller(admin);
  await assert.rejects(f.open(), error => error.details?.reason === "SOS_COPY_ONLY");
  await assert.rejects(f.open({section: "all"}), {code: "invalid-argument"});
});
