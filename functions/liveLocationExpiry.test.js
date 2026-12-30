// Tests that the server closes ended live location shares, keeps only the last place, and never touches running ones.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const NOW = 1_800_000_000_000;
const MINUTE = 60_000;
const share = (extra = {}) => ({ciphertext: "locked", updatedAt: NOW - 1_000, active: true, authorized: {friend: true}, ...extra});
const timed = (expiresAt, extra = {}) => share({expiresAt, trailExpiresAt: expiresAt, ...extra});
/** What must be left of a share after its end. */
const kept = (expiresAt, extra = {}) => share({expiresAt, active: false, ...extra});
const points = () => ({1: {ciphertext: "locked", updatedAt: 1}, 2: {ciphertext: "locked", updatedAt: 2}});

/** The few Realtime Database calls the sweep uses, held in memory. */
function setup(locations, trails = {}) {
  const data = {liveLocations: structuredClone(locations), liveLocationTrails: structuredClone(trails)};
  const hooks = {beforeTransaction: () => {}, beforeTrailUpdate: () => {}};
  const snapshot = (key, value) => ({
    key, val: () => value ?? null, child: name => snapshot(name, value?.[name]),
    numChildren: () => Object.keys(value || {}).length,
  });
  let reads = 0;
  const order = field => (left, right) => {
    const [a, b] = [left[1][field] ?? null, right[1][field] ?? null];
    if (a !== b) return a === null ? -1 : b === null ? 1 : a - b;
    return left[0] < right[0] ? -1 : 1;
  };
  const query = (field, tests, limit = Infinity) => {
    const mark = (value, key) => [key ?? "", {[field]: value}];
    const compare = order(field);
    return {
      startAt: value => query(field, [...tests, row => compare(row, mark(value)) >= 0], limit),
      startAfter: (value, key) => query(field, [...tests, row => compare(row, mark(value, key)) > 0], limit),
      endAt: value => query(field, [...tests, row => compare(row, mark(value, "\uffff")) <= 0], limit),
      limitToFirst: count => query(field, tests, count),
      get: async () => {
        const rows = Object.entries(data.liveLocations).sort(compare).filter(row => tests.every(check => check(row))).slice(0, limit);
        reads += rows.length;
        return {numChildren: () => rows.length, forEach: action => rows.forEach(([key, value]) => { action(snapshot(key, value)); })};
      },
    };
  };
  const node = (group, uid) => ({
    get: async () => snapshot(uid, structuredClone(data[group][uid])),
    update: async change => {
      hooks.beforeTrailUpdate(uid);
      for (const key of Object.keys(change)) delete data[group][uid]?.[key];
    },
    transaction: async action => {
      hooks.beforeTransaction(uid);
      // The real client first asks with a local value it does not have.
      assert.equal(action(null), null);
      const next = action(structuredClone(data[group][uid]) ?? null);
      if (next === undefined) return {committed: false};
      if (next === null) delete data[group][uid]; else data[group][uid] = next;
      return {committed: true};
    },
  });
  const f = fixture();
  f.services["./firebaseAdminClient"].database = {ref: path => path
    ? {orderByChild: name => query(name, [])}
    : {child: group => ({child: uid => node(group, uid)})}};
  const api = f.load("liveLocationExpiry");
  api._test.setNow(() => NOW);
  return {data, hooks, api, sweep: api._test.sweep, reads: () => { const count = reads; reads = 0; return count; }};
}

test("at the end the trail goes, only the last place stays, and running shares are not touched", async () => {
  const offline = timed(NOW + MINUTE, {active: false, updatedAt: NOW - 60 * MINUTE});
  const f = setup({
    ended: timed(NOW - 1), exact: timed(NOW), silent: timed(NOW - 1, {active: false}), running: timed(NOW + 1), offline,
  }, {ended: points(), silent: points(), running: points()});
  assert.deepEqual(await f.sweep(), {closed: 3, failed: 0});
  assert.deepEqual(f.data.liveLocations, {
    ended: kept(NOW - 1), exact: kept(NOW), silent: kept(NOW - 1), running: timed(NOW + 1), offline,
  });
  assert.deepEqual(f.data.liveLocationTrails, {ended: {}, silent: {}, running: points()});
});

test("a kept last place is not read again by later runs", async () => {
  const f = setup({owner: timed(NOW - 1)}, {owner: points()});
  await f.sweep();
  f.reads();
  assert.deepEqual(await f.sweep(), {closed: 0, failed: 0});
  assert.equal(f.reads(), 0);
  assert.deepEqual(f.data.liveLocations.owner, kept(NOW - 1));
});

test("a share that was stopped or never had a place leaves nothing", async () => {
  const f = setup({stopped: timed(NOW - 1), empty: timed(NOW - 1, {ciphertext: "pending"})}, {stopped: points()});
  // The person taps Stop while the sweep is busy with the same share.
  f.hooks.beforeTransaction = uid => { if (uid === "stopped") delete f.data.liveLocations.stopped; };
  await f.sweep();
  assert.deepEqual(f.data.liveLocations, {});
});

test("a share from an older app version is removed once it is stopped or silent for five minutes", async () => {
  const f = setup({
    stopped: share({active: false}), silent: share({updatedAt: NOW - 5 * MINUTE}), fresh: share({updatedAt: NOW - 4 * MINUTE}),
  }, {stopped: points()});
  assert.deepEqual(await f.sweep(), {closed: 2, failed: 0});
  assert.deepEqual(Object.keys(f.data.liveLocations), ["fresh"]);
  assert.deepEqual(f.data.liveLocationTrails.stopped, {});
});

test("a share that starts again during the sweep keeps running", async () => {
  const f = setup({owner: timed(NOW - 1)}, {owner: points()});
  const restarted = timed(NOW + 60 * MINUTE);
  f.hooks.beforeTrailUpdate = uid => {
    f.data.liveLocations[uid] = restarted;
    f.data.liveLocationTrails[uid].new = {ciphertext: "locked", updatedAt: NOW};
  };
  assert.deepEqual(await f.sweep(), {closed: 0, failed: 0});
  assert.deepEqual(f.data.liveLocations.owner, restarted);
  assert.deepEqual(Object.keys(f.data.liveLocationTrails.owner), ["new"]);
});

test("many running shares never hide an ended one, and one failure does not stop the rest", async () => {
  const locations = {};
  for (let index = 0; index < 450; index++) locations[`run-${String(index).padStart(3, "0")}`] = share();
  locations["z-ended"] = share({active: false});
  locations["z-broken"] = timed(5);
  const f = setup(locations);
  f.hooks.beforeTransaction = uid => { if (uid === "z-broken") throw Object.assign(new Error("down"), {code: "unavailable"}); };
  const original = console.error, logs = [];
  console.error = line => logs.push(line);
  try {
    assert.deepEqual(await f.sweep(), {closed: 1, failed: 1});
  } finally { console.error = original; }
  assert.equal(Object.keys(f.data.liveLocations).length, 451);
  // The log says that something failed, never whose share it was.
  assert.deepEqual(logs, ['{"event":"live_location_expiry_failed","code":"unavailable"}']);
});

test("only the scheduled function is exported for deployment", () => {
  assert.deepEqual(Object.keys(setup({}).api), ["liveLocationExpiry"]);
});
