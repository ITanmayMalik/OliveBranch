// Live location: closes shares that ended, even when the phone that made them is off, lost or broken.
// The trail is deleted and only the last place stays, until the person removes it or shares again.
// Shares from older app versions are deleted completely, because those versions cannot tell a stop from an end.
const {onSchedule} = require("firebase-functions/v2/scheduler");
const adminClient = require("./firebaseAdminClient");

const MINUTE = 60_000;
// Older app versions send no end time, so a share from one counts as ended after this much silence.
const LEGACY_SILENCE = 5 * MINUTE;
const BATCH = 20;
const PAGE = 200;
// The app writes this in place of a position while a share is starting.
const NO_PLACE = "pending";

const runtime = {now: () => Date.now()};

/** True when a share no longer runs. The database rules use the same test for the trail. */
function hasEnded(share, now) {
  if (typeof share?.expiresAt === "number") return share.expiresAt <= now;
  return share?.active !== true || !(share.updatedAt > now - LEGACY_SILENCE);
}

/**
 * What is left of a share after its end. The last place stays, because the person was told that it does until they
 * remove it. Without the marker the share is not listed again, so later runs do not read it every minute.
 */
function afterEnd(share) {
  // A share that never got a first place has nothing to show, and older versions never announced an end.
  if (typeof share.expiresAt !== "number" || share.ciphertext === NO_PLACE) return null;
  const {trailExpiresAt, ...kept} = share;
  return {...kept, active: false};
}

/** Closes one ended share: the trail goes and only the last place may stay. A share started again is left alone. */
async function closeEnded(uid) {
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
  // A share that its owner removed in the meantime also gives null, so it can never come back.
  const result = await location.transaction(share => {
    if (share === null) return null;
    return hasEnded(share, runtime.now()) ? afterEnd(share) : undefined;
  });
  return result.committed;
}

/** Reads the matching shares page by page, so running ones can never hide ended ones. */
async function endedShares(field, from, to) {
  const found = [];
  const ordered = adminClient.database.ref("liveLocations").orderByChild(field).endAt(to);
  let query = ordered.startAt(from);
  for (;;) {
    const page = await query.limitToFirst(PAGE).get();
    let last = null;
    page.forEach(row => {
      last = row;
      if (hasEnded(row.val(), runtime.now())) found.push(row.key);
    });
    if (!last || page.numChildren() < PAGE) return found;
    query = ordered.startAfter(last.child(field).val(), last.key);
  }
}

async function sweep() {
  const uids = [
    // The marker leaves with the trail, so a kept last place is not in this list.
    ...await endedShares("trailExpiresAt", 0, runtime.now()),
    // Shares from older versions have no end time. They are sorted before every number.
    ...await endedShares("expiresAt", null, null),
  ];
  let closed = 0, failed = 0;
  for (let index = 0; index < uids.length; index += BATCH) {
    // One failure never holds back anyone else. That share is still listed, so the next run tries it again.
    const results = await Promise.allSettled(uids.slice(index, index + BATCH).map(closeEnded));
    for (const result of results) {
      if (result.status === "fulfilled") {
        if (result.value) closed++;
        continue;
      }
      failed++;
      console.error(JSON.stringify({event: "live_location_expiry_failed", code: result.reason?.code || result.reason?.name || "unknown"}));
    }
  }
  return {closed, failed};
}

exports.liveLocationExpiry = onSchedule(
  {schedule: "every 1 minutes", timeoutSeconds: 300, maxInstances: 2}, async () => { await sweep(); },
);

Object.defineProperty(exports, "_test", {
  value: {hasEnded, sweep, setNow: now => { runtime.now = now; }, MINUTE, PAGE},
  enumerable: false,
});
