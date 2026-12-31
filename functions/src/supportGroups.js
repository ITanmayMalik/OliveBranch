const {chatKeyChange} = require("./chatKeyGeneration");
// Users, safe contacts, and staff: creates their private support conversation.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {auth, db, FieldValue} = require("./firebaseAdminClient");
const {listEveryUser, readProfile} = require("./accountStorage");
const {accountUsername} = require("./accountUsername");
const {safetyCaller, planReference} = require("./safetyPlanAccess");
const {roleFromUser} = require("./accountPolicy");
const {staffEligible, chooseStaff} = require("./safetyPlanPolicy");
const {reserveSupportTicketNumber} = require("./supportTicketNumbers");
const {blocksBetween, endedPeople} = require("./connectionState");
const {syncTicketAlias} = require("./ticketAlias");
const crypto = require("node:crypto");

const PLAN_CONSULT = "PLAN_CONSULT";
const SUPPORT = "SUPPORT";
const NEEDS_ADMIN = "NEEDS_ADMIN";

// Creates a unique conversation ID so every new support ticket gets a separate chat.
function supportConversationId(ownerUid, origin = SUPPORT, ticketId = crypto.randomUUID()) {
  return `${origin === PLAN_CONSULT ? "plan-consult" : "support"}-${ownerUid}-${ticketId}`;
}

// Loads display usernames for every participant stored in a support conversation. Its owner stays anonymous.
async function participantNames(participantIds, ownerUid) {
  const alias = await syncTicketAlias(ownerUid);
  const usernames = await Promise.all(participantIds.map(accountUsername));
  return Object.fromEntries(participantIds.map((uid, index) => [
    uid, uid === ownerUid ? alias : (usernames[index] || uid),
  ]));
}

// Checks whether a staff or admin account has published its messaging encryption key.
async function hasRegisteredMessagingKey(uid, username) {
  const cleanUsername = String(username || "").trim().toLowerCase();
  if (!uid || !/^[a-z0-9_]{4,24}$/.test(cleanUsername)) return false;
  const row = await db.collection("messageDirectory").doc(cleanUsername).get();
  const publicKey = row.get("publicKey");
  return row.exists &&
    row.get("uid") === uid &&
    typeof publicKey === "string" &&
    publicKey.trim().length > 0;
}

// Prefers candidates that have published a messaging public key so chats encrypt immediately.
async function filterKeyReadyCandidates(candidates, {strict = false} = {}) {
  if (!candidates.length) return [];
  const readiness = await Promise.all(candidates.map(async candidate => ({
    candidate,
    ready: await hasRegisteredMessagingKey(candidate.uid, candidate.username),
  })));
  const ready = readiness.filter(entry => entry.ready).map(entry => entry.candidate);
  if (strict) return ready;
  return ready.length ? ready : candidates;
}

// Finds active staff accounts that are ready to receive another support chat.
async function eligibleStaffCandidates({strictKeyReady = false} = {}) {
  const staff = (await listEveryUser())
    .filter(user => !user.disabled && user.customClaims?.role === "STAFF");
  // Read the profiles together; one at a time made a new ticket slow to open.
  const profiles = await Promise.all(staff.map(user => readProfile(user.uid)));
  const result = staff.flatMap((user, index) => {
    const profile = profiles[index];
    return staffEligible(user, profile) ? [{
      uid: user.uid,
      name: profile.fullName,
      username: String(profile.username || user.displayName || "").trim().toLowerCase(),
    }] : [];
  });
  return filterKeyReadyCandidates(result, {strict: strictKeyReady});
}

// Checks group ownership, membership, and the two-person minimum before a removal.
function validateGroupRemoval(conversation, callerUid, participantUid) {
  const participantIds = Array.isArray(conversation?.participantIds) ? conversation.participantIds : [];
  if (conversation?.type !== "GROUP" || conversation.closedAt) {
    throw new HttpsError("failed-precondition", "Only an open group chat can remove a member.");
  }
  if (conversation.ownerUid !== callerUid) {
    throw new HttpsError("permission-denied", "Only the group owner can remove a member.");
  }
  if (!participantIds.includes(participantUid)) {
    throw new HttpsError("not-found", "This person is not in the group.");
  }
  if (participantIds.length <= 2) {
    throw new HttpsError("failed-precondition", "A group chat must keep at least two people.");
  }
  return participantIds.filter(uid => uid !== participantUid);
}

