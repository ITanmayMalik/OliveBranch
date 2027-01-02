// Encrypted private profile fields. Android follows the same rules in ProfilePrivacy.kt.
//
// Stored form: encryptedPrivate = {version: 1, sealed}. `sealed` is a SafetyPlanSeal envelope with the section name
// "profile", readable only by the owner. The private fields beside it are always uploaded blank.
import type { UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import { isSealed, openSealed, sealText } from "./SafetyPlanSeal";
import type { Contact, Profile, SafetyIntake } from "../domain/DomainModels";

type Envelope = { version: 1; sealed: string };
/** The mark the storage rules see. They cannot read the file. */
export type SealMark = "clean" | "locked" | null;
export type ProfileKeys = { keyset: UnlockedAccountKeyset; directory: object } | null;

export const lockedProfileMessage =
  "Private profile details are only saved encrypted. Nothing was saved. " +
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

/** The stored profile with its private fields filled in. `locked` means they could not be opened. */
export async function openProfile<T extends Partial<Profile>>(
  stored: T, uid: string, keys: ProfileKeys,
): Promise<{ profile: T; locked: boolean }> {
  const envelope = envelopeOf(stored);
  if (!envelope) return { profile: stored, locked: false };
  const parts = await openEnvelope(envelope, uid, keys);
  return parts ? { profile: withParts(stored, parts), locked: false } : { profile: stored, locked: true };
}

/**
 * What to upload for `next`, given what the account holds now. It never holds a readable private field.
 *
 * @param current The stored profile as it is, or null for a new account.
 */
export async function prepareProfile(
  next: Profile, current: Partial<Profile> | null, uid: string, keys: ProfileKeys,
): Promise<{ stored: Profile; mark: SealMark }> {
  const draft = { ...next } as Profile;
  delete draft.privateLocked;
  delete draft.encryptedPrivate;
  const held = current?.encryptedPrivate;
  const envelope = envelopeOf(current);
  const opened = envelope ? await openEnvelope(envelope, uid, keys) : null;
  // A form filled while the details were locked has blanks that must not erase them.
  let parts = privateParts(draft);
  if (next.privateLocked && opened) parts = overlay(opened, parts);
  const empty = JSON.stringify(parts) === JSON.stringify(blankParts);
  const blanked = withParts(draft, blankParts);
  const keeping = (value: Record<string, unknown>) =>
    ({ stored: { ...blanked, encryptedPrivate: value }, mark: "locked" as const });
  // Never write over details that cannot be read here.
  if (held && !opened) {
    if (!empty || (keys && envelope)) throw new Error(lockedProfileMessage);
    return keeping(held);
  }
  if (!keys) {
    if (!empty) throw new Error(lockedProfileMessage);
    return held ? keeping(held) : { stored: blanked, mark: "clean" };
  }
  if (empty) return { stored: blanked, mark: "clean" };
  if (opened && JSON.stringify(opened) === JSON.stringify(parts)) return keeping(held!);
  const sealed = await sealText(uid, "profile", JSON.stringify(parts), [{ uid, accountKeyset: keys.directory }]);
  // Opened here before anything is uploaded, so a copy that cannot be read never replaces one that can.
  if (JSON.stringify(await openEnvelope({ version: 1, sealed }, uid, keys)) !== JSON.stringify(parts)) {
    throw new Error(lockedProfileMessage);
  }
  return keeping({ version: 1, sealed });
}
