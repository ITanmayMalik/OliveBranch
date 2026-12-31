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

// An app found the chat's keys damaged. Starting a new change lets it republish them with the earlier keys that the
// server kept. It asks for nothing a member could not already cause, and no key is read or written here.
exports.conversationRestoreChatKey = onCall({enforceAppCheck: true, invoker: "public"}, async request => {
  const caller = await safetyCaller(request);
  const {conversationId: id, generation} = request.data || {};
  if (typeof id !== "string" || !/^[A-Za-z0-9_-]{1,300}$/.test(id) || !Number.isSafeInteger(generation) || generation < 1
    || generation >= Number.MAX_SAFE_INTEGER) throw new HttpsError("invalid-argument", "Invalid conversation");
  return db.runTransaction(async transaction => {
    const reference = db.collection("conversations").doc(id);
    const row = await transaction.get(reference);
    if (!row.get("participantIds")?.includes(caller.uid)) throw new HttpsError("permission-denied", "Only conversation members can restore encryption");
    const required = row.get("keyGeneration") ?? 0;
    // A change that is already pending, or finished by someone else, needs nothing more.
    if (row.get("closedAt") || required !== generation || row.get("roomKeyGeneration") !== generation) return {keyGeneration: required};
    transaction.update(reference, {keyGeneration: generation + 1});
    return {keyGeneration: generation + 1};
  });
});
