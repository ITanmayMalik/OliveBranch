const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

function prepared() {
  const f = fixture({"./mediaTickets": {planReaders: {planMediaReaders: () => new Set()}}});
  const revoke = f.load("chatUnsend").chatShareRevocation;
  return {...f, unsend: (conversationId, messageId) => revoke({params: {conversationId, messageId}, data: {
    before: {data: () => ({deleted: false})}, after: {data: () => ({deleted: true, senderUid: "owner"})},
  }})};
}
const keys = (...uids) => Object.fromEntries(uids.map(uid => [uid, "sealed"]));

test("note unsend revokes former readers, preserves direct and overlapping grants and tolerates retries", async () => {
  const {records, unsend} = prepared();
  const root = "noteShareOwners/owner/";
  const users = ["owner", "former", "direct", "friend"];
  records.set("privateEntries/n", {ownerUid: "owner", allowedUsers: users, wrappedKeys: keys(...users),
    accountWrappedKeys: keys(...users), deviceWrappedKeys: keys("former--a", "friend--b")});
  records.set(root + "entries/n", {chatReaders: ["former", "friend"],
    messages: {"one~a": ["former", "direct", "friend"], "two~b": ["friend"]}});
  for (const id of ["one~a", "two~b"]) records.set(root + "messages/" + id, {entryId: "n"});
  await unsend("one", "a");
  await unsend("one", "a");
  const note = records.get("privateEntries/n");
  assert.deepEqual([...note.allowedUsers], ["owner", "direct", "friend"]);
  assert.equal(note.wrappedKeys.former, undefined);
  assert.equal(note.accountWrappedKeys.former, undefined);
  assert.deepEqual(Object.keys(note.deviceWrappedKeys), ["friend--b"]);
  assert.ok(records.has(root + "messages/one~a"), "a late app check still sees the server record");
  await unsend("two", "b");
  assert.deepEqual([...records.get("privateEntries/n").allowedUsers], ["owner", "direct"]);
});

const PHONE = "phone-install-000001", LAPTOP = "laptop-browser-00001";
function setup() {
  const f = fixture({"./syncInvalidations": {invalidate: async () => {}}});
  const api = f.load("accountDevices");
  const auth = {uid: "u1"};
  const publicKey = name => Buffer.from("test-key-" + name).toString("base64");
  const keyId = name => api._test.chatKeyId(publicKey(name));
  return {...f, keyId,
    signIn: (id, details, platform = "APP") => api._test.recordLogin(auth.uid, id, platform, details),
    async publish(name, platform = "ANDROID") {
      const deviceId = keyId(name);
      const row = {uid: auth.uid, deviceId, publicKey: publicKey(name), platform};
      f.records.set("messageDirectory/olive_one", {uid: auth.uid, publicKey: publicKey("phone")});
      f.records.set("messageDirectory/olive_one/devices/" + deviceId, row);
      await api.accountDeviceKeyWritten({params: {username: "olive_one", deviceId},
        data: {after: {exists: true, data: () => row}}});
    },
    list: async deviceId => (await api.accountDevices({auth, data: {deviceId}})).devices,
    confirm: (deviceId, id) => api.accountDeviceConfirm({auth, data: {deviceId, id}}),
  };
}

test("a second browser is marked for a warning until a known device confirms it", async () => {
  const f = setup();
  await f.signIn(PHONE, {messageDeviceId: f.keyId("phone")});
  await f.publish("phone");
  await f.signIn(LAPTOP, {messageDeviceId: f.keyId("browser")}, "WEB");
  await f.publish("browser", "WEB");
  const row = name => f.records.get("messageDirectory/olive_one/devices/" + f.keyId(name));
  assert.equal(row("phone").unconfirmed, undefined);
  assert.equal(row("browser").unconfirmed, true);
  const [target] = (await f.list(PHONE)).filter(device => device.warn);
  await assert.rejects(f.confirm(LAPTOP, target.id), {code: "failed-precondition"});
  assert.equal(row("browser").unconfirmed, true);
  await f.confirm(PHONE, target.id);
  assert.equal(row("browser").unconfirmed, false);
});
