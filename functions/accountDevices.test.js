const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const PHONE = "phone-install-000001", LAPTOP = "laptop-browser-00001", THIEF = "other-install-000001";
const now = () => Math.floor(Date.now() / 1000);
const publicKey = (name) => Buffer.from(`public key of ${name}`).toString("base64");

function setup(role = "USER") {
  const f = fixture();
  f.users.set("u1", {uid: "u1", displayName: "olive_one", customClaims: {role}});
  f.profiles.set("u1", {username: "olive_one", role});
  // Real server times, so that "moments apart" can be told from "long ago".
  let clock = Date.now();
  f.services["./firebaseAdminClient"].FieldValue.serverTimestamp = () => { const at = clock++; return {toMillis: () => at}; };
  const api = f.load("accountDevices"), {recordDeviceSignIn} = f.load("emailNotifications");
  const auth = (authTime = now()) => ({uid: "u1", token: {auth_time: authTime}});
  const keyId = (name) => api._test.chatKeyId(publicKey(name));
  const event = (params, before, after) => ({params, data: {
    before: {exists: Boolean(before), data: () => before}, after: {exists: Boolean(after), data: () => after}}});
  return {...f, api, auth, keyId,
    signIn: (deviceId, extra = {}, platform = "APP") =>
      recordDeviceSignIn({auth: auth(), data: {deviceId, platform, registerOnly: false, ...extra}}),
    async publish(name, platform = "ANDROID", {primary = false, id = keyId(name)} = {}) {
      const path = `messageDirectory/olive_one/devices/${id}`, before = f.records.get(path);
      const row = {uid: "u1", deviceId: id, publicKey: publicKey(name), platform};
      if (primary || !f.records.has("messageDirectory/olive_one")) {
        f.records.set("messageDirectory/olive_one", {uid: "u1", username: "olive_one", publicKey: publicKey(name)});
      }
      f.records.set(path, row);
      await api.accountDeviceKeyWritten(event({username: "olive_one", deviceId: id}, before, row));
    },
    list: async (deviceId) => (await api.accountDevices({auth: auth(), data: {deviceId}})).devices,
    confirm: (deviceId, id) => api.accountDeviceConfirm({auth: auth(), data: {deviceId, id}}),
    remove: (deviceId, id, authTime) => api.accountDeviceRemove({auth: auth(authTime), data: {deviceId, id}}),
  };
}
const warnings = (devices) => devices.filter((device) => device.warn);

test("devices an account already had are listed without a warning, for every role", async () => {
  for (const role of ["USER", "SAFE_CONTACT", "STAFF", "ADMIN"]) {
    const f = setup(role);
    for (const id of [PHONE, LAPTOP]) f.records.set(`accountLoginDevices/u1/devices/${id}`, {uid: "u1", deviceId: id, platform: "APP"});
    f.records.set("messageDirectory/olive_one", {uid: "u1", publicKey: publicKey("old phone")});
    f.records.set(`messageDirectory/olive_one/devices/${f.keyId("old phone")}`, {uid: "u1", publicKey: publicKey("old phone"), platform: "ANDROID"});
    await f.signIn(PHONE, {name: "Pixel 9", registerOnly: true});
    const devices = await f.list(PHONE);
    assert.equal(devices.length, 3);
    assert.deepEqual(warnings(devices), []);
    assert.equal(devices[0].thisDevice, true);
    assert.equal(devices[0].name, "Pixel 9");
  }
});

test("the list never gives out the sign-in ID of another device", async () => {
  const f = setup();
  await f.signIn(PHONE); await f.signIn(LAPTOP, {}, "WEB");
  assert.doesNotMatch(JSON.stringify(await f.list(LAPTOP)), new RegExp(`${PHONE}|${LAPTOP}`));
});

