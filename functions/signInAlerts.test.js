const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const NOW = 1_700_000_000_000;
const AT = NOW / 1000;

function setup({role = "USER", age = 86_400_000} = {}) {
  const f = fixture({_params: {SMTP_USER: "donotreply@yourolivebranch.ca", SMTP_PASS: "secret-pass"}});
  const sent = [];
  f.load("emailService")._test._setTransportFactory(() => ({sendMail: async (mail) => { sent.push(mail); return {}; }}));
  const notifications = f.load("emailNotifications");
  const alerts = f.load("signInAlerts");
  let now = NOW;
  alerts._test.runtime.now = () => now;
  notifications._test._setRuntimeOverrides({now: () => now});
  const user = {uid: "u1", customClaims: {role}, metadata: {creationTime: new Date(NOW - age).toUTCString()}};
  f.users.set("u1", {...user, disabled: false});
  f.profiles.set("u1", {username: "one", email: "u1@example.com", emailCommunicationConsent: true, coverType: "ZEN"});
  f.setCaller({uid: "u1", role});
  const signIn = (at = AT, extra = {}) => alerts.signInAlertBeforeSignIn({
    data: user, eventId: `event-${at}`, timestamp: new Date(at * 1000).toUTCString(),
    additionalUserInfo: {providerId: "password"}, ...extra,
  });
  const request = (deviceId, at) => ({auth: {uid: "u1", token: {auth_time: at}}, data: {deviceId, platform: "APP"}});
  return {
    ...f, sent, alerts, signIn, user,
    report: (deviceId, at = AT) => notifications.recordDeviceSignIn(request(deviceId, at)),
    list: (deviceId, at) => f.load("accountDevices").accountDevices(request(deviceId, at)),
    sweep: async (minutes = 6) => { now += minutes * 60_000; await alerts.signInAlertSweep(); },
    queued: () => [...f.records.keys()].filter((key) => key.startsWith("signInChecks/")).length,
  };
}

test("a sign-in that no device reports is warned about once, after the grace period, under the cover name", async () => {
  const f = setup();
  assert.equal(await f.signIn(), undefined);
  await f.sweep(4);
  assert.equal(f.sent.length, 0);
  await f.sweep(2);
  await f.sweep();
  assert.equal(f.sent.length, 1);
  assert.equal(f.sent[0].subject, "Zen: Sign-in notice");
  assert.doesNotMatch(f.sent[0].text, /Olive Branch/);
  assert.equal(f.queued(), 0);
  // A report that arrives late does not warn a second time.
  await f.report("android_device_00001", AT - 1000);
  await f.report("android_device_00002", AT + 1);
  assert.equal(f.sent.length, 1);
});

test("a new device that reports itself gets one warning in total, a known device none", async () => {
  const f = setup();
  await f.signIn(AT - 1000);
  await f.report("android_device_00001", AT - 1000);
  await f.sweep();
  assert.equal(f.sent.length, 0);
  await f.signIn(AT);
  await f.report("android_device_00002", AT + 1);
  await f.sweep();
  assert.equal(f.sent.length, 1);
  // The known device confirms its password again and only asks for the list.
  await f.signIn(AT + 500);
  await f.list("android_device_00001", AT + 500);
  await f.sweep(20);
  assert.equal(f.sent.length, 1);
  // A device ID that is not on record covers nothing.
  await f.signIn(AT + 900);
  await f.list("made_up_device_00001", AT + 900);
  await f.sweep(70);
  assert.equal(f.sent.length, 2);
});

test("a removed device returning with its old ID gets a fresh warning only once", async () => {
  const f = setup();
  await f.report("android_device_00001", AT - 1000);
  const id = "android_device_00002";
  await f.report(id, AT - 500);
  assert.equal(f.sent.length, 1);
  f.records.delete("accountLoginDevices/u1/devices/" + id);
  await f.signIn();
  await f.report(id);
  await f.report(id);
  await f.sweep();
  assert.equal(f.sent.length, 2);
});

test("a warning that the reporting call could not send is sent by the sweep", async () => {
  const f = setup();
  await f.report("android_device_00001", AT - 1000);
  const service = f.load("emailService");
  service._test._setTransportFactory(() => ({sendMail: async () => { throw new Error("SMTP down"); }}));
  await f.signIn();
  await f.report("android_device_00002");
  await f.sweep();
  assert.equal(f.queued(), 1);
  service._test._setTransportFactory(() => ({sendMail: async (mail) => { f.sent.push(mail); return {}; }}));
  await f.sweep(1);
  assert.equal(f.sent.length, 1);
  assert.equal(f.records.get("accountLoginDevices/u1/devices/android_device_00002").noticeDue, undefined);
  assert.equal(f.queued(), 0);
});

test("staff, guests, custom sign-ins and new accounts are not queued", async () => {
  for (const options of [{role: "STAFF"}, {role: "ADMIN"}, {role: "SAFE_CONTACT"}, {age: 60_000}]) {
    const f = setup(options);
    await f.signIn();
    assert.equal(f.queued(), 0);
  }
  for (const providerId of ["anonymous", "custom"]) {
    const f = setup();
    await f.signIn(AT, {additionalUserInfo: {providerId}});
    assert.equal(f.queued(), 0);
  }
});

test("a failing or hanging database never fails the sign-in", async () => {
  const f = setup();
  const {db} = f;
  const collection = db.collection;
  f.alerts._test.runtime.writeTimeout = 10;
  for (const set of [async () => { throw new Error("down"); }, () => new Promise(() => {})]) {
    db.collection = () => ({doc: () => ({set})});
    assert.equal(await f.signIn(), undefined);
  }
  db.collection = collection;
  assert.equal(await f.alerts.signInAlertBeforeSignIn({}), undefined);
});
