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
