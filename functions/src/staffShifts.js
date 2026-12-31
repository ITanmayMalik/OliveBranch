const {chatKeyChange} = require("./chatKeyGeneration");
// Support staff and ticket owners: runs shifts, clock-outs, and handing an open chat to another staff member.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onDocumentWritten} = require("firebase-functions/v2/firestore");
const {db, FieldValue} = require("./firebaseAdminClient");
const {safetyCaller, planReference} = require("./safetyPlanAccess");
const {chooseStaff, SHIFT_ENDING_WINDOW_MILLIS} = require("./safetyPlanPolicy");
const {PLAN_CONSULT, eligibleStaffCandidates, recordMembershipEvent} = require("./supportGroups");

const MAX_SHIFT_MILLIS = 16 * 60 * 60 * 1000;
const FLAG_BATCH_SIZE = 10;
const KEY_FIELDS = ["roomKeys", "participantPublicKeys", "accountRoomKeys"];

const staffReference = uid => db.collection("safetyStaff").doc(uid);
const millis = value => Number.isSafeInteger(value) && value > 0 ? value : 0;
const isOpenTicket = chat => chat?.type === "SUPPORT" && !chat.closedAt && chat.ticketStatus !== "COMPLETED";
const clearedFlags = () => ({
  staffClockedOutAt: FieldValue.delete(), staffHandoverChoice: FieldValue.delete(),
});

// Lists the open support chats currently assigned to one staff member.
async function openChatReferences(staffUid) {
  const chats = await db.collection("conversations").where("staffUid", "==", staffUid).get();
  return chats.docs.filter(chat => isOpenTicket(chat.data())).map(chat => chat.ref);
}

/**
 * Makes one chat match its staff member's saved shift state.
 * Reading that state in the same transaction keeps a clock-out and a return from crossing over.
 */
async function syncChatShift(reference, staffUid) {
  return db.runTransaction(async transaction => {
    const chat = (await transaction.get(reference)).data();
    const settings = (await transaction.get(staffReference(staffUid))).data() || {};
    if (!isOpenTicket(chat) || chat.staffUid !== staffUid) return;
    const clockedOutAt = millis(settings.clockedOutAt);
    if (clockedOutAt === millis(chat.staffClockedOutAt)) return;
    // updatedAt is the last activity staff see and sort by, so shift flags leave it alone.
    transaction.update(reference,
        clockedOutAt ? {staffClockedOutAt: clockedOutAt, staffHandoverChoice: ""} : clearedFlags());
    // Names stay empty so the timeline never exposes a staff username.
    recordMembershipEvent(transaction, reference, clockedOutAt ? "STAFF_CLOCKED_OUT" : "STAFF_RETURNED",
        staffUid, staffUid, {});
  });
}

/** Updates every open chat of a staff member and returns how many there are. Safe to repeat. */
async function syncStaffChats(staffUid) {
  const references = await openChatReferences(staffUid);
  let failed = false;
  for (let index = 0; index < references.length; index += FLAG_BATCH_SIZE) {
    const results = await Promise.allSettled(references.slice(index, index + FLAG_BATCH_SIZE)
        .map(reference => syncChatShift(reference, staffUid)));
    failed ||= results.some(result => result.status === "rejected");
  }
  // One failed chat must not stop the others. The caller can repeat the action to finish.
  if (failed) throw new HttpsError("unavailable", "Some chats were not updated. Try again.");
  return references.length;
}

// Durable delivery also repairs interrupted callable fan-out when staff never refresh again.
// Each transaction reads the latest shift, so delayed or repeated events cannot restore an old notice.
exports.syncStaffShiftNotices = onDocumentWritten({document: "safetyStaff/{staffUid}", retry: true}, async event => {
  const after = event.data?.after.data();
  if (!after) return;
  const before = event.data?.before.data();
  if (millis(before?.clockedOutAt) === millis(after.clockedOutAt)) return;
  await syncStaffChats(event.params.staffUid);
});

// Starts, resumes, or extends a shift. An active shift cannot be cut short to skip the clock-out window.
async function startShift(staffUid, endsAt) {
  await db.runTransaction(async transaction => {
    const reference = staffReference(staffUid);
    const settings = (await transaction.get(reference)).data() || {};
    const now = Date.now();
    if (!Number.isSafeInteger(endsAt) || endsAt <= now || endsAt > now + MAX_SHIFT_MILLIS) {
      throw new HttpsError("invalid-argument", "Choose a shift end within the next 16 hours.");
    }
    const currentEnd = millis(settings.shiftEndsAt);
    if (!millis(settings.clockedOutAt) && currentEnd > now && endsAt < currentEnd) {
      throw new HttpsError("failed-precondition", "An active shift can only be extended.");
    }
    transaction.set(reference, {available: true, shiftEndsAt: endsAt, clockedOutAt: 0}, {merge: true});
  });
}

