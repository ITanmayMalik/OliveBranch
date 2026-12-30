// Live location: removes shares that ended, even when the phone that made them is off, lost or broken.
// Database rules stop new reads at the end time, but a map that is already open is only cut off by a delete.
const {onSchedule} = require("firebase-functions/v2/scheduler");
const adminClient = require("./firebaseAdminClient");

const MINUTE = 60_000;
// Older app versions send no end time, so a share from one counts as ended after this much silence.
const LEGACY_SILENCE = 5 * MINUTE;
const BATCH = 20;
const PAGE = 200;

const runtime = {now: () => Date.now()};

/** True when nobody may see this location any more. The database rules use the same test. */
function hasEnded(share, now) {
  if (typeof share?.expiresAt === "number") return share.expiresAt <= now;
  return share?.active !== true || !(share.updatedAt > now - LEGACY_SILENCE);
}

/** Removes one ended share. A share that was started again in the meantime is left alone. */
async function removeEnded(uid) {
  const root = adminClient.database.ref();
  const location = root.child("liveLocations").child(uid);
  const trail = root.child("liveLocationTrails").child(uid);
  // The trail is read before the share is checked again, so points of a newer share are never in this list.
  const points = Object.keys((await trail.get()).val() || {});
  const current = (await location.get()).val();
  if (current === null || !hasEnded(current, runtime.now())) return false;
  // The trail goes first: if this run stops half way, the share is still listed for the next one.
  if (points.length) await trail.update(Object.fromEntries(points.map(id => [id, null])));
  // Null is the answer for an unknown local value too. The server then sends the real one and asks again.
  const result = await location.transaction(share => share === null || hasEnded(share, runtime.now()) ? null : undefined);
  return result.committed;
}

/** Reads the matching shares page by page, so running ones can never hide ended ones. */
async function endedShares(from, to) {
  const found = [];
  const ordered = adminClient.database.ref("liveLocations").orderByChild("expiresAt").endAt(to);
  let query = ordered.startAt(from);
  for (;;) {
    const page = await query.limitToFirst(PAGE).get();
    let last = null;
    page.forEach(row => {
      last = row;
      if (hasEnded(row.val(), runtime.now())) found.push(row.key);
    });
    if (!last || page.numChildren() < PAGE) return found;
    query = ordered.startAfter(last.child("expiresAt").val(), last.key);
  }
}

async function sweep() {
  // Shares without an end time are sorted before every number.
  const uids = [...await endedShares(0, runtime.now()), ...await endedShares(null, null)];
  let removed = 0, failed = 0;
  for (let index = 0; index < uids.length; index += BATCH) {
    // One failure never holds back anyone else. That share is still listed, so the next run tries it again.
    const results = await Promise.allSettled(uids.slice(index, index + BATCH).map(removeEnded));
    for (const result of results) {
      if (result.status === "fulfilled") {
        if (result.value) removed++;
        continue;
      }
      failed++;
      console.error(JSON.stringify({event: "live_location_expiry_failed", code: result.reason?.code || result.reason?.name || "unknown"}));
    }
  }
  return {removed, failed};
}

exports.liveLocationExpiry = onSchedule(
  {schedule: "every 1 minutes", timeoutSeconds: 300, maxInstances: 2}, async () => { await sweep(); },
);

Object.defineProperty(exports, "_test", {
  value: {hasEnded, sweep, setNow: now => { runtime.now = now; }, MINUTE, PAGE},
  enumerable: false,
});