// Creates or updates the encrypted support chat for a support request or consultation.
async function saveSupportConversation(plan, safeContactUid = "", reopen = false, writeContext = null) {
  if (!plan?.ownerUid) return;
  const origin = plan.supportOrigin === PLAN_CONSULT ? PLAN_CONSULT : SUPPORT;
  const conversationId = plan.conversationId || supportConversationId(plan.ownerUid, origin);
  const reference = db.collection("conversations").doc(conversationId);
  // Keep membership and key cleanup atomic, including callers without an existing transaction.
  if (!writeContext) return db.runTransaction(async transaction => saveSupportConversation(
      {...plan, conversationId}, safeContactUid, reopen,
      {transaction, snapshot: await transaction.get(reference)}));
  const current = writeContext.snapshot;
  const previous = current.data() || {};
  const previousParticipants = previous.participantIds || [];
  const previousContact = plan.supportSafeContactUid;
  // Chat Info friends belong to the conversation; a plan refresh must not drop them.
  const personalParticipants = current.exists ? previousParticipants.filter(uid =>
    ![previous.ownerUid, previous.staffUid, previous.adminUid, previousContact].includes(uid)) :
    (Array.isArray(plan.personalParticipantUids) ? plan.personalParticipantUids : []);
  const participantIds = [...new Set([
    plan.ownerUid,
    ...personalParticipants,
    plan.staffUid,
    safeContactUid,
    plan.adminUid,
  ].filter(Boolean))];
  if (plan.staffUid && participantIds.length < 2) {
    throw new HttpsError("failed-precondition", "A support chat needs at least two people.");
  }
  const participantUsernames = await participantNames(participantIds, plan.ownerUid);
  // Completed tickets stay immutable. A later request must receive a new ID and ticket number.
  if (current.exists && current.get("closedAt")) {
    throw new HttpsError("failed-precondition", "Create a new ticket instead of reopening a completed chat.");
  }
  const removedParticipants = previousParticipants.filter(uid => !participantIds.includes(uid));
  const value = {
    type: "SUPPORT", ownerUid: plan.ownerUid, staffUid: plan.staffUid || "", adminUid: plan.adminUid || "",
    supportOrigin: origin, supportTag: plan.adminUid ? NEEDS_ADMIN : origin,
    friendshipId: conversationId, participantIds, participantUsernames, ...chatKeyChange(previous, participantIds),
    updatedAt: FieldValue.serverTimestamp(), lastMessage: current.data()?.lastMessage || "",
    lastMessageId: current.data()?.lastMessageId || "", lastSenderUid: current.data()?.lastSenderUid || "",
  };
  if (Number.isSafeInteger(plan.ticketNumber) && plan.ticketNumber >= 0) {
    value.ticketNumber = plan.ticketNumber;
  }
  if (plan.requestSource) value.requestSource = plan.requestSource;
  if (plan.sourceConversationId) value.sourceConversationId = plan.sourceConversationId;
  if (!current.exists) value.createdAt = FieldValue.serverTimestamp();
  // A clock-out notice belongs to the staff member who left, never to their replacement.
  if (current.data()?.staffClockedOutAt && current.data().staffUid !== value.staffUid) {
    value.staffClockedOutAt = FieldValue.delete();
    value.staffHandoverChoice = FieldValue.delete();
  }
  // Revoke only departing members' envelopes. Rotating this single history key loses old messages.
  const departingDevices = [];
  for (const uid of removedParticipants) {
    const keys = await writeContext.transaction.get(reference.collection("deviceKeys").where("uid", "==", uid));
    departingDevices.push(...keys.docs);
  }
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
    if (removedParticipants.some(uid => Object.hasOwn(previous[field] || {}, uid))) {
      value[field] = Object.fromEntries(Object.entries(previous[field]).filter(([uid]) => !removedParticipants.includes(uid)));
    }
  }
  // update replaces each whole map; set(merge) would retain the removed member's nested entries.
  if (current.exists) writeContext.transaction.update(reference, value);
  else writeContext.transaction.set(reference, value);
  for (const key of departingDevices) writeContext.transaction.delete(key.ref);
}

// Archives one support conversation for every participant without deleting its messages.
async function closeSupportConversation(conversationId) {
  if (!conversationId) return;
  const reference = db.collection("conversations").doc(conversationId);
  const snapshot = await reference.get();
  if (snapshot.exists && !snapshot.get("closedAt")) {
    await reference.update({
      closedAt: FieldValue.serverTimestamp(),
      completedAt: FieldValue.serverTimestamp(),
      ticketStatus: "COMPLETED",
      updatedAt: FieldValue.serverTimestamp(),
    });
  }
}

/** Confirms that organization support belongs to the ticket before allowing a global close. */
function canCloseSupportConversation(conversation, caller) {
  return conversation?.type === "SUPPORT" &&
    ["STAFF", "ADMIN"].includes(caller?.role) &&
    Array.isArray(conversation.participantIds) &&
    conversation.participantIds.includes(caller.uid);
}

