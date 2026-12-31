const {chatKeyChange} = require("./chatKeyGeneration");
// Users and safe contacts: removes or blocks a person. The other person is never told by the app.
// Everything here can run again after an interruption. Location ends first, and an answer of "done" is only given
// once every step has finished.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {onDocumentCreated, onDocumentWritten} = require("firebase-functions/v2/firestore");
const crypto = require("node:crypto");
const adminClient = require("./firebaseAdminClient");
const {auth, db, FieldValue} = adminClient;
const {safetyCaller} = require("./safetyPlanAccess");
const {requireCurrentSession} = require("./accountSessions");
const {roleFromUser} = require("./accountPolicy");
const {recordMembershipEvent} = require("./supportGroups");
const {push} = require("./checkIns");
const {blockRef, cleanupRef, pairIds, pending, endedPeople} = require("./connectionState");

const MINUTE = 60_000;
const PERSONAL = ["USER", "SAFE_CONTACT"];
// The person's own request normally finishes within seconds, so the scheduled run only takes what was left behind.
const SWEEP_AFTER = 2 * MINUTE;
const PER_RUN = 100;
const MAX_PUSH_TRIES = 5;

const runtime = {now: () => Date.now()};
const options = {enforceAppCheck: true, invoker: "public", timeoutSeconds: 120};
const root = () => adminClient.database.ref();
const read = async location => (await adminClient.database.ref(location).get()).val();
const validUid = value => typeof value === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(value);
const notFinished = () => new HttpsError("unavailable", "This is not finished yet. Try again.", {reason: "not_finished"});
const without = (map, keep) => Object.fromEntries(Object.entries(map || {}).filter(([key]) => keep(key)));

async function personalCaller(request) {
  await requireCurrentSession(request);
  const caller = await safetyCaller(request);
  if (!PERSONAL.includes(caller.role)) {
    throw new HttpsError("permission-denied", "Only users and safe contacts can do this.");
  }
  const otherUid = request.data?.uid;
  return {caller, otherUid};
}

function otherPerson(caller, otherUid) {
  if (!validUid(otherUid) || otherUid === caller.uid) throw new HttpsError("invalid-argument", "Choose a person.");
  return otherUid;
}

async function sharedChats(first, second) {
  const chats = await db.collection("conversations").where("participantIds", "array-contains", first).get();
  return chats.docs.filter(chat => chat.get("participantIds").includes(second));
}

/** Only people this account really met can be removed or blocked, so the request cannot be used to test accounts. */
async function knownPerson(callerUid, otherUid) {
  const [friendships, listed, chats, block, cleanup] = await Promise.all([
    Promise.all(pairIds(callerUid, otherUid).map(id => db.collection("friendships").doc(id).get())),
    db.collection("friendLists").doc(callerUid).collection("friends").where("friendUid", "==", otherUid).limit(1).get(),
    sharedChats(callerUid, otherUid), blockRef(callerUid, otherUid).get(), cleanupRef(callerUid, otherUid).get(),
  ]);
  const friendship = friendships.find(row => row.exists);
  if (!friendship && listed.empty && !chats.length && !block.exists && !cleanup.exists) return null;
  const user = await auth.getUser(otherUid).catch(error => {
    if (error.code === "auth/user-not-found") return null;
    throw error;
  });
  if (user && !PERSONAL.includes(roleFromUser(user))) {
    throw new HttpsError("permission-denied", "Staff and administrators cannot be removed here.");
  }
  return {username: friendship?.get("participantUsernames")?.[otherUid] ||
    listed.docs[0]?.get("friendUsername") || block.get("username") ||
    chats.map(chat => chat.get("participantUsernames")?.[otherUid]).find(Boolean) || ""};
}

/**
 * Ends live location both ways. The marker closes the read rules first, because a phone that has not heard of this yet
 * keeps writing the old list of people. Other people's sharing and an SOS use other places and are not touched.
 */
