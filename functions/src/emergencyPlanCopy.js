// The copy of a safety plan that a phone sends when SOS is pressed. The phone encrypts it for the admins who can
// open the report, so the server keeps it without being able to read it. It is kept apart from the alert itself.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");
const {safetyCaller, planReference} = require("./safetyPlanAccess");
const {isSealed} = require("./sealedSection");
const {prepareRead, WHOLE_PLAN} = require("./safetyPlanAccessLog").accessLog;
const {encryptionSettings} = require("./encryptionSettings");
const {collectEmergencyAdminRecipients, validId} = require("./emergencyReports").internal;
const options = {enforceAppCheck: true, invoker: "public"};
const planCopyRef = id => db.collection("emergencyPlanCopies").doc(id);
// A whole plan of 18 full sections, with a wrapped key for each admin, stays well below this.
const MAX_COPY_LENGTH = 600_000;
const REOPENED_LIMIT_MILLIS = 24 * 60 * 60 * 1000;

/** The person who raised the alert: stores their copy, or without one returns the admins to encrypt it for. */
exports.emergencyPlanShare = onCall(options, async request => {
  const caller = await safetyCaller(request);
  const {id, value, complete} = request.data || {};
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  if (value != null && (!isSealed(value) || value.length > MAX_COPY_LENGTH)) {
    throw new HttpsError("invalid-argument", "Invalid plan copy.");
  }
  const report = await db.collection("emergencyReports").doc(id).get();
  if (caller.role !== "USER" || report.get("ownerUid") !== caller.uid) {
    throw new HttpsError("permission-denied", "Access denied.");
  }
  if (report.get("resolvedAt")) return {closed: true};
  if (!(await encryptionSettings()).sosPlanCopy) return {off: true};
  if (value == null) return {recipients: (await collectEmergencyAdminRecipients(id)).recipients};
  await db.runTransaction(async tx => {
    const saved = await tx.get(planCopyRef(id));
    // A later attempt that could not open every section must not replace a whole copy.
    if (saved.exists && saved.get("complete") === true && complete !== true) return;
    tx.set(planCopyRef(id), {ownerUid: caller.uid, value, complete: complete === true, savedAt: Date.now()});
  });
  return {saved: true};
});

/** Administrators: the copy for an open emergency. The person who sent it sees that it was opened. */
exports.emergencyPlanCopy = onCall(options, async request => {
  const caller = await safetyCaller(request);
  if (caller.role !== "ADMIN") throw new HttpsError("permission-denied", "Administrator access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  return db.runTransaction(async tx => {
    const report = await tx.get(db.collection("emergencyReports").doc(id));
    // An administrator cannot reopen an old, finished emergency only to read the plan.
    if (!report.exists || report.get("resolvedAt") || report.get("reopenedBy") === caller.uid &&
        Date.now() - (report.get("createdAt")?.toMillis?.() ?? 0) > REOPENED_LIMIT_MILLIS) {
      throw new HttpsError("failed-precondition", "This emergency is not open.", {reason: "NO_OPEN_EMERGENCY"});
    }
    const saved = await tx.get(planCopyRef(id));
    const ownerUid = report.get("ownerUid");
    if (!saved.exists || saved.get("ownerUid") !== ownerUid) {
      throw new HttpsError("not-found", "No plan copy has arrived for this emergency.", {reason: "NO_PLAN_COPY"});
    }
    const record = await prepareRead(tx, planReference(ownerUid), caller, [WHOLE_PLAN], {action: "EMERGENCY_READ"});
    record();
    return {ownerUid, value: saved.get("value"), complete: saved.get("complete") === true, savedAt: saved.get("savedAt")};
  });
});