// Lets a user add one approved safe contact to an active plan consultation.
exports.safetySupportContact = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (caller.role !== "USER") throw new HttpsError("permission-denied", "Owner only.");
  const safeContactUid = typeof request.data?.safeContactUid === "string" ? request.data.safeContactUid : "";
  const reference = planReference(caller.uid);
  return db.runTransaction(async transaction => {
    const planSnapshot = await transaction.get(reference);
    if (!planSnapshot.exists) throw new HttpsError("failed-precondition", "Open the safety plan first.");
    const plan = planSnapshot.data();
    if (!plan.staffUid || plan.consultationRequested !== true) {
      throw new HttpsError("failed-precondition", "Request a plan consultation before creating the support chat.");
    }
    // Recheck the approved contact and accepted friendship whenever Firestore retries the write.
    if (safeContactUid) {
      if (!Array.isArray(plan.safeContactUids) || !plan.safeContactUids.includes(safeContactUid)) {
        throw new HttpsError("permission-denied", "Share the safety plan with this safe contact first.");
      }
      const friendship = db.collection("friendLists").doc(caller.uid).collection("friends")
          .where("friendUid", "==", safeContactUid).limit(1);
      if ((await transaction.get(friendship)).empty) {
        throw new HttpsError("permission-denied", "Only an accepted safe contact can join.");
      }
    }
    const conversationId = plan.consultationConversationId;
    if (!conversationId) throw new HttpsError("failed-precondition", "Request a new plan consultation first.");
    const conversation = db.collection("conversations").doc(conversationId);
    const snapshot = await transaction.get(conversation);
    if (snapshot.exists && snapshot.get("staffUid") !== plan.staffUid) {
      throw new HttpsError("failed-precondition", "The consultation assignment changed. Refresh and try again.");
    }
    await saveSupportConversation({...plan, conversationId, supportOrigin: PLAN_CONSULT}, safeContactUid,
        false, {transaction, snapshot});
    transaction.set(reference, {supportSafeContactUid: safeContactUid, updatedAt: Date.now()}, {merge: true});
    return {conversationId, safeContactUid};
  });
});

/** Adds one administrator to an assigned staff member's existing support conversation. */
exports.safetySupportAdmin = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (caller.role !== "STAFF") throw new HttpsError("permission-denied", "Assigned staff only.");
  const conversationId = typeof request.data?.conversationId === "string" ? request.data.conversationId : "";
  const conversationReference = db.collection("conversations").doc(conversationId);
  const conversationSnapshot = await conversationReference.get();
  if (!conversationSnapshot.exists || conversationSnapshot.get("staffUid") !== caller.uid) {
    throw new HttpsError("permission-denied", "Only the assigned staff member can request admin help.");
  }
  const rawCandidates = [];
  // Builds the list from trusted admin claims and completed profiles.
  for (const user of await listEveryUser()) {
    if (user.disabled || user.customClaims?.role !== "ADMIN") continue;
    const profile = await readProfile(user.uid);
    rawCandidates.push({
      uid: user.uid,
      name: profile?.fullName || user.displayName || "Administrator",
      username: String(profile?.username || user.displayName || "").trim().toLowerCase(),
    });
  }
  if (!rawCandidates.length) throw new HttpsError("failed-precondition", "No administrator is available.");
  const candidates = await filterKeyReadyCandidates(rawCandidates);
  return db.runTransaction(async transaction => {
    const snapshot = await transaction.get(conversationReference);
    const conversation = snapshot.data();
    if (conversation?.staffUid !== caller.uid) {
      throw new HttpsError("permission-denied", "Only the assigned staff member can request admin help.");
    }
    const selected = rawCandidates.find(admin => admin.uid === conversation.adminUid) ||
      candidates[Math.floor(Math.random() * candidates.length)];
    const origin = conversation.supportOrigin === PLAN_CONSULT ? PLAN_CONSULT : SUPPORT;
    const personalParticipantUids = (conversation.participantIds || []).filter(uid =>
      ![conversation.ownerUid, conversation.staffUid, conversation.adminUid].includes(uid));
    await saveSupportConversation({
      ...conversation, adminUid: selected.uid, adminName: selected.name,
      conversationId, supportOrigin: origin, personalParticipantUids,
    }, "", false, {transaction, snapshot});
    if (conversation.adminUid !== selected.uid) {
      recordMembershipEvent(transaction, conversationReference, "ADMIN_HELP_REQUESTED", caller.uid, selected.uid, {});
    }
    // Group-created support tickets keep organization details out of the original personal chat.
    if (conversation.requestSource !== "GROUP_CHAT") {
      const sourceReference = origin === PLAN_CONSULT ? planReference(conversation.ownerUid) :
        db.collection("supportRequests").doc(conversation.sourceConversationId || conversation.ownerUid);
      transaction.set(sourceReference, {adminUid: selected.uid, adminName: selected.name, updatedAt: Date.now()}, {merge: true});
    }
    return {conversationId, adminUid: selected.uid, adminName: selected.name};
  });
});

