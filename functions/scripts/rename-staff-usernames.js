// Gives existing staff and admin accounts a username with the reserved organization prefix. It only reports what it
// would do unless --apply is given. See docs/STAFF-USERNAMES.md before running it.
const {getAuth} = require("firebase-admin/auth");
const {getFirestore} = require("firebase-admin/firestore");
const {getStorage} = require("firebase-admin/storage");
const {ORGANIZATION_PREFIX, PROTECTED_USERNAMES, normalizedUsername, organizationEmailKey} =
  require("../src/accountPolicy");
const {accounts: loadTestAccounts} = require("./load-test-account-fixtures");
const {initializeOliveAdminApp} = require("./firebase-admin-app");

const USAGE = "node scripts/rename-staff-usernames.js [--apply] [--retire-old-sign-in] [old_name=org_new_name ...]";
// Other scripts and the demo instructions find these by name.
const SKIPPED = new Set([...PROTECTED_USERNAMES, ...loadTestAccounts.map(account => account.username)]);

function readArguments(values) {
  const options = {apply: false, retire: false, names: new Map()};
  for (const value of values) {
    const pair = /^([a-z0-9_]{4,24})=([a-z0-9_]{8,24})$/.exec(value);
    if (value === "--apply") options.apply = true;
    else if (value === "--retire-old-sign-in") options.retire = true;
    else if (pair && pair[2].startsWith(ORGANIZATION_PREFIX)) options.names.set(pair[1], pair[2]);
    else throw new Error(`Unknown argument "${value}". Usage: ${USAGE}`);
  }
  return options;
}

const missing = code => error => {
  if (error.code === code) return null;
  throw error;
};

async function everyUser(auth) {
  const users = [];
  let token;
  do {
    const page = await auth.listUsers(1000, token);
    users.push(...page.users);
    token = page.pageToken;
  } while (token);
  return users;
}

async function nameInUse({auth, db}, name, users) {
  const rows = await Promise.all(["accountDirectory", "messageDirectory"]
    .map(collection => db.collection(collection).doc(name).get()));
  if (rows.some(row => row.exists)) return true;
  if (users.some(user => String(user.displayName || "").trim().toLowerCase() === name)) return true;
  const found = await Promise.all(["users", "safe", "staff", "admin"].map(domain =>
    auth.getUserByEmail(`${name}@${domain}.olive.invalid`).catch(missing("auth/user-not-found"))));
  return found.some(Boolean);
}

// Decides what to do with one directory row, without changing anything.
async function planAccount(services, row, options, users, taken) {
  const {auth, db} = services;
  const data = row.data();
  const current = row.id;
  const skip = reason => ({current, skip: reason});
  const user = await auth.getUser(data.uid).catch(missing("auth/user-not-found"));
  if (!user) return skip("there is no sign-in account for this directory entry");
  const domain = `${data.role.toLowerCase()}.olive.invalid`;
  const address = String(data.loginAlias || user.email || "").toLowerCase();
  const renamed = current.startsWith(ORGANIZATION_PREFIX);
  const previous = renamed ? data.renamedFrom || "" : current;
  const usesOldName = Boolean(previous) && address === `${previous}@${domain}`;
  const unfinished = renamed && Boolean(previous) && data.renameComplete !== true;
  if (renamed && !unfinished && !(options.retire && usesOldName)) return skip("already uses the prefix");
  if (!renamed && SKIPPED.has(current)) return skip("demo or load-test account, keeps its name");
  if ((await db.collection("accountDeletions").doc(data.uid).get()).exists) {
    return skip("waiting to be deleted; restore it or let it be erased first");
  }
  const rows = (await db.collection("accountDirectory").where("uid", "==", data.uid).get()).docs;
  if (rows.length !== 1) return skip("has more than one directory entry, fix that by hand first");

  let next = current;
  if (!renamed) {
    next = options.names.get(current) || `${ORGANIZATION_PREFIX}${current}`;
    try {
      next = normalizedUsername(next);
    } catch {
      return skip(`"${next}" is too long; pass ${current}=${ORGANIZATION_PREFIX}shorter_name`);
    }
    if (taken.has(next) || await nameInUse(services, next, users)) {
      return skip(`"${next}" is already in use; pass ${current}=${ORGANIZATION_PREFIX}another_name`);
    }
    taken.add(next);
  }
  const retire = options.retire && usesOldName;
  return {current, previous, next, renamed, retire, usesOldName, uid: data.uid, role: data.role, data,
    address: retire ? `${next}@${domain}` : address || `${previous}@${domain}`};
}

// Says exactly what the person has to type afterwards.
function signInReport({previous, next, retire, usesOldName}) {
  if (usesOldName && !retire) return `can sign in with "${next}" or, as before, with "${previous}". Same password.`;
  if (retire) return `"${previous}" STOPS working. Tell them to sign in with "${next}". Same password.`;
  return `"${previous}" no longer works. Tell them to sign in with "${next}" or their sign-in email. Same password.`;
}

async function writeInBatches(db, references, change) {
  for (let start = 0; start < references.length; start += 400) {
    const batch = db.batch();
    references.slice(start, start + 400).forEach(reference => batch.update(reference, change));
    await batch.commit();
  }
}

