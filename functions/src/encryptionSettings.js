// Server switches for the encryption rollout (issue #32). A missing document or field means off.
// Set by hand in Firestore at serverSettings/encryption. No client can read or write that document.
//   sosPlanCopy      phones send administrators an encrypted copy of the safety plan when SOS is pressed.
//   endAdminPlanRead administrators can no longer open a plan they are not assigned to.
//   encryptProfiles  apps encrypt the private profile fields and activity history values.
//   encryptPlans     apps encrypt the safety plan sections they save, and the owner's app converts readable ones.
//   cleanupReadable  30 days after a device verified its encrypted copy, it removes the readable one.
//   refuseReadable   storage rules refuse an upload that would put readable fields back after that removal.
// Turn on sosPlanCopy first, and endAdminPlanRead only after the apps that send the copy are widely installed.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");

const SWITCHES = ["sosPlanCopy", "endAdminPlanRead", "encryptProfiles", "encryptPlans", "cleanupReadable",
  "refuseReadable"];

async function encryptionSettings(transaction) {
  const reference = db.collection("serverSettings").doc("encryption");
  const saved = await (transaction ? transaction.get(reference) : reference.get());
  return Object.fromEntries(SWITCHES.map((name) => [name, saved.get(name) === true]));
}

// Signed-in apps ask which switches are on. The server time lets them measure the 30 days.
const encryptionSwitches = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in first.");
  return {...await encryptionSettings(), now: Date.now()};
});

module.exports = {encryptionSettings, encryptionSwitches};
