// Takes back the file access a chat message gave, once its sender unsends it. It runs on the server, so it works
// for every app version and also reaches people who have since left the chat.
const {onDocumentUpdated} = require("firebase-functions/v2/firestore");
const adminClient = require("./firebaseAdminClient");
const {db} = adminClient;
const {ledgerRef, messageRef, messageKey, withoutMessage} = require("./chatShareGrants");
const {planMediaReaders} = require("./mediaTickets").planReaders;

const without = (map, keep) => Object.fromEntries(Object.entries(map || {}).filter(([key]) => keep(key)));

async function revokeMessageShare(pointer, key, senderUid) {
  const removed = await db.runTransaction(async tx => {
    const saved = (await tx.get(pointer)).data();
    if (!saved || saved.ownerUid !== senderUid) return null;
    const {ownerUid, mediaId, cleanup} = saved;
    const file = db.collection("files").doc(mediaId);
    const ledger = ledgerRef(db, ownerUid, mediaId);
    const grant = db.collection("safetyPlanMediaGrants").doc(ownerUid).collection("files").doc(mediaId);
    // An earlier attempt already took back the access but did not finish with the stored file.
    if (cleanup) {
      const allowed = (await tx.get(file)).get("allowed_users") || [];
      return {path: cleanup.path, gone: cleanup.gone.filter(id => !allowed.includes(id))};
    }
    const [media, record, granted, plan] = await Promise.all([
      tx.get(file), tx.get(ledger), tx.get(grant), tx.get(db.collection("safetyPlans").doc(ownerUid)),
    ]);
    const done = () => { tx.delete(pointer); return null; };
    if (!media.exists || media.get("owner_id") !== ownerUid || !record.exists) return done();
    const {ledger: next, ended} = withoutMessage(record.data(), key);
    tx.set(ledger, next);
    if (!ended.length) return done();

    // A safety plan that still includes the file keeps giving it, from now on as a plan grant only.
    const planReaders = planMediaReaders(plan.data(), mediaId);
    const gone = ended.filter(id => !planReaders.has(id));
    if (granted.exists) {
      tx.set(grant, {
        readers: [...new Set([...(granted.get("readers") || []).filter(id => !gone.includes(id)),
          ...ended.filter(id => planReaders.has(id))])],
        independentReaders: (granted.get("independentReaders") || []).filter(id => !ended.includes(id)),
      });
    }
    if (!gone.length) return done();
    const stays = id => !gone.includes(id);
    const value = media.data();
    const change = {allowed_users: (value.allowed_users || []).filter(stays)};
    for (const field of ["wrapped_keys", "account_wrapped_keys"]) {
      if (value[field]) change[field] = without(value[field], stays);
    }
    if (value.device_wrapped_keys) {
      change.device_wrapped_keys = without(value.device_wrapped_keys, key => stays(key.split("--")[0]));
    }
    tx.update(file, change);
    // The record stays until the stored file is updated too, so a retry can finish the job.
    if (value.storage_path) tx.set(pointer, {...saved, cleanup: {path: value.storage_path, gone}});
    else tx.delete(pointer);
    return {path: value.storage_path, gone};
  });
  // Files from the first app versions also carry the permission on the stored file itself.
  if (!removed?.path) return;
  if (removed.gone.length) {
    await adminClient.bucket.file(removed.path)
      .setMetadata({metadata: Object.fromEntries(removed.gone.map(id => [`access_${id}`, null]))})
      .catch(error => { if (error.code !== 404) throw error; });
  }
  await pointer.delete();
}

async function revokeNoteShare(conversationId, messageId, senderUid) {
  const owner = db.collection("noteShareOwners").doc(senderUid);
  const key = messageKey(conversationId, messageId);
  const pointer = owner.collection("messages").doc(key);
  await db.runTransaction(async tx => {
    const entryId = (await tx.get(pointer)).get("entryId");
    if (typeof entryId !== "string" || !entryId || entryId.includes("/")) return;
    const ledger = owner.collection("entries").doc(entryId);
    const entry = db.collection("privateEntries").doc(entryId);
    // The message record stays, so an app that checks late still sees that the server handles this share.
    const [record, note] = await Promise.all([tx.get(ledger), tx.get(entry)]);
    if (!record.exists || note.get("ownerUid") !== senderUid) return;
    const {ledger: next, ended} = withoutMessage(record.data(), key);
    // Kept even when empty: a late sync must not give the unsent note back.
    tx.set(ledger, next);
    const gone = ended.filter(id => id !== senderUid);
    if (!gone.length) return;
    const keep = id => !gone.includes(id);
    const change = {allowedUsers: note.get("allowedUsers").filter(keep),
      wrappedKeys: without(note.get("wrappedKeys"), keep)};
    if (note.get("accountWrappedKeys")) change.accountWrappedKeys = without(note.get("accountWrappedKeys"), keep);
    if (note.get("deviceWrappedKeys")) change.deviceWrappedKeys = without(note.get("deviceWrappedKeys"),
      id => !gone.some(uid => id.startsWith(uid + "--")));
    tx.update(entry, change);
  });
}

// Runs again until it succeeds, so unsending cannot silently leave the file open.
exports.chatShareRevocation = onDocumentUpdated(
  {document: "conversations/{conversationId}/messages/{messageId}", retry: true},
  async event => {
    const before = event.data.before.data(), after = event.data.after.data();
    if (before?.deleted === true || after?.deleted !== true) return;
    const {conversationId, messageId} = event.params;
    const key = messageKey(conversationId, messageId);
    await revokeMessageShare(messageRef(db, conversationId, messageId), key, after.senderUid);
    await revokeNoteShare(conversationId, messageId, after.senderUid);
    // Looked up after the note is taken back, so no attachment can be added under this message any more.
    const files = await db.collection("chatShareMessages").where("messageKey", "==", key).get();
    for (const file of files.docs) await revokeMessageShare(file.ref, key, after.senderUid);
  },
);
