const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const change = (before, after) => ({params: {conversationId: "c"}, data: {before: {data: () => before}, after: {data: () => after}}});
const before = {participantIds: ["amy", "ben", "gone"], roomKeys: {amy: "a0", ben: "b0", gone: "g0"},
  participantPublicKeys: {amy: "pa", ben: "pb", gone: "pg"}, keyHistory: "h0", roomKeyGeneration: 1};
const after = {...before, participantIds: ["amy", "ben"], roomKeys: {amy: "junk", ben: "junk"}, keyHistory: "x", roomKeyGeneration: 2};

test("replaced chat keys are kept once, for current members only", async () => {
  const f = fixture();
  const {archiveReplacedKeys} = f.load("chatKeyArchive")._test;
  await archiveReplacedKeys(change(before, after));
  await archiveReplacedKeys(change({...before, roomKeys: {amy: "later"}}, after));
  const saved = f.records.get("conversations/c/keyArchive/1");
  assert.deepEqual(saved.roomKeys, {amy: "a0", ben: "b0"});
  assert.equal(saved.keyHistory, "h0");
});

test("ordinary chat updates save nothing", async () => {
  const f = fixture();
  const {archiveReplacedKeys} = f.load("chatKeyArchive")._test;
  await archiveReplacedKeys(change(before, {...before, lastMessageId: "m2"}));
  await archiveReplacedKeys(change({participantIds: []}, {participantIds: [], roomKeyGeneration: 1}));
  assert.equal([...f.records.keys()].some(key => key.includes("keyArchive")), false);
});

test("a device's replaced key copy is kept once, for members only", async () => {
  const f = fixture();
  const {archiveReplacedDeviceKey} = f.load("chatKeyArchive")._test;
  f.records.set("conversations/c", {participantIds: ["amy"]});
  const copy = (uid, keyGeneration, wrappedKey) => ({uid, keyGeneration, wrappedKey, publicKey: "p"});
  const event = (from, to) => ({...change(from, to), params: {conversationId: "c", deviceKeyId: `${from.uid}--d`}});
  await archiveReplacedDeviceKey(event(copy("amy", 1, "a1"), copy("amy", 1, "again")));
  await archiveReplacedDeviceKey(event(copy("amy", 1, "a1"), copy("amy", 2, "a2")));
  await archiveReplacedDeviceKey(event(copy("amy", 1, "later"), copy("amy", 2, "a2")));
  await archiveReplacedDeviceKey(event(copy("gone", 1, "g1"), copy("gone", 2, "g2")));
  const saved = [...f.records].filter(([key]) => key.includes("keyArchive"));
  assert.equal(saved.length, 1);
  assert.equal(saved[0][1].wrappedKey, "a1");
  assert.equal(saved[0][1].deviceKeyId, "amy--d");
});
