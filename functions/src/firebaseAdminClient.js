// All cloud account roles: shares one Firebase Admin client across callable functions.
const {setGlobalOptions} = require("firebase-functions/v2");
const {initializeApp} = require("firebase-admin/app");
const {getAuth} = require("firebase-admin/auth");
const {getFirestore, FieldValue} = require("firebase-admin/firestore");
const {getMessaging} = require("firebase-admin/messaging");
const {getStorage} = require("firebase-admin/storage");

const app = initializeApp();
setGlobalOptions({region: "northamerica-northeast1", maxInstances: 10});

/** Uses the deployed project's own address, or the default one that the Android app also falls back to. */
function openDatabase() {
  const {getDatabase, getDatabaseWithUrl} = require("firebase-admin/database");
  if (app.options.databaseURL) return getDatabase(app);
  const project = app.options.projectId || process.env.GCLOUD_PROJECT;
  return getDatabaseWithUrl(`https://${project}-default-rtdb.firebaseio.com`, app);
}

module.exports = {
  auth: getAuth(),
  db: getFirestore(),
  bucket: getStorage().bucket(),
  messaging: getMessaging(),
  FieldValue,
  /** Realtime Database, opened on first use because only live location needs it. */
  get database() { return openDatabase(); },
};
