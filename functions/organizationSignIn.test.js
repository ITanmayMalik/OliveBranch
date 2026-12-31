const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const REAL = "private.staff@example.invalid", PASSWORD = "Right-password1!";
function setup({key = "server-key"} = {}) {
  const f = fixture({_params: {ORG_SIGN_IN_API_KEY: key}});
  f.services["./accountStorage"].lockedOrganizationAlias = async () => REAL;
  const signIn = f.load("organizationSignIn"), {resolveOrganizationLogin} = f.load("organizationAccounts");
  const checked = [], waits = [];
  signIn.runtime.wait = async (ms) => { waits.push(ms); };
  signIn.runtime.fetch = async (url, options) => {
    const {email, password} = JSON.parse(options.body);
    checked.push(email);
    return {ok: email === REAL && password === PASSWORD};
  };
  f.records.set("accountDirectory/staff_name", {uid: "staff", role: "STAFF"});
  const {organizationEmailKey} = f.load("accountPolicy");
  f.records.set(`organizationLoginAliases/${organizationEmailKey("contact@example.invalid")}`,
    {uid: "staff", role: "STAFF", authEmail: REAL});
  const ask = (data, address = "10.0.0.1") => resolveOrganizationLogin({
    data: {role: "STAFF", ...data}, rawRequest: {headers: {"x-forwarded-for": `1.1.1.1, ${address}`}},
  });
  return {...f, ask, checked, waits, signIn};
}

test("only the right password returns the real login address", async () => {
  const f = setup();
  for (const identifier of ["staff_name", " STAFF_NAME ", "contact@example.invalid"]) {
    assert.deepEqual(await f.ask({identifier, password: PASSWORD}), {authEmail: REAL});
  }
});

test("known and unknown logins get the same answer, the same work and the same wait", async () => {
  const cases = [
    ["known username", {identifier: "staff_name", password: "wrong"}, "staff_name@staff.olive.invalid"],
    ["unknown username", {identifier: "nobody_here", password: "wrong"}, "nobody_here@staff.olive.invalid"],
    ["known email", {identifier: "contact@example.invalid", password: "wrong"}, "contact@example.invalid"],
    ["unknown email", {identifier: "nobody@example.invalid", password: "wrong"}, "nobody@example.invalid"],
    ["another role", {identifier: "staff_name", role: "ADMIN", password: PASSWORD}, "staff_name@admin.olive.invalid"],
  ];
  for (const [name, data, authEmail] of cases) {
    const f = setup();
    assert.deepEqual(await f.ask(data), {authEmail}, name);
    assert.equal(f.checked.length, 1, name);
    assert.deepEqual(f.waits, [f.signIn.runtime.minimum], name);
  }
  // Older apps send no password, so they learn nothing either.
  const f = setup();
  assert.deepEqual(await f.ask({identifier: "staff_name"}), {authEmail: "staff_name@staff.olive.invalid"});
  assert.deepEqual(await f.ask({identifier: "nobody_here"}), {authEmail: "nobody_here@staff.olive.invalid"});
});

test("a failure that only real accounts can cause is not shown", async () => {
  const f = setup();
  f.signIn.runtime.fetch = async () => { throw new Error("offline"); };
  assert.deepEqual(await f.ask({identifier: "staff_name", password: PASSWORD}), {authEmail: "staff_name@staff.olive.invalid"});
  const unset = setup({key: ""});
  assert.deepEqual(await unset.ask({identifier: "staff_name", password: PASSWORD}), {authEmail: "staff_name@staff.olive.invalid"});
});

test("attempts are limited alike for known and unknown logins, and only for the address that made them", async () => {
  const f = setup();
  for (const identifier of ["staff_name", "nobody_here"]) {
    for (let count = 0; count < f.signIn.LIMITS.login.count; count++) await f.ask({identifier, password: "wrong"});
    await assert.rejects(f.ask({identifier, password: PASSWORD}), {code: "resource-exhausted"});
  }
  assert.deepEqual(await f.ask({identifier: "staff_name", password: PASSWORD}, "10.0.0.2"), {authEmail: REAL});
  const stored = JSON.stringify([...f.records].filter(([path]) => path.startsWith("organizationLoginAttempts/")));
  assert.doesNotMatch(stored, /staff_name|10\.0\.0/);
  for (const [path, row] of f.records) if (path.startsWith("organizationLoginAttempts/")) row.expiresAt = 1;
  await f.signIn.deleteOldAttempts();
  assert.equal([...f.records.keys()].some((path) => path.startsWith("organizationLoginAttempts/")), false);
});

test("impossible input is refused without a lookup", async () => {
  const f = setup();
  await assert.rejects(f.ask({identifier: "staff_name", role: "USER"}), {code: "invalid-argument"});
  await assert.rejects(f.ask({identifier: "bad@"}), {code: "invalid-argument"});
  assert.equal(f.checked.length, 0);
});

test("a deploy is refused until the sign-in key is set", () => {
  const fs = require("node:fs"), os = require("node:os"), path = require("node:path");
  const {missingSettings} = require("./scripts/check-deploy-settings");
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), "settings-"));
  try {
    assert.deepEqual(missingSettings(directory, "demo"), ["ORG_SIGN_IN_API_KEY"]);
    fs.writeFileSync(path.join(directory, ".env"), "ORG_SIGN_IN_API_KEY=\n");
    assert.deepEqual(missingSettings(directory, "demo"), ["ORG_SIGN_IN_API_KEY"]);
    fs.writeFileSync(path.join(directory, ".env.demo"), "ORG_SIGN_IN_API_KEY=server-key\n");
    assert.deepEqual(missingSettings(directory, "demo"), []);
    const functions = path.join(directory, "functions");
    fs.mkdirSync(functions);
    fs.writeFileSync(path.join(directory, ".firebaserc"), JSON.stringify({projects: {live: "demo"}}));
    fs.writeFileSync(path.join(functions, ".env.live"), "export ORG_SIGN_IN_API_KEY=server-key\n");
    assert.deepEqual(missingSettings(functions, "demo"), []);
  } finally {
    fs.rmSync(directory, {recursive: true, force: true});
  }
});

test("an IPv6 caller is counted by its /64, an IPv4 caller by its address", () => {
  const {callerAddress} = setup().signIn;
  const of = (address) => callerAddress({rawRequest: {headers: {"x-forwarded-for": address}}});
  assert.equal(of("2001:db8:1:2::1"), of("2001:0DB8:0001:0002:ffff:ffff:ffff:ffff"));
  assert.notEqual(of("2001:db8:1:2::1"), of("2001:db8:1:3::1"));
  assert.equal(of("::ffff:203.0.113.5"), "203.0.113.5");
  assert.equal(of("203.0.113.5"), "203.0.113.5");
});
