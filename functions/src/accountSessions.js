// All account roles: ends sessions early, and refuses a session that has ended.
const {HttpsError} = require("firebase-functions/v2/https");
const adminClient = require("./firebaseAdminClient");
const {auth, db} = adminClient;

const ORGANIZATION_ROLES = ["STAFF", "ADMIN"];
// The database client waits for ever without a connection.
const MARK_TIMEOUT = 10_000;

/** Holds `validAfter` (seconds) and the start of device warnings. Clients can never read or write it. */
function deviceAccount(uid) {
  return db.collection("accountLoginDevices").doc(uid);
}

const endedError = () => new HttpsError("unauthenticated", "This session has ended. Sign in again.");

// Firebase keeps an ID token valid for up to an hour after its session is revoked. This closes that gap here.
async function requireCurrentSession(request) {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const validAfter = (await deviceAccount(uid).get()).get("validAfter");
  if (Number.isFinite(validAfter) && !(request.auth.token?.auth_time >= validAfter)) throw endedError();
  return uid;
}

/** The caller's live account record. A deleted account is only a session that has ended. */
async function callerAccount(request) {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in first.");
  const user = await auth.getUser(request.auth.uid).catch((error) => {
    throw error?.code === "auth/user-not-found" ? endedError() : error;
  });
  if (user.disabled) throw new HttpsError("permission-denied", "Account disabled.");
  return user;
}

// The Realtime Database rules cannot read Firestore, so they get their own copy of the time.
async function markEnded(uid, validAfter) {
  let timer;
  const late = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error("The database did not answer.")), MARK_TIMEOUT);
  });
  await Promise.race([adminClient.database.ref("endedSessions").update({[uid]: validAfter}), late])
    .finally(() => clearTimeout(timer));
}

/**
 * Ends every session of an account at once, also for ID tokens that have not expired yet.
 *
 * @param {{organization?: boolean, removed?: boolean}} options `organization` also closes the live map. `removed` leaves
 * no room for a sign-in in the same second, which a person who only removes a device still needs.
 */
async function endAccountSessions(uid, {organization = false, removed = false} = {}) {
  const validAfter = Math.floor(Date.now() / 1000) + (removed ? 1 : 0);
  await deviceAccount(uid).set({validAfter}, {merge: true});
  if (organization) await markEnded(uid, validAfter);
  await auth.revokeRefreshTokens(uid).catch((error) => {
    if (error?.code !== "auth/user-not-found") throw error;
  });
}

module.exports = {ORGANIZATION_ROLES, deviceAccount, requireCurrentSession, callerAccount, endAccountSessions};
