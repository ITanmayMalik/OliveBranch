// Support staff and people waiting for them: gives waiting tickets to staff, oldest first, and ends shifts that ran out.
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {onDocumentWritten} = require("firebase-functions/v2/firestore");
const {db, FieldValue} = require("./firebaseAdminClient");
const {isAssignable, chooseStaff, chooseConsultStaff} = require("./safetyPlanPolicy");
const {consultCounts} = require("./safetyConsultations");
const {PLAN_CONSULT, eligibleStaffCandidates, recordMembershipEvent} = require("./supportGroups");
const {isOpenTicket, readSourceRecord, endExpiredShifts} = require("./staffShifts");

const PER_RUN = 100;

function logFailure(event, error) {
  // Only the code: messages may name accounts.
  console.error(JSON.stringify({severity: "ERROR", event, code: error?.code || error?.name || "unknown"}));
}

/**
 * Lists the chats of open tickets without staff, oldest first.
 * Ticket numbers only go up, so they give the order even after a chat got new messages.
 */
async function waitingTickets() {
  const [requests, plans, groupTickets] = await Promise.all([
    db.collection("supportRequests").where("staffUid", "==", "").where("requested", "==", true).get(),
    db.collection("safetyPlans").where("staffUid", "==", "").where("consultationRequested", "==", true).get(),
    // Tickets made from a chat have no request record. They wait only after their staff member was removed.
    db.collection("conversations").where("staffUid", "==", "").where("requestSource", "==", "GROUP_CHAT").get(),
  ]);
  const found = new Map();
  const add = (id, record) => {
    if (typeof id === "string" && id) found.set(id, Number(record.get("ticketNumber") ?? -1));
  };
  requests.docs.forEach(record => add(record.get("conversationId"), record));
  plans.docs.forEach(record => add(record.get("consultationConversationId"), record));
  groupTickets.docs.filter(chat => isOpenTicket(chat.data())).forEach(chat => add(chat.id, chat));
  return [...found].sort((first, second) => first[1] - second[1]).map(([id]) => id);
}

/**
 * Gives one waiting ticket to the least busy staff member who is working now.
 * The ticket and every staff record are read again in the transaction. Two runs at once therefore never give a
 * ticket to two people, and never count the same person as free twice.
 * @return "assigned", "skipped" when the ticket no longer waits, or "nobody" when no one is free.
 */
async function assignTicket(conversationId, candidates) {
  const reference = db.collection("conversations").doc(conversationId);
  return db.runTransaction(async transaction => {
    const chat = (await transaction.get(reference)).data();
    if (!isOpenTicket(chat) || chat.staffUid || !Array.isArray(chat.participantIds) ||
        !chat.participantIds.includes(chat.ownerUid)) return "skipped";
    const consult = chat.supportOrigin === PLAN_CONSULT;
    const source = await readSourceRecord(transaction, chat, conversationId);
    // A cancelled or replaced request must not come back.
    if (!source && chat.requestSource !== "GROUP_CHAT") return "skipped";
    if (source && (source.get("staffUid") ||
        source.get(consult ? "consultationRequested" : "requested") !== true)) return "skipped";
    const staff = [];
    for (const candidate of candidates) {
      if (chat.participantIds.includes(candidate.uid)) continue;
      const settings = await transaction.get(db.collection("safetyStaff").doc(candidate.uid));
      staff.push({...candidate, reference: settings.ref, ...settings.data()});
    }
    if (!staff.some(person => isAssignable(person))) return "nobody";
    let selected;
    if (consult) {
      const counts = await consultCounts(transaction, chat.ownerUid, staff, conversationId);
      selected = chooseConsultStaff(staff.map(person => ({...person, consultCount: counts.get(person.uid) || 0})));
    } else {
      selected = chooseStaff(staff);
    }
    if (!selected) return "nobody";
    // updatedAt stays as it is, so the inbox still shows how long this person has been waiting.
    transaction.update(reference, {
      staffUid: selected.uid,
      participantIds: [...chat.participantIds, selected.uid],
      participantUsernames: {...chat.participantUsernames, [selected.uid]: selected.username},
      staffClockedOutAt: FieldValue.delete(), staffHandoverChoice: FieldValue.delete(),
    });
    transaction.set(selected.reference, {activeCount: (selected.activeCount || 0) + 1}, {merge: true});
    if (source) {
      // Consultations never store the staff name on the plan, which the owner can read.
      transaction.set(source.ref, {
        staffUid: selected.uid, staffName: consult ? "" : selected.name, updatedAt: Date.now(),
      }, {merge: true});
    }
    // People in a chat that already has messages see that someone new can read them.
    if (chat.lastMessageId) {
      recordMembershipEvent(transaction, reference, "STAFF_REPLACED", selected.uid, selected.uid, {});
    }
    return "assigned";
  });
}

/** Gives waiting tickets to staff, oldest first, until none wait or no one is free. */
async function assignWaitingTickets() {
  const waiting = (await waitingTickets()).slice(0, PER_RUN);
  if (!waiting.length) return 0;
  // Only staff whose chat key is ready, because a waiting chat may already hold messages.
  const candidates = await eligibleStaffCandidates({strictKeyReady: true});
  let assigned = 0;
  for (const id of candidates.length ? waiting : []) {
    try {
      const result = await assignTicket(id, candidates);
      if (result === "nobody") break;
      if (result === "assigned") assigned++;
    } catch (error) {
      // One broken ticket never holds back the next one. The next run tries it again.
      logFailure("support_assign_failed", error);
    }
  }
  return assigned;
}

/** True when a staff record changed so that this person can take a ticket now. */
function becameFree(before, after) {
  if (!after || !isAssignable(after)) return false;
  return !before || !isAssignable(before) || (after.activeCount || 0) < (before.activeCount || 0);
}

// Clocking in, switching to available, or closing a ticket gives out waiting tickets at once.
exports.assignSupportQueue = onDocumentWritten({document: "safetyStaff/{staffUid}", maxInstances: 5}, async event => {
  if (becameFree(event.data?.before.data(), event.data?.after.data())) await assignWaitingTickets();
});

// Ends shifts first, so no ticket goes to someone whose shift ran out. Also covers a chat key that became ready.
exports.supportQueueSweep = onSchedule(
  {schedule: "every 1 minutes", timeoutSeconds: 120, maxInstances: 2}, async () => {
    await endExpiredShifts().catch(error => logFailure("support_shift_end_failed", error));
    await assignWaitingTickets();
  },
);

Object.defineProperty(exports, "_test", {value: {assignWaitingTickets, assignTicket, becameFree, waitingTickets}});
