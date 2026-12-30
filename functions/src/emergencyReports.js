// Emergency reports are created by their owner and readable by authenticated administrators.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onDocumentWritten, onDocumentCreated} = require("firebase-functions/v2/firestore");
const adminClient = require("./firebaseAdminClient");
const {safetyCaller} = require("./safetyPlanAccess");
const {db, auth, messaging, FieldValue} = adminClient;
const options = {enforceAppCheck: true, invoker: "public"};
const validId = value => typeof value === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);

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

async function collectEmergencyAdminRecipients() {
  const recipients = [];
  let adminCount = 0;
  let pageToken;
  do {
    const page = await auth.listUsers(1000, pageToken);
    for (const user of page.users) {
      if (user.disabled || user.customClaims?.role !== "ADMIN") continue;
      adminCount++;
      if (recipients.length >= 24) continue;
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
      if (accountKeyset || publicKey || devices.length > 0) {
        recipients.push({uid: user.uid, accountKeyset, publicKey, devices});
      }
    }
    pageToken = page.pageToken;
  } while (pageToken);
  return {recipients, adminCount};
}

exports.emergencyStart = onCall(options, async request => {
  const caller = await safetyCaller(request);
  if (caller.role !== "USER") throw new HttpsError("permission-denied", "User access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  const reference = db.collection("emergencyReports").doc(id);
  const closed = await db.runTransaction(async tx => {
    const existing = await tx.get(reference);
    if (existing.exists) {
      if (existing.get("ownerUid") !== caller.uid) throw new HttpsError("permission-denied", "Access denied.");
      return Boolean(existing.get("resolvedAt"));
    }
    tx.create(reference, {
      ownerUid: caller.uid, ownerName: caller.name || caller.uid,
      createdAt: FieldValue.serverTimestamp(), mediaId: "",
      status: "awaiting_report",
    });
    return false;
  });
  // The reply to this alert was lost and it has since been resolved. Nobody is alerted again by the same id, so the
  // app must start a new alert if the person asks for help now.
  if (closed) return {id, recipients: [], closed: true};
  // The alert is already saved here. A failed lookup must not make the phone say it was not sent, so the count is
  // left out and the app then makes no claim about administrators.
  try {
    const {recipients, adminCount} = await collectEmergencyAdminRecipients();
    return {id, recipients, adminCount};
  } catch (error) {
    console.error(JSON.stringify({event: "emergency_recipients_failed", code: error?.code || error?.name || "unknown"}));
    return {id, recipients: []};
  }
});

/**
 * Removes the last SOS position once the person has no open emergency. The website sends one position and cannot
 * check or remove it itself. A phone that is still tracking keeps its position.
 */
async function clearFinishedLocation(ownerUid) {
  const reports = await db.collection("emergencyReports").where("ownerUid", "==", ownerUid).get();
  if (reports.docs.some(report => !report.get("resolvedAt"))) return;
  // Undefined leaves the position alone. Null is also the answer for a value that is not loaded yet.
  await adminClient.database.ref("adminLiveLocations").child(ownerUid)
    .transaction(position => position?.active === true ? undefined : null);
}

async function setEmergencyResolution(request, resolved) {
  const caller = await safetyCaller(request);
  if (caller.role !== "ADMIN") throw new HttpsError("permission-denied", "Administrator access required.");
  const id = request.data?.id;
  if (!validId(id)) throw new HttpsError("invalid-argument", "Invalid emergency id.");
  const reference = db.collection("emergencyReports").doc(id);
  const ownerUid = await db.runTransaction(async tx => {
    const report = await tx.get(reference);
    if (!report.exists) throw new HttpsError("not-found", "Emergency request not found.");
    if (Boolean(report.get("resolvedAt")) === resolved) return report.get("ownerUid");
    tx.update(reference, resolved
      ? {resolvedAt: FieldValue.serverTimestamp(), resolvedBy: caller.uid}
      : {resolvedAt: null, reopenedAt: FieldValue.serverTimestamp(), reopenedBy: caller.uid});
    return report.get("ownerUid");
  });
  if (resolved) {
    try {
      await clearFinishedLocation(ownerUid);
    } catch (error) {
      // The emergency is resolved either way. The position stays marked as last known.
      console.error(JSON.stringify({event: "emergency_location_clear_failed", code: error?.code || error?.name || "unknown"}));
    }
  }
  return {resolved};
}
exports.emergencyResolve = onCall(options, request => setEmergencyResolution(request, true));
exports.emergencyReopen = onCall(options, request => setEmergencyResolution(request, false));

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
  await db.runTransaction(async tx => {
    const [link, upload] = await Promise.all([
      tx.get(db.collection("emergencyUploads").doc(jobId)),
      tx.get(db.collection("mediaUploads").doc(jobId)),
    ]);
    if (!link.exists || !upload.exists || upload.get("status") !== "complete") return;
    if (link.get("ownerUid") !== upload.get("ownerUid")) throw new Error("Emergency upload owner mismatch");
    const reportRef = db.collection("emergencyReports").doc(link.get("emergencyId"));
    const fileRef = db.collection("files").doc(upload.get("mediaId"));
    const [report, file] = await Promise.all([tx.get(reportRef), tx.get(fileRef)]);
    if (!report.exists || !file.exists || report.get("ownerUid") !== file.get("owner_id")) return;
    if (report.get("mediaId") && report.get("mediaId") !== file.id) return;
    tx.update(fileRef, {emergency_id: report.id});
    tx.update(reportRef, {mediaId: file.id, status: "ready"});
  });
}

