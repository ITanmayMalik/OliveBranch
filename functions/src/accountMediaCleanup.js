// Account deletion: removes the files an account uploaded, and its access to files of other people.
const {db, bucket} = require("./firebaseAdminClient");
const {findUser} = require("./adminRemoval");
const mediaTickets = require("./mediaTickets");

const files = () => db.collection("files");
const legacyFolder = (uid) => `users/${uid}/media/`;

async function inBatches(items, worker) {
  for (let index = 0; index < items.length; index += 10) {
    await Promise.all(items.slice(index, index + 10).map(worker));
  }
}

/** The stored bytes go first. If that fails, the record is still there and the next run finds the file again. */
async function removeFile(id, value) {
  if (value.object_key) await mediaTickets.objectStore.remove(value.object_key);
  else await bucket.file(legacyFolder(value.owner_id) + id).delete({ignoreNotFound: true});
  await db.collection("mediaAccessKeys").doc(id).delete();
  await files().doc(id).delete();
}

/** Limits a file to these accounts and drops every key copy of anyone else. */
async function limitReaders(id, isAllowed) {
  return db.runTransaction(async (transaction) => {
    const reference = files().doc(id);
    const value = (await transaction.get(reference)).data();
    if (!value) return null;
    const allowed = (value.allowed_users || []).filter(isAllowed);
    const change = {allowed_users: allowed};
    for (const field of ["wrapped_keys", "account_wrapped_keys"]) {
      if (value[field]) change[field] = Object.fromEntries(Object.entries(value[field]).filter(([uid]) => allowed.includes(uid)));
    }
    if (value.device_wrapped_keys) {
      change.device_wrapped_keys = Object.fromEntries(Object.entries(value.device_wrapped_keys)
        .filter(([key]) => allowed.some((uid) => key.startsWith(`${uid}--`))));
    }
    transaction.update(reference, change);
    return {...value, ...change};
  });
}

/**
 * Chat messages stay readable for the people who are still in a chat, and so do the files that were shared with them
 * there. Every other file is deleted. That includes emergency files, and files only a safety plan gave access to.
 */
async function deleteOwnedMedia(uid, chatPeople) {
  const uploads = await db.collection("mediaUploads").where("ownerUid", "==", uid).get();
  await inBatches(uploads.docs, async (upload) => {
    // A link that is still there belongs to an emergency that is open again. Deletion stops for it a little later.
    if ((await db.collection("emergencyUploads").doc(upload.id).get()).exists) return;
    if (upload.get("status") !== "complete") {
      if (upload.get("uploadId")) await mediaTickets.objectStore.abort(upload.get("objectKey"), upload.get("uploadId"));
      await mediaTickets.objectStore.remove(upload.get("objectKey"));
    }
    await upload.ref.delete();
  });
  const grants = db.collection("safetyPlanMediaGrants").doc(uid);
  const owned = await files().where("owner_id", "==", uid).get();
  const kept = new Set();
  await inBatches(owned.docs, async (file) => {
    const value = file.data();
    if (value.emergency_id && (await db.collection("emergencyReports").doc(value.emergency_id).get()).exists) {
      kept.add(file.id);
      return;
    }
    const grant = (await grants.collection("files").doc(file.id).get()).data();
    const planOnly = (grant?.readers || []).filter((reader) => !grant.independentReaders?.includes(reader));
    const readers = (value.allowed_users || [])
      .filter((reader) => reader !== uid && chatPeople.includes(reader) && !planOnly.includes(reader));
    if (value.emergency_id || !readers.length) return removeFile(file.id, value);
    kept.add(file.id);
    await limitReaders(file.id, (reader) => reader === uid || readers.includes(reader));
  });
  // Older uploads can have bytes without a record.
  const [stored] = await bucket.getFiles({prefix: legacyFolder(uid)});
  await inBatches(stored.filter((object) => !kept.has(object.name.slice(legacyFolder(uid).length))),
    (object) => object.delete({ignoreNotFound: true}));
  await db.recursiveDelete(grants);
  await db.recursiveDelete(db.collection("chatShareGrants").doc(uid));
  await db.recursiveDelete(db.collection("noteShareOwners").doc(uid));
  const shares = await db.collection("chatShareMessages").where("ownerUid", "==", uid).get();
  await inBatches(shares.docs, (share) => share.ref.delete());
}

/** Takes the account out of files other people own. A file whose owner is already deleted goes with its last reader. */
async function leaveSharedMedia(uid) {
  const shared = await files().where("allowed_users", "array-contains", uid).get();
  await inBatches(shared.docs.filter((file) => file.get("owner_id") !== uid), async (file) => {
    const ownerUid = file.get("owner_id");
    const left = await limitReaders(file.id, (reader) => reader !== uid);
    await db.runTransaction(async (transaction) => {
      const reference = db.collection("safetyPlanMediaGrants").doc(ownerUid).collection("files").doc(file.id);
      const grant = (await transaction.get(reference)).data();
      if (!grant) return;
      const change = {};
      for (const field of ["readers", "independentReaders"]) {
        if (grant[field]?.includes(uid)) change[field] = grant[field].filter((reader) => reader !== uid);
      }
      if (Object.keys(change).length) transaction.update(reference, change);
    });
    if (left && !left.allowed_users.some((reader) => reader !== ownerUid) && !await findUser(ownerUid)) {
      await removeFile(file.id, left);
    }
  });
}

module.exports = {deleteOwnedMedia, leaveSharedMedia};
