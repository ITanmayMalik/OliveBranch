// The username of an account, from records only the server writes. A profile file is edited by its owner, so the name
// in it is never shown to anyone else.
const {auth, db} = require("./firebaseAdminClient");

const SIGN_IN_ADDRESS = /^([a-z0-9_]{4,24})@(users|safe|staff|admin)\.olive\.invalid$/;

async function accountUsername(uid) {
  const rows = (await db.collection("accountDirectory").where("uid", "==", uid).get()).docs;
  if (rows.length === 1) return rows[0].id;
  // No row, or more than one: the sign-in address says which name is in use. A failed lookup gives no name.
  const user = await auth.getUser(uid).catch(() => null);
  const signIn = SIGN_IN_ADDRESS.exec(String(user?.email || "").toLowerCase())?.[1] || "";
  return rows.find(entry => entry.id === signIn)?.id || signIn || rows[0]?.id || "";
}

// For places that must go on without a name, such as emergencies, when the lookup fails.
const usernameOrBlank = uid => accountUsername(uid).catch(() => "");

module.exports = {accountUsername, usernameOrBlank};
