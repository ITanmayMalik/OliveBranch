// Support staff and administrators: opens one safety plan section at a time and records every opening for the plan owner.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db, FieldValue} = require("./firebaseAdminClient");
const {FIELD_KEYS} = require("./safetyPlanPolicy");
const {safetyCaller, planReference, canRead} = require("./safetyPlanAccess");
const {isSealed} = require("./sealedSection");
const {encryptionSettings} = require("./encryptionSettings");

const ORGANIZATION_ROLES = ["STAFF", "ADMIN"];
const WHOLE_PLAN = "all";
// Refreshing the same section again inside one window belongs to the same opening.
const SAME_READ_MILLIS = 10 * 60 * 1000;
const EMERGENCY_READ_MILLIS = 30 * 60 * 1000;
const REOPENED_LIMIT_MILLIS = 24 * 60 * 60 * 1000;

function logEntry(caller, action, sections, reason = "") {
  return {byUid: caller.uid, byName: caller.name || "", byRole: caller.role, action, sections, reason,
    at: FieldValue.serverTimestamp()};
}

// Every edit gets its own entry.
function recordEdit(transaction, planRef, caller, sections) {
  transaction.create(planRef.collection("accessLog").doc(), logEntry(caller, "EDIT", sections));
}

/**
 * Reads the entry for this opening and returns the function that writes it. Firestore needs all reads before writes,
 * and the plan is returned only when the same transaction saves the entry.
 */
async function prepareRead(transaction, planRef, caller, sections, {action = "READ", reason = "", scope = ""} = {}) {
  const window = scope || Math.floor(Date.now() / SAME_READ_MILLIS);
  const reference = planRef.collection("accessLog").doc([caller.uid, action, sections.join("+"), window].join("_"));
  const existing = await transaction.get(reference);
  return () => {
    if (!existing.exists) transaction.create(reference, logEntry(caller, action, sections, reason));
  };
}

/** Staff and admins see a ticket number. Only an admin who reads a plan in an emergency also receives the name. */
function withoutNames(plan) {
  return {...plan, ownerName: "", safeContactNames: {}};
}

function readerUids(plan) {
  const assigned = plan.consultationRequested === true ? [plan.staffUid, plan.adminUid] : [];
  return [...new Set([plan.ownerUid, ...(plan.safeContactUids || []), ...assigned].filter(Boolean))];
}

// Keeps only the requested sections, so nobody receives a section that the log does not name.
function planSections(plan, sections, {named = false} = {}) {
  const only = (values) => Object.fromEntries(Object.entries(values || {}).filter(([key]) => sections.includes(key)));
  return {
    ownerUid: plan.ownerUid || "", ownerName: named ? plan.ownerName || "" : "",
    staffUid: plan.staffUid || "", staffName: plan.staffName || "",
    adminUid: plan.adminUid || "", adminName: plan.adminName || "",
    consultationRequested: plan.consultationRequested === true,
    consultationConversationId: plan.consultationConversationId || "",
    ticketNumber: Number.isSafeInteger(plan.ticketNumber) ? plan.ticketNumber : -1,
    plansCompletedAt: plan.plansCompletedAt || 0, updatedAt: plan.updatedAt || 0,
    safeContactUids: [], safeContactNames: {},
    // Whose account keys an edit of an encrypted section must be wrapped for. Account IDs only, without names.
    readerUids: readerUids(plan),
    fields: only(plan.fields), pendingConflicts: only(plan.pendingConflicts),
    resolvedConflicts: only(plan.resolvedConflicts),
  };
}

// Names the older sections that still hold something, without returning what they hold.
function olderSections(plan) {
  return FIELD_KEYS.filter((key) => /_(essentials|dependants)$/.test(key)).filter((key) => {
    const value = plan.fields?.[key]?.value || "";
    if (isSealed(value)) return plan.fields[key].empty !== true;
    try {
      return JSON.parse(value).items.length > 0;
    } catch (_) {
      return value.trim().length > 0;
    }
  });
}

