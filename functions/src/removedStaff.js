// Admins: takes access away from staff and admins who were deleted, disabled or given another role.
// The app can only delete them. Disabling or changing a role happens in the Firebase console, which tells nobody,
// so a sweep compares every staff and admin account with what the account directory says it should be.
const {onSchedule} = require("firebase-functions/v2/scheduler");
const adminClient = require("./firebaseAdminClient");
const {auth, db} = adminClient;
const {roleFromUser} = require("./accountPolicy");
const {ORGANIZATION_ROLES, deviceAccount, endAccountSessions} = require("./accountSessions");
const {releaseWork, holdWork} = require("./accountDeletion").internal;
const {handOverAdminWork} = require("./adminHandover");
const {invalidate} = require("./syncInvalidations");
const {deleteOldAttempts} = require("./organizationSignIn");

const ENDED = "endedAccounts";
const LOOKUP = 100;
// An ID token lives for one hour. After two, nothing is left that these records could refuse.
const KEEP_MILLIS = 2 * 60 * 60 * 1000;
const log = (error) => console.error(JSON.stringify({event: "removed_staff_failed", code: error?.code || error?.name || "unknown"}));

/** Why this account may no longer work for the organization, or an empty text when nothing changed. */
function removalReason(user, role) {
  if (!user) return "deleted";
  if (user.disabled) return "disabled";
  return roleFromUser(user) === role ? "" : "role";
}

/** True while an admin can still restore the account. */
async function canBeRestored(uid) {
  const record = (await db.collection("accountDeletions").doc(uid).get()).data();
  return Boolean(record?.eraseAt && !record.startedAt);
}

// The record is written last, so a run that stopped half way is repeated.
async function takeAccess(uid, reason, role) {
  await endAccountSessions(uid, {organization: true, removed: true});
  // Wakes the app of the removed person, so it signs out now. Never blocks the removal.
  await invalidate([uid], "account", [uid]).catch(() => {});
  if (reason === "held") await holdWork(uid, role);
  else await releaseWork(uid, {leaveClosed: reason === "role"});
  await db.collection(ENDED).doc(uid).set({reason, at: Date.now()});
}

async function readUsers(uids) {
  const users = new Map();
  for (let start = 0; start < uids.length; start += LOOKUP) {
    const found = await auth.getUsers(uids.slice(start, start + LOOKUP).map((uid) => ({uid})));
    for (const user of found.users) users.set(user.uid, user);
  }
  return users;
}

// The directory entry goes with the account, so an entry of a deleted account is one that nobody needs any more.
async function forgetEnded(row) {
  await db.recursiveDelete(deviceAccount(row.id));
  await adminClient.database.ref("endedSessions").update({[row.id]: null});
  await row.ref.delete();
}

async function sweepRemovedStaff() {
  const directory = db.collection("accountDirectory");
  const rows = (await Promise.all(ORGANIZATION_ROLES.map((role) => directory.where("role", "==", role).get())))
    .flatMap((snapshot) => snapshot.docs).filter((row) => typeof row.get("uid") === "string" && row.get("uid"));
  const users = await readUsers(rows.map((row) => row.get("uid")));
  const ended = new Map((await db.collection(ENDED).get()).docs.map((row) => [row.id, row]));
  for (const row of rows) {
    const uid = row.get("uid"), saved = ended.get(uid);
    let reason = removalReason(users.get(uid), row.get("role"));
    ended.delete(uid);
    try {
      if (reason === "disabled" && await canBeRestored(uid)) reason = "held";
      if (reason && saved?.get("reason") !== reason) await takeAccess(uid, reason, row.get("role"));
      // Work that no other admin could take yet moves as soon as one can.
      else if (reason === "held" && row.get("role") === "ADMIN") await handOverAdminWork(uid);
      // An entry of a deletion that is still running belongs to that deletion.
      else if (!reason && saved && saved.get("reason") !== "deleted") await saved.ref.delete();
    } catch (error) {
      // One broken account must not keep the others open.
      log(error);
    }
  }
  for (const row of ended.values()) {
    if (Date.now() - (row.get("at") || 0) >= KEEP_MILLIS) await forgetEnded(row).catch(log);
  }
  await deleteOldAttempts().catch(log);
}

exports.removedStaffSweep = onSchedule({schedule: "every 1 minutes", maxInstances: 1, timeoutSeconds: 300}, sweepRemovedStaff);
