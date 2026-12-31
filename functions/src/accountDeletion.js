const {chatKeyChange} = require("./chatKeyGeneration");
// All account roles: locks an account on request, and erases it and its stored records when the wait is over.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const adminClient = require("./firebaseAdminClient");
const {auth, db, bucket, FieldValue} = adminClient;
const {text, roleFromUser, protectedAccount, isTemporaryEmail} = require("./accountPolicy");
const {requireAdmin} = require("./accountStorage");
const {handOverAdminWork} = require("./adminHandover");
const {retireAdmin, findUser} = require("./adminRemoval");
const {deleteOwnedMedia, leaveSharedMedia} = require("./accountMediaCleanup");
const mediaTickets = require("./mediaTickets");
const {allowEmergencyLocation} = require("./staffLocation");
const {endTimersWith} = require("./connections");
const {forgetAccount} = require("./emergencyResponse").internal;
const {ORGANIZATION_ROLES, deviceAccount, endAccountSessions} = require("./accountSessions");
const {invalidate} = require("./syncInvalidations");

// A phone that was signed in can keep writing for up to an hour with the ID token it already has.
const LATE_WRITES = 65 * 60_000;
// How long a deleted account stays locked, so an admin can restore it, before anything is erased.
const DELETE_DELAY = 7 * 24 * 60 * 60_000;
const RETRY_GRACE = 24 * 60 * 60_000;
// Accounts erased in one run, and accounts looked at to choose them.
const PER_SWEEP = 20, HELD_LIMIT = 500;
const runtime = {now: () => Date.now()};
// Names what an unfinished deletion still needs to know. After it, it stays only until late writes are removed.
const deletionRef = (uid) => db.collection("accountDeletions").doc(uid);
const logFailure = (event, error) =>
  console.error(JSON.stringify({event, code: error?.code || error?.name || "unknown"}));

// Runs async work in bounded batches so Firestore cleanup finishes well within callable timeouts.
async function runInBatches(items, batchSize, worker) {
  for (let index = 0; index < items.length; index += batchSize) {
    await Promise.all(items.slice(index, index + batchSize).map(worker));
  }
}

// Deletes every document returned by an account-cleanup query.
async function deleteQuery(query) {
  const snapshot = await query.get();
  await runInBatches(snapshot.docs, 10, (document) => db.recursiveDelete(document.ref));
}

// Lets every step finish, then fails if one of them failed. A deletion with leftovers must never look complete.
async function finishAll(tasks) {
  const failed = (await Promise.allSettled(tasks)).filter((result) => result.status === "rejected");
  failed.forEach((result) => logFailure("account_deletion_step_failed", result.reason));
  if (failed.length) throw failed[0].reason;
}

// Removes the deleted account from friend subcollections owned by other users.
async function deleteFriendListReferences(uid) {
  // Parent friend-list documents may not exist, so list their references and query each subcollection.
  // This also repairs accounts whose earlier deletion stopped after removing the friendship document.
  const owners = await db.collection("friendLists").listDocuments();
  await runInBatches(owners, 25, async (owner) => {
    const references = await owner.collection("friends").where("friendUid", "==", uid).get();
    if (!references.empty) {
      await Promise.all(references.docs.map((reference) => reference.ref.delete()));
    }
  });
}

// Deletes private entries owned by the account and removes its key from entries shared by others.
async function deletePrivateEntryReferences(uid) {
  const privateEntries = await db.collection("privateEntries").where("allowedUsers", "array-contains", uid).get();
  await runInBatches(privateEntries.docs, 10, (entry) => (
    entry.get("ownerUid") === uid
      ? entry.ref.delete()
      : db.runTransaction(async (transaction) => {
        const data = (await transaction.get(entry.ref)).data();
        if (!data) return;
        // The rules accept only key copies of people who may read the entry, so all three maps change together.
        const change = {allowedUsers: data.allowedUsers.filter((id) => id !== uid), updatedAt: FieldValue.serverTimestamp()};
        for (const field of ["wrappedKeys", "accountWrappedKeys", "deviceWrappedKeys"]) {
          if (!data[field]) continue;
          change[field] = Object.fromEntries(Object.entries(data[field])
            .filter(([key]) => key !== uid && !key.startsWith(`${uid}--`)));
        }
        transaction.update(entry.ref, change);
      })
  ));
}

