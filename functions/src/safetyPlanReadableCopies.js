// Plan owners: keeps the readable text of a section that was just encrypted until a device has checked the encrypted
// copy and 30 days have passed (issue #32). No app can read this collection; only the owner gets the text back.
const {db} = require("./firebaseAdminClient");
const {isSealed} = require("./sealedSection");
const {encryptionSettings} = require("./encryptionSettings");

const CLEANUP_WAIT_MILLIS = 30 * 24 * 60 * 60 * 1000;
const readableCopiesRef = (ownerUid) => db.collection("safetyPlanReadableCopies").doc(ownerUid);

/**
 * Reads the copies of one owner and returns the function that saves them. The caller writes the plan in the same
 * transaction, so readable text never leaves the plan without being kept here, whoever encrypted it.
 *
 * `request` is passed only for the owner. `request.readableCopies` returns every copy still kept, to be compared
 * with what the device downloads and opens. `request.verified` lists the sections that matched, at the revision
 * opened. The first time records the check. A copy is removed only by another such confirmation 30 days later, with
 * both cleanupReadable and refuseReadable on, so a device that can no longer open a section never removes it.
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
  const {cleanupReadable, refuseReadable} = verified.length ? await encryptionSettings(transaction) : {};
  for (const key of sealedNow) {
    next[key] = {value: old.fields[key].value, revision: fields[key].revision};
  }
  for (const row of verified) {
    const copy = Object.hasOwn(next, row?.key) && next[row.key];
    // Only what the device saw counts: the section must still be at the revision it opened. A section encrypted by
    // this same request has not been downloaded yet.
    if (!copy || sealedNow.includes(row.key) || !isSealed(fields[row.key]?.value) ||
        copy.revision !== row.revision || fields[row.key].revision !== row.revision) continue;
    if (!copy.verifiedAt) next[row.key] = {...copy, verifiedAt: now};
    else if (cleanupReadable && refuseReadable && now - copy.verifiedAt >= CLEANUP_WAIT_MILLIS) delete next[row.key];
  }
  const unchanged = JSON.stringify(next) === JSON.stringify(saved);
  return {
    save: () => {
      if (!unchanged) transaction.set(reference, {fields: next, updatedAt: now});
    },
    ...(asked ? {kept: next} : {}),
  };
}

module.exports = {readableCopies, readableCopiesRef};
