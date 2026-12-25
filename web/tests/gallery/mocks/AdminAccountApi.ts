// Gallery only: a made-up account directory.
import type { ManagedAccount } from "../../../src/users/admin/AdminAccountApi";
export * from "../../../src/users/admin/AdminAccountApi";

const row = (uid: string, username: string, role: ManagedAccount["role"], fullName: string): ManagedAccount => ({
  uid, username, role, fullName, email: `${username}@example.test`, phone: "555-0100", profileComplete: true, protected: uid === "u-admin",
  assignedUsers: role === "STAFF" ? 3 : 0, safetyPlans: role === "STAFF" ? 2 : 0, completedSafetyPlans: role === "STAFF" ? 1 : 0,
  supportChats: role === "STAFF" ? 2 : 0, closedSupportChats: role === "STAFF" ? 5 : 0,
});
const rows = [
  row("u-maya", "maya_rivers", "USER", "Maya Rivers"), row("u-rae", "rae_wilson", "USER", "Rae Wilson"),
  row("u-sam", "sam_okafor", "SAFE_CONTACT", "Sam Okafor"), row("u-staff", "jordan_lee", "STAFF", "Jordan Lee"),
  row("u-kim", "kim_park_staff", "STAFF", "Kim Park"), row("u-admin", "alex_admin", "ADMIN", "Alex Chen"),
];
export async function listAccounts() { return structuredClone(rows); }
export async function loadAdminSummary() { return { counts: { USER: 2, SAFE_CONTACT: 1, STAFF: 2, ADMIN: 1 }, tickets: { open: 3, closed: 5 } }; }
export async function listStaffWorkloads() { return rows.filter((item) => item.role === "STAFF"); }
export async function createAccount() {}
export async function deleteAccount() {}
