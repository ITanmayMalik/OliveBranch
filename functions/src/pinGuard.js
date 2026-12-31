// The server's half of every browser PIN. It hands the half out only for the right PIN and counts wrong ones, so
// neither a copy of the browser's storage nor its clock helps anyone guess. Nothing here is used by emergency alerts.
const {createHash, randomBytes, timingSafeEqual} = require("node:crypto");
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");
const {requireCurrentSession} = require("./accountSessions");

const TRIES = 5, FIRST_WAIT_MS = 30_000, LONGEST_WAIT_MS = 15 * 60_000;
// After this many wrong PINs in a row the account password is needed to choose a new one.
const BLOCK_AT = 20;
const KEPT = 50;
const ID = /^[A-Za-z0-9_-]{16,64}$/;
const PROOF = /^[A-Za-z0-9+/]{43}=$/;

const pins = (uid) => db.collection("accountPinGuards").doc(uid).collection("pins");
const digest = (proof) => createHash("sha256").update(proof).digest("base64");

async function guardRequest(request) {
  const uid = await requireCurrentSession(request);
  const {id, proof} = request.data || {};
  if (typeof id !== "string" || !ID.test(id) || typeof proof !== "string" || !PROOF.test(proof)) {
    throw new HttpsError("invalid-argument", "Invalid PIN request.");
  }
  return {uid, id, proof};
}

exports.pinGuardSet = onCall({enforceAppCheck: true}, async (request) => {
  const {uid, id, proof} = await guardRequest(request);
  const share = randomBytes(32).toString("base64");
  await db.runTransaction(async (transaction) => {
    const reference = pins(uid).doc(id);
    // Never replaced: that would give a blocked or waiting PIN a fresh count.
    if ((await transaction.get(reference)).exists) throw new HttpsError("already-exists", "Choose the PIN again.");
    transaction.set(reference, {verifier: digest(proof), share, failures: 0, wrong: 0, lockouts: 0, lockedUntil: 0,
      usedAt: Date.now()});
  });
  // Signing out leaves entries behind, so only the most recently used ones are kept.
  const all = (await pins(uid).get()).docs.sort((a, b) => b.get("usedAt") - a.get("usedAt"));
  await Promise.all(all.slice(KEPT).map((row) => row.ref.delete()));
  return {share};
});

exports.pinGuardCheck = onCall({enforceAppCheck: true}, async (request) => {
  const {uid, id, proof} = await guardRequest(request);
  return db.runTransaction(async (transaction) => {
    const reference = pins(uid).doc(id);
    const row = await transaction.get(reference);
    if (!row.exists || row.get("wrong") >= BLOCK_AT) return {blocked: true};
    const saved = row.data(), now = Date.now();
    if (saved.lockedUntil > now) return {waitMs: saved.lockedUntil - now};
    if (timingSafeEqual(Buffer.from(digest(proof)), Buffer.from(saved.verifier))) {
      transaction.update(reference, {failures: 0, wrong: 0, lockouts: 0, lockedUntil: 0, usedAt: now});
      return {share: saved.share};
    }
    const wrong = saved.wrong + 1, failures = saved.failures + 1;
    if (wrong >= BLOCK_AT) {
      transaction.update(reference, {wrong, share: ""});
      return {blocked: true};
    }
    if (failures < TRIES) {
      transaction.update(reference, {wrong, failures});
      return {remaining: Math.min(TRIES - failures, BLOCK_AT - wrong)};
    }
    const waitMs = Math.min(FIRST_WAIT_MS * 2 ** saved.lockouts, LONGEST_WAIT_MS);
    transaction.update(reference, {wrong, failures: 0, lockouts: Math.min(saved.lockouts + 1, 5), lockedUntil: now + waitMs});
    return {waitMs};
  });
});