// Ends a shift. Availability is saved first so no new chat can arrive while open chats are flagged.
async function clockOut(staffUid) {
  await db.runTransaction(async transaction => {
    const reference = staffReference(staffUid);
    const settings = (await transaction.get(reference)).data() || {};
    if (millis(settings.clockedOutAt)) return;
    const shiftEndsAt = millis(settings.shiftEndsAt);
    const now = Date.now();
    if (!shiftEndsAt) throw new HttpsError("failed-precondition", "Start a shift first.");
    if (now < shiftEndsAt - SHIFT_ENDING_WINDOW_MILLIS) {
      throw new HttpsError("failed-precondition", "You can clock out from 10 minutes before your shift ends.");
    }
    transaction.set(reference, {available: false, clockedOutAt: now}, {merge: true});
  });
}

/**
 * Clocks out everyone whose shift ran out. Their open chats stay with them, exactly as after a normal clock-out:
 * the ticket owner is told and chooses to wait or to get someone new.
 */
async function endExpiredShifts() {
  const over = await db.collection("safetyStaff").where("shiftEndsAt", ">=", 1).where("shiftEndsAt", "<=", Date.now()).get();
  const results = await Promise.allSettled(over.docs.filter(row => !millis(row.get("clockedOutAt")))
      .map(row => db.runTransaction(async transaction => {
        const settings = (await transaction.get(row.ref)).data() || {};
        const now = Date.now();
        // The shift may have been extended or ended meanwhile.
        if (millis(settings.clockedOutAt) || !millis(settings.shiftEndsAt) || settings.shiftEndsAt > now) return;
        transaction.set(row.ref, {available: false, clockedOutAt: now}, {merge: true});
      })));
  const failure = results.find(result => result.status === "rejected");
  if (failure) throw failure.reason;
}

/** Saves the simple availability switch. Switching on while clocked out counts as returning to work. */
async function setStaffAvailability(staffUid, available) {
  await db.runTransaction(async transaction => {
    const reference = staffReference(staffUid);
    const settings = (await transaction.get(reference)).data() || {};
    const returning = available && millis(settings.clockedOutAt) > 0;
    transaction.set(reference, {
      available,
      ...(returning ? {clockedOutAt: 0} : {}),
      // Without this, a shift that already ended would clock the person out again a moment later.
      ...(available && millis(settings.shiftEndsAt) <= Date.now() ? {shiftEndsAt: 0} : {}),
    }, {merge: true});
  });
  // Runs on every switch-on so a retry also repairs chats missed by an interrupted return.
  if (available) await syncStaffChats(staffUid);
}

/** Lets staff read, start, extend, or end their own shift. */
exports.staffShift = onCall({enforceAppCheck: true, invoker: "public"}, async request => {
  const caller = await safetyCaller(request);
  if (caller.role !== "STAFF") throw new HttpsError("permission-denied", "Staff only.");
  const action = request.data?.action;
  if (!["status", "start", "clockOut"].includes(action)) {
    throw new HttpsError("invalid-argument", "Choose a shift action.");
  }
  if (action === "start") await startShift(caller.uid, request.data.endsAt);
  if (action === "clockOut") await clockOut(caller.uid);
  // A refresh also finishes notices missed by an interrupted clock-out or return.
  const openChats = await syncStaffChats(caller.uid);
  const settings = (await staffReference(caller.uid).get()).data() || {};
  return {
    available: settings.available !== false,
    shiftEndsAt: millis(settings.shiftEndsAt),
    clockedOutAt: millis(settings.clockedOutAt),
    openChats,
  };
});

// Confirms the caller owns this open ticket. Missing chats get the same answer as other people's chats.
function requireOwnedOpenTicket(chat, caller) {
  if (chat?.type !== "SUPPORT" || chat.ownerUid !== caller.uid ||
      !["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Only the person who requested support can choose.");
  }
  if (!isOpenTicket(chat)) throw new HttpsError("failed-precondition", "This ticket is closed.");
}

// A ticket has working staff when someone is assigned, still a member, and not clocked out.
function assignedStaff(chat) {
  return chat.staffUid && chat.participantIds?.includes(chat.staffUid) ? chat.staffUid : "";
}
const needsStaff = chat => !assignedStaff(chat) || millis(chat.staffClockedOutAt) > 0;

// Saves that the owner will wait. Nothing changes when the staff member already returned.
async function waitForStaff(reference, caller) {
  return db.runTransaction(async transaction => {
    const chat = (await transaction.get(reference)).data();
    requireOwnedOpenTicket(chat, caller);
    const staffUid = assignedStaff(chat);
    if (!staffUid) throw new HttpsError("failed-precondition", "There is no staff member to wait for.");
    if (millis(chat.staffClockedOutAt) && chat.staffHandoverChoice !== "WAIT") {
      transaction.update(reference, {staffHandoverChoice: "WAIT"});
    }
    return {conversationId: reference.id, staffUid, choice: "WAIT"};
  });
}

