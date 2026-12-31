// Safety plan sections that a device has encrypted. The server cannot read them, so it never merges or parses them.
// The envelope is written by web/src/services/SafetyPlanSeal.ts and SafetyPlanSeal.kt.
const PREFIX = "{\"oliveSealed\":1,";
// Room for 4000 characters of text and a wrapped key for each reader, while a whole plan stays under 1 MiB.
const MAX_SEALED_LENGTH = 32000;
const MAX_ATTACHMENTS = 400;

const isSealed = (value) => typeof value === "string" && value.startsWith(PREFIX);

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

module.exports = {isSealed, publishedDetails, validPublishedDetails, MAX_SEALED_LENGTH};
