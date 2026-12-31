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
