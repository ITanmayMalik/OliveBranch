// Admins: who is working on an open emergency, and when its alert interrupts an administrator again.

export interface EmergencyAssignment {
  id: string;
  // Counts the alerts sent to every administrator. It grows when nobody answers or the emergency is handed back.
  round: number;
  // Empty while nobody has it.
  uid: string;
  name: string;
  since: number;
  // When they were asked whether they are still working on it, or 0.
  askedAt: number;
  answerBy: number;
  // They did not answer in time, so somebody else may take it.
  unanswered: boolean;
  // Only a suggestion by the server. It is not a response.
  suggestedUid: string;
  suggestedName: string;
  // Everyone who can open the report, or null while that is not known.
  readers: { uid: string; name: string }[] | null;
}

// Null until the server answered. An open alert that is missing has nobody.
export type EmergencyAssignments = Record<string, EmergencyAssignment> | null;

const text = (value: unknown) => (typeof value === "string" ? value : "");
const number = (value: unknown) => (typeof value === "number" && Number.isFinite(value) ? value : 0);

export function parseEmergencyAssignment(id: string, data: Record<string, unknown>): EmergencyAssignment {
  return {
    id,
    round: number(data.round) || 1,
    uid: text(data.assignedUid),
    name: text(data.assignedName),
    since: number(data.assignedAt),
    askedAt: number(data.askedAt),
    answerBy: number(data.answerBy),
    unanswered: data.unanswered === true,
    suggestedUid: text(data.suggestedUid),
    suggestedName: text(data.suggestedName),
    readers: data.readersKnown === true && Array.isArray(data.readers)
      ? data.readers.map((row: { uid?: unknown; name?: unknown } | null) => ({ uid: text(row?.uid), name: text(row?.name) }))
      : null,
  };
}

// Returns the key under which closing the popup is remembered, or null when nothing should pop up. Closing it only
// hides this one round in this browser. A new round, or the question to the person working on it, appears again.
export function emergencyPopupKey(
  alertId: string,
  assignment: EmergencyAssignment | undefined,
  uid: string,
  acknowledged: ReadonlySet<string>,
): string | null {
  if (assignment?.uid && assignment.uid === uid) {
    const key = `${alertId}?${assignment.askedAt}`;
    return assignment.askedAt > 0 && !acknowledged.has(key) ? key : null;
  }
  const round = assignment?.round ?? 1;
  const key = round <= 1 ? alertId : `${alertId}#${round}`;
  // Everybody sees each alert once. Later rounds interrupt only while nobody is known to be working on it.
  const covered = Boolean(assignment?.uid) && !assignment?.unanswered;
  return acknowledged.has(key) || (covered && acknowledged.has(alertId)) ? null : key;
}

// The server explains a refusal, for example who took it first. Any other failure gets a general sentence.
export function assignmentError(error: unknown): string {
  const reason = (error as { details?: { reason?: unknown } } | null)?.details?.reason;
  return typeof reason === "string" && error instanceof Error
    ? error.message
    : "Could not update who is working on this. Check your connection and try again.";
}
