// Safety plan sections that a device has encrypted. The server cannot read them, so it never merges their contents.
// The envelope is written by web/src/services/SafetyPlanSeal.ts and SafetyPlanSeal.kt.
const PREFIX = "{\"oliveSealed\":1,";
// Room for 4000 characters of text and a wrapped key for each reader, while a whole plan stays under 1 MiB.
const MAX_SEALED_LENGTH = 32000;
const MAX_ATTACHMENTS = 400;

const isSealed = (value) => typeof value === "string" && value.startsWith(PREFIX);

// Prefix detection remains conservative for stored data and SOS. Only new plan writes require validation.
function validEnvelope(value, ownerUid) {
  if (!isSealed(value)) return true;
  if (value.length > MAX_SEALED_LENGTH) return false;
  try {
    const {oliveSealed, payload, keys, ...extra} = JSON.parse(value);
    // An envelope must never double as a readable checklist in the conflict merger.
    if (Object.keys(extra).length) return false;
    if (oliveSealed !== 1 || typeof payload !== "string" || !keys || typeof keys !== "object" ||
        Array.isArray(keys) || (ownerUid && !Object.hasOwn(keys, ownerUid))) return false;
    const bytes = Buffer.from(payload, "base64");
    // An empty section still contains the IV and authentication tag.
    if (bytes.length < 28 || bytes.toString("base64") !== payload) return false;
    const entries = Object.entries(keys);
    return entries.length > 0 && entries.every(([uid, wrap]) =>
      /^[A-Za-z0-9_-]{1,128}$/.test(uid) && typeof wrap?.keyId === "string" &&
      /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(wrap.keyId) &&
      Number.isSafeInteger(wrap.epoch) && wrap.epoch >= 1 && wrap.algorithm === "RSA-OAEP-256" &&
      typeof wrap.wrappedKey === "string" && /^[A-Za-z0-9+/]{512}$/.test(wrap.wrappedKey));
  } catch {
    return false;
  }
}

// What the writing device publishes in readable form, because the server cannot look inside the text.
function publishedDetails(change) {
  if (!isSealed(change.value)) return {};
  return {
    ...(Array.isArray(change.attachmentIds) ? {attachmentIds: change.attachmentIds} : {}),
    ...(change.empty === true ? {empty: true} : {}),
  };
}

// Document sections must name their files, or the people the plan is shared with would lose access to them.
function validPublishedDetails(change) {
  const ids = change.attachmentIds;
  if (ids != null && (!Array.isArray(ids) || ids.length > MAX_ATTACHMENTS ||
      ids.some((id) => typeof id !== "string" || !id || id.length > 128))) return false;
  return !isSealed(change.value) || !change.key.endsWith("_documents") || ids != null;
}

module.exports = {isSealed, validEnvelope, publishedDetails, validPublishedDetails, MAX_SEALED_LENGTH};