async function endLocation(first, second) {
  const now = runtime.now();
  const pairs = [[first, second], [second, first]];
  const changes = {};
  for (const [owner, contact] of pairs) {
    const [share, marker] = await Promise.all([
      read(`liveLocations/${owner}`), read(`endedConnections/${owner}/${contact}`),
    ]);
    // Remembers which share named this person, so that it stays closed to them even if they connect again.
    const expiresAt = share?.authorized?.[contact] ? share.expiresAt : marker?.expiresAt;
    changes[`endedConnections/${owner}/${contact}`] = {
      id: crypto.randomUUID(), ...(expiresAt > now ? {expiresAt} : {}),
    };
    changes[`liveLocationAlways/${owner}/${contact}`] = null;
    changes[`liveLocations/${owner}/authorized/${contact}`] = null;
  }
  await root().update(changes);
  for (const [owner] of pairs) {
    // A share nobody else receives has no reason to stay on the server.
    const result = await adminClient.database.ref(`liveLocations/${owner}`).transaction(share =>
      share && Object.keys(share.authorized || {}).length ? undefined : null);
    if (result.committed) await adminClient.database.ref(`liveLocationTrails/${owner}`).remove();
  }
}

/** A timer must never promise to alert someone who can no longer be alerted. */
function timerWithout(timer, uid) {
  if (timer?.state !== "ACTIVE" || !timer.recipientUids?.includes(uid)) return null;
  const recipientUids = timer.recipientUids.filter(id => id !== uid);
  const removedUids = [...new Set([...(timer.removedUids || []), uid])];
  if (recipientUids.length) {
    return {
      ...timer, recipientUids, removedUids, messages: (timer.messages || []).filter(row => row.uid !== uid),
      updatedAt: FieldValue.serverTimestamp(),
    };
  }
  // Older app versions understand "cancelled", which is also what happened: nobody will be alerted.
  return {
    id: timer.id, ownerUid: timer.ownerUid, state: "CANCELLED", nobodyLeft: true, removedUids,
    startedAt: timer.startedAt, dueAt: timer.dueAt, endedAt: runtime.now(), updatedAt: FieldValue.serverTimestamp(),
  };
}

/** Takes a deleted account out of every running timer. A timer with nobody left ends, and its owner is told. */
async function endTimersWith(uid) {
  const timers = await db.collection("checkIns").where("recipientUids", "array-contains", uid).get();
  for (const row of timers.docs) {
    const cleanup = cleanupRef(uid, row.id);
    const told = await db.runTransaction(async tx => {
      const timer = timerWithout((await tx.get(row.ref)).data(), uid);
      if (!timer) return true;
      tx.set(row.ref, timer);
      if (!timer.nobodyLeft) return true;
      // Saved with the change, so the scheduled run repeats a message that did not get through.
      tx.set(cleanup, {
        id: crypto.randomUUID(), actorUid: uid, otherUid: row.id, startedAt: runtime.now(), ended: true,
        endedTimers: {[row.id]: timer.id},
      });
      return false;
    });
    if (!told) await finish(cleanup).catch(logFailure);
  }
}

/** Ends the connection, the private chat, plan access, timers and waiting requests in one step. */
async function endRecords(cleanup, actor, other) {
  const pairs = [[actor, other], [other, actor]];
  const ids = pairIds(actor, other);
  await db.runTransaction(async tx => {
    const get = (collection, id) => tx.get(db.collection(collection).doc(id));
    const [job, invite, chats, plans, timers, sessions] = await Promise.all([
      tx.get(cleanup), get("friendInviteOwners", actor),
      Promise.all(ids.map(id => get("conversations", id))),
      Promise.all(pairs.map(([owner]) => get("safetyPlans", owner))),
      Promise.all(pairs.map(([owner]) => get("checkIns", owner))),
      Promise.all(pairs.map(([owner]) => get("liveLocationSessions", owner))),
    ]);
    // Another run finished this request already, and the two people may have connected again since.
    if (!pending(job)) return;
    for (const id of ids) {
      tx.delete(db.collection("friendships").doc(id));
      tx.delete(db.collection("friendRequests").doc(id));
      for (const uid of [actor, other]) tx.delete(db.collection("friendLists").doc(uid).collection("friends").doc(id));
    }
    for (const chat of chats) {
      if (chat.exists && !["GROUP", "SUPPORT"].includes(chat.get("type")) && !chat.get("closedAt")) {
        tx.update(chat.ref, {closedAt: FieldValue.serverTimestamp()});
      }
    }
    // The last invite could already be in this person's hands. A newer one stays valid when this runs again.
    if (invite.exists && !invite.get("claimedBy") && !job.get("inviteEnded")) {
      tx.update(invite.ref, {code: "", codeHash: "", revokedAt: runtime.now()});
    }
    const endedTimers = {...(job.get("endedTimers") || {})};
    pairs.forEach(([owner, contact], index) => {
      tx.delete(db.collection("messagingPeerAccess").doc(owner).collection("peers").doc(contact));
      tx.delete(db.collection("liveLocationShares").doc(owner).collection("recipients").doc(contact));
      tx.delete(db.collection("sharedLocations").doc(owner).collection("recipients").doc(contact));
      const plan = plans[index].data();
      if (plan && (plan.safeContactUids?.includes(contact) || plan.supportSafeContactUid === contact)) {
        tx.update(plans[index].ref, {
          safeContactUids: (plan.safeContactUids || []).filter(uid => uid !== contact),
          safeContactNames: without(plan.safeContactNames, uid => uid !== contact),
          ...(plan.supportSafeContactUid === contact ? {supportSafeContactUid: ""} : {}),
          updatedAt: Date.now(),
        });
      }
      const timer = timerWithout(timers[index].data(), contact);
      if (timer) {
        tx.set(timers[index].ref, timer);
        if (timer.nobodyLeft) endedTimers[owner] = timer.id;
      }
      const session = sessions[index].data();
      if (session?.recipientUids?.includes(contact)) {
        const recipientUids = session.recipientUids.filter(uid => uid !== contact);
        if (recipientUids.length) tx.update(sessions[index].ref, {recipientUids});
        else tx.delete(sessions[index].ref);
      }
    });
    // Kept with the job, so a second try still knows what the first one changed.
    tx.update(cleanup, {endedTimers, inviteEnded: true});
  });
}

