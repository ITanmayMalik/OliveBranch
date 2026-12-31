// All app roles: defines web app account, cover, contact, and message data.
export type Cover = "NEWS" | "FITNESS" | "ZEN" | "PUZZLE" | "GAMES" | "GAME";
export type Role = "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
export type Page =
  | "Home"
  | "Notes"
  | "Messages"
  | "SafetyPlan"
  | "Contacts"
  | "Profile"
  | "Settings"
  | "Activity"
  | "Hotlines"
  | "StaffHelp"
  | "Documents"
  | "Location"
  | "Walkthrough";
export interface Address {
  line1: string;
  line2: string;
  city: string;
  province: string;
  postalCode: string;
  country: string;
}
export interface Contact {
  id: string;
  name: string;
  details: string;
  relationship?: string;
}
export interface Profile {
  username: string;
  fullName: string;
  affectedNames: string;
  abuserName: string;
  dob: string;
  language: string;
  situation: string;
  region: string;
  /** Always empty here. The word that opens the Android app from a cover stays on the phone where it was chosen. */
  triggerHash: string;
  contacts: Contact[];
  address: Address;
  coverType: Cover;
  role: Role;
  email: string;
  emailCommunicationConsent?: boolean;
  // Older profiles have no value here, which means on.
  emailNotificationsEnabled?: boolean;
  phone: string;
  // Answers that shape the safety plan. The phone app reads the same names.
  safetyIntake?: SafetyIntake;
  // Private fields encrypted on a device (ProfilePrivacy.ts).
  encryptedPrivate?: Record<string, unknown>;
  // Never stored: some of those fields could not be opened here, so their blanks do not mean empty.
  privateLocked?: boolean;
}
export interface SafetyIntake {
  completed: boolean;
  abuseTypes: string[];
  immigrationStatus: string;
  dependants: string[];
  financialSituation: string;
  transportSituation: string;
  circumstances: string[];
}
export interface Entry {
  id: string;
  timestamp: number;
  updatedAt: number;
  kind: "Note" | "Incident";
  title: string;
  body: string;
  incidentDate?: string;
  incidentTime?: string;
  incidentLocation?: string;
  incidentLatitude?: number;
  incidentLongitude?: number;
  attachmentIds?: string[];
  pinned: boolean;
  edits: {
    id: string;
    timestamp: number;
    changes: { field: string; before: string; after: string }[];
  }[];
  deletedAt?: number;
  purgedAt?: number;
}
export type Category = "settings" | "triggers" | "private_entries";
export interface Event {
  id: string;
  timestamp: number;
  area?: string;
  action?: string;
  source?: string;
  pinAttempts?: number;
  phoneLockDismissals?: number;
  lastResult?: string;
  changes?: { field: string; before: string; after: string }[];
  error?: string;
}
export interface History {
  settings: Event[];
  triggers: Event[];
  private_entries: Entry[];
}
export interface Identity {
  uid: string;
  username: string;
  role: Role;
}
export interface Envelope {
  iv: string;
  data: string;
}
export interface WrappedKey {
  salt: string;
  box: Envelope;
  /** Set for a PIN: a second lock around the box, whose key this browser can use but never give out. */
  guard?: CryptoKey;
}
/** A blocked PIN leaves only the owner ID for locked emergency entry. */
export type BrowserEntry = Enrollment | { uid: string; pinKey?: never; pinLength?: never; lockLeft?: never; lockedUntil?: never; webCover?: "GAME" };
export interface Enrollment {
  uid: string;
  username: string;
  webCover: "GAME";
  role: Role;
  pinKey: WrappedKey;
  /** Names the server's half of this PIN. Absent in local demo accounts and in PINs saved by earlier versions. */
  pinServer?: { id: string; salt: string };
  pinLength?: number;
  failures: number;
  /** Saved by earlier versions, as a date that changing the clock could pass. */
  lockedUntil?: number;
  /** How much of a PIN wait is left, which wait it is, and the website's time when that was noted. */
  lockLeft?: number;
  lockId?: string;
  lockServer?: { at: number; left: number };
  pinLockouts?: number;
  pinAttempt?: number;
}
export const covers: {
  id: Cover;
  slug: string;
  name: string;
  description: string;
  caption: string;
}[] = [
  {
    id: "NEWS",
    slug: "daily-digest",
    name: "Daily Digest",
    description: "A little perspective.",
    caption: "Your world, thoughtfully put together.",
  },
  {
    id: "FITNESS",
    slug: "fitness",
    name: "Olive Fitness",
    description: "Move with purpose.",
    caption: "Activity, nutrition, and progress in one place.",
  },
  {
    id: "ZEN",
    slug: "zen",
    name: "Zen",
    description: "Room to breathe.",
    caption: "Breathing, timers, and quiet moments in one place.",
  },
  {
    id: "PUZZLE",
    slug: "park-out",
    name: "Park Out",
    description: "Clear the way.",
    caption: "Sliding car puzzles, with a new one every day.",
  },
  {
    id: "GAMES",
    slug: "morning-puzzles",
    name: "Morning Puzzles",
    description: "Start with a small win.",
    caption: "Ten word and logic games, new every day.",
  },
  {
    id: "GAME",
    slug: "game",
    name: "Game",
    description: "A moment to yourself.",
    caption: "A quieter corner. Find a matching pair.",
  },
];
// Cover apps: converts removed or damaged saved cover values to a supported cover.
export function normalizeCover(value: unknown): Cover {
  return covers.some((cover) => cover.id === value) ? (value as Cover) : "FITNESS";
}
// Account sign-in: Normalizes a username for reliable matching. It removes outside spaces and converts every letter to lowercase.
export const normalizeUsername = (v: string) => v.trim().toLowerCase();
// Account sign-in: Validates a username. It requires 8–24 lowercase letters, numbers, or underscores and at least one letter.
export const validUsername = (v: string) =>
  /^(?=.*[a-z])[a-z0-9_]{8,24}$/.test(normalizeUsername(v));
