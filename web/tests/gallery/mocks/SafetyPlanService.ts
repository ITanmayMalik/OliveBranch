// Gallery only: one filled safety plan shared between the made-up accounts.
import { safetySections, writeSafetyChecklist } from "../../../src/services/SafetyChecklistCodec";
import type { SafetyPlan } from "../../../src/services/SafetyPlanService";
import { HOUR, NOW } from "./data";
export * from "../../../src/services/SafetyPlanService";

const text: Record<string, string[]> = {
  documents: ["Passport and ID in one folder", "Copies saved in Documents"],
  grab: ["Medication", "Phone charger", "Spare keys"],
  destination: ["Sam's spare room"],
  travel: ["Bus 4 or call a taxi"],
  contacts: ["Call Sam first"],
  finances: ["Own bank card"],
  aftercare: ["Change passwords"],
};
const fields = Object.fromEntries(["primary", "backup"].flatMap((kind) => safetySections.map((section) => [
  `${kind}_${section}`,
  { revision: 1, value: writeSafetyChecklist((text[section] ?? []).map((value, index) => ({ id: `${kind}-${section}-${index}`, text: value, checked: index === 0 }))) },
])));
const plan: SafetyPlan = {
  ownerUid: "u-maya", ownerName: "Maya Rivers", fields, staffUid: "u-staff", staffName: "Jordan Lee",
  consultationRequested: true, consultationConversationId: "consult", ticketNumber: 500,
  safeContactUids: ["u-sam"], safeContactNames: { "u-sam": "sam_okafor" }, updatedAt: NOW - HOUR,
};
const summary = { ownerUid: "u-maya", ownerName: "Maya Rivers", updatedAt: NOW - HOUR, ticketNumber: 500, staffUid: "u-staff", staffName: "Jordan Lee" };

export async function loadPlan() { return structuredClone(plan); }
export async function openPlanSection(_uid: string, key: string) {
  return { ...structuredClone(plan), fields: { [key]: structuredClone(fields[key]) } };
}
export async function loadPlanAccess() {
  return [{ id: "one", name: "jordan_lee", role: "STAFF", action: "READ", sections: ["primary_documents"], reason: "", at: NOW - HOUR }];
}
export async function observeEmergencyRead() { return () => {}; }
export async function observePlan(_uid: string, update: (value: SafetyPlan) => void) { update(structuredClone(plan)); return () => {}; }
export async function observeSafetyAccess() { return () => {}; }
export async function saveField() { return { plan: structuredClone(plan), conflicts: [] }; }
export async function resolvePlanConflict() { return structuredClone(plan); }
export async function completePlans() {}
export async function planMediaRecipients() { return []; }
export async function sharePlanWithContacts() { return structuredClone(plan); }
export async function consultation() { return structuredClone(plan); }
export async function sharedPlans() { return [{ ownerUid: "u-maya", ownerName: "Maya Rivers", updatedAt: NOW - HOUR }]; }
export async function staffConsultations() { return { available: true, plans: [summary] }; }
export async function setStaffAvailability(available: boolean) { return { available }; }
