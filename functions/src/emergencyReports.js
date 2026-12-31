// Emergency reports are created by their owner and readable by authenticated administrators.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onDocumentWritten, onDocumentCreated} = require("firebase-functions/v2/firestore");
const adminClient = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
const {allowEmergencyLocation, finishEmergencyLocation} = require("./staffLocation");
const {EMAIL_SECRETS} = require("./emailService");
const {encryptionSettings} = require("./encryptionSettings");
const {responseRef, newResponse, settleResponse, pushToEveryAdmin, runNow, adminName, leastBusyFirst, openCounts,
  savedReaderUids, keepReaders, confirmReaders, logFailure, responseForNewAlert, confirmGroup, regroup, mergeTimers} = require("./emergencyResponse").internal;
const {db, auth, FieldValue} = adminClient;
const options = {enforceAppCheck: true, invoker: "public"};
const GROUPING_WAIT_MS = 500;
const validId = value => typeof value === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);

// An encrypted file has at most 25 readers, and the owner is one of them.
const MAX_READERS = 24;
const VALID_USERNAME = /^[a-z0-9_]{4,24}$/;

async function resolveAdminUsername(user) {
  const displayName = String(user?.displayName || "").trim().toLowerCase();
  if (VALID_USERNAME.test(displayName)) return displayName;
  try {
    const directory = db.collection("accountDirectory");
    if (typeof directory?.where === "function") {
      const snap = await directory.where("uid", "==", user.uid).limit(1).get();
      const fromDir = String(snap?.docs?.[0]?.get?.("username") || "").trim().toLowerCase();
      if (VALID_USERNAME.test(fromDir)) return fromDir;
    }
  } catch {
    // Fall back to the auth email local-part when accountDirectory lookup is unavailable.
  }
  const emailPrefix = String(user?.email || "").split("@")[0].trim().toLowerCase();
  return VALID_USERNAME.test(emailPrefix) ? emailPrefix : "";
}

/** The public keys of one admin, or null when they have none yet and so could not open a report. */
async function emergencyRecipient(user) {
  let accountKeyset = null;
  try {
    const keysetDoc = await db.collection("accountKeyDirectories").doc(user.uid).get();
    if (keysetDoc.exists && keysetDoc.get("ownerUid") === user.uid) {
      const keyId = keysetDoc.get("keyId");
      const epoch = keysetDoc.get("epoch");
      const algorithm = keysetDoc.get("algorithm");
      const publicKey = keysetDoc.get("publicKey");
      if (
        typeof keyId === "string" && keyId &&
        Number.isInteger(epoch) && epoch >= 1 &&
        algorithm === "RSA-OAEP-256" &&
        typeof publicKey === "string" && publicKey
      ) {
        accountKeyset = {keyId, epoch, algorithm, publicKey};
      }
    }
  } catch {
    accountKeyset = null;
  }
  let publicKey = "";
  let devices = [];
  try {
    const username = await resolveAdminUsername(user);
    if (username) {
      const dirRef = db.collection("messageDirectory").doc(username);
      const dirDoc = await dirRef.get();
      if (dirDoc.exists && dirDoc.get("uid") === user.uid) {
        const rawPrimary = dirDoc.get("publicKey");
        if (typeof rawPrimary === "string" && rawPrimary) publicKey = rawPrimary;
        const devicesSnap = await dirRef.collection("devices").get();
        devices = (devicesSnap?.docs || []).map(doc => {
          if (doc.get("uid") !== user.uid) return null;
          const deviceId = doc.get("deviceId");
          const deviceKey = doc.get("publicKey");
          if (typeof deviceId !== "string" || !deviceId || typeof deviceKey !== "string" || !deviceKey) {
            return null;
          }
          return {
            deviceId,
            publicKey: deviceKey,
            mgf1Digest: doc.get("mgf1Digest") === "SHA-256" ? "SHA-256" : "SHA-1",
          };
        }).filter(Boolean).slice(0, 8);
      }
    }
  } catch {
    publicKey = "";
    devices = [];
  }
  return accountKeyset || publicKey || devices.length > 0 ? {uid: user.uid, accountKeyset, publicKey, devices} : null;
}

