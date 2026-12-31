// All account roles: lists the devices on an account, warns about new ones and removes one.
// Everything here comes from server records: sign-ins, and the chat keys that devices publish.
const {createHash} = require("node:crypto");
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {onDocumentWritten} = require("firebase-functions/v2/firestore");
const adminClient = require("./firebaseAdminClient");
const {db, FieldValue} = adminClient;
const {ORGANIZATION_ROLES, deviceAccount, requireCurrentSession, endAccountSessions} = require("./accountSessions");
const {isTicketAlias, syncTicketAlias} = require("./ticketAlias");
const {invalidate} = require("./syncInvalidations");

const RECENT_PASSWORD_MS = 5 * 60_000;
// A sign-in and the chat key of the same device are written moments apart.
const SAME_DEVICE_MS = 10 * 60_000;
const ID = /^[A-Za-z0-9_-]{16,64}$/;

const logins = (uid) => deviceAccount(uid).collection("devices");
const keys = (uid) => deviceAccount(uid).collection("keys");
// The server's sign-in check compares a sign-in with these. Both times are whole seconds from Firebase.
const SAME_SIGN_IN_S = 10;
const sameSignIn = (times, at) => Array.isArray(times) && times.some((time) => Math.abs(time - at) <= SAME_SIGN_IN_S);
const withSignIn = (times, at) => [...(times || []), at].slice(-10);
const millis = (value) => (typeof value?.toMillis === "function" ? value.toMillis() : 0);
const isNew = (row) => row.get("status") === "new";
const directoryRows = async (uid) => (await db.collection("messageDirectory").where("uid", "==", uid).get()).docs;

// The clients name a chat key the same way: the first 18 bytes of its SHA-256.
function chatKeyId(publicKey) {
  if (typeof publicKey !== "string" || !publicKey) return "";
  return createHash("sha256").update(Buffer.from(publicKey, "base64")).digest().subarray(0, 18).toString("base64url");
}

// A sign-in ID proves which device is asking, so other devices only ever see this one-way form of it.
function publicId(uid, kind, id) {
  return createHash("sha256").update(`${uid}:${kind}:${id}`).digest("base64url").slice(0, 24);
}

function optionalId(value) {
  return typeof value === "string" && ID.test(value) ? value : "";
}

// Older app versions send none of these.
function deviceDetails(data = {}) {
  const name = typeof data?.name === "string"
    ? data.name.replace(/[\p{C}\p{Zl}\p{Zp}]/gu, "").trim().slice(0, 40) : "";
  return Object.fromEntries(Object.entries({
    name,
    messageDeviceId: optionalId(data?.messageDeviceId),
    notificationDeviceId: optionalId(data?.notificationDeviceId),
    callDeviceId: optionalId(data?.callDeviceId),
  }).filter(([, value]) => value));
}

// Accepts what an account already has, once, so an update does not warn about every known device.
async function ensureBaseline(uid, joiningKey = "") {
  const account = deviceAccount(uid);
  if ((await account.get()).get("baselineAt")) return;
  const rows = await directoryRows(uid);
  await db.runTransaction(async (transaction) => {
    if ((await transaction.get(account)).get("baselineAt")) return;
    const signIns = await transaction.get(logins(uid));
    const found = new Map();
    for (const row of rows) {
      for (const device of (await transaction.get(row.ref.collection("devices"))).docs) {
        found.set(device.id, {platform: device.get("platform") || "", createdAt: millis(device.createTime)});
      }
      const primary = chatKeyId(row.get("publicKey"));
      if (primary && !found.has(primary)) found.set(primary, {platform: "", createdAt: 0});
    }
    const alone = signIns.docs.length + found.size <= 1;
    for (const [id, {platform, createdAt}] of found) {
      if (id === joiningKey) continue;
      const recent = createdAt > 0 && Date.now() - createdAt < SAME_DEVICE_MS;
      transaction.set(keys(uid).doc(id), {
        platform, status: recent && !alone ? "new" : "known",
        ...(createdAt ? {firstSeenAt: createdAt} : {}),
      });
    }
    transaction.set(account, {baselineAt: FieldValue.serverTimestamp()}, {merge: true});
  });
}

