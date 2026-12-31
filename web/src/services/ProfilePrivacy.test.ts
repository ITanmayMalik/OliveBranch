// @vitest-environment node
import { describe, expect, it } from "vitest";
import { createAccountKeysetEnvelope } from "./AccountKeysetCrypto";
import { needsUpkeep, openProfile, prepareProfile, verifiedCopy, CLEANUP_WAIT_MS } from "./ProfilePrivacy";
import { emptyProfile, type Profile } from "../domain/DomainModels";

const uid = "uid-1";
async function keys() {
  const { envelope, keyset } = await createAccountKeysetEnvelope(uid, crypto.getRandomValues(new Uint8Array(32)));
  return { keyset, directory: { ownerUid: uid, keyId: envelope.keyId, epoch: 1,
    algorithm: envelope.algorithm, publicKey: envelope.publicKey } };
}
const profile = (): Profile => ({
  ...emptyProfile("user_one", "USER"), abuserName: "Sam", situation: "At home",
  address: { ...emptyProfile("user_one", "USER").address, line1: "1 Elm", city: "Ottawa", postalCode: "K1A" },
});
const on = { encryptProfiles: true, encryptPlans: false, cleanupReadable: false, refuseReadable: false, now: 1000 };

describe("encrypted profile fields", () => {
  it("keeps the readable copy until a verified one is 30 days old and cleanup is on", async () => {
    const own = await keys();
    const first = await prepareProfile(profile(), null, null, uid, on, own);
    expect(first.mark).toBe("copy");
    expect(first.stored.abuserName).toBe("Sam");
    expect(await verifiedCopy(first.stored, profile(), uid, own)).toBe(true);
    const verified = { ...first.stored, encryptedPrivate: { ...first.stored.encryptedPrivate, verifiedAt: 1000 } };
    const later = { ...on, now: 1000 + CLEANUP_WAIT_MS };
    expect(await needsUpkeep(verified, "copy", uid, later, own)).toBe(false);
    const cleanup = { ...later, cleanupReadable: true, refuseReadable: true };
    expect(await needsUpkeep(verified, "copy", uid, cleanup, own)).toBe(true);
    const cleaned = await prepareProfile(profile(), verified, "copy", uid, cleanup, own);
    expect(cleaned.mark).toBe("locked");
    expect(cleaned.stored.abuserName).toBe("");
    expect(cleaned.stored.address).toMatchObject({ line1: "", postalCode: "", city: "Ottawa" });
    expect(JSON.stringify(cleaned.stored)).not.toContain("Elm");

    const opened = await openProfile(cleaned.stored, uid, own);
    expect(opened.profile).toMatchObject({ abuserName: "Sam", address: { line1: "1 Elm", city: "Ottawa" } });
    // Without keys the blanks are marked, and nothing may be saved over them.
    expect((await openProfile(cleaned.stored, uid, null)).locked).toBe(true);
    await expect(prepareProfile(profile(), cleaned.stored, "locked", uid, cleanup, null)).rejects.toThrow();
    await expect(prepareProfile(profile(), cleaned.stored, "locked", uid, cleanup, await keys())).rejects.toThrow();
    // A form filled while locked does not erase what it could not show.
    const blind = await prepareProfile(
      { ...emptyProfile("user_one", "USER"), privateLocked: true }, cleaned.stored, "locked", uid, cleanup, own);
    expect((await openProfile(blind.stored, uid, own)).profile.abuserName).toBe("Sam");
    // Something an older app typed wins.
    expect((await openProfile({ ...cleaned.stored, situation: "Moved" }, uid, own)).profile)
      .toMatchObject({ situation: "Moved", abuserName: "Sam" });
    // Switching encryption off writes the details back readable.
    const off = await prepareProfile(opened.profile, cleaned.stored, "locked", uid,
      { ...cleanup, encryptProfiles: false }, own);
    expect(off.mark).toBe("clean");
    expect(off.stored.abuserName).toBe("Sam");
    expect(off.stored.encryptedPrivate).toBeUndefined();
  });

  it("changes nothing while switched off, and keeps what it does not understand", async () => {
    const off = { ...on, encryptProfiles: false };
    const unknown = { version: 2, ciphertext: "x" };
    const saved = await prepareProfile(profile(), { encryptedPrivate: unknown }, null, uid, off, await keys());
    expect(saved.mark).toBeNull();
    expect(saved.stored.encryptedPrivate).toEqual(unknown);
    expect((await prepareProfile(profile(), null, null, uid, on, null)).stored.encryptedPrivate).toBeUndefined();
  });
});
