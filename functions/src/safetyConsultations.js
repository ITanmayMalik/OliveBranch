// Users and support staff: opens and updates safety-plan consultations.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db, FieldValue} = require("./firebaseAdminClient");
const {listEveryUser, readProfile} = require("./accountStorage");
const {accountUsername} = require("./accountUsername");
const {staffEligible, chooseConsultStaff} = require("./safetyPlanPolicy");
const {safetyCaller, currentCaller, planReference} = require("./safetyPlanAccess");
const {saveSupportConversation, supportConversationId, PLAN_CONSULT, filterKeyReadyCandidates} = require("./supportGroups");
const {reserveSupportTicketNumber} = require("./supportTicketNumbers");
// Counts the open consultations of each staff member, leaving out the plan that is being assigned.
async function consultCounts(transaction, ownerUid, candidates, consultationConversationId) {
  const counts = new Map();
  const activePlans = await transaction.get(
    db.collection("safetyPlans").where("consultationRequested", "==", true),
  );
  const candidateSet = new Set(candidates.map((staff) => staff.uid));
  const openPlans = activePlans.docs.filter((doc) =>
    doc.id !== ownerUid && candidateSet.has(doc.get("staffUid")),
  );
  const convIds = [...new Set(openPlans
    .map((doc) => doc.get("consultationConversationId"))
    .filter((id) => typeof id === "string" && id.length > 0 && id !== consultationConversationId))];
  const convSnaps = await Promise.all(
    convIds.map((id) => transaction.get(db.collection("conversations").doc(id))),
  );
  const closedConvs = new Set(
    convSnaps
      .filter((snap) => snap.exists && (snap.get("closedAt") || snap.get("ticketStatus") === "COMPLETED"))
      .map((snap) => snap.id),
  );
  for (const doc of openPlans) {
    const convId = doc.get("consultationConversationId");
    if (convId && closedConvs.has(convId)) continue;
    const staffUid = doc.get("staffUid");
    counts.set(staffUid, (counts.get(staffUid) || 0) + 1);
  }
  return counts;
}

exports.safetyPlanConsult = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  // Asking for support is never refused here. Ending it needs a current session.
  const caller = await (request.data?.action === "stop" ? currentCaller : safetyCaller)(request);
  const action = request.data?.action;
  if (caller.role !== "USER" || !["request", "stop"].includes(action)) {
    throw new HttpsError("permission-denied", "Owner only.");
  }
  const reference = planReference(caller.uid);
  const newConversationId = supportConversationId(caller.uid, PLAN_CONSULT);
  const rawCandidates = [];
  if (action === "request") {
    for (const user of await listEveryUser()) {
      if (user.disabled || user.customClaims?.role !== "STAFF") continue;
      const profile = await readProfile(user.uid);
      if (staffEligible(user, profile)) {
        const username = await accountUsername(user.uid);
        rawCandidates.push({uid: user.uid, name: username, username});
      }
    }
  }
  const candidates = action === "request" ? await filterKeyReadyCandidates(rawCandidates) : [];
  const result = await db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(reference);
    if (!snapshot.exists) throw new HttpsError("failed-precondition", "Sync the plan before sharing.");
    const plan = snapshot.data();
    const wasRequested = plan.consultationRequested === true;
    const consultationRequested = action === "request";
    const assignmentNeeded = consultationRequested;
    const references = new Map(candidates.map((staff) => [staff.uid, db.collection("safetyStaff").doc(staff.uid)]));
    if (plan.staffUid && !references.has(plan.staffUid)) references.set(plan.staffUid, db.collection("safetyStaff").doc(plan.staffUid));
    const settings = new Map();
    for (const [uid, ref] of references) settings.set(uid, (await transaction.get(ref)).data() || {});
    const consultationConversationId = consultationRequested ?
      (wasRequested && plan.consultationConversationId ? plan.consultationConversationId : newConversationId) :
      (plan.consultationConversationId || "");
    const conversation = consultationConversationId ?
      await transaction.get(db.collection("conversations").doc(consultationConversationId)) : null;
    const current = wasRequested && plan.staffUid ? {uid: plan.staffUid, name: plan.staffName || "Staff member"} : null;
    const counts = assignmentNeeded && !current && candidates.length ?
      await consultCounts(transaction, caller.uid, candidates, consultationConversationId) : new Map();
    const selected = assignmentNeeded ?
      current || chooseConsultStaff(candidates.map((staff) => ({
        ...staff,
        ...settings.get(staff.uid),
        consultCount: counts.get(staff.uid) || 0,
      }))) : null;
    // An active request keeps its number. Every later consultation gets the next number.
    const ticketNumber = consultationRequested ?
      (wasRequested && Number.isSafeInteger(plan.ticketNumber) && plan.ticketNumber >= 0 ?
        plan.ticketNumber : await reserveSupportTicketNumber(transaction)) :
      (Number.isSafeInteger(plan.ticketNumber) ? plan.ticketNumber : -1);
    if (plan.staffUid && plan.staffUid !== selected?.uid) {
      transaction.set(references.get(plan.staffUid), {activeCount: Math.max(0, (settings.get(plan.staffUid)?.activeCount || 0) - 1)}, {merge: true});
    }
    if (selected && selected.uid !== plan.staffUid) transaction.set(references.get(selected.uid), {activeCount: (selected.activeCount || 0) + 1}, {merge: true});
    const updated = {...plan, staffUid: selected?.uid || "", staffName: "",
      adminUid: assignmentNeeded ? plan.adminUid || "" : "",
      adminName: assignmentNeeded ? plan.adminName || "" : "",
      ...(consultationRequested && !wasRequested ? {plansCompletedAt: 0} : {}),
      consultationRequested, consultationConversationId, ticketNumber, updatedAt: Date.now()};
    if (consultationRequested) await saveSupportConversation(
        {...updated, conversationId: consultationConversationId, supportOrigin: PLAN_CONSULT},
        updated.supportSafeContactUid || "", false, {transaction, snapshot: conversation});
    else if (action === "stop" && conversation?.exists && !conversation.get("closedAt")) {
      transaction.update(conversation.ref, {
        closedAt: FieldValue.serverTimestamp(), completedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(), ticketStatus: "COMPLETED",
      });
    }
    transaction.set(reference, updated);
    return {plan: updated};
  });
  return result;
});

// Shared with the queue of waiting tickets without becoming a deployed function.
Object.defineProperty(exports, "consultCounts", {value: consultCounts});
