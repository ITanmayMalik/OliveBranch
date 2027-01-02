// Personal accounts connect through expiring, single-use invitations.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {randomInt, createHash} = require("node:crypto");
const {db, auth, FieldValue} = require("./firebaseAdminClient");
const {currentCaller} = require("./safetyPlanAccess");
const {roleFromUser} = require("./accountPolicy");
const {finishPending, reopen} = require("./connections");
const {cleanupRef, pending, blocksBetween} = require("./connectionState");

const LIFETIME = 48 * 60 * 60 * 1000;
const CODE_MIN = 6;
const CODE_MAX = 8;
// Look-alikes (0 and O, 1, l and I) are left out, so codes are easy to type from a screen or a note.
const CODE_SETS = ["ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz", "23456789"];
const CODE_CHARS = CODE_SETS.join("");
const CODE_TRIES = 5;
// Short codes can be guessed, so attempts are limited for each account. The limit shared by all accounts is a
// far higher backstop, because a low one would let a few accounts block everyone else's invites.
const LIMITS = {
  window: {span: 15 * 60 * 1000, count: 10},
  day: {span: 24 * 60 * 60 * 1000, count: 30},
  shortCodes: {span: 60 * 60 * 1000, count: 3000},
};
const options = {enforceAppCheck: true};
const hash = code => createHash("sha256").update(code).digest("hex");
const unavailable = () => new HttpsError("failed-precondition", "This invite has expired, was refreshed, or has already been used.");
const pick = chars => chars[randomInt(chars.length)];
// A random length with at least one capital, one small letter and one digit, in shuffled order.
function newCode() {
  const length = randomInt(CODE_MIN, CODE_MAX + 1);
  const code = CODE_SETS.map(pick);
  while (code.length < length) code.push(pick(CODE_CHARS));
  for (let last = code.length - 1; last > 0; last--) {
    const other = randomInt(last + 1);
    [code[last], code[other]] = [code[other], code[last]];
  }
  return code.join("");
}
// Every code this short shares the guessing limit, including eight digit codes issued earlier.
const isShortCode = code => code.length <= CODE_MAX;
const shortCodeAttempts = () => db.collection("friendInviteLimits").doc("short-codes");
const tooManyAttempts = message => new HttpsError("resource-exhausted", message);
function active(invite, now) {
  return Boolean(invite && invite.expiresAt > now && !invite.claimedBy && !invite.revokedAt);
}
async function personalCaller(request) {
  const caller = await currentCaller(request);
  if (!["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Invitations are for users and safe contacts.");
  }
  return caller;
}
function presentation(value) {
  return {code: value.code, expiresAt: value.expiresAt,
    link: `https://yourolivebranch.ca/get/?invite=${value.code}`};
}

async function currentInvite(request, create) {
  const caller = await personalCaller(request);
  const owner = db.collection("friendInviteOwners").doc(caller.uid);
  const now = Date.now();
  return db.runTransaction(async tx => {
    const previous = (await tx.get(owner)).data();
    if (active(previous, now) && (!create || request.data?.refresh !== true)) return presentation(previous);
    if (!create) return null;
    let code, codeHash, reference;
    for (let tries = 0; !reference; tries++) {
      if (tries === CODE_TRIES) throw new HttpsError("aborted", "Please generate the invite again.");
      code = newCode();
      codeHash = hash(code);
      const candidate = db.collection("friendInvites").doc(codeHash);
      // A used or expired code is never handed out again.
      if (!(await tx.get(candidate)).exists) reference = candidate;
    }
    const value = {ownerUid: caller.uid, code, codeHash, expiresAt: now + LIFETIME, claimedBy: "", revokedAt: 0};
    if (previous?.codeHash && active(previous, now)) {
      tx.update(db.collection("friendInvites").doc(previous.codeHash), {revokedAt: now});
    }
    tx.create(reference, {ownerUid: caller.uid, expiresAt: value.expiresAt, claimedBy: "", revokedAt: 0});
    tx.set(owner, value);
    return presentation(value);
  });
}

// Counts one more attempt in a time span, or returns null once the limit is reached.
function countAttempt(start, count, limit, now) {
  if (!(start > now - limit.span)) return {start: now, count: 1};
  return count >= limit.count ? null : {start, count: count + 1};
}

// Attempts are counted before the code is checked, so parallel requests cannot get around the limit.
async function reserveAttempt(attempt, shortCode) {
  await db.runTransaction(async tx => {
    const now = Date.now();
    const previous = (await tx.get(attempt)).data();
    const shared = shortCode ? (await tx.get(shortCodeAttempts())).data() : null;
    const window = countAttempt(previous?.windowStart, previous?.count, LIMITS.window, now);
    if (!window) throw tooManyAttempts("Too many attempts. Try again in 15 minutes.");
    const day = countAttempt(previous?.dayStart, previous?.dayCount, LIMITS.day, now);
    if (!day) throw tooManyAttempts("Too many attempts. Try again tomorrow.");
    const all = shortCode ? countAttempt(shared?.windowStart, shared?.count, LIMITS.shortCodes, now) : null;
    if (shortCode && !all) throw tooManyAttempts("Invites are busy. Try again in an hour.");
    tx.set(attempt, {windowStart: window.start, count: window.count, dayStart: day.start, dayCount: day.count});
    if (all) tx.set(shortCodeAttempts(), {windowStart: all.start, count: all.count});
  });
}

// Gives back only the attempt that succeeded. Clearing the count would let one good code reset the limit.
function refundAttempt(tx, attempt, own, shared) {
  if (own) tx.set(attempt, {...own, count: Math.max(0, own.count - 1), dayCount: Math.max(0, own.dayCount - 1)});
  if (shared) tx.set(shortCodeAttempts(), {...shared, count: Math.max(0, shared.count - 1)});
}

