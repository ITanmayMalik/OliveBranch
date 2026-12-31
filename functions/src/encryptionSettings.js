// Server switches for the encryption rollout (issue #32). A missing document or field means off.
// Set by hand in Firestore at serverSettings/encryption. No client can read or write that document.
//   sosPlanCopy      phones send administrators an encrypted copy of the safety plan when SOS is pressed.
//   endAdminPlanRead administrators can no longer open a plan they are not assigned to.
// Turn on sosPlanCopy first, and endAdminPlanRead only after the apps that send the copy are widely installed.
const {db} = require("./firebaseAdminClient");

async function encryptionSettings(transaction) {
  const reference = db.collection("serverSettings").doc("encryption");
  const saved = await (transaction ? transaction.get(reference) : reference.get());
  return {
    sosPlanCopy: saved.get("sosPlanCopy") === true,
    endAdminPlanRead: saved.get("endAdminPlanRead") === true,
  };
}

module.exports = {encryptionSettings};
