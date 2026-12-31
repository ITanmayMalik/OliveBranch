// Removes the readable copy of a private note or incident report 30 days after its owner's device
// verified the encrypted copy (issue #32). Off until system/privateEntryCleanup has {enabled: true},
// which the owner sets once the app that reads encrypted entries has been released.
const {onSchedule} = require("firebase-functions/v2/scheduler");
const logger = require("firebase-functions/logger");

const WAIT_MS = 30 * 24 * 60 * 60 * 1000;
const RECEIPT = /^accounts\/([^/]+)\/entry_receipts\/([A-Za-z0-9-]{8,64})\.(\d{1,20})\.json$/u;

async function metadataOf(file) {
  try {
    return (await file.getMetadata())[0];
  } catch (error) {
    if (error.code === 404) return null;
    throw error;
  }
}

/** The client proved decryption. The server checks that such a copy is still there and recoverable. */
async function encryptedCopyUsable(db, bucket, uid, entryId) {
  const keyset = (await db.collection("accountKeysets").doc(uid).get()).data();
  if (!keyset?.passwordRecovery) return false;
  const file = bucket.file(`accounts/${uid}/encrypted_entries/${entryId}.json`);
  if (!await metadataOf(file)) return false;
  try {
    const envelope = JSON.parse((await file.download())[0].toString("utf8"));
    return envelope.format === "olivebranch.privateEntry" && envelope.version === 1 &&
      envelope.accountId === uid && envelope.entryId === entryId &&
      envelope.key?.keyId === keyset.keyId && envelope.key?.epoch === keyset.epoch &&
      typeof envelope.key?.wrappedKey === "string" &&
      typeof envelope.payload === "string" && envelope.payload.length >= 40;
  } catch {
    return false;
  }
}

async function cleanPrivateEntries({db, bucket, now = Date.now()}) {
  const result = {removed: 0, kept: 0};
  if ((await db.collection("system").doc("privateEntryCleanup").get()).data()?.enabled !== true) {
    return result;
  }
  const [receipts] = await bucket.getFiles({matchGlob: "accounts/*/entry_receipts/*.json"});
  for (const receipt of receipts) {
    const match = RECEIPT.exec(receipt.name);
    if (!match) continue;
    try {
      const verified = Date.parse((await metadataOf(receipt))?.timeCreated);
      if (!(now - verified >= WAIT_MS)) continue;
      const [, uid, entryId, generation] = match;
      const legacy = bucket.file(`accounts/${uid}/history/private_entries/${entryId}.json`);
      const current = await metadataOf(legacy);
      if (current && String(current.generation) === generation) {
        if (!await encryptedCopyUsable(db, bucket, uid, entryId)) {
          result.kept += 1;
          continue;
        }
        // A change made after the check keeps the file.
        await legacy.delete({ifGenerationMatch: generation});
        result.removed += 1;
      }
      // Also drops receipts for a version that was since changed or removed.
      await receipt.delete({ignoreNotFound: true});
    } catch (error) {
      result.kept += 1;
      logger.warn("Private entry cleanup skipped one entry", {code: error.code});
    }
  }
  // Counts only: no account, entry or content.
  logger.info("Private entry cleanup", result);
  return result;
}

exports.privateEntryCleanup = onSchedule(
    {schedule: "every 24 hours", region: "northamerica-northeast1", timeoutSeconds: 540},
    async () => {
      const {getFirestore} = require("firebase-admin/firestore");
      const {getStorage} = require("firebase-admin/storage");
      await cleanPrivateEntries({db: getFirestore(), bucket: getStorage().bucket()});
    },
);
exports._test = {cleanPrivateEntries};
