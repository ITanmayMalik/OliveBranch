// Admins: says who is working on an emergency, and lets an administrator take it, confirm it or hand it back.
import { useState } from "react";
import { CheckCircle2, RotateCcw, UserPlus } from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { accounts } from "../../services/AccountService";
import { assignmentError, type EmergencyAssignments } from "../../domain/EmergencyAssignment";
import { respondToEmergency, type EmergencyAction } from "../../services/EmergencyResponseService";

const time = (millis: number) =>
  new Date(millis).toLocaleString(undefined, { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit" });

export function AdminEmergencyAssignment({
  alertId,
  assignments,
  failed = false,
  onTaken,
  onResolve,
}: {
  alertId: string;
  assignments: EmergencyAssignments;
  failed?: boolean;
  onTaken?: () => void;
  // Adds "Mark as resolved" to the question. Left out where that button is already beside it.
  onResolve?: () => Promise<void>;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [warned, setWarned] = useState(false);
  const assignment = assignments?.[alertId];
  const taken = Boolean(assignment?.uid);
  const mine = taken && assignment?.uid === accounts.identity?.uid;
  const readers = assignment?.readers ?? null;
  const cannotOpen = readers !== null && !readers.some((row) => row.uid === accounts.identity?.uid);
  const canTake = !mine && (!taken || assignment?.unanswered);
  const confirming = canTake && cannotOpen && warned;
  const asked = mine && assignment!.askedAt > 0;

  async function run(work: () => Promise<void>, after?: () => void) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      await work();
      after?.();
    } catch (failure) {
      setError(assignmentError(failure));
    } finally {
      setBusy(false);
    }
  }
  const send = (action: EmergencyAction, after?: () => void) => void run(() => respondToEmergency(alertId, action), after);

  return (
    <div className="admin-location admin-assignment" data-testid="emergency-assignment">
      <p role="status">
        <strong>
          {!assignments
            ? failed ? "Could not load who is working on this." : "Checking who is working on this…"
            : !assignment || !taken
              ? "Nobody is working on this yet."
              : mine
                ? `You have been working on this since ${time(assignment.since)}.`
                : assignment.unanswered
                  ? `${assignment.name} has not answered whether they are still working on this. Someone else can take it.`
                  : `${assignment.name} has been working on this since ${time(assignment.since)}.`}
        </strong>
      </p>
      {assignments && failed && <p className="form-error">Could not load who is working on this.</p>}
      {assignment && taken && !mine && assignment.askedAt > 0 && !assignment.unanswered && (
        <p>Asked if they are still working on this: {time(assignment.askedAt)}.</p>
      )}
      {assignment?.suggestedName && !taken && (
        <p>
          Suggested: {assignment.suggestedUid === accounts.identity?.uid ? "you" : assignment.suggestedName}. This is not a
          response.
        </p>
      )}
      {readers && cannotOpen && (
        <p>
          {readers.length
            ? `You cannot open the report for this alert. These administrators can: ${readers.map((row) => row.name).join(", ")}`
            : "No administrator can open the report for this alert."}
        </p>
      )}
      {confirming && (
        <p role="alert">
          <strong>You will be responsible for this alert without being able to open its report. Take it anyway?</strong>
        </p>
      )}
      {assignment && asked && (
        <div role="alert">
          <h4>Are you still working on this?</h4>
          <p>
            {assignment.unanswered
              ? "You did not answer in time. Every administrator was alerted, and someone else can take over."
              : `If you do not answer by ${time(assignment.answerBy)}, every administrator is alerted and someone else can take over.`}
          </p>
        </div>
      )}
      <div className="admin-assignment-actions">
        {asked && (
          <Button disabled={busy} onClick={() => send("emergencyStillWorking")}>
            <CheckCircle2 size={16} aria-hidden="true" /> Still working on it
          </Button>
        )}
        {canTake && (
          <Button
            disabled={busy}
            onClick={() => {
              if (cannotOpen && !warned) return setWarned(true);
              setWarned(false);
              send("emergencyTake", onTaken);
            }}
          >
            <UserPlus size={16} aria-hidden="true" /> {confirming ? "Take it anyway" : "Assign to me"}
          </Button>
        )}
        {confirming && <Button variant="outline" onClick={() => setWarned(false)}>Cancel</Button>}
        {mine && (
          <Button variant="outline" disabled={busy} onClick={() => send("emergencyHandBack")}>
            <RotateCcw size={16} aria-hidden="true" /> Hand it back
          </Button>
        )}
        {asked && onResolve && (
          <Button variant="outline" disabled={busy} onClick={() => void run(onResolve)}>
            <CheckCircle2 size={16} aria-hidden="true" /> Mark as resolved
          </Button>
        )}
      </div>
      {error && <p role="alert" className="form-error">{error}</p>}
    </div>
  );
}