// Writes a server-authored timeline entry alongside the membership change.
function recordMembershipEvent(transaction, reference, action, actorUid, participantUid, names, extra = {}) {
  transaction.create(reference.collection("membershipEvents").doc(), {
    action,
    actorUid,
    actorName: names[actorUid] || "",
    participantUid,
    participantName: names[participantUid] || "",
    ...extra,
    createdAt: FieldValue.serverTimestamp(),
  });
}

// One person's repeated request to add the same contact to a one to one chat always tries the same IDs in order.
function groupFromDirectId(directId, callerUid, participantUid, attempt) {
  const request = JSON.stringify([directId, callerUid, participantUid, attempt]);
  return `group-${crypto.createHash("sha256").update(request).digest("hex").slice(0, 40)}`;
}

/**
 * Starts a new group with both people of a one to one chat and one more contact.
 * The old chat is only read, so its messages and its key stay with the two people who wrote it. The members' own
 * devices make a new key when the group is first opened.
 */
async function createGroupFromDirect(reference, caller, participantUid, targetName) {
  return db.runTransaction(async transaction => {
    const direct = (await transaction.get(reference)).data();
    const pair = Array.isArray(direct?.participantIds) ? direct.participantIds : [];
    if (!pair.includes(caller.uid)) {
      throw new HttpsError("permission-denied", "Only a conversation member can add someone.");
    }
    if (direct.closedAt || pair.length !== 2 || pair.includes(participantUid) ||
        !["DIRECT", undefined].includes(direct.type)) {
      throw new HttpsError("failed-precondition", "This conversation cannot add another person.");
    }
    // Nobody can be pulled into a group by a person they are no longer connected to.
    const otherUid = pair.find(uid => uid !== caller.uid);
    const connected = await transaction.get(db.collection("friendLists").doc(caller.uid).collection("friends")
        .where("friendUid", "==", otherUid).limit(1));
    // The new person's connection may have ended since the first check.
    const added = await transaction.get(db.collection("friendLists").doc(caller.uid).collection("friends")
        .where("friendUid", "==", participantUid).limit(1));
    if (connected.empty || added.empty) throw new HttpsError("permission-denied", "Only an accepted contact can join.");
    // Nobody is put in a chat with a person who blocked them.
    const blocks = await Promise.all(pair.map(uid => blocksBetween(uid, participantUid, transaction)));
    if (blocks.some(block => block.byFirst || block.bySecond)) {
      throw new HttpsError("failed-precondition", "This conversation cannot add another person.");
    }

    const participantIds = [...pair, participantUid];
    // A second tap finds the group made by the first one. A group whose members changed since is left alone.
    let group, saved, attempt = 0;
    do {
      group = db.collection("conversations").doc(groupFromDirectId(reference.id, caller.uid, participantUid, attempt++));
      saved = await transaction.get(group);
      if (saved.exists && !saved.get("closedAt") && saved.get("participantIds").length === participantIds.length &&
          participantIds.every(uid => saved.get("participantIds").includes(uid))) return group.id;
    } while (saved.exists);

    const participantUsernames = Object.fromEntries(participantIds.map(uid => [
      uid, uid === participantUid ? targetName || uid : direct.participantUsernames?.[uid] || uid,
    ]));
    transaction.create(group, {
      type: "GROUP", ownerUid: caller.uid, friendshipId: group.id, participantIds, participantUsernames,
      createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(),
      lastMessage: "", lastMessageId: "", lastSenderUid: "",
    });
    for (const uid of [otherUid, participantUid]) {
      recordMembershipEvent(transaction, group, "ADDED", caller.uid, uid, participantUsernames);
    }
    return group.id;
  });
}

/**
 * Adds one accepted trusted contact. A group or ticket keeps its ID and history. A one to one chat is never opened to
 * a third person: a new group is started instead, and its ID is returned.
 */