/** Looks up admins in the given order until enough of them can open the report. */
async function usableRecipients(users) {
  const recipients = [];
  for (const user of users) {
    if (recipients.length >= MAX_READERS) break;
    const recipient = await emergencyRecipient(user);
    if (recipient) recipients.push(recipient);
  }
  return recipients;
}

/**
 * Chooses who the report is encrypted for: the admins with the fewest open emergencies, the suggested one first.
 * A repeated request with the same id gets the same admins, because the phone may already have encrypted for them.
 */
async function collectEmergencyAdminRecipients(id) {
  const admins = new Map();
  let pageToken;
  do {
    const page = await auth.listUsers(1000, pageToken);
    for (const user of page.users) {
      if (!user.disabled && user.customClaims?.role === "ADMIN") admins.set(user.uid, user);
    }
    pageToken = page.pageToken;
  } while (pageToken);
  const usersOf = uids => uids.map(uid => admins.get(uid)).filter(Boolean);
  let recipients = [];
  try {
    recipients = await usableRecipients(usersOf(await savedReaderUids(id)));
  } catch (error) {
    logFailure("emergency_readers_failed", error);
  }
  if (!recipients.length) {
    recipients = await usableRecipients(usersOf(leastBusyFirst([...admins.keys()], await openCounts())));
    try {
      const chosen = recipients.map(({uid}) => uid);
      const kept = await keepReaders(id, await Promise.all(usersOf(chosen)
          .map(async user => ({uid: user.uid, name: await adminName(user)}))));
      // Another request with this id was a moment faster.
      if (kept.join() !== chosen.join()) recipients = await usableRecipients(usersOf(kept));
    } catch (error) {
      // Without the note admins are not told who can open the report, but the report itself still arrives.
      logFailure("emergency_readers_failed", error);
    }
  }
  const order = [...admins.keys()];
  recipients.sort((a, b) => order.indexOf(a.uid) - order.indexOf(b.uid));
  return {recipients, adminCount: admins.size};
}