async function endNotes(owner, contact) {
  const entries = await db.collection("privateEntries").where("allowedUsers", "array-contains", contact).get();
  for (const entry of entries.docs.filter(row => row.get("ownerUid") === owner)) {
    await db.runTransaction(tx => stripNote(tx, entry.ref, new Set([contact])));
  }
}

async function stripNote(tx, reference, people) {
  const value = (await tx.get(reference)).data();
  const gone = uid => uid !== value.ownerUid && people.has(uid);
  if (!value?.allowedUsers?.some(gone)) return;
  const change = {
    allowedUsers: value.allowedUsers.filter(uid => !gone(uid)), wrappedKeys: without(value.wrappedKeys, uid => !gone(uid)),
    updatedAt: FieldValue.serverTimestamp(),
  };
  if (value.accountWrappedKeys) change.accountWrappedKeys = without(value.accountWrappedKeys, uid => !gone(uid));
  if (value.deviceWrappedKeys) change.deviceWrappedKeys = without(value.deviceWrappedKeys, key => !gone(key.split("--")[0]));
  tx.update(reference, change);
}

async function endFiles(owner, contact) {
  const files = await db.collection("files").where("allowed_users", "array-contains", contact).get();
  for (const file of files.docs.filter(row => row.get("owner_id") === owner)) {
    // Files from the first app versions also carry the permission on the stored file itself.
    if (file.get("storage_path")) {
      await adminClient.bucket.file(file.get("storage_path")).setMetadata({metadata: {[`access_${contact}`]: null}})
          .catch(error => { if (error.code !== 404) throw error; });
    }
    const grant = db.collection("safetyPlanMediaGrants").doc(owner).collection("files").doc(file.id);
    await db.runTransaction(async tx => {
      const [media, granted] = await Promise.all([tx.get(file.ref), tx.get(grant)]);
      const value = media.data();
      if (value?.allowed_users?.includes(contact)) {
        const change = {allowed_users: value.allowed_users.filter(uid => uid !== contact)};
        for (const field of ["wrapped_keys", "account_wrapped_keys"]) {
          if (value[field]) change[field] = without(value[field], uid => uid !== contact);
        }
        if (value.device_wrapped_keys) {
          change.device_wrapped_keys = without(value.device_wrapped_keys, key => !key.startsWith(`${contact}--`));
        }
        tx.update(file.ref, change);
      }
      if (granted.exists) {
        tx.update(grant, Object.fromEntries(["readers", "independentReaders"]
            .map(field => [field, (granted.get(field) || []).filter(uid => uid !== contact)])));
      }
    });
  }
}