// Every step can be repeated, so running the script again finishes an account that stopped half way.
async function renameAccount({auth, db, bucket}, plan) {
  const {previous, next, uid, role, data, address} = plan;
  const directory = db.collection("accountDirectory");
  const row = directory.doc(next);
  if (!plan.renamed) {
    const batch = db.batch();
    batch.create(row, {...data, username: next, loginAlias: address, renamedFrom: previous, renameComplete: false});
    // Keeps the old name reserved, and has no account or role, so nothing treats it as one.
    batch.set(directory.doc(previous), {retiredUsername: previous, retiredAt: new Date()});
    await batch.commit();
  } else {
    await row.update({loginAlias: address, renameComplete: false});
  }

  // The old chat key entry stays, so that removing it does not disturb the account's list of devices.
  const oldKeys = db.collection("messageDirectory").doc(previous);
  const newKeys = db.collection("messageDirectory").doc(next);
  const published = await oldKeys.get();
  if (!plan.renamed || !(await newKeys.get()).exists) {
    if (published.exists && published.data().uid === uid) {
      await newKeys.set({...published.data(), username: next});
      for (const device of (await oldKeys.collection("devices").get()).docs) {
        await newKeys.collection("devices").doc(device.id).set(device.data());
      }
    }
  }

  const file = bucket.file(`accounts/${uid}/profile.json`);
  const [exists] = await file.exists();
  if (exists) {
    const [contents] = await file.download();
    const [metadata] = await file.getMetadata();
    await file.save(JSON.stringify({...JSON.parse(contents.toString("utf8")), username: next}, null, 2), {
      resumable: false, contentType: "application/json", metadata: {metadata: metadata.metadata || {}},
    });
  }
  const legacy = db.collection("users").doc(uid);
  if ((await legacy.get()).data()?.username === previous) await legacy.update({username: next});

  const aliases = (await db.collection("organizationLoginAliases").where("uid", "==", uid).get()).docs;
  await writeInBatches(db, aliases.map(alias => alias.ref), {username: next, authEmail: address});
  // The contact email may have no lookup yet, for example on an older account.
  const contact = String(data.contactEmail || "").trim().toLowerCase();
  if (!aliases.length && contact && !contact.endsWith(".olive.invalid")) {
    const lookup = db.collection("organizationLoginAliases").doc(organizationEmailKey(contact));
    if (!(await lookup.get()).exists) await lookup.set({uid, username: next, role, authEmail: address, updatedAt: new Date()});
  }

  const chats = (await db.collection("conversations").where("participantIds", "array-contains", uid).get()).docs;
  await writeInBatches(db, chats.filter(chat => chat.data().participantUsernames?.[uid] === previous)
    .map(chat => chat.ref), {[`participantUsernames.${uid}`]: next});

  await auth.updateUser(uid, {displayName: next, email: address, emailVerified: true});
  // Open apps still hold the old name, so they must sign in again.
  await auth.revokeRefreshTokens(uid);
  await row.update({renameComplete: true});
}

async function run(services, options, log = console.log) {
  const users = await everyUser(services.auth);
  const directory = services.db.collection("accountDirectory");
  const rows = (await Promise.all(["STAFF", "ADMIN"].map(role => directory.where("role", "==", role).get())))
    .flatMap(snapshot => snapshot.docs);
  const taken = new Set();
  let failed = 0;
  let changes = 0;
  for (const row of rows) {
    try {
      const plan = await planAccount(services, row, options, users, taken);
      if (plan.skip) {
        log(`SKIP ${plan.current}: ${plan.skip}.`);
        continue;
      }
      if (options.apply) await renameAccount(services, plan);
      changes += 1;
      log(`${options.apply ? "DONE" : "WOULD CHANGE"} ${plan.previous} -> ${plan.next}: ${signInReport(plan)}`);
    } catch (error) {
      failed += 1;
      log(`FAILED ${row.id}: ${error.message}. Fix the cause and run the same command again.`);
    }
  }
  log(`${changes} account(s) ${options.apply ? "changed" : "to change"}, ${failed} failed.`);
  if (!options.apply) log("Nothing was changed. Add --apply to make these changes.");
  return failed;
}

async function main() {
  const options = readArguments(process.argv.slice(2));
  const projectId = String(process.env.OLIVE_RENAME_PROJECT_ID || "").trim();
  if (!projectId || String(process.env.OLIVE_RENAME_CONFIRM_PROJECT || "").trim() !== projectId) {
    throw new Error("Set OLIVE_RENAME_PROJECT_ID and OLIVE_RENAME_CONFIRM_PROJECT to the same project ID.");
  }
  const storageBucket = String(process.env.OLIVE_RENAME_STORAGE_BUCKET || `${projectId}.firebasestorage.app`).trim();
  const app = initializeOliveAdminApp({projectId, storageBucket}, "staff-username-rename");
  const services = {auth: getAuth(app), db: getFirestore(app), bucket: getStorage(app).bucket()};
  console.log(`Project ${projectId}${options.apply ? "" : " (dry run)"}`);
  if (await run(services, options)) process.exitCode = 1;
}

if (require.main === module) {
  main().catch(error => {
    console.error(error.message);
    process.exitCode = 1;
  });
}

module.exports = {readArguments, run};
