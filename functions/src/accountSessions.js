// All account roles: refuses a session that ended when one of the account's devices was removed.
const {HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");

/** Holds `validAfter` (seconds) and the start of device warnings. Clients can never read or write it. */
function deviceAccount(uid) {
  return db.collection("accountLoginDevices").doc(uid);
}

// Firebase keeps an ID token valid for up to an hour after its session is revoked. This closes that gap here.
async function requireCurrentSession(request) {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const validAfter = (await deviceAccount(uid).get()).get("validAfter");
  if (Number.isFinite(validAfter) && !(request.auth.token?.auth_time >= validAfter)) {
    throw new HttpsError("unauthenticated", "This session has ended. Sign in again.");
  }
  return uid;
}

module.exports = {deviceAccount, requireCurrentSession};