// Records one sign-in and links it to the chat key and push registrations of the same device.
// `hasEarlierKey` is only asked for a new device. noticeDue says that the account still has to be warned about it.
async function recordLogin(uid, deviceId, platform, details, hasEarlierKey = async () => false, authTime = 0) {
  await ensureBaseline(uid);
  const earlierKey = !(await logins(uid).doc(deviceId).get()).exists && await hasEarlierKey();
  const result = await db.runTransaction(async (transaction) => {
    const signIns = (await transaction.get(logins(uid))).docs;
    const chatKeys = (await transaction.get(keys(uid))).docs;
    const current = signIns.find((row) => row.id === deviceId);
    const others = signIns.filter((row) => row.id !== deviceId);
    const claimed = new Set(signIns.map((row) => row.get("messageDeviceId")).filter(Boolean));
    const otherKeys = chatKeys.filter((row) => row.id !== details.messageDeviceId && !claimed.has(row.id));
    const status = current ? (isNew(current) ? "new" : "known") : others.length || otherKeys.length ? "new" : "known";
    const link = {...details};
    const holder = link.messageDeviceId && others.find((row) => row.get("messageDeviceId") === link.messageDeviceId);
    // A new device cannot take over the chat key of another one to look like it.
    if (holder && !(status === "known" && isNew(holder))) delete link.messageDeviceId;
    else if (holder) transaction.set(holder.ref, {messageDeviceId: FieldValue.delete()}, {merge: true});
    const linkedKey = chatKeys.find((row) => row.id === link.messageDeviceId);
    if (linkedKey && isNew(linkedKey) && status === "known" && !linkedKey.get("mismatch")) {
      transaction.set(linkedKey.ref, {status: "known"}, {merge: true});
    }
    const noticeDue = current ? current.get("noticeDue") === true : others.length > 0 || earlierKey;
    // A removed device can return with the same ID. Its old sent log must not silence the new registration.
    const noticeAt = current ? current.get("noticeAt") : authTime;
    transaction.set(logins(uid).doc(deviceId), {
      ...(noticeAt ? {noticeAt} : {}),
      uid, deviceId, platform, status, ...link,
      lastSeenAt: FieldValue.serverTimestamp(),
      ...(authTime && !sameSignIn(current?.get("authTimes"), authTime)
        ? {authTimes: withSignIn(current?.get("authTimes"), authTime)} : {}),
      ...(current ? {} : {firstSeenAt: FieldValue.serverTimestamp(), ...(noticeDue ? {noticeDue} : {})}),
    }, {merge: true});
    return {knownDevice: Boolean(current), noticeDue, noticeAt};
  });
  // Failing to copy the chat warning must not fail the sign-in. The next device write retries it.
  await publishWarning(uid, details.messageDeviceId).catch(() => {});
  return result;
}

// A device that is already on record has signed in again, for example to confirm the password. An unknown device ID
// changes nothing.
async function noteSignIn(request) {
  const deviceId = optionalId(request.data?.deviceId);
  const authTime = request.auth.token?.auth_time;
  if (!deviceId || !Number.isFinite(authTime)) return;
  const reference = logins(request.auth.uid).doc(deviceId);
  await db.runTransaction(async (transaction) => {
    const row = await transaction.get(reference);
    if (!row.exists || sameSignIn(row.get("authTimes"), authTime)) return;
    transaction.update(reference, {authTimes: withSignIn(row.get("authTimes"), authTime)});
  });
}

// Notes a published chat key, even when the device behind it never reported a sign-in.
async function noteChatKey(uid, id, platform, mismatch) {
  await ensureBaseline(uid, id);
  await db.runTransaction(async (transaction) => {
    const signIns = (await transaction.get(logins(uid))).docs;
    const chatKeys = (await transaction.get(keys(uid))).docs;
    const existing = chatKeys.find((row) => row.id === id);
    if (existing && !mismatch) {
      if (platform && !existing.get("platform")) transaction.set(existing.ref, {platform}, {merge: true});
      return;
    }
    const owner = mismatch ? null : signIns.find((row) => row.get("messageDeviceId") === id);
    const fresh = mismatch || owner ? null : signIns.find((row) => isNew(row) && !row.get("messageDeviceId") &&
      (!platform || row.get("platform") === (platform === "WEB" ? "WEB" : "APP")) &&
      Date.now() - millis(row.get("firstSeenAt")) < SAME_DEVICE_MS);
    if (fresh) transaction.set(fresh.ref, {messageDeviceId: id}, {merge: true});
    const alone = !signIns.length && !chatKeys.length;
    transaction.set(keys(uid).doc(id), {
      platform, status: !mismatch && (owner ? !isNew(owner) : alone) ? "known" : "new",
      ...(mismatch ? {mismatch: true} : {}),
      firstSeenAt: FieldValue.serverTimestamp(),
    });
  });
}

// Copies the warning, never login identifiers, to the public-key directory so chat members can be told about a
// device its owner has not confirmed. It never limits what that device can open.
async function publishWarning(uid, id) {
  if (!id) return;
  for (const directory of await directoryRows(uid)) {
    if (isTicketAlias(uid, directory.id)) continue;
    const device = directory.ref.collection("devices").doc(id);
    await db.runTransaction(async (transaction) => {
      const [key, row] = await Promise.all([transaction.get(keys(uid).doc(id)), transaction.get(device)]);
      if (!key.exists || !row.exists || row.get("uid") !== uid) return;
      const unconfirmed = isNew(key) || Boolean(key.get("mismatch"));
      if ((row.get("unconfirmed") === true) !== unconfirmed) transaction.update(device, {unconfirmed});
    });
  }
}

