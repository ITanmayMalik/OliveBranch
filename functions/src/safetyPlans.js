// Users and support staff: saves safety-plan edits and shares approved plans.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {auth, db} = require("./firebaseAdminClient");
const {accountUsername} = require("./accountUsername");
const {roleFromUser, text} = require("./accountPolicy");
const {mergeFields} = require("./safetyPlanPolicy");
const {mergeChecklist} = require("./safetyChecklistMerge");
const {isSealed, validEnvelope, validPublishedDetails, publishedDetails} = require("./sealedSection");
const {encryptionSettings} = require("./encryptionSettings");
const {readableCopies} = require("./safetyPlanReadableCopies");
const {safetyCaller, planReference, canEdit, canRead} = require("./safetyPlanAccess");
const {accessLog} = require("./safetyPlanAccessLog");
const {repairPlanTicket} = require("./supportTicketRepair");
const {setStaffAvailability} = require("./staffShifts");
exports.safetyPlanSync = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  const ownerUid = request.data?.ownerUid;
  const reference = planReference(ownerUid);
  const defaults = request.data?.defaults || {};
  const changes = request.data?.changes || [];
  const organization = accessLog.ORGANIZATION_ROLES.includes(caller.role);
  // Current staff and admin apps receive only the sections they edited. Older ones still receive the whole plan.
  const changedOnly = organization && request.data?.changedOnly === true;
  if (changedOnly && !changes.length) throw new HttpsError("invalid-argument", "Invalid plan change.");
  return db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(reference);
    const old = snapshot.data();
    if (!canRead(caller, old, ownerUid)) throw new HttpsError("permission-denied", "Plan is no longer shared with this account.");
    if (changes.length && !canEdit(caller, old, ownerUid)) throw new HttpsError("permission-denied", "This shared plan is read only.");
    const hasEncrypted = Object.values(old?.fields || {}).some((field) => isSealed(field?.value)) ||
      (Array.isArray(changes) && changes.some((change) => isSealed(change?.value)));
    const refuseReadable = hasEncrypted &&
      (await encryptionSettings(transaction)).refuseReadable;
    const {fields, conflicts, conflictValues} =
      mergeFields(old?.fields || {}, caller.uid === ownerUid ? defaults : {}, changes, caller.uid, refuseReadable, ownerUid);
    const sections = changedOnly ? changes.map(({key}) => key).sort() : [accessLog.WHOLE_PLAN];
    const recordRead = organization ? await accessLog.prepareRead(transaction, reference, caller, sections) : null;
    const pendingConflicts = {...old?.pendingConflicts};
    const resolvedConflicts = {...old?.resolvedConflicts};
    if (caller.role === "STAFF" || caller.role === "ADMIN") {
      for (const change of changes) {
        // Return refused drafts to the caller without writing them into the shared plan.
        if (!fields[change.key] || (isSealed(fields[change.key].value) && !isSealed(change.value))) continue;
        // A device that encrypted the change merges it itself and sends a proposal only when that fails.
        const deviceMerges = change.deviceMerges === true && isSealed(change.value);
        if (conflicts.includes(change.key) && !deviceMerges && fields[change.key]?.value !== change.value &&
            !resolvedConflicts[change.key]?.includes(change.mutationId)) {
          pendingConflicts[change.key] = {
            value: conflictValues[change.key] || change.value, mutationId: change.mutationId,
            baseValue: fields[change.key].value, ...publishedDetails(change),
          };
        }
      }
    }
    for (const [key, proposal] of Object.entries(pendingConflicts)) {
      const current = fields[key]?.value;
      // The base of a proposal is only for merging on the server, which an encrypted section never does. A readable
      // one left from before the section was encrypted is removed.
      if (isSealed(current) && proposal.baseValue != null && !isSealed(proposal.baseValue)) {
        const {baseValue: _readable, ...kept} = proposal;
        pendingConflicts[key] = kept;
        continue;
      }
      if (proposal.baseValue != null && current != null && proposal.baseValue !== current) {
        const merged = mergeChecklist(proposal.baseValue, proposal.value, current);
        if (merged) pendingConflicts[key] = {...proposal, value: merged.localValue, baseValue: current};
      }
    }
    const resolution = request.data?.resolution;
    if (resolution) {
      if (caller.uid !== ownerUid || caller.role !== "USER") {
        throw new HttpsError("permission-denied", "Only the plan owner can resolve a conflict.");
      }
      const proposal = Object.hasOwn(pendingConflicts, resolution.key) && pendingConflicts[resolution.key];
      if (!proposal || proposal.mutationId !== resolution.mutationId ||
          fields[resolution.key]?.revision !== resolution.revision || typeof resolution.useIncoming !== "boolean") {
        throw new HttpsError("aborted", "The conflict changed. Review the latest versions.");
      }
      if (resolution.useIncoming && isSealed(fields[resolution.key].value) && !isSealed(proposal.value)) {
        throw new HttpsError("failed-precondition", "Update the app to resolve a conflict in an encrypted section.");
      }
      if (resolution.useIncoming && (!validEnvelope(proposal.value, ownerUid) ||
          !validPublishedDetails({...proposal, key: resolution.key}))) {
        throw new HttpsError("failed-precondition", "The proposed section cannot be opened safely.");
      }
      const {attachmentIds, empty} = proposal;
      if (resolution.useIncoming) fields[resolution.key] = {
        ...(attachmentIds ? {attachmentIds} : {}), ...(empty ? {empty} : {}),
        value: proposal.value, mutationId: proposal.mutationId, revision: resolution.revision + 1,
      };
      resolvedConflicts[resolution.key] = [...(resolvedConflicts[resolution.key] || []), proposal.mutationId].slice(-8);
      delete pendingConflicts[resolution.key];
    }
    const changed = !old || Object.keys(fields).length !== Object.keys(old.fields || {}).length ||
      Object.entries(fields).some(([key, field]) => field !== old.fields?.[key]) ||
      JSON.stringify(pendingConflicts) !== JSON.stringify(old.pendingConflicts || {}) ||
      JSON.stringify(resolvedConflicts) !== JSON.stringify(old.resolvedConflicts || {});
    const staffEdited = changed && changes.length > 0 && caller.uid !== ownerUid && caller.role === "STAFF";
    const plan = changed ? {...(old || {ownerUid, ownerName: caller.name, staffUid: "", staffName: "", adminUid: "", adminName: "", consultationRequested: false,
      safeContactUids: [], safeContactNames: {}, supportSafeContactUid: ""}),
    fields, pendingConflicts, resolvedConflicts, updatedAt: Date.now(),
    ...(staffEdited ? {
      lastStaffEditAt: Date.now(),
      lastStaffEditBy: caller.uid,
      lastStaffEditRevision: (old?.lastStaffEditRevision || 0) + 1,
    } : {})} : old;
    // All reads of a transaction come before its writes, so the readable copies are read here.
    const copies = await readableCopies(transaction, ownerUid, old, fields,
      caller.uid === ownerUid ? request.data : null);
    // A well-formed envelope still cannot be authenticated here. Keep the displaced ciphertext
    // in the same transaction, under the plan so account erasure also removes these revisions.
    for (const [key, field] of Object.entries(fields)) {
      const prior = old?.fields?.[key];
      if (isSealed(prior?.value) && prior.value !== field.value) {
        transaction.create(reference.collection("encryptedRevisions").doc(`${key}-${prior.revision}`), prior);
      }
    }
    copies?.save();
    if (changed) transaction.set(reference, plan);
    if (organization) {
      const edited = changes.map(({key}) => key).filter((key) => fields[key] !== old.fields?.[key] ||
        JSON.stringify(pendingConflicts[key]) !== JSON.stringify(old.pendingConflicts?.[key]));
      if (edited.length) accessLog.recordEdit(transaction, reference, caller, edited.sort());
      if (!changedOnly || edited.length < changes.length) recordRead();
    }
    const shown = organization ? accessLog.withoutNames(plan) : plan;
    return {plan: changedOnly ? accessLog.planSections(plan, sections) : shown, conflicts, conflictValues,
      ...(copies?.kept ? {readableCopies: copies.kept} : {})};
  });
});
exports.safetyPlanShareContacts = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  const contacts = Array.isArray(request.data?.contacts) ? request.data.contacts : [];
  if (caller.role !== "USER" || contacts.length > 10) throw new HttpsError("permission-denied", "Owner only.");
  const clean = contacts.map((contact) => ({
    uid: typeof contact?.uid === "string" ? contact.uid : "",
    friendshipId: typeof contact?.friendshipId === "string" ? contact.friendshipId : "",
    name: typeof contact?.name === "string" ? contact.name.trim().slice(0, 120) : "",
  }));
  if (new Set(clean.map((contact) => contact.uid)).size !== clean.length || clean.some((contact) =>
    !/^[A-Za-z0-9_-]{1,128}$/.test(contact.uid) || !/^[A-Za-z0-9_-]{1,300}$/.test(contact.friendshipId))) {
    throw new HttpsError("invalid-argument", "Invalid contacts.");
  }
  const friendships = await Promise.all(clean.map((contact) =>
    db.collection("friendLists").doc(caller.uid).collection("friends").doc(contact.friendshipId).get()));
  if (friendships.some((snapshot, index) => !snapshot.exists || snapshot.data()?.friendUid !== clean[index].uid)) {
    throw new HttpsError("permission-denied", "Only accepted friends can receive a plan.");
  }
  const accounts = await Promise.all(clean.map(({uid}) => auth.getUser(uid)));
  if (accounts.some(account => account.disabled || roleFromUser(account) !== "SAFE_CONTACT")) {
    throw new HttpsError("permission-denied", "Only active safe contacts can receive a plan.");
  }
  const reference = planReference(caller.uid);
  return db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(reference);
    if (!snapshot.exists) throw new HttpsError("failed-precondition", "Open the plan before sharing it.");
    // Asked again here, because someone may be removed while the plan is being shared.
    const current = await Promise.all(friendships.map(({ref}) => transaction.get(ref)));
    if (current.some(row => !row.exists)) throw new HttpsError("permission-denied", "Only accepted friends can receive a plan.");
    const plan = snapshot.data();
    const updated = {...plan, safeContactUids: clean.map((contact) => contact.uid),
      safeContactNames: Object.fromEntries(clean.map((contact) => [contact.uid, contact.name])), updatedAt: Date.now()};
    transaction.set(reference, updated);
    return {plan: updated};
  });
});

