// Who may no longer reach whom. Small checks that other features share.
const adminClient = require("./firebaseAdminClient");
const {db} = adminClient;

const blockRef = (ownerUid, otherUid) =>
  db.collection("connectionBlocks").doc(ownerUid).collection("people").doc(otherUid);
const cleanupRef = (actorUid, otherUid) => db.collection("connectionCleanups").doc(`${actorUid}--${otherUid}`);
/** True while a removal has steps left to do. */
const pending = cleanup => cleanup.exists && !cleanup.get("ended");
/** Older friendships may name the pair in either order. */
const pairIds = (first, second) => [`${first}--${second}`, `${second}--${first}`];

/** Says who blocked whom. Give a transaction to make the answer part of it. */
async function blocksBetween(first, second, tx = null) {
  const read = ref => tx ? tx.get(ref) : ref.get();
  const [byFirst, bySecond] = await Promise.all([read(blockRef(first, second)), read(blockRef(second, first))]);
  return {byFirst: byFirst.exists, bySecond: bySecond.exists};
}

/** The people this account is disconnected from. A person who reconnected is not in the list. */
async function endedPeople(uid) {
  const rows = (await adminClient.database.ref(`endedConnections/${uid}`).get()).val() || {};
  return new Set(Object.keys(rows).filter(other => rows[other]?.id));
}

module.exports = {blockRef, cleanupRef, pairIds, pending, blocksBetween, endedPeople};
