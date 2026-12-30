// Admins: takes admin rights away from one account at a time, so two admins can never remove each other at once.
const {randomUUID} = require("node:crypto");
const {HttpsError} = require("firebase-functions/v2/https");
const {auth, db} = require("./firebaseAdminClient");

// A crashed run can hold the lock no longer than this.
const LEASE = 2 * 60_000;
// The last step is not started when the lock is about to end.
const MARGIN = 30_000;
const runtime = {now: () => Date.now()};
const lock = () => db.collection("systemLocks").doc("adminRemoval");

const isEnabledAdmin = (user) => Boolean(user) && !user.disabled && user.customClaims?.role === "ADMIN";

async function findUser(uid) {
  try {
    return await auth.getUser(uid);
  } catch (error) {
    if (error?.code === "auth/user-not-found") return null;
    throw error;
  }
}

/**
 * Disables an admin before the account is deleted. The admin who asks is read again while the lock is held. That
 * account is enabled and is not the one being removed, so at least one working admin always stays. A disabled account
 * never counts, so an admin who was just removed here cannot remove somebody else afterwards.
 */
async function retireAdmin(callerUid, uid) {
  const token = randomUUID();
  await db.runTransaction(async (transaction) => {
    const held = (await transaction.get(lock())).data();
    if (held?.expiresAt > runtime.now()) {
      throw new HttpsError("aborted", "Another Admin account is being removed right now. Try again in two minutes.",
        {reason: "admin_busy"});
    }
    transaction.set(lock(), {token, expiresAt: runtime.now() + LEASE});
  });
  try {
    if (callerUid === uid || !isEnabledAdmin(await findUser(callerUid))) {
      throw new HttpsError("failed-precondition",
        "The last Admin account cannot be deleted, and your own Admin account must still be active.", {reason: "last_admin"});
    }
    const held = (await lock().get()).data();
    if (held?.token !== token || held.expiresAt - runtime.now() < MARGIN) {
      throw new HttpsError("aborted", "Removing this Admin account took too long. Try again.", {reason: "admin_busy"});
    }
    await auth.updateUser(uid, {disabled: true});
  } finally {
    // If this fails, the lock ends by itself.
    await db.runTransaction(async (transaction) => {
      if ((await transaction.get(lock())).get("token") === token) transaction.delete(lock());
    }).catch(() => {});
  }
}

module.exports = {retireAdmin, findUser, _test: {LEASE, setNow: (now) => { runtime.now = now; }}};
