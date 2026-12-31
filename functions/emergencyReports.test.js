const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const id = "11111111-1111-4111-8111-111111111111";
const jobId = "22222222-2222-4222-8222-222222222222";
function fixture() {
  const records = new Map();
  const deliveries = [];
  const failures = new Map();
  const positions = new Map();
  const marks = new Map();
  let caller = {uid: "owner", role: "USER", name: "Test user"};
  const users = new Map([
    ["admin", {uid: "admin", customClaims: {role: "ADMIN"}}],
    ["staff", {uid: "staff", customClaims: {role: "STAFF"}}],
    ["disabled", {uid: "disabled", disabled: true, customClaims: {role: "ADMIN"}}],
  ]);
  const snapshot = reference => ({
    id: reference.id, exists: records.has(reference.path), data: () => records.get(reference.path),
    get: field => records.get(reference.path)?.[field],
  });
  const collection = prefix => ({
    doc: (key = `auto-${records.size}`) => ({
      id: key, path: `${prefix}/${key}`,
      get: async () => snapshot({id: key, path: `${prefix}/${key}`}),
      set: async value => { records.set(`${prefix}/${key}`, value); },
      collection: name => collection(`${prefix}/${key}/${name}`),
    }),
    get: async () => ({docs: [...records.keys()].filter(key => key.startsWith(`${prefix}/`))
      .map(key => snapshot({id: key.split("/").at(-1), path: key}))}),
    where: (field, _, value) => ({
      limit: () => ({get: async () => ({docs: []})}),
      get: async () => ({docs: [...records.keys()]
        .filter(key => key.startsWith(`${prefix}/`) && records.get(key)[field] === value)
        .map(key => snapshot({id: key.split("/").at(-1), path: key}))}),
    }),
  });
  const db = {collection, runTransaction: async action => {
    const writes = [];
    const result = await action({
      get: async reference => snapshot(reference),
      create: (ref, value) => writes.push(() => records.set(ref.path, value)),
      set: (ref, value) => writes.push(() => records.set(ref.path, value)),
      update: (ref, value) => writes.push(() => records.set(ref.path, {...records.get(ref.path), ...value})),
    });
    writes.forEach(write => write());
    return result;
  }};
  class HttpsError extends Error { constructor(code, message) { super(message); this.code = code; } }
  const imports = {
    "firebase-functions/v2/https": {onCall: (_, handler) => handler, HttpsError},
    "firebase-functions/v2/firestore": {onDocumentCreated: (_, handler) => handler, onDocumentWritten: (_, handler) => handler},
    "firebase-functions/v2/scheduler": {onSchedule: (_, handler) => handler},
    "./emailService": {EMAIL_SECRETS: [], buildEmail: mail => mail, resolveEmailRecipient: async () => null},
    "./safetyPlanAccess": {safetyCaller: async () => caller},
    "./encryptionSettings": {encryptionSettings: async () => ({sosPlanCopy: false})},
    "./firebaseAdminClient": {
      db, FieldValue: {serverTimestamp: () => 100},
      database: {ref: root => ({child: uid => ({
        get: async () => ({exists: () => marks.has(`${root}/${uid}`)}),
        set: async value => { if (value === null) marks.delete(`${root}/${uid}`); else marks.set(`${root}/${uid}`, value); },
        transaction: async change => {
        const path = `${root}/${uid}`;
        change(null);
        const next = change(positions.get(path) ?? null);
        if (next === null) positions.delete(path);
        else if (next !== undefined) positions.set(path, next);
      }})})},
      auth: {getUser: async uid => users.get(uid), listUsers: async () => ({users: [...users.values()]})},
      messaging: {sendEachForMulticast: async message => {
        deliveries.push(message);
        return {responses: message.tokens.map(token => {
          const code = failures.get(token);
          if (code === "throw") throw new Error("FCM unavailable");
          return code ? {success: false, error: {code}} : {success: true};
        })};
      }},
    },
  };
  function load(name) {
    const api = {};
    require("node:vm").compileFunction(
      fs.readFileSync(path.join(__dirname, `src/${name}.js`), "utf8"),
      ["require", "exports"], {filename: path.join(__dirname, `src/${name}.js`)},
    )(
      name => { assert.ok(imports[name], name); return imports[name]; }, api,
    );
    return api;
  }
  imports["./accountUsername"] = {usernameOrBlank: async uid => String(users.get(uid)?.displayName || "")};
  imports["./emergencyResponse"] = load("emergencyResponse");
  imports["./staffLocation"] = load("staffLocation");
  const api = load("emergencyReports");
  return {api, records, deliveries, failures, positions, marks, users, setCaller: value => { caller = value; }};
}

