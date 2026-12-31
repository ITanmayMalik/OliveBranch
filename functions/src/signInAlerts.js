// Users: warns about a sign-in that no known device accounts for, from Firebase's own record of it. Needs
// Authentication with Identity Platform, so index.js only loads this when SIGN_IN_BLOCKING_FUNCTION is "on".
const {createHash} = require("node:crypto");
const {beforeUserSignedIn} = require("firebase-functions/v2/identity");
const {onSchedule} = require("firebase-functions/v2/scheduler");
const {db, FieldValue} = require("./firebaseAdminClient");
const {roleFromUser} = require("./accountPolicy");
const {deviceAccount} = require("./accountSessions");
const {signInRecords: {logins, sameSignIn, withSignIn, noticeKeyFor}} = require("./accountDevices");
const {EMAIL_SECRETS, claimCooldown} = require("./emailService");
const {_test: {sendSignInNotice, NEW_ACCOUNT_MS}} = require("./emailNotifications");

const CHECKS = "signInChecks";
// The app gets this long to report the sign-in from a device that is already known.
const REPORT_GRACE_MS = 5 * 60_000;
const GIVE_UP_MS = 60 * 60_000;
const NOTICE_COOLDOWN_MS = 60 * 60_000;
// Identity Platform refuses the sign-in if this function fails or takes more than 7 seconds, so it gives up early.
const WRITE_TIMEOUT_MS = 2_000;
const runtime = {now: () => Date.now(), writeTimeout: WRITE_TIMEOUT_MS};

// Only queues a record. It returns nothing and never throws, so it cannot refuse or change a sign-in.
async function queueSignInCheck(event) {
  let timer;
  try {
    const user = event.data;
    const method = event.additionalUserInfo?.providerId;
    if (!user?.uid || method === "anonymous" || method === "custom") return;
    if (roleFromUser(user) !== "USER") return;
    const now = runtime.now();
    if (now - Date.parse(user.metadata?.creationTime) < NEW_ACCOUNT_MS) return;
    const at = Math.floor((Date.parse(event.timestamp) || now) / 1000);
    const id = createHash("sha256").update(`${user.uid}:${event.eventId || at}`).digest("hex");
    // No address or browser name is kept.
    const write = db.collection(CHECKS).doc(id).set({uid: user.uid, at, dueAt: now + REPORT_GRACE_MS});
    const late = new Promise((_, reject) => {
      timer = setTimeout(() => reject(Object.assign(new Error("Too slow"), {code: "timeout"})), runtime.writeTimeout);
    });
    await Promise.race([write, late]);
  } catch (error) {
    console.error(JSON.stringify({event: "sign_in_check_not_queued", code: error?.code || error?.name || "unknown"}));
  } finally {
    clearTimeout(timer);
  }
}

async function checkSignIn(id, {uid, at}) {
  const reported = (await logins(uid).get()).docs.filter((row) => sameSignIn(row.get("authTimes"), at));
  // A known device, or a new one that has been warned about already.
  if (reported.some((row) => row.get("noticeDue") !== true)) return;
  const [device] = reported;
  if (!device && !(await claimCooldown(`signin-check:${uid}`, NOTICE_COOLDOWN_MS, runtime.now(), id))) return;
  // The same key as recordDeviceSignIn uses for this device, so only one of the two sends.
  const key = device ? noticeKeyFor(uid, device.id, device.get("noticeAt")) : `signin-check:${id}`;
  const delivery = await sendSignInNotice(uid, key);
  if (!delivery) return;
  if (!delivery.sent && delivery.reason !== "duplicate") {
    throw Object.assign(new Error("Not sent"), {code: delivery.reason || "not_sent"});
  }
  if (device) {
    // Gone when the device was removed in the meantime.
    await device.ref.update({noticeDue: FieldValue.delete()}).catch(() => {});
    return;
  }
  // A report that arrives later must not send a second warning for this sign-in.
  const account = deviceAccount(uid);
  await db.runTransaction(async (transaction) => {
    const times = (await transaction.get(account)).get("warnedSignIns");
    transaction.set(account, {warnedSignIns: withSignIn(times, at)}, {merge: true});
  });
}

async function sendDueChecks() {
  const due = await db.collection(CHECKS).where("dueAt", "<=", runtime.now()).limit(50).get();
  await Promise.all(due.docs.map(async (row) => {
    try {
      await checkSignIn(row.id, row.data());
      await row.ref.delete();
    } catch (error) {
      console.warn(JSON.stringify({event: "sign_in_check_delayed", code: error?.code || error?.name || "unknown"}));
      if (runtime.now() - row.get("dueAt") > GIVE_UP_MS) await row.ref.delete();
    }
  }));
}

exports.signInAlertBeforeSignIn = beforeUserSignedIn({memory: "512MiB"}, queueSignInCheck);
exports.signInAlertSweep = onSchedule(
  {schedule: "every 1 minutes", timeoutSeconds: 300, secrets: EMAIL_SECRETS},
  sendDueChecks,
);
Object.defineProperty(exports, "_test", {value: {runtime, queueSignInCheck, sendDueChecks, CHECKS}});
