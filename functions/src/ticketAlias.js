// Users and safe contacts who open a support ticket: replaces their username in it, so staff never receive it.
// The apps find a member's chat keys through the name in the ticket, so the replacement name needs a copy of those keys.
const {createHash} = require("node:crypto");
const {db, FieldValue} = require("./firebaseAdminClient");

const BATCH = 400;
const KEY_FIELDS = ["uid", "deviceId", "publicKey", "platform", "mgf1Digest", "unconfirmed"];

/** Always the same for one account. New usernames need a letter, so nobody can register one of these. */
function ticketAlias(ownerUid) {
  const digits = BigInt("0x" + createHash("sha256").update(`support-ticket:${ownerUid}`).digest("hex"));
  return (digits % 10n ** 24n).toString().padStart(24, "0");
}

function isTicketAlias(uid, username) {
  return Boolean(uid) && username === ticketAlias(uid);
}

async function ownsTicket(uid) {
  const tickets = await db.collection("conversations").where("ownerUid", "==", uid).where("type", "==", "SUPPORT")
    .limit(1).get();
  return !tickets.empty;
}

const differs = (saved, row) => !saved?.exists || KEY_FIELDS.some((field) => saved.get(field) !== row.get(field));

/** Makes the copy equal to the account's real entry. Without a real entry there must be no copy either. */
async function syncTicketAlias(uid, {onlyWithTicket = false} = {}) {
  const alias = ticketAlias(uid);
  const directory = db.collection("messageDirectory");
  const copy = directory.doc(alias);
  if (onlyWithTicket && !(await copy.get()).exists && !await ownsTicket(uid)) return alias;
  await db.runTransaction(async (transaction) => {
    const rows = (await transaction.get(directory.where("uid", "==", uid))).docs;
    const real = rows.find((row) => row.id !== alias);
    const saved = rows.find((row) => row.id === alias);
    const copies = (await transaction.get(copy.collection("devices"))).docs;
    const devices = real ? (await transaction.get(real.ref.collection("devices"))).docs : [];
    if (!real) {
      if (saved) transaction.delete(copy);
    } else if (saved?.get("publicKey") !== real.get("publicKey")) {
      transaction.set(copy, {
        uid, username: alias, publicKey: real.get("publicKey"), updatedAt: FieldValue.serverTimestamp(),
      });
    }
    for (const device of devices) {
      if (differs(copies.find((row) => row.id === device.id), device)) {
        transaction.set(copy.collection("devices").doc(device.id), device.data());
      }
    }
    for (const old of copies) if (!devices.some((device) => device.id === old.id)) transaction.delete(old.ref);
  });
  return alias;
}

async function rewrite(query, change) {
  const rows = (await query.get()).docs.map((row) => [row.ref, change(row)]).filter(([, value]) => value);
  for (let start = 0; start < rows.length; start += BATCH) {
    const batch = db.batch();
    rows.slice(start, start + BATCH).forEach(([reference, value]) => batch.update(reference, value));
    await batch.commit();
  }
}

/** Takes the owner's username out of what was already saved in one ticket. */
async function hideOwnerInHistory(reference, ownerUid) {
  const alias = await syncTicketAlias(ownerUid);
  const swap = (field) => (row) => (row.get(field) && row.get(field) !== alias ? {[field]: alias} : null);
  const events = reference.collection("membershipEvents");
  await rewrite(reference.collection("messages").where("senderUid", "==", ownerUid), swap("senderUsername"));
  await rewrite(events.where("actorUid", "==", ownerUid), swap("actorName"));
  await rewrite(events.where("participantUid", "==", ownerUid), swap("participantName"));
  return alias;
}

module.exports = {ticketAlias, isTicketAlias, syncTicketAlias, hideOwnerInHistory};