exports.conversationAddParticipant = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  const conversationId = typeof request.data?.conversationId === "string" ? request.data.conversationId : "";
  const participantUid = typeof request.data?.participantUid === "string" ? request.data.participantUid : "";
  if (!conversationId || !participantUid || participantUid === caller.uid) {
    throw new HttpsError("invalid-argument", "Choose another account to add.");
  }
  const reference = db.collection("conversations").doc(conversationId);
  const snapshot = await reference.get();
  if (!snapshot.exists) throw new HttpsError("not-found", "Conversation not found.");
  const conversation = snapshot.data();
  const participantIds = Array.isArray(conversation.participantIds) ? conversation.participantIds : [];
  if (!participantIds.includes(caller.uid)) {
    throw new HttpsError("permission-denied", "Only a conversation member can add someone.");
  }
  if (participantIds.includes(participantUid)) return {conversationId, participantUid};
  if (conversation.closedAt) {
    throw new HttpsError("failed-precondition", "This conversation cannot add another person.");
  }

  // The add button only works for an accepted contact, never a directory search result.
  const friend = await db.collection("friendLists").doc(caller.uid).collection("friends")
      .where("friendUid", "==", participantUid).limit(1).get();
  if (friend.empty) throw new HttpsError("permission-denied", "Only an accepted contact can join.");
  // Account roles are protected Firebase Auth data. Profile files do not always contain a role.
  const targetUser = await auth.getUser(participantUid);
  const targetProfile = await readProfile(participantUid);
  const targetRole = roleFromUser(targetUser, targetProfile);
  if (!["USER", "SAFE_CONTACT"].includes(targetRole)) {
    throw new HttpsError("permission-denied", "Only a personal or trusted-contact account can be added.");
  }

  if (conversation.type === "SUPPORT") {
    if (!["USER", "SAFE_CONTACT"].includes(caller.role) || conversation.ownerUid !== caller.uid) {
      throw new HttpsError("permission-denied", "Only the person who requested support can add a contact.");
    }
  } else if (!["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Organization accounts cannot change personal group members.");
  }

  const targetName = (await accountUsername(participantUid) || String(friend.docs[0].get("friendUsername") || "")).trim().toLowerCase();
  if (!["SUPPORT", "GROUP"].includes(conversation.type)) {
    return {conversationId: await createGroupFromDirect(reference, caller, participantUid, targetName), participantUid};
  }
  await db.runTransaction(async transaction => {
    const current = (await transaction.get(reference)).data();
    if (!Array.isArray(current?.participantIds) || !current.participantIds.includes(caller.uid)) {
      throw new HttpsError("permission-denied", "Only a conversation member can add someone.");
    }
    if (current.participantIds.includes(participantUid)) return;
    if (current.closedAt) {
      throw new HttpsError("failed-precondition", "This conversation cannot add another person.");
    }
    // The connection may have ended since the first check, and nobody is put in a chat with a person who blocked them.
    if (!(await transaction.get(friend.docs[0].ref)).exists) throw new HttpsError("permission-denied", "Only an accepted contact can join.");
    const blocks = await Promise.all(current.participantIds.map(uid => blocksBetween(uid, participantUid, transaction)));
    if (blocks.some(block => block.byFirst || block.bySecond)) {
      throw new HttpsError("failed-precondition", "This conversation cannot add another person.");
    }
    const updatedNames = {...current.participantUsernames, [participantUid]: targetName || participantUid};
    const update = {
      participantIds: [...current.participantIds, participantUid],
      participantUsernames: updatedNames,
      updatedAt: FieldValue.serverTimestamp(),
    };
    // Some of the oldest groups were saved without an owner.
    if (current.type === "GROUP" && !current.ownerUid) update.ownerUid = caller.uid;
    transaction.update(reference, update);
    recordMembershipEvent(transaction, reference, "ADDED", caller.uid, participantUid, updatedNames);
  });
  return {conversationId, participantUid};
});

// Only a ticket owner may remove a personal account they added through Chat Info.
async function validateTicketRemoval(transaction, reference, conversation, caller, participantUid) {
  if (conversation.closedAt) throw new HttpsError("failed-precondition", "This ticket is closed.");
  if (conversation.ownerUid !== caller.uid || !["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Only the ticket owner can remove friends.");
  }
  if ([conversation.staffUid, conversation.adminUid].includes(participantUid)) {
    throw new HttpsError("permission-denied", "Staff and administrators stay in the ticket.");
  }
  if (!Array.isArray(conversation.participantIds) || !conversation.participantIds.includes(participantUid)) {
    throw new HttpsError("not-found", "This person is not in the ticket.");
  }
  const history = await transaction.get(reference.collection("membershipEvents").where("participantUid", "==", participantUid));
  const eventTime = event => event.get("createdAt")?.toMillis?.() ?? 0;
  const latest = history.docs.reduce((previous, event) =>
    !previous || eventTime(event) > eventTime(previous) ? event : previous, null);
  if (latest?.get("action") !== "ADDED" || latest.get("actorUid") !== caller.uid) {
    throw new HttpsError("permission-denied", "You can only remove friends you added to this ticket.");
  }
  const target = await auth.getUser(participantUid).catch(error => {
    if (error.code === "auth/user-not-found") return null;
    throw error;
  });
  if (target && !["USER", "SAFE_CONTACT"].includes(roleFromUser(target))) {
    throw new HttpsError("permission-denied", "Staff and administrators stay in the ticket.");
  }
  return conversation.participantIds.filter(uid => uid !== participantUid);
}

