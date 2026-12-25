// Gallery only: made-up people and records. Nothing here is real and nothing leaves this browser.
import { emptyHistory, emptyProfile, type History, type Identity, type Profile, type Role } from "../../../src/domain/DomainModels";

export const params = new URLSearchParams(location.search);
export const as = params.get("as") ?? "public";
const role: Role = as === "admin" ? "ADMIN" : as === "staff" || as === "org-signin" ? "STAFF" : as === "contact" || params.get("kind") === "contact" ? "SAFE_CONTACT" : "USER";
const people: Record<Role, [string, string, string]> = {
  USER: ["u-maya", "maya_rivers", "Maya Rivers"],
  SAFE_CONTACT: ["u-sam", "sam_okafor", "Sam Okafor"],
  STAFF: ["u-staff", "jordan_lee", "Jordan Lee"],
  ADMIN: ["u-admin", "alex_admin", "Alex Chen"],
};
const [uid, username, fullName] = people[role];
export const identity: Identity = { uid, username, role };

export const NOW = Date.now();
export const MIN = 60_000;
export const HOUR = 60 * MIN;
export const DAY = 24 * HOUR;

export const profile: Profile = {
  ...emptyProfile(username, role),
  fullName,
  dob: "1992-04-12",
  email: `${username}@example.test`,
  emailCommunicationConsent: true,
  phone: "555-0142",
  region: "Edmonton",
  triggerHash: "gallery",
  situation: "Made-up sample note for screenshots.",
  affectedNames: "Kit (7)",
  contacts: [
    { id: "c1", name: "Sam Okafor", relationship: "Friend", details: "555-0110. Spare room if needed." },
    { id: "c2", name: "Priya Nair", relationship: "Neighbour", details: "Unit 4. Has a spare key." },
    { id: "c3", name: "Dr. Morgan", relationship: "Family doctor", details: "555-0199" },
  ],
  address: { line1: "100 Sample Street", line2: "", city: "Edmonton", province: "AB", postalCode: "T5J 0A1", country: "Canada" },
};

export const history = (): History => ({
  ...emptyHistory(),
  settings: [
    { id: "s1", timestamp: NOW - 2 * HOUR, area: "Settings", action: "Changed auto-lock time", changes: [{ field: "Minutes", before: "1", after: "3" }] },
    { id: "s2", timestamp: NOW - DAY, area: "Profile", action: "Saved profile settings" },
    { id: "s3", timestamp: NOW - 3 * DAY, area: "Settings", action: "Changed browser PIN" },
  ],
  triggers: [
    { id: "t1", timestamp: NOW - HOUR, source: "Web cover", pinAttempts: 1, lastResult: "Accepted" },
    { id: "t2", timestamp: NOW - 2 * DAY, source: "Android cover", pinAttempts: 3, lastResult: "Rejected" },
  ],
  private_entries: [
    { id: "n1", timestamp: NOW - DAY, updatedAt: NOW - HOUR, kind: "Note", title: "Things to pack", body: "Passport, medication, phone charger, a change of clothes.", pinned: true,
      edits: [{ id: "e1", timestamp: NOW - HOUR, changes: [{ field: "body", before: "Passport, medication.", after: "Passport, medication, phone charger, a change of clothes." }] }] },
    { id: "i1", timestamp: NOW - 2 * DAY, updatedAt: NOW - 2 * DAY, kind: "Incident", title: "Tuesday evening", body: "Made-up sample: shouting in the kitchen, a cup was thrown.", incidentDate: "2026-12-15", incidentTime: "19:30", incidentLocation: "100 Sample Street, Edmonton", incidentLatitude: 53.5461, incidentLongitude: -113.4938, attachmentIds: ["photo"], pinned: false, edits: [] },
    { id: "n2", timestamp: NOW - 4 * DAY, updatedAt: NOW - 4 * DAY, kind: "Note", title: "Ask the clinic", body: "Appointment times for next week.", pinned: false, edits: [] },
    { id: "d1", timestamp: NOW - 6 * DAY, updatedAt: NOW - 5 * DAY, deletedAt: NOW - DAY, kind: "Note", title: "Old list", body: "Removed sample entry.", pinned: false, edits: [] },
  ],
});
