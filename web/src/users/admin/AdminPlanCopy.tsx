// Admins: opens the copy of the safety plan that was sent with an open emergency.
import { useState } from "react";
import { Button, Modal } from "../../components/SharedComponents";
import { accounts } from "../../services/AccountService";
import { openEmergencyPlanCopy, type OpenedPlanCopy } from "../../services/EmergencyPlanCopy";
import { readSafetyChecklist, safetyChecklistText } from "../../services/SafetyPlanService";
import { planSectionName } from "../shared/safe_app/PlanAccessPanel";

function Sections({ values, heading }: { values: Record<string, string>; heading?: string }) {
  return Object.entries(values).map(([key, value]) => {
    const items = readSafetyChecklist(value);
    return items.length > 0 && (
      <section key={key}>
        <h3>{planSectionName(key)}{heading}</h3>
        <ul>{items.map((item) => <li key={item.id}>{item.checked ? "Done: " : ""}{safetyChecklistText(item)}</li>)}</ul>
      </section>
    );
  });
}

export function AdminPlanCopy({ alertId }: { alertId: string }) {
  const [copy, setCopy] = useState<OpenedPlanCopy | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function open() {
    setBusy(true);
    setError("");
    try {
      setCopy(await openEmergencyPlanCopy(alertId, accounts.identity?.uid ?? ""));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Unable to open the plan copy.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <Button variant="outline" disabled={busy} onClick={() => void open()}>
        {busy ? "Opening plan copy…" : "Plan sent with SOS"}
      </Button>
      {error && <p role="alert" className="form-error">{error}</p>}
      {copy && (
        <Modal title="Safety plan sent with SOS" onClose={() => setCopy(null)} wide>
          <p>Sent {new Date(copy.savedAt).toLocaleString()}. The person can see that you opened it.</p>
          {copy.locked.length > 0 && (
            <p role="alert">
              Not in this copy because their device could not open it: {copy.locked.map(planSectionName).join(", ")}.
            </p>
          )}
          <Sections values={copy.fields} />
          <Sections values={copy.conflicts} heading=", other version" />
        </Modal>
      )}
    </>
  );
}