test("emergency start is owner-idempotent and rejects other users and organization callers", async () => {
  const f = fixture();
  await f.api.emergencyStart({data: {id}});
  await f.api.emergencyStart({data: {id}});
  assert.deepEqual([...f.records.keys()], [`emergencyReports/${id}`, `emergencyResponses/${id}`]);
  assert.equal(f.records.get(`emergencyReports/${id}`).ownerUid, "owner");
  for (const caller of [{uid: "other", role: "USER"}, {uid: "staff", role: "STAFF"}]) {
    f.setCaller(caller);
    await assert.rejects(f.api.emergencyStart({data: {id}}), {code: "permission-denied"});
  }
  await assert.rejects(f.api.emergencyStart({data: {id: "../bad"}}));
});

for (const uploadFirst of [false, true]) test(`report links securely when upload finishes ${uploadFirst ? "before" : "after"} association`, async () => {
  const f = fixture();
  await f.api.emergencyStart({data: {id}});
  f.records.set("files/pdf", {owner_id: "owner"});
  if (uploadFirst) f.records.set(`mediaUploads/${jobId}`, {ownerUid: "owner", mediaId: "pdf", status: "complete"});
  await f.api.emergencyAttachUpload({data: {id, jobId}});
  if (!uploadFirst) {
    assert.equal(f.records.get(`emergencyReports/${id}`).mediaId, "");
    f.records.set(`mediaUploads/${jobId}`, {ownerUid: "owner", mediaId: "pdf", status: "complete"});
  }
  await f.api.emergencyUploadCompleted({params: {jobId}});
  await f.api.emergencyUploadLinked({params: {jobId}});
  assert.equal(f.records.get(`emergencyReports/${id}`).mediaId, "pdf");
  assert.equal(f.records.get("files/pdf").emergency_id, id);
});

test("an upload belonging to another account cannot be linked or reassigned", async () => {
  const f = fixture();
  await f.api.emergencyStart({data: {id}});
  f.setCaller({uid: "other", role: "USER"});
  await assert.rejects(f.api.emergencyAttachUpload({data: {id, jobId}}), {code: "permission-denied"});
  f.records.set(`emergencyUploads/${jobId}`, {emergencyId: id, ownerUid: "owner"});
  f.records.set(`mediaUploads/${jobId}`, {ownerUid: "other", mediaId: "pdf", status: "complete"});
  await assert.rejects(f.api.emergencyUploadCompleted({params: {jobId}}), /owner mismatch/);
});

test("only current enabled admins receive independent access to the exact emergency PDF", async () => {
  const f = fixture();
  f.records.set(`emergencyReports/${id}`, {ownerUid: "owner", mediaId: "pdf"});
  const file = {owner_id: "owner", emergency_id: id};
  assert.equal(await f.api.canReadEmergencyMedia(file, "admin", "pdf"), true);
  for (const uid of ["staff", "disabled"]) assert.equal(await f.api.canReadEmergencyMedia(file, uid, "pdf"), false);
  assert.equal(await f.api.canReadEmergencyMedia(file, "admin", "other-file"), false);
  assert.equal(await f.api.canReadEmergencyMedia({...file, owner_id: "other"}, "admin", "pdf"), false);
  f.users.get("admin").customClaims.role = "USER";
  assert.equal(await f.api.canReadEmergencyMedia(file, "admin", "pdf"), false);
});