async function claimInvite(request) {
  const caller = await personalCaller(request);
  // Spaces are ignored and capitals matter. Eight digit and longer codes issued earlier still work.
  const code = typeof request.data?.code === "string" ? request.data.code.replace(/\s+/g, "") : "";
  if (!/^[A-Za-z0-9_-]{6,32}$/.test(code)) throw new HttpsError("invalid-argument", "Enter a valid invite code.");
  // Count rejected attempts too. No invite details are exposed to unauthenticated visitors.
  const attempt = db.collection("friendInviteAttempts").doc(caller.uid);
  const shortCode = isShortCode(code);
  await reserveAttempt(attempt, shortCode);
  const reference = db.collection("friendInvites").doc(hash(code));
  const initial = (await reference.get()).data();
  if (!initial || initial.ownerUid === caller.uid) {
    if (initial?.ownerUid === caller.uid) throw new HttpsError("invalid-argument", "You cannot use your own invite.");
    throw unavailable();
  }
  const ownerUser = await auth.getUser(initial.ownerUid).catch(() => null);
  if (!ownerUser || ownerUser.disabled || !["USER", "SAFE_CONTACT"].includes(roleFromUser(ownerUser))) throw unavailable();
  const [ownerDirectory, callerDirectory] = await Promise.all([
    db.collection("accountDirectory").where("uid", "==", initial.ownerUid).limit(1).get(),
    db.collection("accountDirectory").where("uid", "==", caller.uid).limit(1).get(),
  ]);
  const ownerName = ownerDirectory.docs[0]?.get("username");
  const callerName = callerDirectory.docs[0]?.get("username");
  if (!ownerName || !callerName) throw new HttpsError("failed-precondition", "Finish setting up your account first.");
  const participants = [caller.uid, initial.ownerUid].sort();
  const friendshipId = participants.join("--");
  // An interrupted removal is finished first, so nothing from the old connection comes back with the new one.
  await finishPending(caller.uid, initial.ownerUid);
  const ownerReference = db.collection("friendInviteOwners").doc(initial.ownerUid);
  const friendship = db.collection("friendships").doc(friendshipId);
  const conversation = db.collection("conversations").doc(friendshipId);
  const result = await db.runTransaction(async tx => {
    const [invite, owner, existingFriendship, existingConversation, own, shared, blocks, ending] = await Promise.all([
      tx.get(reference), tx.get(ownerReference), tx.get(friendship), tx.get(conversation),
      tx.get(attempt), shortCode ? tx.get(shortCodeAttempts()) : null, blocksBetween(caller.uid, initial.ownerUid, tx),
      Promise.all([tx.get(cleanupRef(caller.uid, initial.ownerUid)), tx.get(cleanupRef(initial.ownerUid, caller.uid))]),
    ]);
    // A blocked person gets the same answer as for any code that no longer works.
    if (blocks.bySecond || ending.some(pending)) throw unavailable();
    const refund = () => refundAttempt(tx, attempt, own.data(), shared?.data());
    const value = invite.data();
    // A network retry by the successful claimant returns its previous result.
    if (value?.claimedBy === caller.uid) {
      // It must not say "connected" once that connection was removed.
      if (!existingFriendship.exists) throw unavailable();
      refund();
      return {friendshipId, username: ownerName};
    }
    if (!active(value, Date.now()) || owner.get("codeHash") !== hash(code)) throw unavailable();
    if (blocks.byFirst) {
      throw new HttpsError("failed-precondition", "Unblock this person before you connect with them.", {reason: "blocked_by_you"});
    }
    const names = {[caller.uid]: callerName, [initial.ownerUid]: ownerName};
    if (!existingFriendship.exists) tx.create(friendship, {
      participantIds: participants, participantUsernames: names, acceptedRequestId: `invite-${hash(code)}`,
      createdAt: FieldValue.serverTimestamp(),
    });
    for (const [uid, peerUid, username] of [[caller.uid, initial.ownerUid, ownerName], [initial.ownerUid, caller.uid, callerName]]) {
      tx.set(db.collection("friendLists").doc(uid).collection("friends").doc(friendshipId), {
        friendshipId, friendUid: peerUid, friendUsername: username, createdAt: FieldValue.serverTimestamp(),
      });
    }
    if (!existingConversation.exists) tx.create(conversation, {
      type: "DIRECT",
      friendshipId, participantIds: participants, participantUsernames: names,
      createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      lastMessage: "", lastMessageId: "", lastSenderUid: "",
    });
    else if (existingConversation.get("closedAt") && !["GROUP", "SUPPORT"].includes(existingConversation.get("type"))) {
      tx.update(conversation, {closedAt: FieldValue.delete(), participantIds: participants, participantUsernames: names,
        updatedAt: FieldValue.serverTimestamp()});
    }
    tx.delete(db.collection("friendRequests").doc(`${caller.uid}--${initial.ownerUid}`));
    tx.delete(db.collection("friendRequests").doc(`${initial.ownerUid}--${caller.uid}`));
    tx.update(reference, {claimedBy: caller.uid, claimedAt: FieldValue.serverTimestamp()});
    tx.update(ownerReference, {claimedBy: caller.uid});
    refund();
    return {friendshipId, username: ownerName};
  });
  // The friendship trigger does the same and tries again, so a failure here never undoes the new connection.
  await reopen(caller.uid, initial.ownerUid).catch(() => {});
  return result;
}

exports.friendInviteCurrent = onCall(options, request => currentInvite(request, false));
exports.friendInviteCreate = onCall(options, request => currentInvite(request, true));
exports.friendInviteClaim = onCall(options, claimInvite);
exports._test = {active, currentInvite, claimInvite, LIFETIME, LIMITS};
