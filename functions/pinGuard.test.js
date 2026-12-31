const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const id = "pin-guard-000000001", proof = `${"A".repeat(43)}=`, bad = `${"B".repeat(43)}=`;
function setup() {
  const f = fixture(), api = f.load("pinGuard");
  f.users.set("u1", {uid: "u1", customClaims: {role: "USER"}});
  const auth = {uid: "u1", token: {auth_time: Math.floor(Date.now() / 1000)}};
  return {...f, set: (value = proof) => api.pinGuardSet({auth, data: {id, proof: value}}),
    check: (value = proof) => api.pinGuardCheck({auth, data: {id, proof: value}})};
}

test("only the right PIN gets the server's half, and it is never replaced", async () => {
  const f = setup();
  const {share} = await f.set();
  assert.deepEqual(await f.check(), {share});
  assert.deepEqual(await f.check(bad), {remaining: 4});
  await assert.rejects(f.set(bad), {code: "already-exists"});
});

test("wrong PINs bring longer waits and in the end block the PIN", async (t) => {
  t.mock.timers.enable({apis: ["Date"], now: Date.now()});
  const f = setup();
  await f.set();
  const waits = [];
  for (let guess = 1; guess < 20; guess++) {
    const answer = await f.check(bad);
    if (answer.waitMs) {
      waits.push(answer.waitMs);
      assert.ok((await f.check()).waitMs, "the right PIN waits too");
      t.mock.timers.tick(answer.waitMs);
    }
  }
  assert.deepEqual(waits, [30_000, 60_000, 120_000]);
  assert.deepEqual(await f.check(bad), {blocked: true});
  assert.deepEqual(await f.check(), {blocked: true});
});
