// Tests that ended live location shares are removed by the server, and that running or restarted ones never are.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const NOW = 1_800_000_000_000;
const MINUTE = 60_000;
const share = (extra = {}) => ({ciphertext: "locked", updatedAt: NOW - 1_000, active: true, authorized: {friend: true}, ...extra});
const points = () => ({1: {ciphertext: "locked", updatedAt: 1}, 2: {ciphertext: "locked", updatedAt: 2}});

/** The few Realtime Database calls the sweep uses, held in memory. */
function setup(locations, trails = {}) {
  const data = {liveLocations: structuredClone(locations), liveLocationTrails: structuredClone(trails)};
  const hooks = {beforeTransaction: () => {}, beforeTrailUpdate: () => {}};
  const snapshot = (key, value) => ({
    key, val: () => value ?? null, child: name => snapshot(name, value?.[name]),
    numChildren: () => Object.keys(value || {}).length,
  });
  const order = (left, right) => {
    const [a, b] = [left[1].expiresAt ?? null, right[1].expiresAt ?? null];
    if (a !== b) return a === null ? -1 : b === null ? 1 : a - b;
    return left[0] < right[0] ? -1 : 1;
  };
  const query = (tests, limit = Infinity) => {
    const mark = (value, key) => ["", {expiresAt: value}].with(0, key ?? "");
    return {
      startAt: value => query([...tests, row => order(row, mark(value)) >= 0], limit),
      startAfter: (value, key) => query([...tests, row => order(row, mark(value, key)) > 0], limit),
      endAt: value => query([...tests, row => order(row, mark(value, "\uffff")) <= 0], limit),
      limitToFirst: count => query(tests, count),
      get: async () => {
        const rows = Object.entries(data.liveLocations).sort(order).filter(row => tests.every(check => check(row))).slice(0, limit);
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
      delete data[group][uid];
      return {committed: true};
    },
  });
  const f = fixture();
  f.services["./firebaseAdminClient"].database = {ref: path => path
    ? {orderByChild: name => { assert.equal(name, "expiresAt"); return query([]); }}
    : {child: group => ({child: uid => node(group, uid)})}};
  const api = f.load("liveLocationExpiry");
  api._test.setNow(() => NOW);
  return {data, hooks, api, sweep: api._test.sweep};
}

test("the sweep removes ended shares with their trails and keeps running ones", async () => {
  const f = setup({
    ended: share({expiresAt: NOW - 1}), exact: share({expiresAt: NOW}), running: share({expiresAt: NOW + 1}),
    offline: share({expiresAt: NOW + MINUTE, active: false, updatedAt: NOW - 60 * MINUTE}),
  }, {ended: points(), running: points()});
  assert.deepEqual(await f.sweep(), {removed: 2, failed: 0});
  assert.deepEqual(Object.keys(f.data.liveLocations), ["running", "offline"]);
  assert.deepEqual(f.data.liveLocationTrails.ended, {});
  assert.deepEqual(f.data.liveLocationTrails.running, points());
});

test("a share from an older app version is removed once it is stopped or silent for five minutes", async () => {
  const f = setup({
    stopped: share({active: false}), silent: share({updatedAt: NOW - 5 * MINUTE}), fresh: share({updatedAt: NOW - 4 * MINUTE}),
  }, {stopped: points()});
  assert.deepEqual(await f.sweep(), {removed: 2, failed: 0});
  assert.deepEqual(Object.keys(f.data.liveLocations), ["fresh"]);
  assert.deepEqual(f.data.liveLocationTrails.stopped, {});
});

test("a share that starts again during the sweep is never removed", async () => {
  const f = setup({owner: share({expiresAt: NOW - 1})}, {owner: points()});
  const restarted = share({expiresAt: NOW + 60 * MINUTE});
  f.hooks.beforeTrailUpdate = uid => {
    f.data.liveLocations[uid] = restarted;
    f.data.liveLocationTrails[uid].new = {ciphertext: "locked", updatedAt: NOW};
  };
  assert.deepEqual(await f.sweep(), {removed: 0, failed: 0});
  assert.deepEqual(f.data.liveLocations.owner, restarted);
  assert.deepEqual(Object.keys(f.data.liveLocationTrails.owner), ["new"]);
});

test("many running shares never hide an ended one, and one failure does not stop the rest", async () => {
  const locations = {};
  for (let index = 0; index < 450; index++) locations[`run-${String(index).padStart(3, "0")}`] = share();
  locations["z-ended"] = share({active: false});
  locations["z-broken"] = share({expiresAt: 5});
  const f = setup(locations);
  f.hooks.beforeTransaction = uid => { if (uid === "z-broken") throw Object.assign(new Error("down"), {code: "unavailable"}); };
  const original = console.error, logs = [];
  console.error = line => logs.push(line);
  try {
    assert.deepEqual(await f.sweep(), {removed: 1, failed: 1});
  } finally { console.error = original; }
  assert.equal(Object.keys(f.data.liveLocations).length, 451);
  // The log says that something failed, never whose share it was.
  assert.deepEqual(logs, ['{"event":"live_location_expiry_failed","code":"unavailable"}']);
});

test("only the scheduled function is exported for deployment", () => {
  assert.deepEqual(Object.keys(setup({}).api), ["liveLocationExpiry"]);
});