/** Removes a member using the authorization rules for the conversation type. */
exports.conversationRemoveParticipant = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  const conversationId = typeof request.data?.conversationId === "string" ? request.data.conversationId : "";
  const participantUid = typeof request.data?.participantUid === "string" ? request.data.participantUid : "";
  if (!conversationId || !participantUid || participantUid === caller.uid) {
    throw new HttpsError("invalid-argument", "Choose another member to remove.");
  }
  const reference = db.collection("conversations").doc(conversationId);
  await db.runTransaction(async transaction => {
    const snapshot = await transaction.get(reference);
    if (!snapshot.exists) throw new HttpsError("not-found", "Conversation not found.");
    const conversation = snapshot.data();
    const isTicket = conversation.type === "SUPPORT";
    const updatedIds = isTicket ?
      await validateTicketRemoval(transaction, reference, conversation, caller, participantUid) :
      validateGroupRemoval(conversation, caller.uid, participantUid);
    const updatedNames = Object.fromEntries(updatedIds.map(uid => [
      uid,
      conversation.participantUsernames?.[uid] || uid,
    ]));
    const update = {
      participantIds: updatedIds, ...chatKeyChange(conversation, updatedIds),
      participantUsernames: updatedNames,
      updatedAt: FieldValue.serverTimestamp(),
    };
    const deviceKeys = await transaction.get(reference.collection("deviceKeys").where("uid", "==", participantUid));
    for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
      if (Object.hasOwn(conversation[field] || {}, participantUid)) {
        const retainedKeys = {...conversation[field]};
        delete retainedKeys[participantUid];
        update[field] = retainedKeys;
      }
    }
    transaction.update(reference, update);
    for (const key of deviceKeys.docs) transaction.delete(key.ref);
    recordMembershipEvent(transaction, reference, "REMOVED", caller.uid, participantUid, conversation.participantUsernames || {});
  });
  return {conversationId, participantUid};
});

/** Personal group members may leave themselves, including the owner and last member. */
function groupLeaveUpdate(conversation, caller) {
  if (!["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Only personal accounts can leave a personal group.");
  }
  if (conversation.type !== "GROUP" || conversation.closedAt) {
    throw new HttpsError("failed-precondition", "Only an open personal group can be left.");
  }
  if (!Array.isArray(conversation.participantIds) || !conversation.participantIds.includes(caller.uid)) {
    throw new HttpsError("permission-denied", "You are not a member of this group.");
  }
  const participantIds = conversation.participantIds.filter(uid => uid !== caller.uid);
  const participantUsernames = Object.fromEntries(participantIds.map(uid => [uid, conversation.participantUsernames?.[uid] || uid]));
  const update = {
    participantIds, participantUsernames, ...chatKeyChange(conversation, participantIds),
    ownerUid: participantIds.includes(conversation.ownerUid) ? conversation.ownerUid : (participantIds[0] || ""),
  };
  for (const field of ["roomKeys", "participantPublicKeys", "accountRoomKeys"]) {
    if (Object.hasOwn(conversation[field] || {}, caller.uid)) {
      update[field] = {...conversation[field]};
      delete update[field][caller.uid];
    }
  }
  return update;
}

exports.conversationLeave = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  const conversationId = request.data?.conversationId;
  if (typeof conversationId !== "string" || !conversationId || conversationId.includes("/")) {
    throw new HttpsError("invalid-argument", "Choose a group first.");
  }
  const reference = db.collection("conversations").doc(conversationId);
  await db.runTransaction(async transaction => {
    const snapshot = await transaction.get(reference);
    if (!snapshot.exists) throw new HttpsError("not-found", "Group not found.");
    const conversation = snapshot.data();
    const update = groupLeaveUpdate(conversation, caller);
    const deviceKeys = await transaction.get(reference.collection("deviceKeys").where("uid", "==", caller.uid));
    transaction.update(reference, {
      ...update, updatedAt: FieldValue.serverTimestamp(),
      ...(update.participantIds.length === 0 ? {closedAt: FieldValue.serverTimestamp()} : {}),
    });
    for (const key of deviceKeys.docs) transaction.delete(key.ref);
    recordMembershipEvent(transaction, reference, "REMOVED", caller.uid, caller.uid, conversation.participantUsernames || {});
  });
  return {conversationId};
});