test("a new device warns the others until a known device answers, and never approves itself", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")}); await f.publish("phone");
  assert.deepEqual(warnings(await f.list(PHONE)), []);
  // registerOnly is the client's own word and must not hide a device.
  await f.signIn(LAPTOP, {name: "Chrome on Windows", registerOnly: true, messageDeviceId: f.keyId("laptop")}, "WEB");
  await f.publish("laptop", "WEB");
  const [entry] = warnings(await f.list(PHONE));
  assert.equal(entry.name, "Chrome on Windows");
  assert.equal((await f.list(PHONE)).length, 2, "a sign-in and its chat key are one device");
  assert.deepEqual(warnings(await f.list(LAPTOP)), []);
  await assert.rejects(f.confirm(LAPTOP, entry.id), {code: "failed-precondition"});
  // A second new device can quiet its own screen only.
  await f.signIn(THIEF);
  await f.confirm(THIEF, entry.id);
  assert.equal(warnings(await f.list(THIEF)).length, 0);
  assert.equal(warnings(await f.list(PHONE)).length, 2);
  await f.confirm(PHONE, entry.id);
  assert.equal(warnings(await f.list(PHONE)).length, 1);
});

test("a chat key without a recorded sign-in is listed and warned about", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")}); await f.publish("phone");
  await f.publish("hidden");
  const [entry] = warnings(await f.list(PHONE));
  assert.equal(entry.kind, "key");
  // Deleting the key again does not hide that it was there.
  const path = `messageDirectory/olive_one/devices/${f.keyId("hidden")}`, row = f.records.get(path);
  f.records.delete(path);
  await f.api.accountDeviceKeyWritten({params: {deviceId: f.keyId("hidden")},
    data: {before: {exists: true, data: () => row}, after: {exists: false}}});
  assert.equal(warnings(await f.list(PHONE)).length, 1);
});

test("a replaced main key and a key under a false name are both warned about", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")}); await f.publish("phone");
  await f.api.accountMainKeyWritten({params: {username: "olive_one"}, data: {
    before: {exists: true, data: () => ({uid: "u1", publicKey: publicKey("phone")})},
    after: {exists: true, data: () => ({uid: "u1", publicKey: publicKey("quiet")})}}});
  assert.equal(warnings(await f.list(PHONE)).length, 1);
  f.records.get(`messageDirectory/olive_one/devices/${f.keyId("phone")}`).publicKey = "changed";
  await f.publish("swapped", "ANDROID", {id: f.keyId("phone")});
  assert.equal(warnings(await f.list(PHONE)).length, 2);
});

test("a new device cannot pose as another by claiming its chat key", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")}); await f.publish("phone");
  await f.signIn(THIEF, {messageDeviceId: f.keyId("phone")});
  await f.publish("thief");
  assert.equal(f.records.get(`accountLoginDevices/u1/devices/${PHONE}`).messageDeviceId, f.keyId("phone"));
  assert.equal(f.records.get(`accountLoginDevices/u1/devices/${THIEF}`).messageDeviceId, f.keyId("thief"));
  assert.equal(warnings(await f.list(PHONE)).length, 1);
});

test("an older app that sends no key ID still shows as one new device", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")}); await f.publish("phone");
  await f.signIn(THIEF); await f.publish("thief");
  assert.equal((await f.list(PHONE)).length, 2);
});

