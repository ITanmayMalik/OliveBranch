// Plan owners: lists each time staff or an administrator opened or changed the safety plan.
import { useState } from "react";
import { Eye } from "lucide-react";
import { Button, Modal } from "../../../components/SharedComponents";
import { loadPlanAccess, safetySectionLabels, type PlanAccessEntry } from "../../../services/SafetyPlanService";
import { ShapeMark } from "./ShapeMark";

const PAGE = 100;
const actions: Record<string, string> = {
  READ: "Opened", EDIT: "Changed", EMERGENCY_READ: "Read during an emergency", DOCUMENT: "Opened a document in",
};

export type PlanAccessRow = PlanAccessEntry & { count: number };

/** Puts repeated changes of the same section by the same person on one line. */
export function planAccessRows(entries: PlanAccessEntry[]): PlanAccessRow[] {
  const rows: PlanAccessRow[] = [];
  for (const entry of entries) {
    const last = rows.at(-1);
    if (last && entry.action === "EDIT" && last.action === "EDIT" && last.name === entry.name &&
      last.role === entry.role && last.sections.join() === entry.sections.join()) last.count++;
    else rows.push({ ...entry, count: 1 });
  }
  return rows;
}

export function planSectionName(key: string) {
  if (key === "all") return "Whole plan";
  const [kind, section] = key.split("_");
  return `${safetySectionLabels[section] ?? section} (${kind === "backup" ? "backup plan" : "primary plan"})`;
}

export function PlanAccessPanel({ ownerUid }: { ownerUid: string }) {
  const [open, setOpen] = useState(false);
  const [entries, setEntries] = useState<PlanAccessEntry[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [count, setCount] = useState(PAGE);
  const load = (wanted: number) => {
    setCount(wanted);
    setFailed(false);
    void loadPlanAccess(ownerUid, wanted).then(setEntries).catch(() => setFailed(true));
  };
  return (
    <section className="panel safety-plan-access">
      <h3><ShapeMark shape="square" tint="sky" solid><Eye size={18} /></ShapeMark>Who can open this plan</h3>
      <p>
        Only safe contacts you approve can open it. Staff and administrators assigned to your consultation can open and
        change it. During an SOS emergency, another administrator may also read it: either a copy your device sends with
        the alert, or the plan itself after giving a reason. The app lists each time staff or an administrator does
        this.
      </p>
      <Button variant="outline" onClick={() => { setOpen(true); setEntries(null); load(PAGE); }}>
        See who opened this plan
      </Button>
      {open && (
        <Modal title="Who opened this plan" wide onClose={() => setOpen(false)}>
          <p>Staff and administrators are listed here. Safe contacts are not. Nobody can change this list.</p>
          {failed && <p className="error" role="alert">Unable to load the list. Check your connection.</p>}
          {!entries && !failed && <p role="status">Loading…</p>}
          {entries?.length === 0 && <p>No staff member or administrator is listed as opening this plan.</p>}
          {entries && entries.length > 0 && (
            <ul className="plan-access-list">
              {planAccessRows(entries).map((row) => (
                <li key={row.id}>
                  <strong>{row.name || (row.role === "ADMIN" ? "Administrator" : "Staff member")}</strong>
                  {row.name && <span> · {row.role === "ADMIN" ? "Administrator" : "Staff member"}</span>}
                  <div>{actions[row.action] ?? "Opened"}: {row.sections.map(planSectionName).join(", ")}
                    {row.count > 1 && ` (${row.count} times)`}</div>
                  {row.reason && <div>Reason: {row.reason}</div>}
                  <small>{row.at > 0 ? new Date(row.at).toLocaleString() : ""}</small>
                </li>
              ))}
            </ul>
          )}
          {entries && entries.length >= count && (
            <Button variant="outline" onClick={() => load(count + PAGE)}>Show older</Button>
          )}
        </Modal>
      )}
    </section>
  );
}
