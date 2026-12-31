// Users and support staff: checks safety plan rules.
const {HttpsError} = require("firebase-functions/v2/https");
const {mergeChecklist} = require("./safetyChecklistMerge");
const {isSealed, validEnvelope, publishedDetails, validPublishedDetails, MAX_SEALED_LENGTH} = require("./sealedSection");
const SECTIONS = ["destination", "travel", "contacts", "essentials", "dependants", "aftercare", "documents", "grab", "finances"];
const FIELD_KEYS = ["primary", "backup"].flatMap((plan) => SECTIONS.map((section) => `${plan}_${section}`));

const tooLong = (value) => value.length > (isSealed(value) ? MAX_SEALED_LENGTH : 4000);

// Rejects malformed safety-plan defaults and offline changes before they are merged.
function validFields(defaults, changes, ownerUid) {
  if (!defaults || typeof defaults !== "object" || Array.isArray(defaults) ||
      Object.keys(defaults).some((key) => !FIELD_KEYS.includes(key) || typeof defaults[key] !== "string" || tooLong(defaults[key])) ||
      !Array.isArray(changes) || changes.length > FIELD_KEYS.length) throw new HttpsError("invalid-argument", "Invalid plan fields.");
  const seen = new Set();
  // Validates each section change and prevents duplicate keys in the same request.
  for (const change of changes) {
    if (!change || !FIELD_KEYS.includes(change.key) || seen.has(change.key) || typeof change.value !== "string" || tooLong(change.value) ||
        !Number.isSafeInteger(change.revision) || change.revision < 0 || typeof change.mutationId !== "string" ||
        !/^[a-zA-Z0-9-]{1,64}$/.test(change.mutationId) ||
        (change.baseValue != null && (typeof change.baseValue !== "string" || tooLong(change.baseValue))) ||
        !validEnvelope(change.value, ownerUid) || !validPublishedDetails(change) ||
        ((change.writerId == null) !== (change.clientSequence == null)) ||
        (change.writerId != null && (!/^[a-zA-Z0-9-]{1,64}$/.test(change.writerId) ||
          !Number.isSafeInteger(change.clientSequence) || change.clientSequence < 1))) {
      throw new HttpsError("invalid-argument", "Invalid plan change.");
    }
    seen.add(change.key);
  }
}
// Field-level revisions merge independent edits and preserve both versions when the same section changes offline.
function mergeFields(existing, defaults, changes, actorUid = "", refuseReadable = false, ownerUid) {
  validFields(defaults, changes, ownerUid);
  const fields = {...existing};
  const conflicts = [];
  const conflictValues = {};
  const converted = Object.values(existing || {}).some((field) => isSealed(field?.value)) ||
    changes.some((change) => isSealed(change.value));
  // Applies changes only when their revision still matches the stored section.
  for (const change of changes) {
    const old = fields[change.key];
    const sameWriter = actorUid && change.writerId && old?.writerUid === actorUid &&
      old?.writerId === change.writerId && Number.isSafeInteger(old?.clientSequence);
    if (sameWriter && change.clientSequence <= old.clientSequence) continue;
    // An app that cannot encrypt must not put readable text back. Its text is returned as a conflict, so it is kept.
    // With refuseReadable on, an encrypted plan also takes no readable text into a section it does not have yet.
    if (!isSealed(change.value) && (isSealed(old?.value) || (refuseReadable && converted && !old))) {
      if (old?.mutationId !== change.mutationId) {
        conflicts.push(change.key);
        conflictValues[change.key] = change.value;
      }
      continue;
    }
    if (sameWriter) {
      fields[change.key] = {
        value: change.value,
        revision: old.revision + 1,
        mutationId: change.mutationId,
        writerUid: actorUid,
        writerId: change.writerId,
        clientSequence: change.clientSequence,
        ...publishedDetails(change),
      };
      continue;
    }
    if (old?.mutationId === change.mutationId) continue; // Retrying an acknowledged operation is idempotent.
    if ((old?.revision || 0) !== change.revision) {
      const merged = mergeChecklist(change.baseValue, change.value, old?.value);
      if (!merged || merged.conflicted) {
        conflicts.push(change.key);
        conflictValues[change.key] = merged?.localValue ?? change.value;
      }
      if (merged && (!merged.conflicted || merged.remoteValue !== old.value)) {
        fields[change.key] = merged.conflicted ?
          {...old, value: merged.remoteValue, revision: old.revision + 1} :
          {value: merged.remoteValue, revision: old.revision + 1, mutationId: change.mutationId,
            ...publishedDetails(change),
            ...(change.writerId ? {writerUid: actorUid, writerId: change.writerId, clientSequence: change.clientSequence} : {})};
      }
      continue;
    }
    fields[change.key] = {value: change.value, revision: (old?.revision || 0) + 1, mutationId: change.mutationId,
      ...publishedDetails(change),
      ...(change.writerId ? {writerUid: actorUid, writerId: change.writerId, clientSequence: change.clientSequence} : {})};
  }
  // Adds starter content to new plans and to untouched blank plans created by older app versions.
  for (const [key, value] of Object.entries(defaults)) {
    // Sealed text is saved only as a change, which names its files.
    if (isSealed(value) || (refuseReadable && converted)) continue;
    if (!fields[key]) {
      fields[key] = {value, revision: 1, mutationId: "initial"};
      continue;
    }
    const old = fields[key];
    if (old?.revision === 1 && old?.mutationId === "initial" && old?.value === "" && value !== "") {
      fields[key] = {value, revision: 1, mutationId: "initial"};
    }
  }
  return {fields, conflicts, conflictValues};
}

