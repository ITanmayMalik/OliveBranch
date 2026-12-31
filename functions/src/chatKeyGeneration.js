// Membership removal changes the required send generation atomically with access removal.
// Existing envelopes stay available to remaining members so a client can preserve readable history.
function chatKeyChange(before, participantIds) {
  if (before.closedAt || !(before.participantIds || []).some(uid => !participantIds.includes(uid))) return {};
  const generation = before.keyGeneration ?? 0;
  if (!Number.isSafeInteger(generation) || generation < 0 || generation >= Number.MAX_SAFE_INTEGER) {
    throw new Error("Invalid conversation key generation");
  }
  return {keyGeneration: generation + 1};
}
module.exports = {chatKeyChange};
