// All safe-app roles: lists safe-app activity for the account.
import { useState } from "react";
import { KeyRound, Settings } from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { Empty } from "../../../components/SharedComponents";
import { DateRangeField, dayToday } from "../../../components/DateField";
import { ShapeMark } from "./ShapeMark";
// Formats date time.
export const formatDateTime = (time: number) =>
  new Date(time).toLocaleString([], {
    dateStyle: "medium",
    timeStyle: "short",
  });

/** Whether a moment falls inside the chosen days, counted in this person's own time zone. Empty means no limit. */
export function inDays(timestamp: number, from: string, to: string) {
  const [year, month, day] = to.split("-").map(Number);
  // The next day's own start: some places skip midnight when the clocks change.
  const end = to ? new Date(year, month - 1, day + 1) : null;
  return (!from || timestamp >= new Date(`${from}T00:00`).getTime()) && (!end || timestamp < end.getTime());
}

export default function Activity() {
  const s = useSession();
  const [category, setCategory] = useState<"settings" | "triggers">("settings");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const rows = s.history[category]
    .filter(
      (e) =>
        inDays(e.timestamp, from, to),
    )
    .sort((a, b) => b.timestamp - a.timestamp);
  return (
    <>
      <div className="page-toolbar activity-toolbar">
        <div className="filter-row">
          {(["settings", "triggers"] as const).map((c) => (
            <button
              key={c}
              aria-pressed={category === c}
              onClick={() => setCategory(c)}
            >
              {c[0].toUpperCase() + c.slice(1)}
            </button>
          ))}
        </div>
        <div className="form-grid">
          <DateRangeField
            value={{ from, to }}
            max={dayToday()}
            onChange={(range) => {
              setFrom(range.from);
              setTo(range.to);
            }}
          />
        </div>
      </div>
      <div className="activity-list panel">
        {rows.map((row) => (
          <article key={row.id}>
            <ShapeMark shape="cookie" tint="sun" solid>
              {category === "settings" ? <Settings size={22} aria-hidden="true" /> : <KeyRound size={22} aria-hidden="true" />}
            </ShapeMark>
            <div>
              <h3>
                {row.action || row.source || row.error || "Account activity"}
              </h3>
              <p>
                {row.area ?? row.lastResult}
              </p>
              {category === "triggers" && (row.phoneLockDismissals ?? 0) > 0 && (
                <p>Failed or cancelled phone unlock attempts: {row.phoneLockDismissals}</p>
              )}
              {row.changes?.map((change) => (
                <p key={change.field}>
                  {change.field}: {change.before || "Empty"} →{" "}
                  {change.after || "Empty"}
                </p>
              ))}
            </div>
            <time>{formatDateTime(row.timestamp)}</time>
          </article>
        ))}
        {!rows.length && (
          <Empty title="A little quiet here.">
            Activity will show here.
          </Empty>
        )}
      </div>
    </>
  );
}


