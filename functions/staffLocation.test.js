// Tests that a point for staff and admins stays only with consent or an open emergency, and never holds back an SOS.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const first = "11111111-1111-4111-8111-111111111111";
const second = "22222222-2222-4222-8222-222222222222";
const point = (extra = {}) => ({name: "Test", latitude: 1, longitude: 2, accuracy: 3, updatedAt: 100, active: true, ...extra});

/** The few Realtime Database calls that are used, held in memory. */
function setup(points = {}) {
  const f = fixture();
  const data = {adminLiveLocations: structuredClone(points), staffLocationConsent: {}, openEmergencies: {}};
  const hooks = {set: async () => {}, get: async () => {}, beforeTransaction: () => {}};
  const pages = [];
  const snapshot = (key, value) => ({
    key, val: () => value ?? null, exists: () => value !== undefined && value !== null,
    child: name => snapshot(name, value?.[name]),
    forEach: action => Object.entries(value || {}).forEach(([name, row]) => { action(snapshot(name, row)); }),
  });
  const query = (group, tests = [], limit = Infinity) => ({
    startAt: key => query(group, [...tests, name => name >= key], limit),
    startAfter: key => query(group, [...tests, name => name > key], limit),
    endAt: key => query(group, [...tests, name => name <= key], limit),
    limitToFirst: count => query(group, tests, count),
    get: async () => {
      const rows = Object.entries(data[group]).sort(([a], [b]) => a < b ? -1 : 1)
        .filter(([name]) => tests.every(check => check(name))).slice(0, limit);
      if (group === "adminLiveLocations") pages.push(rows.length);
      return snapshot(group, Object.fromEntries(rows));
    },
  });
  f.services["./firebaseAdminClient"].database = {ref: group => ({
    orderByKey: () => query(group),
    child: uid => ({
      get: async () => { await hooks.get(group, uid); return snapshot(uid, data[group][uid]); },
      set: async value => {
        await hooks.set(group, uid, value);
        if (value === null) delete data[group][uid]; else data[group][uid] = value;
      },
      transaction: async action => {
        hooks.beforeTransaction(uid);
        assert.equal(action(null), null, "the real client first asks with a value it does not have");
        const next = action(structuredClone(data[group][uid]) ?? null);
        if (next === undefined) return {committed: false};
        if (next === null) delete data[group][uid]; else data[group][uid] = next;
        return {committed: true};
      },
    }),
  })};
  f.users.set("admin", {uid: "admin", customClaims: {role: "ADMIN"}});
  const emergencies = f.load("emergencyReports");
  const staff = f.load("staffLocation");
  const as = (uid, role) => f.setCaller({uid, role, name: uid});
  const report = id => f.records.get(`emergencyReports/${id}`);
  /** Delivers the change of one report the way Firestore does. */
  const deliver = (before, after) => {
    const row = value => ({exists: Boolean(value), get: name => value?.[name]});
    return staff.emergencyLocationAccess({data: {before: row(before), after: row(after)}});
  };
  return {f, data, hooks, pages, emergencies, staff, as, report, deliver, sweep: staff._test.sweep};
}

test("an alert opens the way for its position, and the last resolved one closes it and deletes the point", async () => {
  const s = setup();
  s.as("owner", "USER");
  await s.emergencies.emergencyStart({data: {id: first}});
  assert.equal(s.data.openEmergencies.owner, true);
  await s.emergencies.emergencyStart({data: {id: second}});
  s.data.adminLiveLocations.owner = point();
  s.as("admin", "ADMIN");
  await s.emergencies.emergencyResolve({data: {id: first}});
  assert.equal(s.data.openEmergencies.owner, true, "another emergency is still open");
  assert.ok(s.data.adminLiveLocations.owner);
  // Without consent the point goes although the phone still marks it as live.
  s.hooks.beforeTransaction = () => assert.equal(s.data.openEmergencies.owner, undefined, "the mark goes before the point");
  await s.emergencies.emergencyResolve({data: {id: second}});
  assert.deepEqual(s.data, {adminLiveLocations: {}, staffLocationConsent: {}, openEmergencies: {}});
  await s.emergencies.emergencyReopen({data: {id: second}});
  assert.equal(s.data.openEmergencies.owner, true);
});

