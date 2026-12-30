// Enroll an existing chat once, so keys known by people removed before this release are replaced too.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {db} = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
exports.conversationPrepareKeyChange = onCall({enforceAppCheck: true, invoker: "public"}, async request => {
  const caller = await safetyCaller(request);
  const id = request.data?.conversationId;
  if (typeof id !== "string" || !/^[A-Za-z0-9_-]{1,300}$/.test(id)) throw new HttpsError("invalid-argument", "Invalid conversation");
  return db.runTransaction(async transaction => {
    const reference = db.collection("conversations").doc(id);
    const row = await transaction.get(reference);
    if (!row.get("participantIds")?.includes(caller.uid)) throw new HttpsError("permission-denied", "Only conversation members can prepare encryption");
    const generation = row.get("keyGeneration") ?? 0;
    if (!row.get("closedAt") && generation === 0) transaction.update(reference, {keyGeneration: 1});
    return {keyGeneration: row.get("closedAt") ? generation : Math.max(1, generation)};
  });
});