// Finds the plan or request record that names the assigned staff. Group-created tickets have none.
async function readSourceRecord(transaction, chat, conversationId) {
  if (chat.supportOrigin === PLAN_CONSULT) {
    const snapshot = await transaction.get(planReference(chat.ownerUid));
    return snapshot.get("consultationConversationId") === conversationId ? snapshot : null;
  }
  if (chat.requestSource === "GROUP_CHAT") return null;
  const requests = db.collection("supportRequests");
  for (const id of new Set([chat.sourceConversationId || conversationId, chat.ownerUid])) {
    const snapshot = await transaction.get(requests.doc(id));
    if (snapshot.get("conversationId") === conversationId) return snapshot;
  }
  return null;
}

/** Replaces a clocked-out or missing staff member in the same chat, keeping its history readable. */
async function requestNewStaff(reference, caller) {
  const initial = (await reference.get()).data();
  requireOwnedOpenTicket(initial, caller);
  // Only key-ready staff can join, because the existing history must be shared with them.
  const candidates = needsStaff(initial) ? await eligibleStaffCandidates({strictKeyReady: true}) : [];
  return db.runTransaction(async transaction => {
    const chat = (await transaction.get(reference)).data();
    requireOwnedOpenTicket(chat, caller);
    const previousUid = assignedStaff(chat);
    // A second tap, or a staff member who came back, keeps whoever is assigned now.
    if (!needsStaff(chat)) return {conversationId: reference.id, staffUid: previousUid, choice: ""};
    const previous = previousUid ? await transaction.get(staffReference(previousUid)) : null;
    if (previous?.exists && !millis(previous.get("clockedOutAt"))) {
      // Their return is saved, but this chat was not updated yet.
      transaction.update(reference, clearedFlags());
      recordMembershipEvent(transaction, reference, "STAFF_RETURNED", previousUid, previousUid, {});
      return {conversationId: reference.id, staffUid: previousUid, choice: ""};
    }
    const settings = [];
    for (const candidate of candidates) {
      if (candidate.uid === chat.staffUid || chat.participantIds.includes(candidate.uid)) continue;
      settings.push({...candidate, ...(await transaction.get(staffReference(candidate.uid))).data()});
    }
    const selected = chooseStaff(settings);
    if (!selected) throw new HttpsError("failed-precondition", "No staff member is available.");
    const source = await readSourceRecord(transaction, chat, reference.id);
    const previousKeys = previousUid ?
      await transaction.get(reference.collection("deviceKeys").where("uid", "==", previousUid)) : null;

    const participantIds = [...chat.participantIds.filter(uid => uid !== previousUid), selected.uid];
    const participantUsernames = {...chat.participantUsernames, [selected.uid]: selected.username};
    delete participantUsernames[previousUid];
    const update = {
      staffUid: selected.uid, participantIds, participantUsernames, ...chatKeyChange(chat, participantIds),
      ...clearedFlags(), updatedAt: FieldValue.serverTimestamp(),
    };
    for (const field of KEY_FIELDS) {
      if (previousUid && Object.hasOwn(chat[field] || {}, previousUid)) {
        update[field] = {...chat[field]};
        delete update[field][previousUid];
      }
    }
    transaction.update(reference, update);
    for (const key of previousKeys?.docs || []) transaction.delete(key.ref);
    if (previous?.exists) {
      transaction.set(previous.ref, {
        activeCount: Math.max(0, (previous.get("activeCount") || 0) - 1),
      }, {merge: true});
    }
    transaction.set(staffReference(selected.uid), {activeCount: (selected.activeCount || 0) + 1}, {merge: true});
    if (source) {
      // Consultations never store the staff name on the plan, which the owner can read.
      transaction.set(source.ref, {
        staffUid: selected.uid, staffName: chat.supportOrigin === PLAN_CONSULT ? "" : selected.name,
        updatedAt: Date.now(),
      }, {merge: true});
    }
    recordMembershipEvent(transaction, reference, "STAFF_REPLACED", caller.uid, selected.uid,
        {[caller.uid]: chat.participantUsernames?.[caller.uid]}, {previousUid});
    return {conversationId: reference.id, staffUid: selected.uid, choice: ""};
  });
}

/** Lets the ticket owner wait for clocked-out staff or ask for someone new, now or later. */
exports.conversationStaffChoice = onCall({enforceAppCheck: true, invoker: "public"}, async request => {
  const caller = await safetyCaller(request);
  const {conversationId, action} = request.data || {};
  if (typeof conversationId !== "string" ||
      !/^(plan-consult|support)-[A-Za-z0-9_-]{1,300}$/.test(conversationId)) {
    throw new HttpsError("invalid-argument", "Invalid support conversation.");
  }
  if (!["wait", "request"].includes(action)) {
    throw new HttpsError("invalid-argument", "Choose to wait or request a staff member.");
  }
  const reference = db.collection("conversations").doc(conversationId);
  return action === "wait" ? waitForStaff(reference, caller) : requestNewStaff(reference, caller);
});

// Shared with the availability switch without becoming a deployed function.
Object.defineProperty(exports, "setStaffAvailability", {value: setStaffAvailability});
// Shared with the queue of waiting tickets.
for (const [name, value] of Object.entries({isOpenTicket, readSourceRecord, endExpiredShifts})) {
  Object.defineProperty(exports, name, {value});
}
