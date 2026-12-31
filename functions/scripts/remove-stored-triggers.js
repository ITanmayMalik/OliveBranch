// Deletes the check value of the cover's secret word from accounts that have not been opened since it moved to the phone.
// It only counts them unless OLIVE_TRIGGER_CLEANUP_CONFIRM_PROJECT repeats the project ID. No account is named in the output.
const projectId = String(process.env.OLIVE_TRIGGER_CLEANUP_PROJECT_ID || "").trim();
const confirmation = String(process.env.OLIVE_TRIGGER_CLEANUP_CONFIRM_PROJECT || "").trim();
if (!projectId || (confirmation && confirmation !== projectId)) {
  throw new Error("Set OLIVE_TRIGGER_CLEANUP_PROJECT_ID. To delete, set OLIVE_TRIGGER_CLEANUP_CONFIRM_PROJECT to the same ID.");
}
const storageBucket = process.env.OLIVE_TRIGGER_CLEANUP_STORAGE_BUCKET || `${projectId}.firebasestorage.app`;
process.env.GCLOUD_PROJECT = projectId;
process.env.FIREBASE_CONFIG = JSON.stringify({projectId, storageBucket});
const {listEveryUser, readProfile, removeStoredTrigger} = require("../src/accountStorage");

(async () => {
  let found = 0;
  let failed = 0;
  for (const {uid} of await listEveryUser()) {
    try {
      if (!(await readProfile(uid))?.triggerHash) continue;
      if (confirmation) await removeStoredTrigger(uid);
      found += 1;
    } catch {
      failed += 1;
    }
  }
  console.log(`${found} accounts ${confirmation ? "were cleaned" : "still have a stored value"} in ${projectId}.`);
  if (failed) {
    console.log(`${failed} accounts could not be read or changed. Run this again.`);
    process.exitCode = 1;
  }
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
