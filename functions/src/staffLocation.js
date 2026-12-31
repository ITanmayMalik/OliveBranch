// Decides when the server accepts and keeps a User's location for staff and admins.
// The database rules allow a point only with the person's own consent or while they have an open emergency.
// Consent is written by its owner. The mark of an open emergency is written only here.
const {onDocumentWritten} = require("firebase-functions/v2/firestore");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const adminClient = require("./firebaseAdminClient");

const POINTS = "adminLiveLocations";
const CONSENT = "staffLocationConsent";
const OPEN = "openEmergencies";
const PAGE = 200;
const BATCH = 20;
// The database client waits for ever without a connection, and an alert must not wait for a mark.
const MARK_TIMEOUT = 3_000;

const runtime = {markTimeout: MARK_TIMEOUT};
const node = (path, uid) => adminClient.database.ref(path).child(uid);
const log = (event, error) => console.error(JSON.stringify({event, code: error?.code || error?.name || "unknown"}));

async function hasOpenEmergency(uid) {
  const reports = await adminClient.db.collection("emergencyReports").where("ownerUid", "==", uid).get();
  return reports.docs.some(report => !report.get("resolvedAt"));
}

/**
 * Makes the mark say what the reports say. An alert can open or close at the same moment, so the reports are read
 * again after every change of the mark.
 *
 * @return True while the person has an open emergency.
 */
async function syncOpenEmergency(uid) {
  const mark = node(OPEN, uid);
  let marked = (await mark.get()).exists();
  for (;;) {
    const open = await hasOpenEmergency(uid);
    if (open === marked) return open;
    await mark.set(open ? true : null);
    marked = open;
  }
}

/**
 * Lets the phone send its place for a saved alert. It never fails and never waits long, because the alert itself
 * matters more. A missed mark is repaired by the trigger below, by the next retry of the alert and by the sweep.
 */
async function allowEmergencyLocation(uid) {
  let timer;
  try {
    await Promise.race([
      syncOpenEmergency(uid),
      new Promise((_, reject) => {
        timer = setTimeout(() => reject(Object.assign(new Error("Timed out"), {code: "timeout"})), runtime.markTimeout);
      }),
    ]);
  } catch (error) {
    log("emergency_location_mark_failed", error);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Removes the last SOS position once the person has no open emergency. With consent, a phone that is still tracking
 * keeps its position. Without consent nothing stays, and the mark goes first so no later point is accepted.
 */
async function finishEmergencyLocation(uid) {
  if (await syncOpenEmergency(uid)) return;
  const agreed = (await node(CONSENT, uid).get()).exists();
  // Undefined leaves the position alone. Null is also the answer for a value that is not loaded yet.
  await node(POINTS, uid).transaction(position => agreed && position?.active === true ? undefined : null);
}

const isOpen = report => Boolean(report?.exists) && !report.get("resolvedAt");

// Runs again until it succeeds, so a mark can neither stay missing during an emergency nor stay behind after it.
exports.emergencyLocationAccess = onDocumentWritten({document: "emergencyReports/{id}", retry: true}, async event => {
  const {before, after} = event.data;
  if (isOpen(before) === isOpen(after)) return;
  const uid = (after?.exists ? after : before).get("ownerUid");
  if (isOpen(after)) await syncOpenEmergency(uid);
  else await finishEmergencyLocation(uid);
});

/** Removes one point that nobody agreed to, unless it belongs to an open emergency. */
async function removeUnagreed(uid, seen) {
  // Also marks an emergency that was already open when these rules were first used.
  if (await syncOpenEmergency(uid)) return false;
  // Only this exact point. A newer one was accepted by the rules in the meantime, so it is allowed to stay.
  const result = await node(POINTS, uid).transaction(
    position => position === null || position.updatedAt === seen.updatedAt ? null : undefined,
  );
  return result.committed;
}

/** Removes points of people who have neither agreed nor an open emergency, such as those from older app versions. */
async function sweep() {
  let removed = 0, failed = 0;
  let last = null;
  for (;;) {
    const ordered = adminClient.database.ref(POINTS).orderByKey();
    const page = await (last === null ? ordered : ordered.startAfter(last)).limitToFirst(PAGE).get();
    const points = [];
    page.forEach(row => { points.push({uid: row.key, point: row.val()}); });
    if (!points.length) return {removed, failed};
    last = points.at(-1).uid;
    const consent = await adminClient.database.ref(CONSENT).orderByKey().startAt(points[0].uid).endAt(last).get();
    const unagreed = points.filter(({uid}) => !consent.child(uid).exists());
    for (let index = 0; index < unagreed.length; index += BATCH) {
      // One failure never holds back anyone else. The point is still there, so the next run tries it again.
      const results = await Promise.allSettled(
        unagreed.slice(index, index + BATCH).map(({uid, point}) => removeUnagreed(uid, point)),
      );
      for (const result of results) {
        if (result.status === "rejected") {
          failed++;
          log("staff_location_cleanup_failed", result.reason);
        } else if (result.value) removed++;
      }
    }
    if (points.length < PAGE) return {removed, failed};
  }
}

exports.staffLocationCleanup = onSchedule(
  {schedule: "every 1 minutes", timeoutSeconds: 300, maxInstances: 2}, async () => { await sweep(); },
);

Object.assign(exports, {allowEmergencyLocation, finishEmergencyLocation});
Object.defineProperty(exports, "_test", {
  value: {sweep, setMarkTimeout: value => { runtime.markTimeout = value; }, PAGE},
  enumerable: false,
});