test("all enabled admins receive private FCM alerts; staff and disabled admins do not", async () => {
  const f = fixture();
  f.users.set("admin2", {uid: "admin2", customClaims: {role: "ADMIN"}});
  for (const uid of f.users.keys()) f.records.set(`notificationTokens/${uid}/devices/phone`, {token: `token-${uid}`});
  f.records.set(`emergencyReports/${id}`, {ownerUid: "owner"});
  await f.api.notifyEmergency({params: {id}});
  assert.deepEqual(f.deliveries.map(message => message.data.recipientId).sort(), ["admin", "admin2"]);
  for (const message of f.deliveries) {
    assert.deepEqual(Object.keys(message.data).sort(), ["emergencyId", "recipientId", "type"]);
    assert.equal(message.android.priority, "high");
  }
});

function pushFixture(admins) {
  const f = fixture();
  f.users.delete("admin");
  f.records.set(`emergencyReports/${id}`, {ownerUid: "owner"});
  for (const uid of admins) {
    f.users.set(uid, {uid, customClaims: {role: "ADMIN"}});
    f.records.set(`notificationTokens/${uid}/devices/phone`, {token: `token-${uid}`});
  }
  return f;
}
const reached = f => f.deliveries.map(message => message.data.recipientId).sort();

for (const failure of ["messaging/internal-error", "messaging/invalid-argument", "throw"]) {
  test(`a failing admin phone (${failure}) never blocks other admins and only it is retried`, async () => {
    const f = pushFixture(["a1", "a2", "a3"]);
    f.failures.set("token-a1", failure);
    await assert.rejects(f.api.notifyEmergency({params: {id}}), /needs retry/);
    assert.deepEqual(reached(f), ["a1", "a2", "a3"]);
    assert.equal(JSON.stringify([...f.records.get(`emergencyPushes/${id}`).delivered]).includes("token-"), false);

    f.deliveries.length = 0;
    await assert.rejects(f.api.notifyEmergency({params: {id}}), /needs retry/);
    assert.deepEqual(reached(f), ["a1"]);

    f.deliveries.length = 0;
    f.failures.clear();
    await f.api.notifyEmergency({params: {id}});
    assert.deepEqual(reached(f), ["a1"]);
  });
}

test("one failing phone does not stop the same admin's other phone, which is not alerted twice", async () => {
  const f = pushFixture(["a1"]);
  f.records.set("notificationTokens/a1/devices/tablet", {token: "token-tablet"});
  f.failures.set("token-a1", "messaging/internal-error");
  await assert.rejects(f.api.notifyEmergency({params: {id}}), /needs retry/);
  f.deliveries.length = 0;
  f.failures.clear();
  await f.api.notifyEmergency({params: {id}});
  assert.deepEqual(f.deliveries.map(message => [...message.tokens]), [["token-a1"]]);
});

test("phones that no longer exist are not retried", async () => {
  const f = pushFixture(["a1", "a2"]);
  f.failures.set("token-a1", "messaging/registration-token-not-registered");
  await f.api.notifyEmergency({params: {id}});
  assert.deepEqual(reached(f), ["a1", "a2"]);
  assert.equal(f.records.has(`emergencyPushes/${id}`), false);
});

test("a late retry is silent once the emergency is resolved", async () => {
  const f = pushFixture(["a1"]);
  f.records.set(`emergencyReports/${id}`, {ownerUid: "owner", resolvedAt: 100});
  await f.api.notifyEmergency({params: {id}});
  assert.equal(f.deliveries.length, 0);
});