test("removing a device needs a fresh password and ends its access", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone"), notificationDeviceId: "notify-phone-00001", callDeviceId: "calls-phone-000001"});
  await f.publish("phone");
  await f.signIn(THIEF, {messageDeviceId: f.keyId("thief")}); await f.publish("thief", "ANDROID", {primary: true});
  f.records.set("notificationTokens/u1/devices/notify-phone-00001", {token: "a"});
  f.records.set("notificationTokens/u1/devices/notify-thief-00001", {token: "b"});
  f.databaseValues.set("users/u1/fcmTokens", {"calls-phone-000001": "a", "calls-thief-000001": "b"});
  f.records.set("conversations/c1", {participantIds: ["u1", "u2"]});
  for (const name of ["phone", "thief"]) f.records.set(`conversations/c1/deviceKeys/u1--${f.keyId(name)}`, {uid: "u1"});
  const [entry] = warnings(await f.list(PHONE));

  await assert.rejects(f.remove(PHONE, entry.id, now() - 600), {code: "failed-precondition"});
  assert.deepEqual(f.revoked, []);
  const old = f.auth(now() - 60);
  assert.deepEqual(await f.remove(PHONE, entry.id), {removed: true});

  assert.deepEqual(f.revoked, ["u1"]);
  for (const path of [`accountLoginDevices/u1/devices/${THIEF}`, `accountLoginDevices/u1/keys/${f.keyId("thief")}`,
    `messageDirectory/olive_one/devices/${f.keyId("thief")}`, "notificationTokens/u1/devices/notify-thief-00001",
    `conversations/c1/deviceKeys/u1--${f.keyId("thief")}`]) assert.equal(f.records.has(path), false, path);
  for (const path of [`messageDirectory/olive_one/devices/${f.keyId("phone")}`, "notificationTokens/u1/devices/notify-phone-00001",
    `conversations/c1/deviceKeys/u1--${f.keyId("phone")}`]) assert.equal(f.records.has(path), true, path);
  assert.equal(f.records.get("messageDirectory/olive_one").publicKey, publicKey("phone"), "new chats use a remaining key");
  assert.deepEqual(f.databaseWrites, [["users/u1/fcmTokens", {"calls-thief-000001": null}]]);
  assert.equal(f.records.get("accountSync/u1").revision, 1);
  assert.equal(f.records.get("syncInvalidations/u1").urgentRevision, 1);

  // The ended session is refused at once, before its ID token runs out.
  await assert.rejects(f.api.accountDevices({auth: old, data: {deviceId: PHONE}}), {code: "unauthenticated"});
  await assert.rejects(f.load("emailNotifications").recordDeviceSignIn({auth: old,
    data: {deviceId: THIEF, platform: "APP", registerOnly: true}}), {code: "unauthenticated"});
  // Signing in again with the password is possible, but it is a new device again.
  await f.signIn(THIEF);
  assert.equal(warnings(await f.list(PHONE)).length, 1);
});

test("a removal that stops half-way ends access first and can be finished later", async () => {
  const f = setup();
  await f.signIn(PHONE); await f.signIn(THIEF);
  const [entry] = warnings(await f.list(PHONE));
  const database = f.services["./firebaseAdminClient"].database, {ref} = database;
  database.ref = () => { throw new Error("offline"); };
  await assert.rejects(f.remove(PHONE, entry.id));
  assert.deepEqual(f.revoked, ["u1"]);
  assert.equal(warnings(await f.list(PHONE)).length, 1);
  database.ref = ref;
  await f.remove(PHONE, entry.id);
  assert.equal((await f.list(PHONE)).length, 1);
});

test("a device cannot remove itself, and an unknown caller cannot remove or confirm", async () => {
  const f = setup();
  await f.signIn(PHONE); await f.signIn(LAPTOP, {}, "WEB");
  const devices = await f.list(PHONE);
  await assert.rejects(f.remove(PHONE, devices.find((d) => d.thisDevice).id), {code: "failed-precondition"});
  await assert.rejects(f.remove(THIEF, devices[1].id), {code: "failed-precondition"});
  await assert.rejects(f.confirm(THIEF, devices[1].id), {code: "failed-precondition"});
  await assert.rejects(f.api.accountDevices({data: {}}), {code: "unauthenticated"});
});

test("device names lose control characters and extra length", () => {
  const {deviceDetails} = setup().api._test;
  assert.deepEqual(deviceDetails({name: ` Pixel\u202e\n9${"x".repeat(80)}`, messageDeviceId: "bad id"}), {name: `Pixel9${"x".repeat(34)}`});
});
