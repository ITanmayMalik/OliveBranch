// Remembers which chat message gave each person a file, so unsending the message takes back only that access.
// Only access a chat message created is ever removed. Everything else, and every share made before this record
// existed, is kept, because nobody can say where it came from. Both collections are readable by the server alone.
const ledgerRef = (db, ownerUid, mediaId) =>
  db.collection("chatShareGrants").doc(ownerUid).collection("files").doc(mediaId);
const messageKey = (conversationId, messageId) => `${conversationId}~${messageId}`;
const messageRef = (db, conversationId, messageId) =>
  db.collection("chatShareMessages").doc(messageKey(conversationId, messageId));

// A note can carry several files, so each file has its own record under the message that shared the note.
const noteFileRef = (db, key, mediaId) => db.collection("chatShareMessages").doc(`${key}~${mediaId}`);

// Installed apps cannot say why they share a file with one person. Just before or after that file is sent to the same
// person in chat, it is the app catching the chat up, not a separate share.
const catchUpWindow = 5 * 60 * 1000;
const recent = time => Date.now() - time < catchUpWindow;
const omit = (map, uids) => Object.fromEntries(Object.entries(map || {}).filter(([id]) => !uids.includes(id)));

/** The ledger after one more share. Somebody who already had the file on their own is not counted as a chat reader. */
function withShare(saved, {conversationId, messageId, recipients, before, plan}) {
  const chatReaders = new Set(saved?.chatReaders || []);
  for (const id of recipients) {
    const planOnly = plan?.readers?.includes(id) && !plan.independentReaders?.includes(id);
    if (!before.includes(id) || planOnly || recent(saved?.catchUps?.[id])) chatReaders.add(id);
  }
  return {
    chatReaders: [...chatReaders],
    messages: {...(saved?.messages || {}), [messageKey(conversationId, messageId)]: recipients},
    catchUps: omit(saved?.catchUps, recipients),
    sentAt: {...(saved?.sentAt || {}), ...Object.fromEntries(recipients.map(id => [id, Date.now()]))},
  };
}

/** The ledger after a file attached to a shared note reached these people, listed by the message giving the note. */
function withNoteShares(saved, shares) {
  const messages = {...(saved?.messages || {})};
  for (const [key, people] of Object.entries(shares)) messages[key] = [...new Set([...(messages[key] || []), ...people])];
  return {...saved, messages,
    chatReaders: [...new Set([...(saved?.chatReaders || []), ...Object.values(shares).flat()])]};
}

/**
 * One person was given the file without saying why. Returns the ledger to save and whether the access came from the
 * chat. `conversationIds` are the chats holding one of these messages that this person belongs to.
 */
function withCatchUp(saved, {uid, newReader, conversationIds}) {
  const ledger = {chatReaders: [], messages: {}, ...saved};
  const direct = {...ledger, chatReaders: ledger.chatReaders.filter(id => id !== uid)};
  if (!newReader) {
    const fromChat = recent(ledger.sentAt?.[uid]);
    return {ledger: fromChat ? ledger : direct, fromChat};
  }
  const messages = Object.fromEntries(Object.entries(ledger.messages).map(([key, people]) =>
    [key, conversationIds.includes(key.split("~")[0]) ? [...new Set([...people, uid])] : people]));
  if (conversationIds.length) {
    return {ledger: {...ledger, messages, chatReaders: [...new Set([...ledger.chatReaders, uid])]}, fromChat: true};
  }
  // The message may still be waiting to be sent, so remember this until it arrives.
  return {ledger: {...direct, catchUps: {...ledger.catchUps, [uid]: Date.now()}}, fromChat: false};
}

/** The owner shared or removed these people directly, so their access no longer hangs on any message. */
function withoutReaders(saved, uids) {
  return {...saved, chatReaders: (saved.chatReaders || []).filter(id => !uids.includes(id)),
    catchUps: omit(saved.catchUps, uids)};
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

/** Who keeps the file when the owner's app takes it back itself while unsending the message `key`. */
function keptOnUnsend(saved, key, uids) {
  const messages = saved?.messages || {};
  // The server takes back exactly what a recorded message gave, so the app must remove nothing for it.
  if (messages[key]) return uids;
  const held = new Set(Object.values(messages).flat());
  return uids.filter(id => held.has(id));
}

module.exports = {ledgerRef, messageRef, noteFileRef, messageKey, withShare, withNoteShares, withCatchUp,
  withoutReaders, withoutMessage, keptOnUnsend};
