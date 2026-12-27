// Staff: starts, extends, and ends the signed-in staff member's shift.
import { useEffect, useRef, useState } from "react";
import { Clock, LogOut } from "lucide-react";
import { Button, Form, Modal } from "../../components/SharedComponents";
import { TimeField } from "../../components/DateField";
import { useSession } from "../../session/SessionProvider";
import { ShapeMark } from "../shared/safe_app/ShapeMark";
import { cloudMode } from "../../services/AccountService";
import {
  canClockOut,
  CLOCK_OUT_WINDOW_MS,
  clockOutStaffShift,
  isOnShift,
  MAX_SHIFT_MS,
  nextTimeOfDay,
  staffShiftStatus,
  startStaffShift,
  timeLeftLabel,
  type StaffShift,
} from "../../services/StaffShiftService";

const HOUR = 60 * 60 * 1000;
const quickShiftHours = [4, 8, 12];
const extensions = [
  { label: "30 minutes", ms: HOUR / 2 },
  { label: "1 hour", ms: HOUR },
  { label: "2 hours", ms: 2 * HOUR },
];

const clock = (time: number) => new Date(time).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
const openChatsLabel = (count: number) => `${count} open ${count === 1 ? "chat" : "chats"}`;

export function StaffShiftCard({ onChange }: { onChange?: (shift: StaffShift) => void }) {
  const session = useSession();
  const [shift, setShift] = useState<StaffShift | null>(null);
  const [failed, setFailed] = useState(false);
  const [now, setNow] = useState(() => Date.now());
  const [confirming, setConfirming] = useState(false);
  const [endTime, setEndTime] = useState("");
  const [timeError, setTimeError] = useState("");
  // A newer action must not be overwritten by an older status check that returns late.
  const revision = useRef(0);

  const apply = (value: StaffShift) => {
    revision.current += 1;
    setShift(value);
    setFailed(false);
    setNow(Date.now());
    onChange?.(value);
  };

  const refresh = () => {
    const token = revision.current;
    void staffShiftStatus()
      .then((value) => { if (token === revision.current) apply(value); })
      .catch(() => { if (token === revision.current) setFailed(true); });
  };

  useEffect(() => {
    if (!cloudMode) return;
    refresh();
    const tick = window.setInterval(() => setNow(Date.now()), 15_000);
    // Another device may have changed the shift while this tab was in the background.
    const onFocus = () => { setNow(Date.now()); refresh(); };
    window.addEventListener("focus", onFocus);
    return () => {
      revision.current += 1;
      window.clearInterval(tick);
      window.removeEventListener("focus", onFocus);
    };
  }, []);

  if (!cloudMode) return null;

  const start = (endsAt: number) =>
    void session.perform(async () => apply(await startStaffShift(endsAt)));

  const onShift = shift !== null && isOnShift(shift);
  const returning = shift !== null && shift.clockedOutAt > 0;

  return (
    <section className="panel staff-shift-card" aria-labelledby="staff-shift-title">
      <div className="staff-shift-head">
        <ShapeMark shape={onShift ? "cookie" : "flower"} tint={onShift ? "mint" : "sky"} solid>
          <Clock size={24} />
        </ShapeMark>
        <div className="staff-shift-copy">
          <h2 id="staff-shift-title">
            {!shift ? "Your shift" : onShift ? `On shift until ${clock(shift.shiftEndsAt)}`
              : returning ? "Welcome back" : "Start your shift"}
          </h2>
          {!shift ? (
            <p role="status">{failed ? "Your shift could not be loaded." : "Checking your shift…"}</p>
          ) : onShift ? (
            <p>
              <strong className="staff-shift-left">{timeLeftLabel(shift.shiftEndsAt, now)}</strong>
              <span className="organization-pill" data-tone="info">{openChatsLabel(shift.openChats)}</span>
            </p>
          ) : (
            <p>
              {returning ? `You clocked out at ${clock(shift.clockedOutAt)}. ` : ""}
              {shift.openChats > 0 ? `You have ${openChatsLabel(shift.openChats)}. ` : ""}
              Choose when this shift ends.
            </p>
          )}
        </div>
        {shift && (
          <span className="organization-pill" data-tone={onShift ? "olive" : undefined}>
            {onShift ? "On shift" : "Off shift"}
          </span>
        )}
      </div>

      {!shift && failed && <Button variant="outline" onClick={() => { setFailed(false); refresh(); }}>Try again</Button>}

      {shift && !onShift && (
        <>
          <div className="staff-shift-options" role="group" aria-label="Quick end times">
            {quickShiftHours.map((hours) => (
              <Button key={hours} variant={hours === 8 ? undefined : "outline"} disabled={session.busy}
                onClick={() => start(Date.now() + hours * HOUR)}>
                {hours} hours · until {clock(now + hours * HOUR)}
              </Button>
            ))}
          </div>
          <Form
            className="staff-shift-custom"
            onSubmit={() => {
              const endsAt = nextTimeOfDay(endTime, Date.now());
              if (!endsAt || endsAt - Date.now() > MAX_SHIFT_MS) {
                setTimeError("Choose an end time within the next 16 hours.");
                return;
              }
              setTimeError("");
              start(endsAt);
            }}
          >
            <TimeField label="Or end at" value={endTime} required
              start={`${String(new Date(now + 8 * HOUR).getHours()).padStart(2, "0")}:00`}
              describedBy={timeError ? "staff-shift-end-error" : undefined}
              onChange={(value) => { setEndTime(value); setTimeError(""); }} />
            <Button type="submit" variant="outline" disabled={session.busy}>Start shift</Button>
            {timeError && <p id="staff-shift-end-error" role="alert" className="form-error">{timeError}</p>}
          </Form>
        </>
      )}

      {shift && onShift && (
        <>
          <div className="staff-shift-options" role="group" aria-label="Extend shift">
            <span>Extend by</span>
            {extensions.map(({ label, ms }) => {
              const endsAt = Math.max(shift.shiftEndsAt, now) + ms;
              return (
                <Button key={label} variant="outline" disabled={session.busy || endsAt - now > MAX_SHIFT_MS}
                  onClick={() => start(Math.max(shift.shiftEndsAt, Date.now()) + ms)}>
                  {label}
                </Button>
              );
            })}
          </div>
          <div className="staff-shift-clock-out">
            <Button disabled={session.busy || !canClockOut(shift, now)} onClick={() => setConfirming(true)}
              aria-describedby={canClockOut(shift, now) ? undefined : "staff-shift-clock-hint"}>
              <LogOut size={17} aria-hidden="true" /> Clock out
            </Button>
            {!canClockOut(shift, now) && (
              <p id="staff-shift-clock-hint">
                Clock out opens at {clock(shift.shiftEndsAt - CLOCK_OUT_WINDOW_MS)}.
              </p>
            )}
          </div>
        </>
      )}

      {confirming && shift && (
        <Modal title="Clock out?" onClose={() => setConfirming(false)}>
          <p>
            {shift.openChats > 0
              ? `You have ${openChatsLabel(shift.openChats)}. People will be told you have clocked out and can wait for you or ask for someone new.`
              : "You will stop receiving new requests until you start another shift."}
          </p>
          <div className="staff-shift-options">
            <Button disabled={session.busy} onClick={() => {
              setConfirming(false);
              void session.perform(async () => apply(await clockOutStaffShift()));
            }}>Yes, clock out</Button>
            <Button variant="quiet" onClick={() => setConfirming(false)}>Stay on shift</Button>
          </div>
        </Modal>
      )}
    </section>
  );
}