async function noneLeft(uids) {
  for (const id of uids) if (await findUser(id)) return false;
  return true;
}

const isOwnTicket = (data, uid) => data.type === "SUPPORT" && data.ownerUid === uid;

// Takes the deleted account out of chats that other people are still in. Their messages stay readable.
// Only the account's own support tickets, and chats nobody else is in, are deleted.
// With `workOnly` it touches only tickets of other people that this account was assigned to.
async function releaseConversations(uid, {workOnly = false, leaveClosed = false} = {}) {
  const chats = await db.collection("conversations").where("participantIds", "array-contains", uid).get();
  await runInBatches(chats.docs, 10, async (chat) => {
    const data = chat.data();
    const others = data.participantIds.filter((id) => id !== uid);
    if (workOnly && (data.type !== "SUPPORT" || data.ownerUid === uid || !others.length)) return;
    if (!workOnly && (isOwnTicket(data, uid) || await noneLeft(others))) {
      await db.recursiveDelete(chat.ref);
      return;
    }
    // Read again in one step, so an old copy never brings back somebody who was removed in the meantime.
    await db.runTransaction(async (transaction) => {
      const [current, deviceKeys] = await Promise.all([
        transaction.get(chat.ref), transaction.get(chat.ref.collection("deviceKeys").where("uid", "==", uid)),
      ]);
      const data = current.data();
      if (!data?.participantIds?.includes(uid)) return;
      const others = data.participantIds.filter((id) => id !== uid);
      for (const key of deviceKeys.docs) transaction.delete(key.ref);
      transaction.delete(chat.ref.collection("avatars").doc(uid));
      transaction.delete(chat.ref.collection("readState").doc(uid));
      // A one to one chat is the other person's history too, and a finished ticket is a record: both stay as they are.
      if ((data.type !== "GROUP" && data.type !== "SUPPORT") || (data.closedAt && !leaveClosed)) return;
      if (data.closedAt) {
        transaction.update(chat.ref, {participantIds: others});
        return;
      }
      const update = {participantIds: others, ...chatKeyChange(data, others), updatedAt: FieldValue.serverTimestamp()};
      for (const field of ["participantUsernames", "roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
        if (Object.hasOwn(data[field] || {}, uid)) {
          update[field] = {...data[field]};
          delete update[field][uid];
        }
      }
      if (data.type === "GROUP" && data.ownerUid === uid) update.ownerUid = others[0];
      if (data.staffUid === uid) update.staffUid = "";
      if (data.adminUid === uid) Object.assign(update, {adminUid: "", supportTag: data.supportOrigin || "SUPPORT"});
      transaction.update(chat.ref, update);
    });
  });
}

// Puts other people's open requests back in the queue when their staff member or admin is deleted.
async function releaseSupportRequests(uid) {
  for (const field of ["staffUid", "adminUid"]) {
    const requests = await db.collection("supportRequests").where(field, "==", uid).get();
    await runInBatches(requests.docs, 10, (request) => request.ref.update({[field]: ""}));
  }
}

// Removes a deleted staff assignment without deleting the user's safety plan.
async function clearStaffAssignments(uid) {
  const sharedPlans = await db.collection("safetyPlans").where("staffUid", "==", uid).get();
  await runInBatches(sharedPlans.docs, 10, (plan) => plan.ref.update({staffUid: "", staffName: ""}));
}

// Takes a deleted safe contact out of the plans that were shared with them.
async function leaveSharedPlans(uid) {
  const plans = db.collection("safetyPlans");
  const [shared, supported] = await Promise.all([
    plans.where("safeContactUids", "array-contains", uid).get(), plans.where("supportSafeContactUid", "==", uid).get(),
  ]);
  const references = new Map([...shared.docs, ...supported.docs].map((plan) => [plan.id, plan.ref]));
  await runInBatches([...references.values()], 10, (reference) => db.runTransaction(async (transaction) => {
    const plan = (await transaction.get(reference)).data();
    if (!plan) return;
    transaction.update(reference, {
      safeContactUids: (plan.safeContactUids || []).filter((id) => id !== uid),
      safeContactNames: Object.fromEntries(Object.entries(plan.safeContactNames || {}).filter(([id]) => id !== uid)),
      ...(plan.supportSafeContactUid === uid ? {supportSafeContactUid: ""} : {}),
    });
  }));
}

// Returns escalated plans to their staff member. The admin already left the chat, and everyone else stays in it.
async function clearAdminAssignments(uid) {
  const escalatedPlans = await db.collection("safetyPlans").where("adminUid", "==", uid).get();
  await runInBatches(escalatedPlans.docs, 10, (snapshot) => snapshot.ref.update({adminUid: "", adminName: ""}));
}

/**
 * For staff and admins whose deletion can still be undone. Staff keep their assignments, so a restore brings them back.
 * They are clocked out, so the people they help are told and can ask for someone else. An admin's escalations go to
 * another admin at once, and stay only when no other admin can take them.
 */
async function holdWork(uid, role) {
  await forgetAccount(uid);
  if (role === "ADMIN") await handOverAdminWork(uid);
  if (role !== "STAFF") return;
  const staff = db.collection("safetyStaff").doc(uid);
  const clockedOutAt = (await staff.get()).data()?.clockedOutAt || Date.now();
  await staff.set({available: false, clockedOutAt}, {merge: true});
}

/** Hands on the open work of somebody who may no longer do it. The account itself stays. */
async function releaseWork(uid, {leaveClosed = false} = {}) {
  await releaseConversations(uid, {workOnly: true, leaveClosed});
  await Promise.all([
    releaseSupportRequests(uid), clearStaffAssignments(uid), clearAdminAssignments(uid), forgetAccount(uid),
  ]);
  const staff = db.collection("safetyStaff").doc(uid);
  if ((await staff.get()).exists) {
    await staff.set({available: false, activeCount: 0, clockedOutAt: Date.now()}, {merge: true});
  }
}

// Deletes the account's block list, its place in other people's block lists, and unfinished removals.
// Returns the paths of the location markers between this account and others.
async function endedConnectionPaths(uid) {
  const own = db.collection("connectionBlocks").doc(uid);
  await Promise.all([
    db.recursiveDelete(own),
    ...["actorUid", "otherUid"].map(async (field) => {
      const cleanups = await db.collection("connectionCleanups").where(field, "==", uid).get();
      await runInBatches(cleanups.docs, 10, (row) => {
        // Somebody else may still have to hear that nobody will be alerted. The row goes once that is sent.
        const waiting = Object.keys(row.get("endedTimers") || {}).some((owner) => owner !== uid);
        return waiting ? row.ref.update({ended: true}) : row.ref.delete();
      });
    }),
  ]);
  const owners = await db.collection("connectionBlocks").listDocuments();
  await runInBatches(owners, 25, owner => owner.collection("people").doc(uid).delete());
  // Markers are always written for both people, so the account's own list names everyone else.
  const others = Object.keys((await adminClient.database.ref(`endedConnections/${uid}`).get()).val() || {});
  return [`endedConnections/${uid}`, ...others.map(other => `endedConnections/${other}/${uid}`)];
}

async function hasOpenEmergency(uid) {
  const reports = await db.collection("emergencyReports").where("ownerUid", "==", uid).get();
  return reports.docs.some((report) => !report.get("resolvedAt"));
}

// Asked before anything is removed and again before each step that an alert depends on.
async function requireNoOpenEmergency(uid) {
  if (!await hasOpenEmergency(uid)) return;
  // An alert that starts during the deletion may need the mark that was just removed.
  await allowEmergencyLocation(uid);
  throw new HttpsError("failed-precondition",
    "This account has an open emergency, so the deletion did not finish. Resolve the emergency, then delete the account again.",
    {reason: "open_emergency"});
}

// Deletes resolved emergencies. One that is open or was just reopened stays, with everything that repeats its alarm.
async function deleteEmergencies(uid) {
  const reports = await db.collection("emergencyReports").where("ownerUid", "==", uid).get();
  await runInBatches(reports.docs, 10, async (report) => {
    const removed = await db.runTransaction(async (transaction) => {
      const current = await transaction.get(report.ref);
      if (current.exists && !current.get("resolvedAt")) return false;
      transaction.delete(report.ref);
      return true;
    });
    if (!removed) return;
    await db.recursiveDelete(db.collection("emergencyResponses").doc(report.id));
    await db.collection("emergencyPushes").doc(report.id).delete();
    await db.collection("emergencyPlanCopies").doc(report.id).delete();
  });
  const uploads = await db.collection("emergencyUploads").where("ownerUid", "==", uid).get();
  await runInBatches(uploads.docs, 10, async (upload) => {
    if (!(await db.collection("emergencyReports").doc(upload.get("emergencyId")).get()).exists) await upload.ref.delete();
  });
}

// Removes calls from this account's list. The call itself is also the other person's history, so it goes with the last one.
async function deleteCalls(uid) {
  const {database} = adminClient;
  const ids = Object.keys((await database.ref(`callIdsByUser/${uid}`).get()).val() || {});
  await runInBatches(ids, 10, async (id) => {
    const call = (await database.ref(`calls/${id}`).get()).val();
    const others = [call?.callerId, ...Object.keys(call?.participants || {})].filter((other) => other && other !== uid);
    const listed = await Promise.all(others.map(async (other) =>
      (await database.ref(`callIdsByUser/${other}/${id}`).get()).val() !== null));
    await database.ref().update({
      [`callIdsByUser/${uid}/${id}`]: null, ...(listed.includes(true) ? {} : {[`calls/${id}`]: null}),
    });
  });
}

// Everything a phone that is still signed in could write again. It is removed twice for that reason.
async function deletePlacesAndSync(uid, friendUids = [], endedPaths = []) {
  await finishAll([
    // A last known place stays until it is removed, and after this nobody else could remove it.
    adminClient.database.ref().update({
      [`liveLocations/${uid}`]: null, [`liveLocationTrails/${uid}`]: null, [`liveLocationAlways/${uid}`]: null,
      [`adminLiveLocations/${uid}`]: null, [`staffLocationConsent/${uid}`]: null, [`openEmergencies/${uid}`]: null,
      // The push addresses of the call server.
      [`users/${uid}`]: null,
      ...Object.fromEntries(friendUids.flatMap((id) => [
        [`liveLocationAlways/${id}/${uid}`, null], [`liveLocations/${id}/authorized/${uid}`, null],
      ])),
      ...Object.fromEntries(endedPaths.map((path) => [path, null])),
    }),
    db.recursiveDelete(db.collection("liveLocationShares").doc(uid)),
    db.recursiveDelete(db.collection("sharedLocations").doc(uid)),
    db.collection("liveLocationSessions").doc(uid).delete(),
    // A timer left behind would still alert people.
    db.collection("checkIns").doc(uid).delete(),
    db.recursiveDelete(db.collection("notificationTokens").doc(uid)),
    db.collection("accountSync").doc(uid).delete(),
    db.collection("syncInvalidations").doc(uid).delete(),
    db.collection("webEntryLinks").doc(uid).delete(),
    db.recursiveDelete(db.collection("users").doc(uid)),
  ]);
}

// Friends and chat members cannot be found any more once a first run removed them, so they are saved before that.
async function startDeletion(uid, {usernames, role, callerUid}) {
  const saved = (await deletionRef(uid).get()).data() || {};
  const [friendships, chats] = await Promise.all([
    db.collection("friendships").where("participantIds", "array-contains", uid).get(),
    db.collection("conversations").where("participantIds", "array-contains", uid).get(),
  ]);
  const others = (rows, before = []) => [...new Set([...before,
    ...rows.flatMap((row) => row.data().participantIds)])].filter((id) => id !== uid);
  const record = {
    usernames, role, startedBy: callerUid, startedAt: FieldValue.serverTimestamp(),
    friendUids: others(friendships.docs, saved.friendUids),
    chatPeople: others(chats.docs.filter((chat) => !isOwnTicket(chat.data(), uid)), saved.chatPeople),
  };
  // Merged, so a failed erasure keeps its due date and the sweep tries it again.
  await deletionRef(uid).set(record, {merge: true});
  return record;
}

// Closes the open apps of an account that was just disabled, while their push addresses still exist.
async function closeSessions(uid, role) {
  const organization = ORGANIZATION_ROLES.includes(role);
  // Tells the sweep of removed staff to delete the mark on the live map once no ID token is left.
  if (organization) await db.collection("endedAccounts").doc(uid).set({reason: "deleted", at: Date.now()});
  await endAccountSessions(uid, {organization, removed: true});
  // Never blocks the deletion.
  await invalidate([uid], "account", [uid]).catch(() => {});
}

/**
 * Every step can run again after a failure. The username row goes last: until then the account stays in the admin
 * list, so an unfinished deletion is visible and can be repeated.
 */
async function eraseAccount(uid, {target, usernames, role, callerUid, locked = false}) {
  await requireNoOpenEmergency(uid);
  // An account that waited for its erasure was locked then, and the admin who asked may be gone by now.
  if (!locked && target && role === "ADMIN") await retireAdmin(callerUid, uid);
  // A User without that wait keeps their sign-in until the end, because an SOS needs it.
  else if (!locked && target && role !== "USER") await auth.updateUser(uid, {disabled: true});
  if (role !== "USER") await closeSessions(uid, role);
  const {friendUids, chatPeople} = await startDeletion(uid, {usernames, role, callerUid});
  await deleteEmergencies(uid);
  // Before the chats, because they decide which files other people may keep.
  await finishAll([deleteOwnedMedia(uid, chatPeople), leaveSharedMedia(uid)]);
  await finishAll([
    // Retired feature records remain subject to complete account deletion; no external billing service is loaded.
    db.collection("fitnessAiBilling").doc(uid).delete(),
    db.collection("fitnessAiLimits").doc("user-" + uid).delete(),
    db.recursiveDelete(db.collection("safetyPlans").doc(uid)),
    db.collection("safetyPlanReadableCopies").doc(uid).delete(),
    db.recursiveDelete(db.collection("supportRequests").doc(uid)),
    db.recursiveDelete(db.collection("accountKeysets").doc(uid)),
    db.recursiveDelete(db.collection("accountPinGuards").doc(uid)),
    db.recursiveDelete(db.collection("accountKeyDirectories").doc(uid)),
    db.recursiveDelete(db.collection("accountRecoveryPasskeys").doc(uid)),
    db.recursiveDelete(db.collection("accountRecoveryOpaqueRecords").doc(uid)),
    db.recursiveDelete(db.collection("accountRecoveryOpaqueThrottle").doc(uid)),
    deleteQuery(db.collection("accountRecoveryOpaqueSessions").where("ownerUid", "==", uid)),
    deleteQuery(db.collection("supportRequests").where("ownerUid", "==", uid)),
    db.collection("safetyStaff").doc(uid).delete(),
    deleteQuery(db.collection("friendInvites").where("ownerUid", "==", uid)),
    db.collection("friendInviteOwners").doc(uid).delete(),
    db.collection("friendInviteAttempts").doc(uid).delete(),
    db.recursiveDelete(db.collection("messagingPeerAccess").doc(uid)),
    deleteQuery(db.collection("friendRequests").where("senderUid", "==", uid)),
    deleteQuery(db.collection("friendRequests").where("recipientUid", "==", uid)),
    deleteQuery(db.collection("friendships").where("participantIds", "array-contains", uid)),
    releaseConversations(uid),
    deletePrivateEntryReferences(uid),
    deleteFriendListReferences(uid),
    endTimersWith(uid),
    db.recursiveDelete(db.collection("friendLists").doc(uid)),
    ...friendUids.flatMap((id) => ["liveLocationShares", "sharedLocations"].map((name) =>
      db.collection(name).doc(id).collection("recipients").doc(uid).delete())),
    db.collection("emailCooldowns").doc(`safety-plan--${uid}`).delete(),
    deleteQuery(db.collection("emailNotificationLogs").where("uid", "==", uid)),
    deleteCalls(uid),
    leaveSharedPlans(uid),
  ]);
  await finishAll([
    releaseSupportRequests(uid),
    clearStaffAssignments(uid),
    clearAdminAssignments(uid),
    forgetAccount(uid),
  ]);
  await requireNoOpenEmergency(uid);
  const endedPaths = await endedConnectionPaths(uid);
  await deletePlacesAndSync(uid, friendUids, endedPaths);
  await requireNoOpenEmergency(uid);
  await auth.deleteUser(uid).catch((error) => {
    if (error?.code !== "auth/user-not-found") throw error;
  });
  // An alert that was sent in the last moment is kept and keeps ringing. Its account row stays until it is resolved.
  await requireNoOpenEmergency(uid);
  await finishAll([
    deletePlacesAndSync(uid, friendUids, endedPaths),
    bucket.deleteFiles({prefix: `accounts/${uid}/`}),
    deleteQuery(db.collection("messageDirectory").where("uid", "==", uid)),
    // An interrupted run may have left device keys without their row. The names may be edited ones, so the uid decides.
    ...usernames.map((username) => deleteQuery(
      db.collection("messageDirectory").doc(username).collection("devices").where("uid", "==", uid))),
    deleteQuery(db.collection("organizationLoginAliases").where("uid", "==", uid)),
    // The account's own record stays, because it refuses the ID token that is left.
    ...["devices", "keys"].map((name) => db.recursiveDelete(deviceAccount(uid).collection(name))),
  ]);
  // The rules refuse chats and push addresses to a session that is older than this mark.
  await deviceAccount(uid).set({validAfter: Math.floor(runtime.now() / 1000) + 1});
  // Frees the username only after everything else is gone.
  await deleteQuery(db.collection("accountDirectory").where("uid", "==", uid));
  await deletionRef(uid).set({chatPeople, purgeAt: runtime.now() + LATE_WRITES});
}

/** Locks the account at once. Nothing is erased before the due date, which a repeated request never moves. */
async function scheduleDeletion(uid, {target, usernames, role, callerUid, saved}) {
  await requireNoOpenEmergency(uid);
  const record = {usernames, role, startedBy: callerUid, eraseAt: saved?.eraseAt || runtime.now() + DELETE_DELAY,
    wasDisabled: saved ? saved.wasDisabled === true : target.disabled === true};
  await deletionRef(uid).set(record);
  try {
    // An alert that arrived meanwhile still needs this sign-in.
    await requireNoOpenEmergency(uid);
    if (role === "ADMIN") await retireAdmin(callerUid, uid);
    else await auth.updateUser(uid, {disabled: true});
  } catch (error) {
    if (!saved) await deletionRef(uid).delete();
    throw error;
  }
  if (ORGANIZATION_ROLES.includes(role)) await closeSessions(uid, role);
  // Others keep their sign-in, which the disabled account cannot use. Revoking it would make a phone that was offline
  // until after a restore remove its data.
  else await invalidate([uid], "account", [uid]).catch(() => {});
  // The account is locked already, so a failure here only waits for the sweep of removed staff to try again.
  if (role === "ADMIN") await handOverAdminWork(uid).catch((error) => logFailure("admin_handover_failed", error));
  return record.eraseAt;
}

/** Undoes the lock. An account that was already disabled before the request stays disabled. */
async function unlock(uid, record) {
  if (!record.wasDisabled) await auth.updateUser(uid, {disabled: false});
  if (ORGANIZATION_ROLES.includes(record.role)) await db.collection("endedAccounts").doc(uid).delete();
  await deletionRef(uid).delete();
  await invalidate([uid], "account", [uid]).catch(() => {});
}

// Erases the accounts whose wait is over. An open emergency keeps the account until it is resolved.
async function eraseDueAccounts() {
  const due = await db.collection("accountDeletions").where("eraseAt", "<=", runtime.now()).limit(HELD_LIMIT).get();
  // The least recently tried first, so accounts that have to wait never block the ones behind them.
  const rows = [...due.docs].sort((a, b) => (a.data().triedAt || 0) - (b.data().triedAt || 0)).slice(0, PER_SWEEP);
  // One at a time, because one account with many files can take minutes.
  for (const row of rows) {
    const uid = row.id;
    try {
      await row.ref.update({triedAt: runtime.now()});
      if (await hasOpenEmergency(uid)) continue;
      const directory = await db.collection("accountDirectory").where("uid", "==", uid).get();
      const target = await findUser(uid);
      // Claimed in one step, so a restore and an erasure never both happen.
      const record = await db.runTransaction(async (transaction) => {
        const data = (await transaction.get(row.ref)).data();
        if (!(data?.eraseAt <= runtime.now()) || data.restoring) return null;
        transaction.update(row.ref, {erasing: true});
        return data;
      });
      if (!record) continue;
      const {usernames, role, startedBy} = record;
      const kept = usernames.some((username) => protectedAccount(target, username)) ||
        directory.docs.some((entry) => entry.get("protected") === true);
      // Before anything was removed, the deletion is dropped for an account that became protected, or that somebody
      // enabled again outside the app.
      if (!record.startedAt && (kept || (target && !target.disabled))) {
        await unlock(uid, kept ? record : {...record, wasDisabled: true});
        continue;
      }
      if (kept) continue;
      await eraseAccount(uid, {target, usernames, role, callerUid: startedBy, locked: true});
    } catch (error) {
      // The next run tries again. Nothing was removed yet without a start time, so it can still be restored.
      logFailure("account_deletion_due_failed", error);
      await db.runTransaction(async (transaction) => {
        const data = (await transaction.get(row.ref)).data();
        if (data?.erasing && !data.startedAt) transaction.update(row.ref, {erasing: false});
      }).catch((failure) => logFailure("account_deletion_release_failed", failure));
    }
  }
}

// Unlocks an account that is still waiting to be erased.
exports.adminRestoreAccount = onCall({enforceAppCheck: true}, async (request) => {
  await requireAdmin(request);
  const uid = text(request.data?.uid, 128);
  const notWaiting = () => new HttpsError("failed-precondition",
    "This account is not waiting to be deleted, or erasing it has already started.", {reason: "not_restorable"});
  if (!uid) throw notWaiting();
  const record = await db.runTransaction(async (transaction) => {
    const data = (await transaction.get(deletionRef(uid))).data();
    if (!data?.eraseAt || data.startedAt || data.erasing) throw notWaiting();
    transaction.update(deletionRef(uid), {restoring: true});
    return data;
  });
  try {
    await unlock(uid, record);
  } catch (error) {
    // The admin wanted to keep this account, so it is not erased before they had a day to try again.
    await deletionRef(uid).update({restoring: false, eraseAt: Math.max(record.eraseAt, runtime.now() + RETRY_GRACE)})
      .catch((failure) => logFailure("account_restore_release_failed", failure));
    throw error;
  }
  return {restored: true, uid};
});

/**
 * Tells a phone that was turned away whether its account can come back, so it only removes its data when the account
 * cannot. The phone is signed out by then, and the answer names nobody.
 */
exports.accountLockState = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const uid = text(request.data?.uid, 129);
  if (!/^[A-Za-z0-9_-]{1,128}$/.test(uid)) throw new HttpsError("invalid-argument", "This request is not valid.");
  const [user, record] = await Promise.all([findUser(uid), deletionRef(uid).get()]);
  if (!user) return {state: "erased"};
  if (record.data()?.eraseAt) return {state: "locked"};
  return {state: user.disabled ? "disabled" : "active"};
});