// An administrator cannot reopen an old, finished emergency only to read the plan.
function openEmergency(report, caller, now) {
  if (report.get("resolvedAt")) return false;
  const createdAt = report.get("createdAt")?.toMillis?.() ?? 0;
  return report.get("reopenedBy") !== caller.uid || now - createdAt <= REOPENED_LIMIT_MILLIS;
}

function emergencyReason(value) {
  if (value == null) return "";
  const reason = typeof value === "string" ? value.trim() : "";
  if (reason.length < 10 || reason.length > 300) {
    throw new HttpsError("invalid-argument", "Give a reason of 10 to 300 characters.");
  }
  return reason;
}

exports.safetyPlanOpen = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (!ORGANIZATION_ROLES.includes(caller.role)) throw new HttpsError("permission-denied", "Organization access only.");
  const ownerUid = request.data?.ownerUid;
  const section = request.data?.section;
  const reference = planReference(ownerUid);
  if (!FIELD_KEYS.includes(section)) throw new HttpsError("invalid-argument", "Choose a plan section.");
  const reason = emergencyReason(request.data?.reason);
  return db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(reference);
    const plan = snapshot.data();
    if (canRead(caller, plan, ownerUid)) {
      const record = await prepareRead(transaction, reference, caller, [section]);
      record();
      return {plan: planSections(plan, [section]), olderSections: olderSections(plan), emergency: false};
    }
    if (caller.role !== "ADMIN") {
      throw new HttpsError("permission-denied", "Plan is no longer shared with this account.");
    }
    if ((await encryptionSettings(transaction)).endAdminPlanRead) {
      throw new HttpsError("failed-precondition",
          "Administrators see a plan only as the copy sent with SOS. Open it from the emergency.", {reason: "SOS_COPY_ONLY"});
    }
    const now = Date.now();
    const reports = await transaction.get(db.collection("emergencyReports").where("ownerUid", "==", ownerUid));
    if (!reports.docs.some((report) => openEmergency(report, caller, now))) {
      throw new HttpsError("failed-precondition", "You are not assigned to this plan, and there is no open emergency.",
          {reason: "NO_OPEN_EMERGENCY"});
    }
    if (!plan) throw new HttpsError("not-found", "This person has no safety plan yet.", {reason: "NO_PLAN"});
    const grantReference = reference.collection("emergencyReads").doc(caller.uid);
    const saved = (await transaction.get(grantReference)).data();
    const grant = reason ? {reason, startedAt: now, expiresAt: now + EMERGENCY_READ_MILLIS} : saved;
    if (!(grant?.expiresAt > now)) {
      throw new HttpsError("failed-precondition", "Give a reason to read this plan.", {reason: "REASON_REQUIRED"});
    }
    const record = await prepareRead(transaction, reference, caller, [section],
        {action: "EMERGENCY_READ", reason: grant.reason, scope: String(grant.startedAt)});
    if (reason) transaction.set(grantReference, grant);
    record();
    return {plan: planSections(plan, [section], {named: true}), olderSections: olderSections(plan), emergency: true,
      expiresAt: grant.expiresAt};
  });
});

// Records the opening of a document attached to a plan. The caller must not hand out the file when this fails.
async function recordDocumentOpen(ownerUid, caller, sections, mediaId) {
  if (!ORGANIZATION_ROLES.includes(caller.role)) return;
  const reference = planReference(ownerUid);
  await db.runTransaction(async (transaction) => {
    const window = Math.floor(Date.now() / SAME_READ_MILLIS);
    const record = await prepareRead(transaction, reference, caller, sections,
        {action: "DOCUMENT", scope: `${mediaId}_${window}`});
    record();
  });
}

Object.defineProperty(exports, "accessLog", {
  value: {ORGANIZATION_ROLES, WHOLE_PLAN, prepareRead, recordEdit, planSections, withoutNames, recordDocumentOpen},
});