async function chatKeyWritten(event) {
  const before = event.data?.before?.exists ? event.data.before.data() : null;
  const after = event.data?.after?.exists ? event.data.after.data() : null;
  const uid = after?.uid || before?.uid;
  // The copy that support tickets use follows the real entry and is no device of its own.
  if (isTicketAlias(uid, event.params.username)) return;
  if (uid) await syncTicketAlias(uid, {onlyWithTicket: true});
  const id = event.params.deviceId;
  if (!after) {
    // An unanswered warning outlives the key, so a device cannot join and hide again.
    if (!before?.uid) return;
    const row = await keys(before.uid).doc(id).get();
    if (row.exists && !isNew(row)) await row.ref.delete();
    return;
  }
  if (before?.publicKey !== after.publicKey) {
    await noteChatKey(after.uid, id, after.platform || "", chatKeyId(after.publicKey) !== id);
  }
  await publishWarning(after.uid, id);
}

// The account's main chat key can be replaced without a device entry. That must show too.
async function mainChatKeyWritten(event) {
  const before = event.data?.before?.exists ? event.data.before.data() : null;
  const after = event.data?.after?.exists ? event.data.after.data() : null;
  const uid = after?.uid || before?.uid;
  if (isTicketAlias(uid, event.params?.username)) return;
  if (uid) await syncTicketAlias(uid, {onlyWithTicket: true});
  if (!after?.uid || before?.publicKey === after.publicKey) return;
  const id = chatKeyId(after.publicKey);
  if (id) await noteChatKey(after.uid, id, "", false);
}

// One entry per device: a sign-in with its chat key, or a chat key that belongs to no recorded sign-in.
async function readDevices(uid) {
  const [signIns, chatKeys] = await Promise.all([logins(uid).get(), keys(uid).get()]);
  const usable = new Map(chatKeys.docs.filter((row) => !row.get("mismatch")).map((row) => [row.id, row]));
  const linked = new Set(signIns.docs.map((row) => row.get("messageDeviceId")).filter((id) => usable.has(id)));
  return [
    ...signIns.docs.map((row) => ({
      id: publicId(uid, "login", row.id), row, kind: "login", loginId: row.id, keyId: row.get("messageDeviceId") || "",
    })),
    ...chatKeys.docs.filter((row) => !linked.has(row.id)).map((row) => ({
      id: publicId(uid, "key", row.id), row, kind: "key", loginId: "", keyId: row.id,
    })),
  ];
}

function time(value) {
  return Number.isFinite(value) ? value : millis(value) || null;
}

function selfAndTarget(devices, data) {
  const self = devices.find((device) => device.loginId && device.loginId === data?.deviceId);
  if (!self) throw new HttpsError("failed-precondition", "This device is not registered yet.");
  const target = devices.find((device) => device.id === data?.id);
  if (!target) throw new HttpsError("not-found", "That device is no longer on the account.");
  if (target === self) throw new HttpsError("failed-precondition", "Use another device for this.");
  return {self, target};
}

exports.accountDevices = onCall({enforceAppCheck: true}, async (request) => {
  const uid = await requireCurrentSession(request);
  await ensureBaseline(uid);
  await noteSignIn(request);
  const devices = await readDevices(uid);
  const self = devices.find((device) => device.loginId && device.loginId === request.data?.deviceId);
  const answered = self?.row.get("answered") || [];
  return {
    devices: devices.map((device) => ({
      id: device.id,
      kind: device.kind,
      platform: ["WEB", "APP", "ANDROID"].includes(device.row.get("platform"))
        ? (device.row.get("platform") === "WEB" ? "WEB" : "APP") : "",
      name: device.row.get("name") || "",
      firstSeenAt: time(device.row.get("firstSeenAt")),
      lastSeenAt: time(device.row.get("lastSeenAt")),
      thisDevice: device === self,
      warn: Boolean(self) && device !== self && isNew(device.row) && !answered.includes(device.id),
    })).sort((a, b) => Number(b.thisDevice) - Number(a.thisDevice) || (b.lastSeenAt || 0) - (a.lastSeenAt || 0)),
  };
});