// Account sign-in: New staff and admin usernames start with this, and nobody else's may. The server enforces it.
export const ORGANIZATION_USERNAME_PREFIX = "org_";
export const reservedUsername = (v: string) => normalizeUsername(v).startsWith(ORGANIZATION_USERNAME_PREFIX);
// Account sign-in: Validates a password. It checks the length and requires a letter, number, and special character.
export const validPassword = (v: string) =>
  v.length >= 8 &&
  v.length <= 24 &&
  /[\p{L}]/u.test(v) &&
  /\d/.test(v) &&
  /[^\p{L}\p{N}\s]/u.test(v);

export function passwordExcludesUsername(password: string, username: string): boolean {
  const normalizedUsername = normalizeUsername(username);
  return normalizedUsername.length > 0 && !password.toLowerCase().includes(normalizedUsername);
}
// Private entry: Validates an app PIN. It accepts only four to six digits.
export const validPin = (v: string) => /^\d{4,6}$/.test(v);
// Contact email: Validates a real optional contact email while rejecting internal Olive aliases.
export function validEmail(v: string): boolean {
  const email = v.trim().toLowerCase();
  return (
    email.length > 0 &&
    email.length <= 254 &&
    /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) &&
    !email.endsWith(".olive.invalid")
  );
}
// Account profile: Says whether optional emails are sent. It needs an address, agreement to email, and the switch left on.
export const emailNotificationsOn = (profile: Profile) =>
  Boolean(profile.email.trim() && profile.emailCommunicationConsent) &&
  profile.emailNotificationsEnabled !== false;
// Web domain models: Converts a username into its sign-in email. It accepts an email as-is or converts a username to the account email format.
export function signInEmail(username: string, role: Role) {
  if ((role === "STAFF" || role === "ADMIN") && username.includes("@"))
    return username.trim().toLowerCase();
  const domain = { USER: "users", SAFE_CONTACT: "safe", STAFF: "staff", ADMIN: "admin" }[role];
  return `${normalizeUsername(username)}@${domain}.olive.invalid`;
}
export const emptyHistory = (): History => ({
  settings: [],
  triggers: [],
  private_entries: [],
});
export const emptyProfile = (
  username: string,
  role: Role = "USER",
): Profile => ({
  username,
  role,
  fullName: "",
  affectedNames: "",
  abuserName: "",
  dob: "",
  language: "English",
  situation: "",
  region: "",
  triggerHash: "",
  contacts: [],
  address: {
    line1: "",
    line2: "",
    city: "",
    province: "",
    postalCode: "",
    country: "Canada",
  },
  coverType: "FITNESS",
  email: "",
  emailCommunicationConsent: false,
  phone: "",
});
export const newEvent = (action: string, area = "Account"): Event => ({
  id: crypto.randomUUID(),
  timestamp: Date.now(),
  area,
  action,
  changes: [],
});
export const TRASH_RETENTION_MS = 10_000; // Matches the mobile project's current ten-second test retention.
// Notes trash: Permanently clears an expired deleted note. It compares the deletion time with the retention limit while keeping newer trash recoverable.
export function purgeEntry(entry: Entry, now = Date.now()): Entry {
  return entry.deletedAt && now - entry.deletedAt >= TRASH_RETENTION_MS
    ? {
        ...entry,
        body: "",
        title: "Deleted entry",
        edits: [],
        purgedAt: entry.purgedAt ?? now,
      }
    : entry;
}
// Web domain models: Turns a technical error into a readable message. It checks the error prefix and selects a plain-language explanation.
export function friendlyError(error: unknown): string {
  const code = (error as { code?: string })?.code;
  if (code?.startsWith("auth/"))
    return (
      (
        {
          "auth/email-already-in-use": "That username is unavailable.",
          "auth/invalid-credential":
            "Sign-in failed. Check your account type, username, and password.",
          "auth/too-many-requests": "Too many requests. Try again later.",
          "auth/network-request-failed":
            "Unable to connect. Check your connection.",
        } as Record<string, string>
      )[code] ?? "Unable to sign in. Check your details and try again."
    );
  return error instanceof Error
    ? error.message
    : "Something went wrong. Please try again.";
}