test("only admins can resolve an emergency; retries retain the first resolver and report", async () => {
  const f = fixture();
  await f.api.emergencyStart({data: {id}});
  for (const role of ["USER", "SAFE_CONTACT", "STAFF"]) {
    f.setCaller({uid: "other", role});
    await assert.rejects(f.api.emergencyResolve({data: {id}}), {code: "permission-denied"});
  }
  f.setCaller({uid: "admin", role: "ADMIN"});
  await assert.rejects(f.api.emergencyResolve({data: {id: "invalid"}}), {code: "invalid-argument"});
  await assert.rejects(f.api.emergencyResolve({data: {id: jobId}}), {code: "not-found"});
  await f.api.emergencyResolve({data: {id}});
  f.setCaller({uid: "admin2", role: "ADMIN"});
  await f.api.emergencyResolve({data: {id}});
  assert.equal(f.records.get(`emergencyReports/${id}`).resolvedBy, "admin");
  assert.equal(f.records.get(`emergencyReports/${id}`).resolvedAt, 100);
  // A PDF completing later must not reactivate a resolved request.
  f.records.set(`emergencyUploads/${jobId}`, {ownerUid: "owner", emergencyId: id});
  f.records.set(`mediaUploads/${jobId}`, {ownerUid: "owner", status: "complete", mediaId: "pdf"});
  f.records.set("files/pdf", {owner_id: "owner"});
  await f.api.emergencyUploadCompleted({params: {jobId}});
  const report = f.records.get(`emergencyReports/${id}`);
  assert.equal(report.resolvedBy, "admin");
  assert.equal(report.resolvedAt, 100);
  assert.equal(report.mediaId, "pdf");
  f.setCaller({uid: "staff", role: "STAFF"});
  await assert.rejects(f.api.emergencyReopen({data: {id}}), {code: "permission-denied"});
  f.setCaller({uid: "admin2", role: "ADMIN"});
  await f.api.emergencyReopen({data: {id}});
  await f.api.emergencyReopen({data: {id}});
  assert.equal(f.records.get(`emergencyResponses/${id}`).round, 2);
  assert.equal(f.records.get(`emergencyReports/${id}`).resolvedAt, null);
  assert.equal(f.records.get(`emergencyReports/${id}`).reopenedBy, "admin2");
  assert.equal(f.records.get(`emergencyReports/${id}`).mediaId, "pdf");
});

test("emergency start returns public encryption keys for active admins only", async () => {
  const f = fixture();
  f.users.set("admin", {uid: "admin", displayName: "olive_admin", customClaims: {role: "ADMIN"}});
  f.users.set("admin_device_only", {uid: "admin_device_only", email: "dev_admin@yourolivebranch.ca", customClaims: {role: "ADMIN"}});
  f.users.set("admin_no_keys", {uid: "admin_no_keys", displayName: "empty_admin", customClaims: {role: "ADMIN"}});
  f.users.set("disabled", {uid: "disabled", disabled: true, displayName: "disabled_admin", customClaims: {role: "ADMIN"}});
  f.users.set("staff", {uid: "staff", displayName: "olive_staff", customClaims: {role: "STAFF"}});

  f.records.set("accountKeyDirectories/admin", {
    ownerUid: "admin",
    keyId: "123e4567-e89b-42d3-a456-426614174000",
    epoch: 2,
    algorithm: "RSA-OAEP-256",
    publicKey: "admin-keyset-pub",
  });
  f.records.set("messageDirectory/olive_admin", {uid: "admin", publicKey: "admin-primary-pub"});
  f.records.set("messageDirectory/olive_admin/devices/dev1", {
    uid: "admin",
    deviceId: "dev1",
    publicKey: "admin-dev1-pub",
    mgf1Digest: "SHA-256",
  });
  f.records.set("messageDirectory/dev_admin", {uid: "admin_device_only", publicKey: "dev-only-pub"});
  f.records.set("accountKeyDirectories/disabled", {
    ownerUid: "disabled",
    keyId: "223e4567-e89b-42d3-a456-426614174000",
    epoch: 1,
    algorithm: "RSA-OAEP-256",
    publicKey: "disabled-keyset-pub",
  });
  f.records.set("accountKeyDirectories/staff", {
    ownerUid: "staff",
    keyId: "323e4567-e89b-42d3-a456-426614174000",
    epoch: 1,
    algorithm: "RSA-OAEP-256",
    publicKey: "staff-keyset-pub",
  });

  const started = await f.api.emergencyStart({data: {id}});
  assert.equal(started.id, id);
  assert.equal(started.adminCount, 3);
  assert.deepEqual(started.recipients, [
    {
      uid: "admin",
      accountKeyset: {
        keyId: "123e4567-e89b-42d3-a456-426614174000",
        epoch: 2,
        algorithm: "RSA-OAEP-256",
        publicKey: "admin-keyset-pub",
      },
      publicKey: "admin-primary-pub",
      devices: [{deviceId: "dev1", publicKey: "admin-dev1-pub", mgf1Digest: "SHA-256"}],
    },
    {
      uid: "admin_device_only",
      accountKeyset: null,
      publicKey: "dev-only-pub",
      devices: [],
    },
  ]);
});

