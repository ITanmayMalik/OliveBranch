// Admins: moves the open escalations of an admin who is locked to another admin who can open them.
const {db} = require("./firebaseAdminClient");
const {listEveryUser} = require("./accountStorage");
const {accountUsername} = require("./accountUsername");
const {chatKeyChange} = require("./chatKeyGeneration");
const {filterKeyReadyCandidates} = require("./supportGroups");

/** An active admin who published a messaging key. Without one, nobody in the chat could make a new key for it. */
async function replacementFor(uid) {
  const admins = (await listEveryUser())
    .filter((user) => user.uid !== uid && !user.disabled && user.customClaims?.role === "ADMIN");
  const named = await Promise.all(admins.map(async (user) => {
    const username = await accountUsername(user.uid);
    return {uid: user.uid, name: username, username};
  }));
  const ready = await filterKeyReadyCandidates(named, {strict: true});
  return ready[Math.floor(Math.random() * ready.length)];
}

/**
 * The server holds no chat keys. The change of members starts a new key, which the app of somebody already in the chat
 * makes when it next opens it, with a copy for the new admin that also opens the earlier messages.
 */
async function moveChat(reference, uid, admin) {
  await db.runTransaction(async (transaction) => {
    const data = (await transaction.get(reference)).data();
    if (data?.adminUid !== uid || data.closedAt) return;
    const deviceKeys = await transaction.get(reference.collection("deviceKeys").where("uid", "==", uid));
    const participantIds = [...new Set([...data.participantIds.filter((id) => id !== uid), admin.uid])];
    const update = {adminUid: admin.uid, participantIds, ...chatKeyChange(data, participantIds),
      participantUsernames: {...data.participantUsernames, [admin.uid]: admin.username}};
    delete update.participantUsernames[uid];
    for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
      if (!Object.hasOwn(data[field] || {}, uid)) continue;
      update[field] = {...data[field]};
      delete update[field][uid];
    }
    for (const key of deviceKeys.docs) transaction.delete(key.ref);
    transaction.delete(reference.collection("avatars").doc(uid));
    transaction.delete(reference.collection("readState").doc(uid));
    transaction.update(reference, update);
  });
}

// The plan or request is read again, so one that was closed or handed on in the meantime stays as it is.
async function moveRecord(reference, uid, admin) {
  await db.runTransaction(async (transaction) => {
    if ((await transaction.get(reference)).data()?.adminUid !== uid) return;
    transaction.update(reference, {adminUid: admin.uid, adminName: admin.name});
  });
}

/**
 * Hands everything open to one other admin. Finished tickets stay as records. With nobody who can take it, everything
 * stays where it is, and the next call tries again.
 */
async function handOverAdminWork(uid) {
  const [chats, plans, requests] = await Promise.all(["conversations", "safetyPlans", "supportRequests"]
    .map((name) => db.collection(name).where("adminUid", "==", uid).get()));
  const open = chats.docs.filter((chat) => !chat.get("closedAt"));
  if (!open.length && plans.empty && requests.empty) return;
  const admin = await replacementFor(uid);
  if (!admin) return;
  // Chats first. A run that stops here is repeated, and finds the rest still with the locked admin.
  for (const chat of open) await moveChat(chat.ref, uid, admin);
  for (const row of [...plans.docs, ...requests.docs]) await moveRecord(row.ref, uid, admin);
}

module.exports = {handOverAdminWork};