exports.emergencyUploadLinked = onDocumentWritten(
  {document: "emergencyUploads/{jobId}", retry: true}, event => linkReport(event.params.jobId),
);
exports.emergencyUploadCompleted = onDocumentWritten(
  {document: "mediaUploads/{jobId}", retry: true}, event => linkReport(event.params.jobId),
);

const DEAD_TOKENS = new Set([
  "messaging/registration-token-not-registered", "messaging/invalid-registration-token",
]);

/**
 * Pushes one alert to the admin phones that have not received it yet, and returns the phones that were finished.
 * Each phone is named "adminUid/deviceId", so no notification token is copied into the delivery record.
 */
async function pushToAdmin(uid, emergencyId, delivered) {
  const devices = await db.collection("notificationTokens").doc(uid).collection("devices").get();
  const waiting = devices.docs
    .map(doc => ({key: `${uid}/${doc.id}`, token: doc.get("token")}))
    .filter(({key, token}) => typeof token === "string" && token && !delivered.has(key));
  const finished = [];
  let failed = 0;
  for (let offset = 0; offset < waiting.length; offset += 500) {
    const batch = waiting.slice(offset, offset + 500);
    try {
      const result = await messaging.sendEachForMulticast({
        tokens: batch.map(device => device.token),
        data: {type: "emergency", recipientId: uid, emergencyId},
        android: {priority: "high"},
      });
      result.responses.forEach((response, index) => {
        // A phone that no longer exists can never succeed, so it is not tried again.
        if (response.success || DEAD_TOKENS.has(response.error?.code)) finished.push(batch[index].key);
        else failed++;
      });
    } catch {
      failed += batch.length;
    }
  }
  return {finished, failed};
}

/** Tries every enabled admin before reporting a failure, so one bad phone never holds back another admin. */
async function notifyEmergency(event) {
  const emergencyId = event.params.id;
  const report = await db.collection("emergencyReports").doc(emergencyId).get();
  // A late retry must not raise an alarm for a request that was already resolved or removed.
  if (!report.exists || report.get("resolvedAt")) return;
  const record = db.collection("emergencyPushes").doc(emergencyId);
  const saved = await record.get();
  const delivered = new Set((saved.exists && saved.get("delivered")) || []);
  const finished = [];
  let failed = 0;
  let listError = null;
  let pageToken;
  do {
    let page;
    try {
      // Auth records determine recipients, including admins absent from the directory cache.
      page = await auth.listUsers(1000, pageToken);
    } catch (error) {
      listError = error;
      break;
    }
    const admins = page.users.filter(user => !user.disabled && user.customClaims?.role === "ADMIN");
    const results = await Promise.allSettled(admins.map(user => pushToAdmin(user.uid, emergencyId, delivered)));
    for (const result of results) {
      if (result.status === "rejected") {
        failed++;
        continue;
      }
      finished.push(...result.value.finished);
      failed += result.value.failed;
    }
    pageToken = page.pageToken;
  } while (pageToken);
  if (!failed && !listError) return;
  // Saved only when a retry is needed. If this write fails, phones may ring twice, which is safer than not at all.
  if (finished.length) await record.set({delivered: [...delivered, ...finished]});
  throw listError || new Error(`Emergency notification delivery needs retry for ${failed} destination(s)`);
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