// Checks whether a staff account is active and has completed its required profile.
function staffEligible(user, profile) {
  return !user.disabled && user.customClaims?.role === "STAFF" && Boolean(profile?.fullName && profile?.email && profile?.dob);
}

// Staff may clock out during the last 10 minutes of a shift.
const SHIFT_ENDING_WINDOW_MILLIS = 10 * 60 * 1000;

// Checks the saved shift itself, so a shift that ran out counts as over even before it is clocked out.
function isAssignable(staff, now = Date.now()) {
  return staff.available !== false && !(staff.clockedOutAt > 0) &&
    (!(staff.shiftEndsAt > 0) || staff.shiftEndsAt > now);
}

// Prefers staff whose shift is not about to end, but never leaves a request without staff for it.
function assignableStaff(candidates, now) {
  const available = candidates.filter((staff) => isAssignable(staff, now));
  const staying = available.filter((staff) => !(staff.shiftEndsAt > 0) ||
    staff.shiftEndsAt - now > SHIFT_ENDING_WINDOW_MILLIS);
  return staying.length ? staying : available;
}

// Assigns the available staff member with the fewest users, breaking ties at random.
function chooseStaff(candidates, random = Math.random, now = Date.now()) {
  const available = assignableStaff(candidates, now);
  if (!available.length) return undefined;
  const leastAssignments = Math.min(...available.map((staff) => staff.activeCount || 0));
  const tied = available.filter((staff) => (staff.activeCount || 0) === leastAssignments);
  return tied[Math.floor(random() * tied.length)];
}

// Assigns the available staff member with the fewest active plan consultation tickets, breaking ties by total active workload and then at random.
function chooseConsultStaff(candidates, random = Math.random, now = Date.now()) {
  const available = assignableStaff(candidates, now);
  if (!available.length) return undefined;
  const leastConsults = Math.min(...available.map((staff) => staff.consultCount || 0));
  const consultTied = available.filter((staff) => (staff.consultCount || 0) === leastConsults);
  const leastAssignments = Math.min(...consultTied.map((staff) => staff.activeCount || 0));
  const tied = consultTied.filter((staff) => (staff.activeCount || 0) === leastAssignments);
  return tied[Math.floor(random() * tied.length)];
}
module.exports = {FIELD_KEYS, mergeFields, validFields, staffEligible, isAssignable, chooseStaff, chooseConsultStaff,
  SHIFT_ENDING_WINDOW_MILLIS};
