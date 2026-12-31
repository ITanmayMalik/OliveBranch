// Remembers which chat message gave each person a file, so unsending the message takes back only that access.
// Only access a chat message created is ever removed. Everything else, and every share made before this record
// existed, is kept, because nobody can say where it came from. Both collections are readable by the server alone.
const ledgerRef = (db, ownerUid, mediaId) =>
  db.collection("chatShareGrants").doc(ownerUid).collection("files").doc(mediaId);
const messageKey = (conversationId, messageId) => `${conversationId}~${messageId}`;
const messageRef = (db, conversationId, messageId) =>
  db.collection("chatShareMessages").doc(messageKey(conversationId, messageId));

/** The ledger after one more share. Somebody who already had the file on their own is not counted as a chat reader. */
function withShare(saved, {conversationId, messageId, recipients, before, plan}) {
  const chatReaders = new Set(saved?.chatReaders || []);
  for (const id of recipients) {
    const planOnly = plan?.readers?.includes(id) && !plan.independentReaders?.includes(id);
    if (!before.includes(id) || planOnly) chatReaders.add(id);
  }
  return {
    chatReaders: [...chatReaders],
    messages: {...(saved?.messages || {}), [messageKey(conversationId, messageId)]: recipients},
  };
}

/** The owner shared or removed these people directly, so their access no longer hangs on any message. */
function withoutReaders(saved, uids) {
  return {...saved, chatReaders: (saved.chatReaders || []).filter(id => !uids.includes(id))};
}

/** Removes one unsent message and says who loses the file because no other message or grant still gives it. */
function withoutMessage(saved, key) {
  const messages = {...(saved.messages || {})};
  const recipients = messages[key] || [];
  delete messages[key];
  const held = new Set(Object.values(messages).flat());
  const ended = recipients.filter(id => !held.has(id) && saved.chatReaders?.includes(id));
  return {ledger: {...withoutReaders(saved, ended), messages}, ended};
}

module.exports = {ledgerRef, messageRef, messageKey, withShare, withoutReaders, withoutMessage};
