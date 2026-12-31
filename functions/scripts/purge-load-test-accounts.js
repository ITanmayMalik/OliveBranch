// Deletes the 360 load-test accounts and their data directly with the Admin SDK.
// Needs no admin password and no deployed function. Dry run unless --apply is given:
//   node scripts/purge-load-test-accounts.js PROJECT_ID [--apply]
const {getApps, initializeApp} = require("firebase-admin/app");
const {getAuth} = require("firebase-admin/auth");
const {getFirestore, FieldValue} = require("firebase-admin/firestore");
const {getStorage} = require("firebase-admin/storage");
const {getDatabase} = require("firebase-admin/database");
const {signInEmail} = require("../src/accountPolicy");
const {accounts} = require("./load-test-account-fixtures");

const [projectId, flag] = process.argv.slice(2);
if (!projectId || (flag && flag !== "--apply")) {
  console.error("Usage: node scripts/purge-load-test-accounts.js PROJECT_ID [--apply]");
  process.exit(1);
}
const apply = flag === "--apply";
const app = getApps()[0] || initializeApp({
  projectId,
  storageBucket: `${projectId}.firebasestorage.app`,
  databaseURL: `https://${projectId}-default-rtdb.firebaseio.com`,
});
const auth = getAuth(app);
const db = getFirestore(app);

async function inGroups(items, size, work) {
  for (let index = 0; index < items.length; index += size) {
    await Promise.all(items.slice(index, index + size).map(work));
  }
}

async function findAccounts() {
  const found = [];
  await inGroups(accounts, 20, async account => {
    try {
      const user = await auth.getUserByEmail(signInEmail(account.username, account.role, account.email));
      found.push({...account, uid: user.uid, lastSignIn: user.metadata.lastSignInTime || ""});
    } catch (error) {
      if (error.code !== "auth/user-not-found") throw error;
    }
  });
  return found.sort((a, b) => a.username.localeCompare(b.username));
}

// Chats and assignments that involve someone who is not a test account. These are never deleted.
async function realPeople(found, testIds) {
  const touched = new Set();
  await inGroups(found, 20, async ({uid}) => {
    const chats = await db.collection("conversations").where("participantIds", "array-contains", uid).get();
    chats.docs.filter(chat => chat.get("participantIds").some(id => !testIds.has(id)))
        .forEach(chat => touched.add(chat.ref.path));
  });
  await inGroups(found.filter(account => account.role === "STAFF"), 5, async ({uid}) => {
    for (const name of ["safetyPlans", "supportRequests"]) {
      const rows = await db.collection(name).where("staffUid", "==", uid).get();
      rows.docs.filter(row => !testIds.has(row.get("ownerUid"))).forEach(row => touched.add(row.ref.path));
    }
  });
  return [...touched].sort();
}

async function purge({uid, username}, testIds) {
  const chats = await db.collection("conversations").where("participantIds", "array-contains", uid).get();
  for (const chat of chats.docs) {
    if (chat.get("participantIds").every(id => testIds.has(id))) {
      await db.recursiveDelete(chat.ref);
    } else {
      await chat.ref.update({participantIds: FieldValue.arrayRemove(uid),
        ...(chat.get("staffUid") === uid ? {staffUid: ""} : {})});
    }
  }
  for (const name of ["safetyPlans", "supportRequests"]) {
    const assigned = await db.collection(name).where("staffUid", "==", uid).get();
    for (const row of assigned.docs.filter(doc => !testIds.has(doc.get("ownerUid")))) {
      await row.ref.update({staffUid: "", staffName: ""});
    }
  }
  for (const [name, field] of [["friendships", "participantIds"], ["supportRequests", "ownerUid"],
    ["privateEntries", "ownerUid"], ["accountDirectory", "uid"], ["organizationLoginAliases", "uid"]]) {
    const operator = field === "participantIds" ? "array-contains" : "==";
    const rows = await db.collection(name).where(field, operator, uid).get();
    for (const row of rows.docs) await db.recursiveDelete(row.ref);
  }
  for (const path of [`safetyPlans/${uid}`, `supportRequests/${uid}`, `accountKeysets/${uid}`,
    `accountKeyDirectories/${uid}`, `friendLists/${uid}`, `safetyStaff/${uid}`, `users/${uid}`,
    `messageDirectory/${username}`]) {
    await db.recursiveDelete(db.doc(path));
  }
  await getStorage(app).bucket().deleteFiles({prefix: `accounts/${uid}/`});
  await Promise.all(["adminLiveLocations", "liveLocations", "liveLocationTrails", "staffLocationConsent", "users"]
      .map(node => getDatabase(app).ref(`${node}/${uid}`).remove()));
  // Last, so that a run that stops part way can find this account again.
  await auth.deleteUser(uid);
}

(async () => {
  const found = await findAccounts();
  const testIds = new Set(found.map(account => account.uid));
  console.log(`Project ${projectId}: ${found.length} load-test accounts exist.`);
  const signedIn = found.filter(account => account.lastSignIn);
  console.log(`Ever signed in: ${signedIn.length}`);
  signedIn.forEach(account => console.log(`  ${account.username}  last sign-in ${account.lastSignIn}`));
  const real = await realPeople(found, testIds);
  console.log(`Records that also involve a non-test account: ${real.length}`);
  real.forEach(path => console.log(`  ${path}`));
  if (!apply) {
    console.log("Dry run: nothing changed. Add --apply to disable and delete these accounts.");
    return;
  }
  // Shut every account first, so none can be used while the data is being removed.
  await inGroups(found, 10, async ({uid}) => {
    await auth.updateUser(uid, {disabled: true});
    await auth.revokeRefreshTokens(uid);
  });
  console.log(`Disabled ${found.length} accounts.`);
  let done = 0;
  await inGroups(found, 5, async account => {
    await purge(account, testIds);
    console.log(`Deleted ${account.username} (${++done}/${found.length})`);
  });
  console.log("Finished.");
  process.exit(0);
})().catch(error => {
  console.error(error);
  process.exit(1);
});