// Lets an admin delete one non-protected account. It is locked now and erased after the wait. An erasure that
// already started can be retried even if its sign-in is gone.
exports.adminDeleteAccount = onCall({
  enforceAppCheck: true, secrets: [...mediaTickets.objectStore.secrets], timeoutSeconds: 540,
}, async (request) => {
  const {caller} = await requireAdmin(request);
  const uid = text(request.data?.uid, 128);
  if (!uid || uid === caller.uid) throw new HttpsError("failed-precondition", "You cannot delete the account you are using.");
  const [target, rows, started] = await Promise.all([
    findUser(uid), db.collection("accountDirectory").where("uid", "==", uid).get(), deletionRef(uid).get(),
  ]);
  const saved = started.data()?.usernames ? started.data() : null;
  if (!target && !rows.docs.length && !saved) {
    throw new HttpsError("not-found", "This account no longer exists.", {reason: "gone"});
  }
  // Only the server writes these rows. People can edit their profile and display name, so neither decides anything
  // here. The sign-in name is used for an old account without a row, and only to confirm.
  const usernames = [...new Set([...rows.docs.map((row) => row.id), ...(saved?.usernames || [])])];
  if (!usernames.length) {
    usernames.push(text(isTemporaryEmail(target.email) ? target.email.split("@")[0] : target.displayName, 24).toLowerCase());
  }
  if (usernames.some((username) => protectedAccount(target, username)) || rows.docs.some((row) => row.get("protected") === true)) {
    throw new HttpsError("permission-denied", "This protected account cannot be deleted.", {reason: "protected"});
  }
  const typed = text(request.data?.confirmUsername, 40).toLowerCase().replace(/^@/, "");
  if (request.data?.confirmUsername === undefined) {
    throw new HttpsError("failed-precondition",
      "This version is too old to delete accounts. Update it, then type the username to confirm.", {reason: "update_required"});
  }
  if (!typed || !usernames.includes(typed)) {
    throw new HttpsError("invalid-argument", "The username you typed does not match this account.", {reason: "username_mismatch"});
  }
  const role = target ? roleFromUser(target) : rows.docs[0]?.get("role") || saved?.role || "USER";
  const underway = Boolean(saved?.startedAt || saved?.erasing);
  try {
    if (!target && !underway) {
      // A missing sign-in alone is not evidence that erasure was approved and the wait elapsed.
      if (saved?.eraseAt) return {deleted: false, scheduled: true, uid, eraseAt: saved.eraseAt};
      throw new HttpsError("failed-precondition", "The sign-in is missing. Restore it before scheduling deletion.");
    }
    if (target && !underway) {
      const eraseAt = await scheduleDeletion(uid, {target, usernames, role, callerUid: caller.uid, saved});
      return {deleted: false, scheduled: true, uid, eraseAt};
    }
    await eraseAccount(uid, {target, usernames, role, callerUid: caller.uid, locked: Boolean(saved?.eraseAt)});
  } catch (error) {
    if (error instanceof HttpsError) throw error;
    logFailure("account_deletion_incomplete", error);
    throw new HttpsError("unavailable",
      "The account was not completely deleted. Delete it again to finish.", {reason: "incomplete"});
  }
  return {deleted: true, uid};
});

