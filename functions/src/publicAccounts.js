// Users and safe contacts: creates accounts with usernames unique across all roles.
const {onCall, HttpsError} = require("firebase-functions/v2/https");
const {auth, db, FieldValue} = require("./firebaseAdminClient");
const {text, normalizedUsername, normalizedRole, validPassword, signInEmail, roleFromUser, profileComplete} = require("./accountPolicy");
const {usernameExistsGlobally, readProfile, removeStoredTrigger} = require("./accountStorage");

exports.createPublicAccount = onCall(async (request) => {
  const input = request.data || {};
  const username = normalizedUsername(input.username);
  const role = normalizedRole(input.role);
  const password = String(input.password || "");
  if (role !== "USER" && role !== "SAFE_CONTACT") {
    throw new HttpsError("permission-denied", "Staff and Admin accounts must be created by an administrator.");
  }
  if (!validPassword(password, username)) {
    throw new HttpsError("invalid-argument", "Password must meet the account security rules.");
  }
  if (await usernameExistsGlobally(username)) {
    throw new HttpsError("already-exists", "That username is already in use.");
  }

  const directory = db.collection("accountDirectory").doc(username);
  let created;
  try {
    created = await auth.createUser({
      email: signInEmail(username, role),
      password,
      displayName: username,
      emailVerified: true,
    });
    await auth.setCustomUserClaims(created.uid, {role});
    await directory.create({
      uid: created.uid,
      username,
      role,
      createdAt: FieldValue.serverTimestamp(),
    });
    // The Android app can sign in with the email alias and password it just
    // supplied. This avoids requiring the function runtime to sign a second,
    // short-lived custom token after the account has already been created.
    return {uid: created.uid, username};
  } catch (error) {
    if (created?.uid) await auth.deleteUser(created.uid).catch(() => {});
    const directoryOwner = await directory.get().catch(() => null);
    if (directoryOwner?.data()?.uid === created?.uid) await directory.delete().catch(() => {});
    if (error.code === "auth/email-already-exists" || error.code === 6 || error.code === "already-exists") {
      throw new HttpsError("already-exists", "That username is already in use.");
    }
    throw error;
  }
});


// Copies the caller's own saved profile details into their admin directory row after onboarding or an edit.
exports.syncAccountSummary = onCall(async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in first.");
  const user = await auth.getUser(request.auth.uid);
  const role = roleFromUser(user);
  const username = text(user.displayName, 24).toLowerCase();
  if ((role !== "USER" && role !== "SAFE_CONTACT") || !username) return {updated: false};
  const directory = db.collection("accountDirectory").doc(username);
  const cleaned = removeStoredTrigger(user.uid).catch(() => {});
  const [row, profile] = await Promise.all([directory.get(), readProfile(user.uid)]);
  // A failed clean-up is tried again at the next call, and never stops the summary.
  await cleaned;
  if (!profile || row.data()?.uid !== user.uid) return {updated: false};
  await directory.set({
    fullName: text(profile.fullName, 120),
    contactEmail: text(profile.email, 254),
    phone: text(profile.phone, 40),
    profileComplete: profileComplete(role, profile),
  }, {merge: true});
  return {updated: true};
});
