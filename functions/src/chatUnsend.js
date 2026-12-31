// Takes back the file access a chat message gave, once its sender unsends it. It runs on the server, so it works
// for every app version and also reaches people who have since left the chat.
const {onDocumentUpdated} = require("firebase-functions/v2/firestore");
const adminClient = require("./firebaseAdminClient");
const {db} = adminClient;
const {ledgerRef, messageRef, messageKey, withoutMessage} = require("./chatShareGrants");
const {planMediaReaders} = require("./mediaTickets").planReaders;

const without = (map, keep) => Object.fromEntries(Object.entries(map || {}).filter(([key]) => keep(key)));

async function revokeMessageShare(conversationId, messageId, senderUid) {
  const pointer = messageRef(db, conversationId, messageId);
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
    const {ledger: next, ended} = withoutMessage(record.data(), messageKey(conversationId, messageId));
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
    if (value.storage_path) tx.set(pointer, {ownerUid, mediaId, cleanup: {path: value.storage_path, gone}});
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

// Runs again until it succeeds, so unsending cannot silently leave the file open.
exports.chatShareRevocation = onDocumentUpdated(
  {document: "conversations/{conversationId}/messages/{messageId}", retry: true},
  async event => {
    const before = event.data.before.data(), after = event.data.after.data();
    if (before?.deleted === true || after?.deleted !== true) return;
    await revokeMessageShare(event.params.conversationId, event.params.messageId, after.senderUid);
  },
);