test("emergency start reports when there is no enabled admin", async () => {
  const f = fixture();
  f.users.delete("admin");
  const started = await f.api.emergencyStart({data: {id}});
  assert.equal(started.adminCount, 0);
  assert.equal(f.records.has(`emergencyReports/${id}`), true);
});

test("every enabled admin is counted, beyond the 24 who can open the report", async () => {
  const f = fixture();
  f.users.delete("admin");
  for (let index = 0; index < 30; index++) {
    const uid = `admin${index}`;
    f.users.set(uid, {uid, displayName: uid, customClaims: {role: "ADMIN"}});
    f.records.set(`messageDirectory/${uid}`, {uid, publicKey: `key-${uid}`});
  }
  const started = await f.api.emergencyStart({data: {id}});
  assert.equal(started.adminCount, 30);
  assert.equal(started.recipients.length, 24);
});

test("a saved alert is still confirmed when the admin lookup fails, without a claim about admins", async () => {
  const f = fixture();
  f.users.set("broken", null);
  const started = await f.api.emergencyStart({data: {id}});
  assert.equal(started.id, id);
  assert.equal(started.adminCount, undefined);
  assert.equal(f.records.has(`emergencyReports/${id}`), true);
});

test("a repeated start of a resolved alert says it is closed instead of confirming it", async () => {
  const f = fixture();
  assert.equal((await f.api.emergencyStart({data: {id}})).closed, undefined);
  assert.equal((await f.api.emergencyStart({data: {id}})).closed, undefined);
  f.records.get(`emergencyReports/${id}`).resolvedAt = 100;
  const repeated = await f.api.emergencyStart({data: {id}});
  assert.equal(repeated.closed, true);
  assert.equal(repeated.adminCount, undefined);
});

test("resolving removes the last SOS position, but not one a phone may keep updating", async () => {
  const other = "33333333-3333-4333-8333-333333333333";
  const f = fixture();
  await f.api.emergencyStart({data: {id}});
  await f.api.emergencyStart({data: {id: other}});
  f.setCaller({uid: "admin", role: "ADMIN"});
  f.positions.set("adminLiveLocations/owner", {active: false});
  await f.api.emergencyResolve({data: {id}});
  assert.equal(f.positions.size, 1, "another emergency is still open");
  await f.api.emergencyResolve({data: {id: other}});
  assert.equal(f.positions.size, 0);

  await f.api.emergencyReopen({data: {id}});
  f.positions.set("adminLiveLocations/owner", {active: true});
  f.marks.set("staffLocationConsent/owner", {version: 1});
  await f.api.emergencyResolve({data: {id}});
  assert.equal(f.positions.size, 1);
});
