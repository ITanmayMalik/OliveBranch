// Staff and admins: finds the login address behind a username or contact email without telling a stranger whether the
// account exists. The address is given only to somebody who already knows the password. Everybody else gets the address
// that the app would have tried anyway, after the same waiting time.
const {createHash} = require("node:crypto");
const {isIPv6} = require("node:net");
const {HttpsError} = require("firebase-functions/v2/https");
const {defineString} = require("firebase-functions/params");
const {db} = require("./firebaseAdminClient");
const {text, normalizedExistingUsername, normalizedRole, organizationEmailKey, signInEmail} = require("./accountPolicy");
const {lockedOrganizationAlias} = require("./accountStorage");

/**
 * The project's web API key. It is not a secret, but it must be one that servers may use. The deploy is refused
 * without it (scripts/check-deploy-settings.js).
 */
const apiKey = defineString("ORG_SIGN_IN_API_KEY", {default: ""});
const LIMITS = {
  login: {span: 15 * 60_000, count: 10},
  address: {span: 15 * 60_000, count: 60},
};
const ATTEMPTS = "organizationLoginAttempts";
const CHECK_TIMEOUT = 5_000;
const runtime = {minimum: 2_000, fetch: (...args) => fetch(...args), wait: (ms) => new Promise((done) => setTimeout(done, ms))};
const hash = (value) => createHash("sha256").update(value).digest("hex");

// Google adds the real address last. Anything before it was sent by the caller and cannot be trusted.
function callerAddress(request) {
  const forwarded = String(request.rawRequest?.headers?.["x-forwarded-for"] || "").split(",").at(-1).trim();
  return network(forwarded || request.rawRequest?.ip || "unknown");
}

// One household or phone is given a whole IPv6 /64 and can change address inside it at will, so that is counted as one.
function network(address) {
  const plain = address.split("%")[0];
  if (!isIPv6(plain)) return address;
  // The URL parser writes every IPv6 address the same way, with at most one "::" for the zeros.
  const [head, tail] = new URL(`http://[${plain}]`).hostname.slice(1, -1).split("::").map((part) => part.split(":").filter(Boolean));
  const groups = tail ? [...head, ...Array(8 - head.length - tail.length).fill("0"), ...tail] : head;
  // An IPv4 caller written as IPv6 stays one address. Otherwise all of IPv4 would share one /64.
  if (groups.slice(0, 6).join(":") === "0:0:0:0:0:ffff") {
    return groups.slice(6).flatMap((group) => [parseInt(group, 16) >> 8, parseInt(group, 16) & 255]).join(".");
  }
  return `${groups.slice(0, 4).join(":")}::/64`;
}

// Counts known and unknown logins alike. A login is counted per address, so a stranger cannot lock somebody out.
async function countAttempt(identifier, role, address) {
  const counters = [
    [LIMITS.address, db.collection(ATTEMPTS).doc(hash(`address:${address}`))],
    [LIMITS.login, db.collection(ATTEMPTS).doc(hash(`login:${address}:${role}:${identifier}`))],
  ];
  const now = Date.now();
  const allowed = await db.runTransaction(async (transaction) => {
    const saved = [];
    for (const [, reference] of counters) saved.push((await transaction.get(reference)).data());
    const next = counters.map(([limit], index) => (saved[index]?.expiresAt > now ?
      {count: saved[index].count + 1, expiresAt: saved[index].expiresAt} : {count: 1, expiresAt: now + limit.span}));
    if (next.some(({count}, index) => count > counters[index][0].count)) return false;
    counters.forEach(([, reference], index) => transaction.set(reference, next[index]));
    return true;
  });
  if (!allowed) throw new HttpsError("resource-exhausted", "Too many sign-in attempts. Try again in 15 minutes.");
}

async function findLoginAddress(identifier, role) {
  if (!identifier.includes("@")) {
    const value = (await db.collection("accountDirectory").doc(identifier).get()).data();
    return value?.role === role ? lockedOrganizationAlias(value.uid, identifier, role) : "";
  }
  const value = (await db.collection("organizationLoginAliases").doc(organizationEmailKey(identifier)).get()).data();
  return value?.role === role ? value.authEmail || "" : "";
}

// Asks Firebase Authentication itself, which also slows down repeated wrong passwords.
async function passwordMatches(email, password) {
  const emulator = process.env.FIREBASE_AUTH_EMULATOR_HOST;
  const key = apiKey.value() || (emulator ? "emulator" : "");
  if (!key) {
    console.error(JSON.stringify({event: "organization_sign_in_unconfigured", missing: "ORG_SIGN_IN_API_KEY"}));
    return false;
  }
  const host = emulator ? `http://${emulator}/identitytoolkit.googleapis.com` : "https://identitytoolkit.googleapis.com";
  const response = await runtime.fetch(`${host}/v1/accounts:signInWithPassword?key=${encodeURIComponent(key)}`, {
    method: "POST", headers: {"content-type": "application/json"},
    body: JSON.stringify({email, password, returnSecureToken: false}), signal: AbortSignal.timeout(CHECK_TIMEOUT),
  });
  // A wrong password answers 400. A key that is wrong or restricted answers 403, or says so.
  if (!response.ok) {
    const reason = String((await response.json?.().catch(() => null))?.error?.message || "");
    if (response.status === 403 || /api.?key/i.test(reason)) {
      console.error(JSON.stringify({event: "organization_sign_in_key_refused", status: response.status}));
    }
  }
  return response.ok;
}

async function resolveLogin(request) {
  const typed = text(request.data?.identifier || request.data?.email, 254).toLowerCase();
  const role = normalizedRole(request.data?.role);
  if (role !== "STAFF" && role !== "ADMIN") {
    throw new HttpsError("invalid-argument", "Choose a staff or admin account type.");
  }
  const isEmail = typed.includes("@");
  if (isEmail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(typed)) {
    throw new HttpsError("invalid-argument", "Enter a valid email address or username.");
  }
  const identifier = isEmail ? typed : normalizedExistingUsername(typed);
  const password = typeof request.data?.password === "string" ? request.data.password.slice(0, 256) : "";
  await countAttempt(identifier, role, callerAddress(request));
  const usual = isEmail ? identifier : signInEmail(identifier, role);
  const answered = runtime.wait(runtime.minimum);
  let authEmail = usual;
  try {
    const found = await findLoginAddress(identifier, role);
    // The same request goes out for an unknown login, so it takes as long and fails in the same way.
    if (password && await passwordMatches(found || usual, password) && found) authEmail = found;
  } catch (error) {
    // An error that only real accounts can cause would give them away.
    console.error(JSON.stringify({event: "organization_sign_in_failed", code: error?.code || error?.name || "unknown"}));
  }
  await answered;
  return {authEmail};
}

async function deleteOldAttempts() {
  const old = await db.collection(ATTEMPTS).where("expiresAt", "<=", Date.now()).limit(400).get();
  if (old.empty) return;
  const batch = db.batch();
  old.docs.forEach((row) => batch.delete(row.ref));
  await batch.commit();
}

module.exports = {resolveLogin, deleteOldAttempts, callerAddress, ATTEMPTS, runtime, LIMITS};