/** Turns a personal chat into a separate support ticket without changing the original chat. */
exports.conversationRequestStaff = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (!["USER", "SAFE_CONTACT"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Only personal accounts can request staff for a chat.");
  }
  const sourceConversationId = typeof request.data?.conversationId === "string" ?
    request.data.conversationId : "";
  if (!sourceConversationId) throw new HttpsError("invalid-argument", "Choose a conversation first.");
  const sourceReference = db.collection("conversations").doc(sourceConversationId);
  const sourceSnapshot = await sourceReference.get();
  if (!sourceSnapshot.exists) throw new HttpsError("not-found", "Conversation not found.");
  const source = sourceSnapshot.data();
  const personalParticipantUids = Array.isArray(source.participantIds) ? source.participantIds : [];
  // Older DMs use the sorted friendship ID as the document ID and omit the type.
  const legacyDirect = source.type === undefined &&
    source.friendshipId === sourceConversationId &&
    personalParticipantUids.length === 2 &&
    personalParticipantUids.every(uid => typeof uid === "string" && uid.length > 0) &&
    personalParticipantUids[0] !== personalParticipantUids[1] &&
    [...personalParticipantUids].sort().join("--") === sourceConversationId;
  if ((!["DIRECT", "GROUP"].includes(source.type) && !legacyDirect) || source.closedAt ||
      !personalParticipantUids.includes(caller.uid)) {
    throw new HttpsError("failed-precondition", "Only an open personal chat can request staff.");
  }
  if (personalParticipantUids.length < 2) {
    throw new HttpsError("failed-precondition", "A staff chat needs at least two personal accounts.");
  }
  // Every existing member must be a user or safe contact before staff can join the new chat.
  for (const uid of personalParticipantUids) {
    const user = await auth.getUser(uid);
    const role = roleFromUser(user, await readProfile(uid));
    if (!["USER", "SAFE_CONTACT"].includes(role)) {
      throw new HttpsError("failed-precondition", "This chat already contains an organization account.");
    }
  }
  const staffCandidates = await eligibleStaffCandidates();
  if (!staffCandidates.length) throw new HttpsError("failed-precondition", "No staff member is available.");
  const conversationId = supportConversationId(caller.uid, SUPPORT);
  const ended = await endedPeople(caller.uid);
  const names = await participantNames([...personalParticipantUids, ...staffCandidates.map(({uid}) => uid)], caller.uid);
  const selected = await db.runTransaction(async transaction => {
    // A group can still hold two people who removed or blocked each other. They never share a new ticket.
    const invited = [];
    for (const uid of personalParticipantUids) {
      const block = uid === caller.uid ? {} : await blocksBetween(caller.uid, uid, transaction);
      if (!block.byFirst && !block.bySecond && !ended.has(uid)) invited.push(uid);
    }
    const settings = [];
    for (const staff of staffCandidates) {
      const reference = db.collection("safetyStaff").doc(staff.uid);
      settings.push({...staff, reference, ...(await transaction.get(reference)).data()});
    }
    const staff = chooseStaff(settings);
    if (!staff) throw new HttpsError("failed-precondition", "No staff member is available.");
    const ticketNumber = await reserveSupportTicketNumber(transaction);
    const participantIds = [...invited, staff.uid];
    transaction.set(staff.reference, {activeCount: (staff.activeCount || 0) + 1}, {merge: true});
    transaction.set(db.collection("conversations").doc(conversationId), {
      type: "SUPPORT",
      ownerUid: caller.uid,
      staffUid: staff.uid,
      adminUid: "",
      supportOrigin: SUPPORT,
      supportTag: SUPPORT,
      requestSource: "GROUP_CHAT",
      sourceConversationId,
      friendshipId: conversationId,
      participantIds,
      participantUsernames: Object.fromEntries(participantIds.map(uid => [uid, names[uid] || uid])),
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
      lastMessage: "",
      lastMessageId: "",
      lastSenderUid: "",
      ticketNumber,
    });
    transaction.update(sourceReference, {
      supportConversationId: conversationId,
      updatedAt: FieldValue.serverTimestamp(),
    });
    return staff;
  });
  return {conversationId, staffUid: selected.uid};
});

