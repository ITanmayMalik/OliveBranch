// Tests the admin directory summary for self sign-up accounts and which accounts are marked protected.
const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

function prepared() {
  const f = fixture();
  f.users.set("self", {uid: "self", displayName: "self_signup", customClaims: {role: "USER"}});
  f.records.set("accountDirectory/self_signup", {uid: "self", username: "self_signup", role: "USER"});
  f.profiles.set("self", {username: "self_signup", fullName: "Sample Person", dob: "1990-01-01", language: "English",
    address: {city: "Sample City"}, email: "self@example.invalid", phone: "555-0100"});
  return f;
}

test("finished onboarding fills the caller's own directory row", async () => {
  const f = prepared();
  const api = f.load("publicAccounts");
  f.profiles.get("self").triggerHash = "a".repeat(64);
  assert.deepEqual(await api.syncAccountSummary({auth: {uid: "self"}}), {updated: true});
  // An older app may upload the secret word's check value with every save. It is taken out again here.
  assert.equal(f.profiles.get("self").triggerHash, "");
  const row = f.records.get("accountDirectory/self_signup");
  assert.equal(row.fullName, "Sample Person");
  assert.equal(row.contactEmail, "self@example.invalid");
  assert.equal(row.phone, "555-0100");
  assert.equal(row.profileComplete, true);
  assert.equal(row.role, "USER");
});

test("the summary needs a sign-in and never writes another account's row", async () => {
  const f = prepared();
  const api = f.load("publicAccounts");
  await assert.rejects(api.syncAccountSummary({}), {code: "unauthenticated"});
  f.records.set("accountDirectory/self_signup", {uid: "someone_else", username: "self_signup", role: "USER"});
  assert.deepEqual(await api.syncAccountSummary({auth: {uid: "self"}}), {updated: false});
  assert.equal(f.records.get("accountDirectory/self_signup").fullName, undefined);
});

test("accounts the server refuses to delete are listed as protected", async () => {
  const f = prepared();
  f.users.set("admin", {uid: "admin", customClaims: {role: "ADMIN"}});
  f.users.set("owner", {uid: "owner", customClaims: {role: "STAFF", owner: true}});
  f.records.set("accountDirectory/owner_staff", {uid: "owner", username: "owner_staff", role: "STAFF"});
  f.records.set("accountDirectory/olivestaff", {uid: "reserved", username: "olivestaff", role: "STAFF"});
  f.setCaller({uid: "admin", role: "ADMIN"});
  const api = f.load("adminAccounts");
  const {accounts} = await api.adminListAccounts({auth: {uid: "admin"}, data: {view: "ACCOUNTS"}});
  const protectedByName = Object.fromEntries(accounts.map(value => [value.username, value.protected]));
  assert.deepEqual(protectedByName, {olivestaff: true, owner_staff: true, self_signup: false});
});