/** Takes the person who does not own a support ticket out of it. Tickets and groups of other people stay as they are. */
async function endTickets(actor, other) {
  for (const chat of await sharedChats(actor, other)) {
    if (chat.get("type") !== "SUPPORT") continue;
    await db.runTransaction(async tx => {
      const value = (await tx.get(chat.ref)).data();
      const leaving = value?.ownerUid === actor ? other : value?.ownerUid === other ? actor : null;
      if (!leaving || !value.participantIds.includes(leaving) || [value.staffUid, value.adminUid].includes(leaving)) return;
      const keys = await tx.get(chat.ref.collection("deviceKeys").where("uid", "==", leaving));
      const change = {
        participantIds: value.participantIds.filter(uid => uid !== leaving),
        ...(value.closedAt ? {} : {updatedAt: FieldValue.serverTimestamp()}),
      };
      for (const field of ["participantUsernames", "roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
        if (value[field]) change[field] = without(value[field], uid => uid !== leaving);
      }
      Object.assign(change, chatKeyChange(value, change.participantIds));
      tx.update(chat.ref, change);
      for (const key of keys.docs) tx.delete(key.ref);
      recordMembershipEvent(tx, chat.ref, "REMOVED", actor, leaving, value.participantUsernames || {});
    });
  }
}

/** Runs every step of one saved request. Throws when a step failed, and the saved request then stays for the next try. */
async function finish(cleanup) {
  const job = (await cleanup.get()).data();
  if (!job) return;
  const {actorUid, otherUid} = job;
  if (!job.ended) {
    await endLocation(actorUid, otherUid);
    await endRecords(cleanup, actorUid, otherUid);
    await Promise.all([
      endNotes(actorUid, otherUid), endNotes(otherUid, actorUid),
      endFiles(actorUid, otherUid), endFiles(otherUid, actorUid), endTickets(actorUid, otherUid),
    ]);
  }
  const saved = (await cleanup.get()).data();
  // Someone who believes that others will be alerted is in danger, so an ended timer is always announced. The
  // message names nobody and gives no reason.
  const told = await Promise.all(Object.entries(saved?.endedTimers || {})
      .map(([uid, checkInId]) => push(uid, {type: "check_in_nobody", checkInId})
          .then(answer => !answer.again).catch(() => false)));
  const pushTries = (saved?.pushTries || 0) + 1;
  await db.runTransaction(async tx => {
    const current = (await tx.get(cleanup)).data();
    // A newer request for the same person must still run completely.
    if (!current || current.id !== job.id) return;
    if (told.every(Boolean) || pushTries >= MAX_PUSH_TRIES) tx.delete(cleanup);
    // Only the message is left. The connection must not be ended a second time.
    else tx.update(cleanup, {pushTries, ended: true});
  });
  // Two runs can overlap a new connection. This puts back only what belongs to it.
  await reopen(actorUid, otherUid);
}

async function end(request, block) {
  const {caller, otherUid} = await personalCaller(request);
  const other = otherPerson(caller, otherUid);
  const person = await knownPerson(caller.uid, other);
  if (!person) {
    if (block) throw new HttpsError("failed-precondition", "This person cannot be blocked.");
    return {done: true, groups: [], checkIn: ""};
  }
  const cleanup = cleanupRef(caller.uid, other);
  let groups, timer;
  try {
    await db.runTransaction(async tx => {
      const [saved, blocked] = await Promise.all([tx.get(cleanup), tx.get(blockRef(caller.uid, other))]);
      const {ended, ...unfinished} = saved.data() || {};
      tx.set(cleanup, {
        ...(ended ? {} : unfinished),
        id: crypto.randomUUID(), actorUid: caller.uid, otherUid: other, startedAt: runtime.now(),
      });
      if (block && !blocked.exists) {
        tx.set(blockRef(caller.uid, other), {username: person.username, blockedAt: runtime.now()});
      }
    });
    await finish(cleanup);
    // Read back from the records, so a repeated request gives the same answer.
    groups = (await sharedChats(caller.uid, other)).filter(chat => chat.get("type") === "GROUP" && !chat.get("closedAt"));
    timer = (await db.collection("checkIns").doc(caller.uid).get()).data();
  } catch (error) {
    logFailure(error);
    throw notFinished();
  }
  const changed = timer?.removedUids?.includes(other);
  return {
    done: true,
    groups: groups.map(chat => ({conversationId: chat.id, names: chat.get("participantIds")
        .filter(uid => uid !== caller.uid).map(uid => chat.get("participantUsernames")?.[uid] || "").filter(Boolean)})),
    checkIn: !changed ? "" : timer.nobodyLeft ? "nobody" : timer.state === "ACTIVE" ? "fewer" : "",
  };
}

// Says that something failed, never whose connection it was.
function logFailure(error) {
  console.error(JSON.stringify({event: "connection_end_failed", code: error?.code || error?.name || "unknown"}));
}

/**
 * Opens location sharing again for two people who connected again. Nothing starts by itself: old shares are deleted,
 * and one that is still running on a phone stays closed to this person until it ends.
 */
async function reopen(first, second) {
  const [friendships, cleanups] = await Promise.all([
    Promise.all(pairIds(first, second).map(id => db.collection("friendships").doc(id).get())),
    Promise.all([cleanupRef(first, second).get(), cleanupRef(second, first).get()]),
  ]);
  if (!friendships.some(row => row.exists) || cleanups.some(pending)) return;
  for (const [owner, contact] of [[first, second], [second, first]]) {
    const location = `endedConnections/${owner}/${contact}`;
    const marker = await read(location);
    if (!marker?.id) continue;
    const share = await read(`liveLocations/${owner}`);
    const expiresAt = share?.authorized?.[contact] ? share.expiresAt : marker.expiresAt;
    await root().update({
      [`liveLocationAlways/${owner}/${contact}`]: null, [`liveLocations/${owner}/authorized/${contact}`]: null,
    });
    // A removal that began in the meantime wrote a new ID, and then nothing is opened.
    await adminClient.database.ref(location).transaction(current =>
      current === null ? null : current.id !== marker.id ? undefined : expiresAt > runtime.now() ? {expiresAt} : null);
  }
}

/** Finishes a removal that was interrupted, before the same two people connect again. */
async function finishPending(first, second) {
  for (const cleanup of [cleanupRef(first, second), cleanupRef(second, first)]) {
    if (pending(await cleanup.get())) await finish(cleanup);
  }
}

async function sweep() {
  const left = await db.collection("connectionCleanups")
      .where("startedAt", "<=", runtime.now() - SWEEP_AFTER).limit(PER_RUN).get();
  let failed = 0;
  for (const row of left.docs) {
    // One failure never holds back anyone else.
    await finish(row.ref).catch(error => { failed++; logFailure(error); });
  }
  return {handled: left.docs.length - failed, failed};
}

/** A note is written straight from a phone, which may still list a person who was removed. */
async function checkNoteReaders(event) {
  const before = event.data?.before?.data(), after = event.data?.after?.data();
  const added = (after?.allowedUsers || []).filter(uid => uid !== after.ownerUid && !before?.allowedUsers?.includes(uid));
  if (!added.length) return;
  const ended = await endedPeople(after.ownerUid);
  if (added.some(uid => ended.has(uid))) await db.runTransaction(tx => stripNote(tx, event.data.after.ref, ended));
}

exports.connectionRemove = onCall(options, request => end(request, false));
exports.connectionBlock = onCall(options, request => end(request, true));
/** Only lets this person ask again. The connection and everything shared stay ended. */
exports.connectionUnblock = onCall(options, async request => {
  const {caller, otherUid} = await personalCaller(request);
  await blockRef(caller.uid, otherPerson(caller, otherUid)).delete();
  return {done: true};
});
exports.connectionBlockedPeople = onCall(options, async request => {
  const {caller} = await personalCaller(request);
  const rows = await db.collection("connectionBlocks").doc(caller.uid).collection("people").get();
  return {people: rows.docs.map(row => ({uid: row.id, username: row.get("username") || "", blockedAt: row.get("blockedAt") || 0}))
      .sort((left, right) => right.blockedAt - left.blockedAt)};
});
exports.connectionCleanupSweep = onSchedule(
  {schedule: "every 5 minutes", timeoutSeconds: 300, maxInstances: 1}, async () => { await sweep(); },
);
exports.connectionReopened = onDocumentCreated(
  {document: "friendships/{friendshipId}", retry: true}, async event => {
    const people = event.data?.get("participantIds");
    if (people?.length === 2) await reopen(people[0], people[1]);
  },
);
exports.connectionNoteReaders = onDocumentWritten({document: "privateEntries/{entryId}", retry: true}, checkNoteReaders);

for (const [name, value] of Object.entries({
  finishPending, reopen, endTimersWith, _test: {sweep, setNow: now => { runtime.now = now; }, MINUTE},
})) Object.defineProperty(exports, name, {value, enumerable: false});
