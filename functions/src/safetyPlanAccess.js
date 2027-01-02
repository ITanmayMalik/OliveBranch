// Users and support staff: checks who can read or edit a safety plan.
const {HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");
const {roleFromUser} = require("./accountPolicy");
const {ORGANIZATION_ROLES, callerAccount, requireCurrentSession} = require("./accountSessions");
const {usernameOrBlank} = require("./accountUsername");

// Authenticates a caller and returns only server-trusted identity details. Use it for asking for help and for reading.
// Anything that stops protection or changes who has access uses currentCaller instead.
async function safetyCaller(request) {
  const user = await callerAccount(request);
  // Organization privileges come from Admin-issued Auth claims, never from an editable profile or request body.
  const role = roleFromUser(user);
  if (!["USER", "SAFE_CONTACT", "STAFF", "ADMIN"].includes(role)) throw new HttpsError("permission-denied", "Safety plan access is unavailable for this role.");
  // Never for Users: an ended session must not stop someone who is asking for help.
  if (ORGANIZATION_ROLES.includes(role) || ORGANIZATION_ROLES.includes(request.auth.token?.role)) {
    await requireCurrentSession(request);
  }
  return {uid: user.uid, role, name: await usernameOrBlank(user.uid)};
}

/** The same caller, but refuses every role once its session has ended, for example on a device that was removed. */
async function currentCaller(request) {
  await requireCurrentSession(request);
  return safetyCaller(request);
}

// Validates an owner ID before creating its Firestore safety-plan reference.
function planReference(ownerUid) {
  if (typeof ownerUid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(ownerUid)) throw new HttpsError("invalid-argument", "Invalid owner.");
  return db.collection("safetyPlans").doc(ownerUid);
}

// Allows owners and the staff member or admin assigned to the open consultation to edit a safety plan.
function canEdit(caller, plan, ownerUid) {
  return (caller.role === "USER" && caller.uid === ownerUid) ||
    (caller.role === "STAFF" && plan?.staffUid === caller.uid && plan?.consultationRequested === true) ||
    (caller.role === "ADMIN" && plan?.adminUid === caller.uid && plan?.consultationRequested === true);
}

// Adds approved safe contacts to the roles that may read a safety plan.
function canRead(caller, plan, ownerUid) {
  return canEdit(caller, plan, ownerUid) ||
    (caller.role === "SAFE_CONTACT" && Array.isArray(plan?.safeContactUids) && plan.safeContactUids.includes(caller.uid));
}
module.exports = {safetyCaller, currentCaller, planReference, canEdit, canRead};
