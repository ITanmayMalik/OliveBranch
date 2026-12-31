// Keeps the chat key copies that a key change replaces, so a bad change can never destroy a chat's history.
// Rules cannot tell a real encrypted key from junk, so the server saves what was there before. Members can read it;
// nobody but the server can write it.
const {onDocumentUpdated} = require("firebase-functions/v2/firestore");
const {db, FieldValue} = require("./firebaseAdminClient");

async function archiveReplacedKeys(event) {
  const before = event.data.before.data();
  const after = event.data.after.data();
  const generation = before.roomKeyGeneration ?? 0;
  if (!before.roomKeys || (after.roomKeyGeneration ?? 0) === generation) return;
  // People who are no longer in the chat do not get their copies kept.
  const kept = values => Object.fromEntries(Object.entries(values || {})
    .filter(([uid]) => (after.participantIds || []).includes(uid)));
  const saved = db.collection("conversations").doc(event.params.conversationId)
    .collection("keyArchive").doc(String(generation));
  try {
    await saved.create({
        generation,
        roomKeys: kept(before.roomKeys),
        participantPublicKeys: kept(before.participantPublicKeys),
        accountRoomKeys: kept(before.accountRoomKeys),
        accountRoomKeyGeneration: before.accountRoomKeyGeneration ?? 0,
        keyHistory: before.keyHistory || "",
        replacedAt: FieldValue.serverTimestamp(),
      });
  } catch (error) {
    // A repeated event must never overwrite what was saved the first time.
    if (!(await saved.get()).exists) throw error;
  }
}

exports.chatKeyArchive = onDocumentUpdated(
  {document: "conversations/{conversationId}", retry: true}, archiveReplacedKeys,
);
Object.defineProperty(exports, "_test", {value: {archiveReplacedKeys}, enumerable: false});