// Gives a plan owner the public organization identities needed to wrap attachment keys on-device.
exports.safetyPlanMediaRecipients = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (caller.role !== "USER") throw new HttpsError("permission-denied", "Owner only.");
  const plan = (await planReference(caller.uid).get()).data();
  if (!plan) throw new HttpsError("failed-precondition", "Open the plan before sharing files.");
  const recipients = new Set([...(plan.safeContactUids || []), plan.staffUid, plan.adminUid].filter(Boolean));
  const rows = await Promise.all([...recipients].map(async (uid) => {
    const username = await accountUsername(uid);
    return /^[a-z0-9_]{4,24}$/.test(username) ? {uid, username} : null;
  }));
  return {recipients: rows.filter(Boolean)};
});
exports.safetyPlansSharedWithMe = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (caller.role !== "SAFE_CONTACT") throw new HttpsError("permission-denied", "Safe contacts only.");
  const snapshot = await db.collection("safetyPlans").where("safeContactUids", "array-contains", caller.uid).get();
  return {plans: snapshot.docs.map((document) => ({ownerUid: document.id,
    ownerName: document.data().ownerName || "", updatedAt: document.data().updatedAt || 0}))};
});
exports.safetyPlanConsultations = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (!["STAFF", "ADMIN"].includes(caller.role)) throw new HttpsError("permission-denied", "Organization access only.");
  const snapshot = caller.role === "ADMIN" ?
    await db.collection("safetyPlans").where("consultationRequested", "==", true).get() :
    await db.collection("safetyPlans").where("staffUid", "==", caller.uid).get();
  const settings = caller.role === "STAFF" ? await db.collection("safetyStaff").doc(caller.uid).get() : null;
  const requestedRows = snapshot.docs.filter(document => document.data().consultationRequested === true);
  for (const document of requestedRows) {
    if (!document.get("consultationConversationId") || !Number.isSafeInteger(document.get("ticketNumber"))) {
      await repairPlanTicket(document.id);
    }
  }
  const requestedPlans = requestedRows.length ? await db.getAll(...requestedRows.map(row => row.ref)) : [];
  const conversationIds = [...new Set(requestedPlans.map(document =>
    text(document.data().consultationConversationId, 300)).filter(Boolean))];
  const conversationSnapshots = conversationIds.length ?
    await db.getAll(...conversationIds.map(id => db.collection("conversations").doc(id))) : [];
  const conversations = new Map(conversationSnapshots.map(document => [document.id, document.data()]));
  const completedPlans = requestedPlans.filter(document => {
    const conversationId = text(document.data().consultationConversationId, 300);
    const conversation = conversations.get(conversationId);
    return conversation?.ticketStatus === "COMPLETED" || Boolean(conversation?.closedAt);
  });
  // Repairs older records so completed consultations are not scanned again on later refreshes.
  if (completedPlans.length) {
    for (let start = 0; start < completedPlans.length; start += 400) {
      const batch = db.batch();
      completedPlans.slice(start, start + 400).forEach(document => batch.set(document.ref, {
        consultationRequested: false,
        staffUid: "",
        staffName: "",
        adminUid: "",
        adminName: "",
        updatedAt: Date.now(),
      }, {merge: true}));
      await batch.commit();
    }
  }
  const completedOwnerUids = new Set(completedPlans.map(document => document.id));
  return {available: caller.role === "STAFF" ? settings.data()?.available !== false : true,
    plans: requestedPlans.filter(document => !completedOwnerUids.has(document.id))
        .map((document) => ({
          ownerUid: document.id,
          // Kept for older apps, which expect the field.
          ownerName: "",
          conversationId: document.data().consultationConversationId || "",
          ticketNumber: Number.isSafeInteger(document.data().ticketNumber) ? document.data().ticketNumber : -1,
          staffUid: document.data().staffUid || "",
          staffName: document.data().staffName || "",
          updatedAt: document.data().updatedAt,
        }))};
});
exports.safetyPlanAvailability = onCall({enforceAppCheck: true, invoker: "public"}, async (request) => {
  const caller = await safetyCaller(request);
  if (caller.role !== "STAFF" || typeof request.data?.available !== "boolean") throw new HttpsError("permission-denied", "Staff only.");
  await setStaffAvailability(caller.uid, request.data.available);
  return {available: request.data.available};
});
