const test = require("node:test");
const assert = require("node:assert/strict");
const fixture = require("./test-support/runtime.cjs");

const wrapper = () => ({keyId: "123e4567-e89b-42d3-a456-426614174000", epoch: 1,
  algorithm: "RSA-OAEP-256", wrappedKey: Buffer.alloc(384, 1).toString("base64")});
const wrappers = (...uids) => Object.fromEntries(uids.map(uid => [uid, wrapper()]));
const keys = (...uids) => Object.fromEntries(uids.map(uid => [uid, `${uid}-key`]));

function prepared() {
  const f = fixture({
    "firebase-functions/params": {defineSecret: () => ({value: () => Buffer.alloc(32, 1).toString("base64")})},
    "firebase-functions/v2/firestore": {onDocumentUpdated: (_, handler) => handler, onDocumentWritten: (_, h) => h,
      onDocumentCreated: (_, h) => h},
    "./emergencyReports": {canReadEmergencyMedia: async () => false},
  });
  f.records.set("files/file", {owner_id: "owner", allowed_users: ["owner"], wrapped_keys: keys("owner"),
    account_wrapped_keys: wrappers("owner"), object_key: "encrypted/file", encrypted_metadata: "ciphertext"});
  for (const [chat, members] of [["one", ["owner", "friend"]], ["two", ["owner", "friend", "other"]]]) {
    f.records.set(`conversations/${chat}`, {participantIds: members, participantUsernames: {owner: "owner"}});
  }
  const api = f.load("mediaTickets");
  const revoke = f.load("chatUnsend").chatShareRevocation;
  const share = (chat, id) => {
    const members = f.records.get(`conversations/${chat}`).participantIds;
    return api.mediaShareInChat({auth: {uid: "owner"}, data: {mediaId: "file", conversationId: chat, messageId: id,
      ciphertext: "sealed", clientSentAt: 1, recipientUids: members.slice(1), wrappedKeys: keys(...members),
      accountWrappedKeys: wrappers(...members), deviceWrappedKeys: {"friend--phone": "device-key"}}});
  };
  const unsend = (chat, id, senderUid = "owner") => revoke({params: {conversationId: chat, messageId: id}, data: {
    before: {data: () => ({deleted: false, senderUid})}, after: {data: () => ({deleted: true, senderUid})}}});
  const readers = () => [...f.records.get("files/file").allowed_users].sort();
  return {...f, api, share, unsend, readers};
}

test("unsending takes back every key the message gave, also from someone who left the chat", async () => {
  const f = prepared();
  await f.share("one", "m1");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
  f.records.get("conversations/one").participantIds = ["owner"];
  await f.unsend("one", "m1");
  const file = f.records.get("files/file");
  assert.deepEqual(f.readers(), ["owner"]);
  assert.equal(file.wrapped_keys.friend, undefined);
  assert.equal(file.account_wrapped_keys.friend, undefined);
  assert.equal(file.device_wrapped_keys["friend--phone"], undefined);
  await assert.rejects(f.api.mediaDownloadTicket({auth: {uid: "friend"}, data: {mediaId: "file"}}),
    {code: "permission-denied"});
});

