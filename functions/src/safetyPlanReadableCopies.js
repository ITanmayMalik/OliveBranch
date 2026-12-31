// Plan owners: keeps the readable text of a section that was just encrypted until a device has checked the encrypted
// copy and 30 days have passed (issue #32). No app can read this collection; only the owner gets the text back.
const {db} = require("./firebaseAdminClient");
const {isSealed} = require("./sealedSection");
const {encryptionSettings} = require("./encryptionSettings");

const CLEANUP_WAIT_MILLIS = 30 * 24 * 60 * 60 * 1000;
const readableCopiesRef = (ownerUid) => db.collection("safetyPlanReadableCopies").doc(ownerUid);

/**
 * Reads the copies of one owner and returns the function that saves them. The caller writes the plan in the same
 * transaction, so readable text never leaves the plan without being kept here.
 *
 * `request.verified` lists sections a device opened at that revision. Removal needs both cleanupReadable and
 * refuseReadable, and happens only on a later request.
 */
async function readableCopies(transaction, ownerUid, old, fields, request) {
  const sealedNow = Object.keys(fields).filter((key) => old?.fields?.[key] && isSealed(fields[key].value) &&
    !isSealed(old.fields[key].value));
  const verified = Array.isArray(request?.verified) ? request.verified.slice(0, 18) : [];
  const asked = request?.readableCopies === true;
  if (!sealedNow.length && !verified.length && !asked) return null;
  const reference = readableCopiesRef(ownerUid);
  const saved = (await transaction.get(reference)).data()?.fields || {};
  const next = {...saved};
  const now = Date.now();
  const {cleanupReadable, refuseReadable} = await encryptionSettings(transaction);
  if (cleanupReadable && refuseReadable) {
    for (const [key, copy] of Object.entries(saved)) {
      if (copy.verifiedAt && now - copy.verifiedAt >= CLEANUP_WAIT_MILLIS) delete next[key];
    }
  }
  for (const key of sealedNow) {
    next[key] = {value: old.fields[key].value, revision: fields[key].revision};
  }
  for (const row of verified) {
    const copy = Object.hasOwn(next, row?.key) && next[row.key];
    // Only what the device saw counts: the section must still be at the revision it opened.
    if (copy && !copy.verifiedAt && isSealed(fields[row.key]?.value) && fields[row.key].revision === row.revision) {
      next[row.key] = {...copy, verifiedAt: now};
    }
  }
  const unchanged = JSON.stringify(next) === JSON.stringify(saved);
  return {
    save: () => {
      if (!unchanged) transaction.set(reference, {fields: next, updatedAt: now});
    },
    ...(asked ? {unverified: Object.fromEntries(Object.entries(next).filter(([, copy]) => !copy.verifiedAt))} : {}),
  };
}

module.exports = {readableCopies, readableCopiesRef};
