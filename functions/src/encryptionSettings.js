// Encryption is always on. Apps still ask for these switches, so the answer keeps its shape.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const SWITCHES = ["sosPlanCopy", "endAdminPlanRead", "encryptProfiles", "encryptPlans", "cleanupReadable",
  "refuseReadable"];

async function encryptionSettings() {
  return Object.fromEntries(SWITCHES.map((name) => [name, true]));
}

// Signed-in apps ask which switches are on.
const encryptionSwitches = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in first.");
  return {...await encryptionSettings(), now: Date.now()};
});

module.exports = {encryptionSettings, encryptionSwitches};