// Removes what a signed-in phone wrote after its account was deleted, such as a place that would stay for ever.
async function sweepLateWrites() {
  const due = await db.collection("accountDeletions").where("purgeAt", "<=", runtime.now()).limit(100).get();
  await runInBatches(due.docs, 10, async (row) => {
    try {
      // An alert from the last moment keeps ringing until an admin resolves it. Then it is removed too.
      await deleteEmergencies(row.id);
      if (await hasOpenEmergency(row.id)) return;
      await deleteOwnedMedia(row.id, row.get("chatPeople") || []);
      await deletePlacesAndSync(row.id, [], await endedConnectionPaths(row.id));
      await deviceAccount(row.id).delete();
      await row.ref.delete();
    } catch (error) {
      // The next run tries again.
      logFailure("account_deletion_sweep_failed", error);
    }
  });
}

exports.accountDeletionSweep = onSchedule({
  schedule: "every 15 minutes", timeoutSeconds: 540, maxInstances: 1, secrets: mediaTickets.objectStore.secrets,
}, async () => {
  await eraseDueAccounts();
  await sweepLateWrites();
});

Object.defineProperty(exports, "_test", {
  value: {setNow: (now) => { runtime.now = now; }, LATE_WRITES, DELETE_DELAY, eraseDueAccounts}, enumerable: false,
});

// Used by other server modules. index.js does not deploy it.
Object.defineProperty(exports, "internal", {value: {releaseWork, holdWork}, enumerable: false});
