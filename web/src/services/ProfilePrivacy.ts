// Encrypted private profile fields (issue #32). Android follows the same rules in ProfilePrivacy.kt.
//
// Stored form: encryptedPrivate = {version: 1, sealed, verifiedAt?, cleaned?}. `sealed` is a SafetyPlanSeal
// envelope with the section name "profile", readable only by the owner. Until `cleaned`, the readable fields are
// kept and are the authority, so an older app's edit is never lost. After it, the envelope is the authority and a
// readable value an older app typed still wins over it.
import type { UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import { isSealed, openSealed, sealText } from "./SafetyPlanSeal";
import type { Contact, Profile, SafetyIntake } from "../domain/DomainModels";

export type EncryptionSwitches = {
  encryptProfiles: boolean;
  encryptPlans: boolean;
  cleanupReadable: boolean;
  refuseReadable: boolean;
  /** Server time when asked. */
  now: number;
};

type Envelope = { version: 1; sealed: string; verifiedAt?: number; cleaned?: boolean };
/** The mark the storage rules see. They cannot read the file. */
export type SealMark = "copy" | "clean" | "locked" | null;
export type ProfileKeys = { keyset: UnlockedAccountKeyset; directory: object } | null;

export const CLEANUP_WAIT_MS = 30 * 24 * 60 * 60 * 1000;
export const lockedProfileMessage =
  "Some profile details are encrypted and cannot be opened here. Nothing was saved. " +
  "Unlock encrypted access with your account password, then try again.";

type PrivateParts = {
  abuserName: string; situation: string; affectedNames: string;
  line1: string; line2: string; postalCode: string;
  latitude: number | null; longitude: number | null;
  contacts: Contact[];
  safetyIntake: SafetyIntake | null;
};

const text = (value: unknown) => (typeof value === "string" ? value : "");
const number = (value: unknown) => (typeof value === "number" && Number.isFinite(value) ? value : null);
const list = (value: unknown) => (Array.isArray(value) ? value.map(String) : []);

// A fixed field order without blanks, so copies written by either app compare as equal text. The phone stores
// contact fields this website does not know, and they are all kept.
const contact = (value: Contact): Contact => Object.fromEntries(Object.entries(value)
  .filter(([, field]) => field !== "" && field !== false && field != null)
  .sort(([a], [b]) => a.localeCompare(b))) as unknown as Contact;
// An unanswered questionnaire is the same as none: the phone always writes one, the website only a filled one.
const intake = (value: SafetyIntake | null | undefined): SafetyIntake | null => {
  if (!value || (value.completed !== true && !value.abuseTypes?.length && !value.dependants?.length &&
      !value.circumstances?.length)) return null;
  return {
    completed: value.completed === true, abuseTypes: list(value.abuseTypes),
    immigrationStatus: text(value.immigrationStatus), dependants: list(value.dependants),
    financialSituation: text(value.financialSituation), transportSituation: text(value.transportSituation),
    circumstances: list(value.circumstances),
  };
};

export function privateParts(profile: Partial<Profile>): PrivateParts {
  const address = (profile.address ?? {}) as Partial<Profile["address"]> &
    { latitude?: number; longitude?: number };
  return {
    abuserName: text(profile.abuserName), situation: text(profile.situation),
    affectedNames: text(profile.affectedNames), line1: text(address.line1), line2: text(address.line2),
    postalCode: text(address.postalCode), latitude: number(address.latitude), longitude: number(address.longitude),
    contacts: (profile.contacts ?? []).map(contact), safetyIntake: intake(profile.safetyIntake),
  };
}

/** City, province and country stay readable. */
function withParts<T extends Partial<Profile>>(profile: T, parts: PrivateParts): T {
  const address = { ...(profile.address as Profile["address"]) } as Profile["address"] &
    { latitude?: number; longitude?: number };
  address.line1 = parts.line1;
  address.line2 = parts.line2;
  address.postalCode = parts.postalCode;
  if (parts.latitude === null) delete address.latitude;
  else address.latitude = parts.latitude;
  if (parts.longitude === null) delete address.longitude;
  else address.longitude = parts.longitude;
  const result = {
    ...profile, address, abuserName: parts.abuserName, situation: parts.situation,
    affectedNames: parts.affectedNames, contacts: parts.contacts,
  };
  if (parts.safetyIntake) result.safetyIntake = parts.safetyIntake;
  else delete result.safetyIntake;
  return result;
}

const blankParts: PrivateParts = {
  abuserName: "", situation: "", affectedNames: "", line1: "", line2: "", postalCode: "",
  latitude: null, longitude: null, contacts: [], safetyIntake: null,
};

/** `over` wins wherever it holds something. */
function overlay(base: PrivateParts, over: PrivateParts): PrivateParts {
  return {
    abuserName: over.abuserName || base.abuserName, situation: over.situation || base.situation,
    affectedNames: over.affectedNames || base.affectedNames, line1: over.line1 || base.line1,
    line2: over.line2 || base.line2, postalCode: over.postalCode || base.postalCode,
    latitude: over.latitude ?? base.latitude, longitude: over.longitude ?? base.longitude,
    contacts: over.contacts.length ? over.contacts : base.contacts,
    safetyIntake: over.safetyIntake?.completed || !base.safetyIntake ? over.safetyIntake : base.safetyIntake,
  };
}

function envelopeOf(profile: Partial<Profile> | null): Envelope | null {
  const value = profile?.encryptedPrivate as Partial<Envelope> | undefined;
  return value && value.version === 1 && isSealed(value.sealed) ? value as Envelope : null;
}

async function openEnvelope(envelope: Envelope, uid: string, keys: ProfileKeys): Promise<PrivateParts | null> {
  const json = await openSealed(uid, "profile", envelope.sealed, uid, keys?.keyset ?? null);
  if (json === null) return null;
  try {
    const value = JSON.parse(json) as PrivateParts;
    return privateParts({ ...value, address: value as unknown as Profile["address"],
      safetyIntake: value.safetyIntake ?? undefined });
  } catch {
    return null;
  }
}

/** The stored profile with its private fields filled in. `locked` means some could not be opened. */
export async function openProfile<T extends Partial<Profile>>(
  stored: T, uid: string, keys: ProfileKeys,
): Promise<{ profile: T; locked: boolean }> {
  const envelope = envelopeOf(stored);
  if (!envelope?.cleaned) return { profile: stored, locked: false };
  const parts = await openEnvelope(envelope, uid, keys);
  if (!parts) return { profile: stored, locked: true };
  return { profile: withParts(stored, overlay(parts, privateParts(stored))), locked: false };
}

/**
 * What to upload for `next`, given what the account holds now.
 *
 * @param current The stored profile as it is, or null for a new account.
 * @param switches Null when the server could not be asked. The stored form is then kept.
 */
export async function prepareProfile(
  next: Profile, current: Partial<Profile> | null, currentMark: SealMark, uid: string,
  switches: EncryptionSwitches | null, keys: ProfileKeys,
): Promise<{ stored: Profile; mark: SealMark }> {
  const draft = { ...next } as Profile;
  delete draft.privateLocked;
  const envelope = envelopeOf(current);
  const unknown = current?.encryptedPrivate && !envelope ? current.encryptedPrivate : null;
  delete draft.encryptedPrivate;
  const opened = envelope ? await openEnvelope(envelope, uid, keys) : null;
  // Never write over details that cannot be read here.
  if (envelope?.cleaned && !opened) throw new Error(lockedProfileMessage);
  // A form filled while the details were locked has blanks that must not erase them.
  let parts = privateParts(draft);
  if (next.privateLocked && opened) parts = overlay(opened, parts);
  const readable = withParts(draft, parts);
  const keep = unknown ?? undefined;
  const asIs = (mark: SealMark) => ({
    stored: keep ? { ...readable, encryptedPrivate: keep } : readable, mark,
  });
  const encrypt = switches ? switches.encryptProfiles : envelope !== null;
  if (!encrypt) return asIs(currentMark === "locked" ? "clean" : null);
  // Not ready on this device. An older envelope stays, and the readable fields are the authority.
  if (!keys) {
    return envelope ? { stored: { ...readable, encryptedPrivate: envelope as unknown as Record<string, unknown> },
      mark: "copy" } : asIs(null);
  }
  const unchanged = opened !== null && JSON.stringify(opened) === JSON.stringify(parts);
  const sealed = unchanged ? envelope!.sealed : await sealText(uid, "profile", JSON.stringify(parts),
    [{ uid, accountKeyset: keys.directory }]);
  // Opened here before anything is uploaded, so a copy that cannot be read never replaces one that can.
  const check = unchanged ? parts : await openEnvelope({ version: 1, sealed }, uid, keys);
  if (JSON.stringify(check) !== JSON.stringify(parts)) throw new Error(lockedProfileMessage);
  // Only an envelope this device has downloaded and opened counts towards removing the readable fields.
  const verifiedAt = opened ? envelope?.verifiedAt : undefined;
  // Never without the refusal: a build from before encryption would erase the only copy left in the account.
  const due = switches?.cleanupReadable === true && switches.refuseReadable && unchanged && verifiedAt !== undefined &&
    switches.now - verifiedAt >= CLEANUP_WAIT_MS;
  const cleaned = envelope?.cleaned === true || due;
  const stored = cleaned ? withParts(readable, blankParts) : readable;
  return {
    stored: {
      ...stored,
      encryptedPrivate: {
        version: 1, sealed, ...(verifiedAt ? { verifiedAt } : {}), ...(cleaned ? { cleaned: true } : {}),
      },
    },
    mark: cleaned ? (switches?.refuseReadable || (!switches && currentMark === "locked") ? "locked" : "clean") : "copy",
  };
}

/** Whether a downloaded upload opens to the same details that were meant to be saved. */
export async function verifiedCopy(uploaded: Partial<Profile>, intended: Profile, uid: string, keys: ProfileKeys) {
  const envelope = envelopeOf(uploaded);
  if (!envelope) return false;
  const parts = await openEnvelope(envelope, uid, keys);
  return parts !== null && JSON.stringify(parts) === JSON.stringify(privateParts(intended));
}

/** Whether the account needs converting, re-encrypting, verifying or cleaning. */
export async function needsUpkeep(
  stored: Partial<Profile>, mark: SealMark, uid: string, switches: EncryptionSwitches, keys: ProfileKeys,
) {
  const envelope = envelopeOf(stored);
  if (!switches.encryptProfiles || !keys || (stored.encryptedPrivate && !envelope)) return false;
  if (!envelope) return true;
  const parts = await openEnvelope(envelope, uid, keys);
  if (!parts) return false;
  if (envelope.cleaned) {
    // An older app typed something readable, or the refusal switch changed.
    return JSON.stringify(privateParts(stored)) !== JSON.stringify(blankParts) ||
      (mark === "locked") !== switches.refuseReadable;
  }
  if (JSON.stringify(parts) !== JSON.stringify(privateParts(stored))) return true;
  if (envelope.verifiedAt === undefined) return true;
  return switches.cleanupReadable && switches.refuseReadable && switches.now - envelope.verifiedAt >= CLEANUP_WAIT_MS;
}