/** Archives a support conversation for everyone when its assigned staff member or administrator closes it. */
exports.staffSupportClose = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (!["STAFF", "ADMIN"].includes(caller.role)) {
    throw new HttpsError("permission-denied", "Organization support accounts only.");
  }
  const conversationId = typeof request.data?.conversationId === "string" ? request.data.conversationId : "";
  if (!/^(plan-consult|support)-[A-Za-z0-9_-]{1,300}$/.test(conversationId)) {
    throw new HttpsError("invalid-argument", "Invalid support conversation.");
  }
  const reference = db.collection("conversations").doc(conversationId);
  // Archives the chat, closes its ticket, and updates the staff workload together.
  await db.runTransaction(async transaction => {
    const snapshot = await transaction.get(reference);
    if (!snapshot.exists || snapshot.get("type") !== "SUPPORT") {
      throw new HttpsError("permission-denied", "Support conversation not found.");
    }
    const conversation = snapshot.data();
    const planCompleted = request.data?.planCompleted === true;
    if (!canCloseSupportConversation(conversation, caller)) {
      throw new HttpsError("permission-denied", "Only organization support in this chat can close it.");
    }
    if (planCompleted && (conversation.supportOrigin !== PLAN_CONSULT || conversation.staffUid !== caller.uid)) {
      throw new HttpsError("permission-denied", "Only the assigned staff member can complete the plans.");
    }
    if (snapshot.get("closedAt")) {
      if (planCompleted && !conversation.plansCompleted) {
        throw new HttpsError("failed-precondition", "This consultation was already closed.");
      }
      return;
    }
    const sourceReference = conversation.supportOrigin === PLAN_CONSULT ?
      planReference(conversation.ownerUid) :
      conversation.requestSource === "GROUP_CHAT" && conversation.sourceConversationId ?
        db.collection("conversations").doc(conversation.sourceConversationId) :
        db.collection("supportRequests").doc(conversation.sourceConversationId || conversation.ownerUid);
    const staffReference = conversation.staffUid ? db.collection("safetyStaff").doc(conversation.staffUid) : null;
    const sourceSnapshot = await transaction.get(sourceReference);
    const staffSnapshot = staffReference && await transaction.get(staffReference);
    if (planCompleted && sourceSnapshot.get("consultationConversationId") !== conversationId) {
      throw new HttpsError("failed-precondition", "This consultation is no longer active.");
    }
    transaction.update(reference, {
      closedAt: FieldValue.serverTimestamp(),
      completedAt: FieldValue.serverTimestamp(),
      ticketStatus: "COMPLETED",
      ...(planCompleted ? {plansCompleted: true} : {}),
      updatedAt: FieldValue.serverTimestamp(),
    });
    // Clears only the ticket that still points to this exact conversation.
    if (sourceSnapshot.exists) {
      const source = sourceSnapshot.data();
      const sourceConversationId = conversation.supportOrigin === PLAN_CONSULT ?
        source.consultationConversationId : conversation.requestSource === "GROUP_CHAT" ?
          source.supportConversationId : source.conversationId;
      if (sourceConversationId === conversationId) {
        if (conversation.supportOrigin === PLAN_CONSULT) {
          transaction.set(sourceReference, {
            consultationRequested: false, staffUid: "", staffName: "", adminUid: "", adminName: "",
            consultationConversationId: "",
            supportSafeContactUid: "",
            ...(planCompleted ? {plansCompletedAt: Date.now()} : {}),
            updatedAt: Date.now(),
          }, {merge: true});
        } else if (conversation.requestSource === "GROUP_CHAT") {
          transaction.set(sourceReference, {
            supportConversationId: FieldValue.delete(), updatedAt: FieldValue.serverTimestamp(),
          }, {merge: true});
        } else {
          transaction.set(sourceReference, {requested: false, updatedAt: Date.now()}, {merge: true});
        }
      }
    }
    if (staffReference) {
      const activeCount = staffSnapshot.data()?.activeCount || 0;
      transaction.set(staffReference, {activeCount: Math.max(0, activeCount - 1)}, {merge: true});
    }
  });
  return {conversationId};
});

module.exports.saveSupportConversation = saveSupportConversation;
module.exports.recordMembershipEvent = recordMembershipEvent;
module.exports.closeSupportConversation = closeSupportConversation;
module.exports.supportConversationId = supportConversationId;
module.exports.PLAN_CONSULT = PLAN_CONSULT;
module.exports.SUPPORT = SUPPORT;
module.exports.eligibleStaffCandidates = eligibleStaffCandidates;
module.exports.hasRegisteredMessagingKey = hasRegisteredMessagingKey;
module.exports.filterKeyReadyCandidates = filterKeyReadyCandidates;
module.exports.validateGroupRemoval = validateGroupRemoval;
module.exports.canCloseSupportConversation = canCloseSupportConversation;

module.exports.groupLeaveUpdate = groupLeaveUpdate;