exports.emergencyStart = onCall(options, async request => {
  // Start the optional lookup alongside the required account checks, using only the authenticated UID.
  const earlyLookup = request.auth?.uid && responseForNewAlert(request.auth.uid);
  const caller = await safetyCaller(request);
  if (caller.role !== "USER") throw new HttpsError("permission-denied", "User access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  const reference = db.collection("emergencyReports").doc(id);
  const lookup = earlyLookup || responseForNewAlert(caller.uid);
  // The grouping query may never hold up an alert. When it is slow, save an independent alarm.
  let timer;
  const response = await Promise.race([lookup,
    new Promise(done => { timer = setTimeout(() => done(newResponse(caller.uid)), GROUPING_WAIT_MS); })]);
  clearTimeout(timer);
  const closed = await db.runTransaction(async tx => {
    const existing = await tx.get(reference);
    if (existing.exists) {
      if (existing.get("ownerUid") !== caller.uid) throw new HttpsError("permission-denied", "Access denied.");
      return Boolean(existing.get("resolvedAt"));
    }
    // All reads of a transaction come before its writes.
    const confirmed = await confirmGroup(tx, response);
    tx.create(reference, {
      ownerUid: caller.uid, ownerName: caller.name || caller.uid,
      createdAt: FieldValue.serverTimestamp(), mediaId: "",
      status: "awaiting_report",
    });
    // Saved in the same step, so an alert can never exist without the timer that repeats it.
    tx.set(responseRef(id), confirmed);
    return false;
  });
  // The reply to this alert was lost and it has since been resolved. Nobody is alerted again by the same id, so the
  // app must start a new alert if the person asks for help now.
  if (closed) return {id, recipients: [], closed: true};
  // The alert is already saved here. A failed lookup must not make the phone say it was not sent, so the count is
  // left out and the app then makes no claim about administrators.
  try {
    const [{recipients, adminCount}, , planCopy] = await Promise.all([
      collectEmergencyAdminRecipients(id), allowEmergencyLocation(caller.uid),
      // An unreadable switch only means that no plan copy is asked for this time.
      encryptionSettings().then(settings => settings.sosPlanCopy, () => false),
    ]);
    return {id, recipients, adminCount, ...(planCopy ? {planCopy} : {})};
  } catch (error) {
    console.error(JSON.stringify({event: "emergency_recipients_failed", code: error?.code || error?.name || "unknown"}));
    return {id, recipients: []};
  }
});

async function setEmergencyResolution(request, resolved) {
  const caller = await safetyCaller(request);
  if (caller.role !== "ADMIN") throw new HttpsError("permission-denied", "Administrator access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  const reference = db.collection("emergencyReports").doc(id);
  const ownerUid = await db.runTransaction(async tx => {
    const [report, response] = await Promise.all([tx.get(reference), tx.get(responseRef(id))]);
    if (!report.exists) throw new HttpsError("not-found", "Emergency request not found.");
    if (Boolean(report.get("resolvedAt")) === resolved) return report.get("ownerUid");
    tx.update(reference, resolved
      ? {resolvedAt: FieldValue.serverTimestamp(), resolvedBy: caller.uid}
      : {resolvedAt: null, reopenedAt: FieldValue.serverTimestamp(), reopenedBy: caller.uid});
    settleResponse(tx, id, response, {resolved, ownerUid: report.get("ownerUid"), callerUid: caller.uid});
    return report.get("ownerUid");
  });
  if (resolved) {
    try {
      await regroup(ownerUid);
    } catch (error) {
      // The next sweep does it.
      logFailure("emergency_regroup_failed", error);
    }
    try {
      await finishEmergencyLocation(ownerUid);
    } catch (error) {
      // The emergency is resolved either way. The position stays marked as last known.
      console.error(JSON.stringify({event: "emergency_location_clear_failed", code: error?.code || error?.name || "unknown"}));
    }
  }
  // Neither waits for the other, and a failed location mark never holds back the alert.
  if (!resolved) await Promise.all([runNow(id), allowEmergencyLocation(ownerUid)]);
  return {resolved};
}
exports.emergencyResolve = onCall({...options, secrets: EMAIL_SECRETS}, request => setEmergencyResolution(request, true));
exports.emergencyReopen = onCall({...options, secrets: EMAIL_SECRETS}, request => setEmergencyResolution(request, false));

exports.emergencyAttachUpload = onCall(options, async request => {
  const caller = await safetyCaller(request);
  const {id, jobId} = request.data || {};
  if (!validId(id) || !validId(jobId)) throw new HttpsError("invalid-argument", "Invalid upload.");
  await db.runTransaction(async tx => {
    const reportRef = db.collection("emergencyReports").doc(id);
    const uploadRef = db.collection("emergencyUploads").doc(jobId);
    const [report, existing] = await Promise.all([tx.get(reportRef), tx.get(uploadRef)]);
    if (caller.role !== "USER" || report.get("ownerUid") !== caller.uid) {
      throw new HttpsError("permission-denied", "Access denied.");
    }
    if (existing.exists && (existing.get("emergencyId") !== id || existing.get("ownerUid") !== caller.uid)) {
      throw new HttpsError("already-exists", "Upload already assigned.");
    }
    tx.set(uploadRef, {emergencyId: id, ownerUid: caller.uid});
  });
  await linkReport(jobId);
  return {queued: true};
});

// Both sides of this association retry independently, including an upload finishing before association.
async function linkReport(jobId) {
  return db.runTransaction(async tx => {
    const [link, upload] = await Promise.all([
      tx.get(db.collection("emergencyUploads").doc(jobId)),
      tx.get(db.collection("mediaUploads").doc(jobId)),
    ]);
    if (!link.exists || !upload.exists || upload.get("status") !== "complete") return null;
    if (link.get("ownerUid") !== upload.get("ownerUid")) throw new Error("Emergency upload owner mismatch");
    const reportRef = db.collection("emergencyReports").doc(link.get("emergencyId"));
    const fileRef = db.collection("files").doc(upload.get("mediaId"));
    const [report, file] = await Promise.all([tx.get(reportRef), tx.get(fileRef)]);
    if (!report.exists || !file.exists || report.get("ownerUid") !== file.get("owner_id")) return null;
    if (report.get("mediaId") && report.get("mediaId") !== file.id) return null;
    tx.update(fileRef, {emergency_id: report.id});
    tx.update(reportRef, {mediaId: file.id, status: "ready"});
    return {id: report.id, readerUids: file.get("allowed_users") || []};
  });
}

/** Only the background triggers note who can open the report, so a failure is retried and never reaches the phone. */
async function linkAndConfirm(jobId) {
  const linked = await linkReport(jobId);
  if (linked) await confirmReaders(linked.id, linked.readerUids);
}

exports.emergencyUploadLinked = onDocumentWritten(
  {document: "emergencyUploads/{jobId}", retry: true}, event => linkAndConfirm(event.params.jobId),
);
exports.emergencyUploadCompleted = onDocumentWritten(
  {document: "mediaUploads/{jobId}", retry: true}, event => linkAndConfirm(event.params.jobId),
);

/** Sends the first alert. Later ones are sent by emergencyResponse.js. */
async function notifyEmergency(event) {
  const emergencyId = event.params.id;
  const report = await db.collection("emergencyReports").doc(emergencyId).get();
  // A late retry must not raise an alarm for a request that was already resolved or removed.
  if (!report.exists || report.get("resolvedAt")) return;
  // A later alert already went to every admin, phones that failed here included. A quiet repeat rang moments ago.
  const response = await responseRef(emergencyId).get();
  if (response.get("round") > 1 || response.get("quiet")) return;
  const record = db.collection("emergencyPushes").doc(emergencyId);
  const saved = await record.get();
  const delivered = new Set((saved.exists && saved.get("delivered")) || []);
  const {finished, failed, error} = await pushToEveryAdmin(emergencyId, delivered);
  if (!failed && !error) {
    // Repair concurrent starts only after delivery. Never hold up another owner's sweep.
    if (!response.get("grouped") && response.get("ownerUid")) {
      await mergeTimers(response.get("ownerUid")).catch(failure => logFailure("emergency_group_failed", failure));
    }
    return;
  }
  // Saved only when a retry is needed. If this write fails, phones may ring twice, which is safer than not at all.
  if (finished.length) await record.set({delivered: [...delivered, ...finished]});
  throw error || new Error(`Emergency notification delivery needs retry for ${failed} destination(s)`);
}

exports.notifyEmergency = onDocumentCreated({document: "emergencyReports/{id}", retry: true}, notifyEmergency);

// Emergency access is independent of conversation or safety-plan grants and uses the existing recovery service.
exports.canReadEmergencyMedia = async (value, uid, mediaId) => {
  if (!value.emergency_id) return false;
  const user = await auth.getUser(uid);
  if (user.disabled || user.customClaims?.role !== "ADMIN") return false;
  const report = await db.collection("emergencyReports").doc(value.emergency_id).get();
  return report.get("ownerUid") === value.owner_id && report.get("mediaId") === mediaId;
};

// Used by emergencyPlanCopy.js. index.js deploys only the functions above.
Object.defineProperty(exports, "internal", {value: {collectEmergencyAdminRecipients, validId}, enumerable: false});
