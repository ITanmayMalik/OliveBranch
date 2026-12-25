// Gallery only: a staff member part way through a shift (?shift=off shows the start card).
import { HOUR, NOW, params } from "./data";
export * from "../../../src/services/StaffShiftService";
const shift = () => ({ available: true, shiftEndsAt: params.get("shift") === "off" ? 0 : NOW + (params.get("shift") === "soon" ? HOUR / 12 : 5 * HOUR), clockedOutAt: 0, openChats: 2 });
export const staffShiftStatus = async () => shift();
export const startStaffShift = async () => shift();
export const clockOutStaffShift = async () => shift();
export const chooseTicketStaff = async () => ({ conversationId: "support", staffUid: "u-staff", choice: "" as const });
