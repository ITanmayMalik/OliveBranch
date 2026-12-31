const test = require("node:test"), assert = require("node:assert/strict");
const {chatKeyChange} = require("./src/chatKeyGeneration");
test("departure advances the send generation, while additions, retries and closed records do not", () => {
 const before = {participantIds: ["owner", "friend", "leaver"]};
 assert.deepEqual(chatKeyChange(before, ["owner", "friend"]), {keyGeneration: 1});
 assert.deepEqual(chatKeyChange({...before, keyGeneration: 3}, ["owner", "replacement"]), {keyGeneration: 4});
 assert.deepEqual(chatKeyChange(before, [...before.participantIds, "extra"]), {});
 assert.deepEqual(chatKeyChange(before, before.participantIds), {});
 assert.deepEqual(chatKeyChange({...before, closedAt: 1}, ["owner"]), {});
 for (const keyGeneration of [-1, 1.5, Number.MAX_SAFE_INTEGER]) assert.throws(() => chatKeyChange({...before, keyGeneration}, ["owner"]));
});

const fixture = require("./test-support/runtime.cjs");
test("first current-client open enrolls existing chats once and only current members can do it", async () => {
 const f = fixture();
 f.records.set("conversations/chat", {participantIds: ["owner", "friend"], roomKeys: {owner: "old-envelope"}, lastMessageId: "m1"});
 const api = f.load("conversationKeyPreparation");
 await api.conversationPrepareKeyChange({data: {conversationId: "chat"}});
 await api.conversationPrepareKeyChange({data: {conversationId: "chat"}});
 assert.equal(f.records.get("conversations/chat").keyGeneration, 1);
 assert.equal(f.records.get("conversations/chat").roomKeys.owner, "old-envelope");
 f.setCaller({uid: "leaver", role: "USER"});
 await assert.rejects(api.conversationPrepareKeyChange({data: {conversationId: "chat"}}), {code: "permission-denied"});
 await assert.rejects(api.conversationPrepareKeyChange({data: {conversationId: "bad/path"}}), {code: "invalid-argument"});
});

test("a member can start a new change for damaged keys, once, and only for the current generation", async () => {
 const f = fixture();
 const chat = {participantIds: ["owner", "friend"], keyGeneration: 2, roomKeyGeneration: 2};
 f.records.set("conversations/chat", chat);
 const api = f.load("conversationKeyPreparation");
 const restore = (generation = 2) => api.conversationRestoreChatKey({data: {conversationId: "chat", generation}});
 assert.deepEqual(await restore(1), {keyGeneration: 2});
 assert.deepEqual(await restore(), {keyGeneration: 3});
 assert.deepEqual(await restore(), {keyGeneration: 3});
 assert.equal(f.records.get("conversations/chat").keyGeneration, 3);
 f.records.set("conversations/chat", {...chat, closedAt: 1});
 await restore();
 assert.equal(f.records.get("conversations/chat").keyGeneration, 2);
 await assert.rejects(restore("2"), {code: "invalid-argument"});
 f.setCaller({uid: "leaver", role: "USER"});
 await assert.rejects(restore(), {code: "permission-denied"});
});