test("with consent a phone that still shares keeps its point after the emergency", async () => {
  const s = setup({owner: point()});
  s.data.staffLocationConsent.owner = {version: 1, agreedAt: 1};
  s.as("owner", "USER");
  await s.emergencies.emergencyStart({data: {id: first}});
  s.as("admin", "ADMIN");
  await s.emergencies.emergencyResolve({data: {id: first}});
  assert.ok(s.data.adminLiveLocations.owner);
  assert.deepEqual(s.data.openEmergencies, {});
});

test("an SOS is confirmed when the mark fails or hangs, and the trigger or a retry repairs the mark", async () => {
  const s = setup();
  s.as("owner", "USER");
  s.staff._test.setMarkTimeout(20);
  s.hooks.set = async () => { throw new Error("database down"); };
  const started = await s.emergencies.emergencyStart({data: {id: first}});
  assert.equal(started.adminCount, 1);
  await assert.rejects(s.deliver(undefined, s.report(first)), /database down/, "a failed trigger runs again");
  s.hooks.get = () => new Promise(() => {});
  assert.equal((await s.emergencies.emergencyStart({data: {id: first}})).adminCount, 1);
  assert.deepEqual(s.data.openEmergencies, {});
  s.hooks.get = async () => {};
  s.hooks.set = async () => {};
  await s.deliver(undefined, s.report(first));
  assert.equal(s.data.openEmergencies.owner, true);
  s.data.openEmergencies = {};
  await s.emergencies.emergencyStart({data: {id: first}});
  assert.equal(s.data.openEmergencies.owner, true);
});

test("the trigger finishes a resolve that could not reach the database and ignores other changes", async () => {
  const s = setup({owner: point()});
  s.data.openEmergencies.owner = true;
  s.f.records.set(`emergencyReports/${first}`, {ownerUid: "owner", resolvedAt: 5});
  await s.deliver({ownerUid: "owner", resolvedAt: 5}, {ownerUid: "owner", resolvedAt: 5, mediaId: "file"});
  assert.ok(s.data.adminLiveLocations.owner);
  await s.deliver({ownerUid: "owner"}, s.report(first));
  assert.deepEqual(s.data, {adminLiveLocations: {}, staffLocationConsent: {}, openEmergencies: {}});
});

test("an alert that is resolved while the mark is written leaves no mark behind", async () => {
  const s = setup();
  s.f.records.set(`emergencyReports/${first}`, {ownerUid: "owner"});
  s.hooks.set = async (_, __, value) => { if (value) s.report(first).resolvedAt = 5; };
  await s.staff.allowEmergencyLocation("owner");
  assert.deepEqual(s.data.openEmergencies, {});
});

test("the sweep removes only points without consent and without an open emergency", async () => {
  const s = setup({agreed: point(), old: point(), silent: point({active: false}), sos: point(), ended: point()});
  s.data.staffLocationConsent.agreed = {version: 1, agreedAt: 1};
  s.data.openEmergencies.ended = true;
  // This emergency was open before the marks existed.
  s.f.records.set(`emergencyReports/${first}`, {ownerUid: "sos"});
  s.f.records.set(`emergencyReports/${second}`, {ownerUid: "ended", resolvedAt: 5});
  assert.deepEqual(await s.sweep(), {removed: 3, failed: 0});
  assert.deepEqual(Object.keys(s.data.adminLiveLocations).sort(), ["agreed", "sos"]);
  assert.deepEqual(s.data.openEmergencies, {sos: true});
});

test("the sweep reads page by page, and one failure does not stop the others", async () => {
  const s = setup();
  const total = s.staff._test.PAGE + 5;
  for (let index = 0; index < total; index++) s.data.adminLiveLocations[`user-${String(index).padStart(4, "0")}`] = point();
  s.hooks.beforeTransaction = uid => { if (uid === "user-0003") throw new Error("one bad point"); };
  assert.deepEqual(await s.sweep(), {removed: total - 1, failed: 1});
  assert.deepEqual(Object.keys(s.data.adminLiveLocations), ["user-0003"]);
  assert.deepEqual(s.pages, [s.staff._test.PAGE, 5]);
});

test("the sweep leaves a point alone that arrived after it was read", async () => {
  const s = setup({owner: point()});
  s.hooks.beforeTransaction = () => { s.data.adminLiveLocations.owner = point({updatedAt: 200}); };
  assert.deepEqual(await s.sweep(), {removed: 0, failed: 0});
  assert.equal(s.data.adminLiveLocations.owner.updatedAt, 200);
});
