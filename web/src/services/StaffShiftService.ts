// Staff shifts and ticket handover: shift status, clock out, and the owner's wait-or-replace choice.
import { cloudMode, firebase } from "./AccountService";

// The server refuses a clock out any earlier than this before the shift ends.
export const CLOCK_OUT_WINDOW_MS = 10 * 60 * 1000;
export const MAX_SHIFT_MS = 16 * 60 * 60 * 1000;

export interface StaffShift {
  available: boolean;
  shiftEndsAt: number;
  clockedOutAt: number;
  openChats: number;
}

export const isOnShift = (shift: StaffShift) => shift.shiftEndsAt > 0 && !shift.clockedOutAt;
export const canClockOut = (shift: StaffShift, now: number) =>
  isOnShift(shift) && now >= shift.shiftEndsAt - CLOCK_OUT_WINDOW_MS;

// Rounds up so the card never says less time remains than really does.
export function timeLeftLabel(shiftEndsAt: number, now: number) {
  const minutes = Math.ceil((shiftEndsAt - now) / 60_000);
  if (minutes <= 0) return "Your shift time is over";
  const hours = Math.floor(minutes / 60);
  return `${hours ? `${hours} h ` : ""}${minutes % 60} min left`;
}

// Turns a "HH:MM" choice into the next moment the clock reads that time.
export function nextTimeOfDay(value: string, now: number) {
  const match = /^(\d{2}):(\d{2})$/.exec(value);
  if (!match) return 0;
  const end = new Date(now);
  end.setHours(Number(match[1]), Number(match[2]), 0, 0);
  if (end.getTime() <= now) end.setDate(end.getDate() + 1);
  return end.getTime();
}

async function call<T>(name: string, input: unknown) {
  if (!cloudMode) throw new Error("Shifts require a shared Firebase account.");
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, name)(input)).data as T;
}

export const staffShiftStatus = () => call<StaffShift>("staffShift", { action: "status" });
// Starts a shift, resumes one after clocking out, or extends the current one.
export const startStaffShift = (endsAt: number) => call<StaffShift>("staffShift", { action: "start", endsAt });
export const clockOutStaffShift = () => call<StaffShift>("staffShift", { action: "clockOut" });

// Ticket owner only: wait for the clocked-out staff member, or ask for someone new in the same chat.
export const chooseTicketStaff = (conversationId: string, action: "wait" | "request") =>
  call<{ conversationId: string; staffUid: string; choice: "" | "WAIT" }>(
    "conversationStaffChoice", { conversationId, action },
  );