// "Yes, this was me". A device that is itself new can only quiet its own screen, never the others.
exports.accountDeviceConfirm = onCall({enforceAppCheck: true}, async (request) => {
  const uid = await requireCurrentSession(request);
  const {self, target} = selfAndTarget(await readDevices(uid), request.data);
  if (isNew(self.row)) {
    await self.row.ref.update({answered: [...new Set([...(self.row.get("answered") || []), target.id])].slice(-50)});
    return {confirmed: true, everywhere: false};
  }
  await target.row.ref.update({status: "known"});
  if (target.kind === "login" && target.keyId) {
    const key = await keys(uid).doc(target.keyId).get();
    if (key.exists && !key.get("mismatch")) await key.ref.update({status: "known"});
  }
  await publishWarning(uid, target.keyId);
  await announceChange(uid);
  return {confirmed: true, everywhere: true};
});

// Raises the payload-free marker that every open app already listens to.
async function announceChange(uid) {
  const marker = db.collection("accountSync").doc(uid);
  await db.runTransaction(async (transaction) => {
    const revision = (await transaction.get(marker)).get("revision");
    transaction.set(marker, {
      revision: Number.isSafeInteger(revision) ? revision + 1 : 1, updatedAt: FieldValue.serverTimestamp(),
    });
  });
}

// Stops new chats and messages from being encrypted for this key. Keys it already opened stay known to that device.
async function deleteChatKey(uid, keyId, keepKeyId) {
  for (const row of await directoryRows(uid)) {
    const devices = row.ref.collection("devices");
    await devices.doc(keyId).delete();
    if (chatKeyId(row.get("publicKey")) !== keyId) continue;
    const left = (await devices.get()).docs.filter((device) => device.id !== keyId)
      .sort((a, b) => millis(b.get("updatedAt")) - millis(a.get("updatedAt")));
    const next = left.find((device) => device.id === keepKeyId) || left[0];
    if (next) await row.ref.update({publicKey: next.get("publicKey"), updatedAt: FieldValue.serverTimestamp()});
    else await row.ref.delete();
  }
  const chats = await db.collection("conversations").where("participantIds", "array-contains", uid).get();
  for (let index = 0; index < chats.docs.length; index += 20) {
    await Promise.all(chats.docs.slice(index, index + 20)
      .map((chat) => chat.ref.collection("deviceKeys").doc(`${uid}--${keyId}`).delete()));
  }
}

// Every other session ends, so only the asking device keeps its push registrations. The rest register again at sign-in.
async function deletePushRegistrations(uid, self) {
  const tokens = await db.collection("notificationTokens").doc(uid).collection("devices").get();
  await Promise.all(tokens.docs.filter((row) => row.id !== self.row.get("notificationDeviceId"))
    .map((row) => row.ref.delete()));
  const calls = adminClient.database.ref(`users/${uid}/fcmTokens`);
  const ids = Object.keys((await calls.get()).val() || {}).filter((id) => id !== self.row.get("callDeviceId"));
  if (ids.length) await calls.update(Object.fromEntries(ids.map((id) => [id, null])));
}

// Removes one device. Firebase can only end all sessions together, so the asking device signs in again right after.
exports.accountDeviceRemove = onCall({enforceAppCheck: true, timeoutSeconds: 120}, async (request) => {
  const uid = await requireCurrentSession(request);
  const passwordAt = request.auth.token?.auth_time * 1000;
  if (!(Date.now() - passwordAt <= RECENT_PASSWORD_MS)) {
    throw new HttpsError("failed-precondition", "Enter your password again.", {reason: "password-required"});
  }
  await noteSignIn(request);
  const {self, target} = selfAndTarget(await readDevices(uid), request.data);
  // Access ends first. If a later step fails the entry stays listed, and removing it again finishes the work.
  await endAccountSessions(uid, {organization: ORGANIZATION_ROLES.includes(request.auth.token?.role)});
  // Wakes the removed app while its push address still exists, so it closes the account now. Never blocks the removal.
  await invalidate([uid], "account", [uid]).catch(() => {});
  const keyId = target.keyId;
  if (keyId) await deleteChatKey(uid, keyId, self.row.get("messageDeviceId"));
  await deletePushRegistrations(uid, self);
  if (keyId) await keys(uid).doc(keyId).delete();
  await target.row.ref.delete();
  await announceChange(uid);
  return {removed: true};
});

exports.accountDeviceKeyWritten = onDocumentWritten(
  {document: "messageDirectory/{username}/devices/{deviceId}", retry: true}, chatKeyWritten);
exports.accountMainKeyWritten = onDocumentWritten(
  {document: "messageDirectory/{username}", retry: true}, mainChatKeyWritten);

// Older rows keep their original key so unfinished notices can still be recovered.
const noticeKeyFor = (uid, id, at) => ["new-device-signin", uid, id, ...(at ? [at] : [])].join(":");
Object.defineProperty(exports, "signInRecords", {value: {logins, sameSignIn, withSignIn, noticeKeyFor}});
exports._test = {chatKeyId, deviceDetails, recordLogin};