test("a file sent twice stays until both messages are unsent", async () => {
  const f = prepared();
  await f.share("one", "m1");
  await f.share("two", "m2");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["friend", "other", "owner"]);
  await f.unsend("two", "m2");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("access given outside the chat is kept, whether it came before or after the message", async () => {
  const direct = {wrappedKeys: keys("owner", "friend"), accountWrappedKeys: wrappers("owner", "friend"),
    grantIndependentRecipients: ["friend"], independent: true};
  for (const directFirst of [true, false]) {
    const f = prepared();
    const grant = () => f.api.mediaUpdateAccess({auth: {uid: "owner"}, data: {mediaId: "file", ...direct}});
    if (directFirst) await grant();
    await f.share("one", "m1");
    if (!directFirst) await grant();
    await f.unsend("one", "m1");
    assert.deepEqual(f.readers(), ["friend", "owner"]);
  }
});

test("a safety plan keeps its access, and removing the file from the plan then ends it", async () => {
  const f = prepared();
  const plan = {safeContactUids: ["friend"], fields: {primary_documents:
    {value: JSON.stringify({oliveSafetyChecklist: 1, items: [{id: "row", attachmentIds: ["file"]}]})}}};
  f.records.set("safetyPlans/owner", plan);
  await f.api.mediaUpdateAccess({auth: {uid: "owner"}, data: {mediaId: "file", forPlan: true,
    wrappedKeys: keys("owner", "friend"), accountWrappedKeys: wrappers("owner", "friend")}});
  await f.share("one", "m1");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
  f.records.set("safetyPlans/owner", {safeContactUids: ["friend"], fields: {}});
  await f.api.reconcilePlanMediaGrants("owner");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("shares from before this record, and unsends by someone else, change nothing", async () => {
  const f = prepared();
  await f.share("one", "m1");
  await f.unsend("one", "m1", "friend");
  await f.unsend("one", "unknown");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
});

// What installed apps send when they catch a chat up: one person, and no reason.
const grant = (f, people, id, extra = {}) => f.api.mediaUpdateAccess({auth: {uid: "owner"}, data: {mediaId: "file",
  wrappedKeys: keys(...people), accountWrappedKeys: wrappers(...people), grantIndependentRecipients: [id], ...extra}});
const later = f => {
  const record = f.records.get("chatShareGrants/owner/files/file");
  for (const field of ["sentAt", "catchUps"]) {
    for (const id of Object.keys(record?.[field] || {})) record[field][id] -= 60 * 60 * 1000;
  }
};

test("an installed app granting a file before its message is sent does not outlast the unsend", async () => {
  const f = prepared();
  await grant(f, ["owner", "friend"], "friend");
  await f.share("one", "m1");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("an installed app granting a file just after sending it does not outlast the unsend", async () => {
  const f = prepared();
  await f.share("one", "m1");
  await grant(f, ["owner", "friend"], "friend");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("someone who joined the chat later loses the file with the message", async () => {
  const f = prepared();
  await f.share("one", "m1");
  later(f);
  f.records.get("conversations/one").participantIds = ["owner", "friend", "joined"];
  await grant(f, ["owner", "friend", "joined"], "joined");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("a shared note keeps a file that a chat message gave first", async () => {
  const f = prepared();
  await f.share("one", "m1");
  await grant(f, ["owner", "friend"], "friend", {independent: true});
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
});

test("the app unsending one message cannot remove access that another message gives", async () => {
  const revoke = (f, key) => {
    const rest = f.readers().filter(id => id !== "friend");
    return f.api.mediaUpdateAccess({auth: {uid: "owner"}, data: {mediaId: "file", wrappedKeys: keys(...rest),
      accountWrappedKeys: wrappers(...rest), revokeIndependentRecipients: ["friend"], unsentMessageKey: key}});
  };
  for (const key of ["one~m1", "one~unrecorded"]) {
    const f = prepared();
    await f.share("one", "m1");
    await f.share("two", "m2");
    await revoke(f, key);
    assert.equal(f.records.get("files/file").wrapped_keys.friend, "friend-key");
    await f.unsend("one", "m1");
    assert.deepEqual(f.readers(), ["friend", "other", "owner"]);
  }
  const f = prepared();
  await grant(f, ["owner", "friend"], "friend");
  await revoke(f, "one~unrecorded");
  assert.deepEqual(f.readers(), ["owner"]);
});

test("a retry still clears the stored file of an early upload", async () => {
  const f = prepared();
  let failures = 1;
  const cleared = [];
  f.services["./firebaseAdminClient"].bucket.file = path => ({setMetadata: async ({metadata}) => {
    if (failures--) throw new Error("storage unavailable");
    cleared.push([path, Object.keys(metadata)]);
  }});
  f.records.set("files/file", {owner_id: "owner", allowed_users: ["owner"], storage_path: "users/owner/media/file"});
  await f.share("one", "m1");
  await assert.rejects(f.unsend("one", "m1"), /storage unavailable/);
  await f.unsend("one", "m1");
  assert.deepEqual(cleared, [["users/owner/media/file", ["access_friend"]]]);
  assert.equal(f.records.has("chatShareMessages/one~m1"), false);
});

// A note shared by one message, as the app records it, with "file" attached.
const shareNote = (f, noteId, key, people, fromChat = people) => {
  f.records.set(`privateEntries/${noteId}`, {ownerUid: "owner", allowedUsers: ["owner", ...people],
    wrappedKeys: keys("owner", ...people)});
  if (!key) return;
  f.records.set(`noteShareOwners/owner/entries/${noteId}`, {chatReaders: fromChat, messages: {[key]: people}});
  f.records.set(`noteShareOwners/owner/messages/${key}`, {entryId: noteId});
};
const attach = (f, noteId, people = ["friend"]) => grant(f, ["owner", ...people], people[0], {noteId});

test("unsending a note takes back its attachment, and a late sync cannot give it again", async () => {
  const f = prepared();
  shareNote(f, "n", "one~m1", ["friend"]);
  await attach(f, "n");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["owner"]);
  assert.equal(f.records.get("files/file").wrapped_keys.friend, undefined);
  await assert.rejects(f.api.mediaDownloadTicket({auth: {uid: "friend"}, data: {mediaId: "file"}}),
    {code: "permission-denied"});
  await attach(f, "n");
  assert.deepEqual(f.readers(), ["owner"]);
  assert.equal(f.records.get("files/file").account_wrapped_keys.friend, undefined);
});

test("an attachment stays while another message or another note still gives it", async () => {
  for (const other of ["message", "note"]) {
    const f = prepared();
    shareNote(f, "n", "one~m1", ["friend"]);
    await attach(f, "n");
    if (other === "message") await f.share("two", "m2");
    else {
      shareNote(f, "b", "two~m2", ["friend"]);
      await attach(f, "b");
    }
    await f.unsend("one", "m1");
    assert.deepEqual(f.readers().filter(id => id === "friend"), ["friend"]);
    await f.unsend("two", "m2");
    assert.deepEqual(f.readers().filter(id => id === "friend"), []);
  }
});

test("an attachment stays with direct shares of the file or note, and with the safety plan", async () => {
  const cases = {
    "file shared first": async f => grant(f, ["owner", "friend"], "friend", {independent: true}),
    "note shared directly": async f => { shareNote(f, "b", null, ["friend"]); await attach(f, "b"); },
    "note held before the message": async f => { shareNote(f, "n", "one~m1", ["friend"], []); },
    "safety plan": async f => {
      f.records.set("safetyPlans/owner", {safeContactUids: ["friend"], fields: {primary_documents:
        {value: JSON.stringify({oliveSafetyChecklist: 1, items: [{id: "row", attachmentIds: ["file"]}]})}}});
      await f.api.mediaUpdateAccess({auth: {uid: "owner"}, data: {mediaId: "file", forPlan: true,
        wrappedKeys: keys("owner", "friend"), accountWrappedKeys: wrappers("owner", "friend")}});
    },
  };
  for (const [name, other] of Object.entries(cases)) {
    const f = prepared();
    shareNote(f, "n", "one~m1", ["friend"]);
    await other(f);
    await attach(f, "n");
    await f.unsend("one", "m1");
    assert.deepEqual(f.readers(), ["friend", "owner"], name);
  }
});

test("a direct share after the note message keeps the attachment", async () => {
  const f = prepared();
  shareNote(f, "n", "one~m1", ["friend"]);
  await attach(f, "n");
  f.records.delete("noteShareOwners/owner/entries/n");
  await attach(f, "n");
  await f.unsend("one", "m1");
  assert.deepEqual(f.readers(), ["friend", "owner"]);
});
