// @vitest-environment node
import { describe, expect, it } from "vitest";
import { createAccountKeysetEnvelope } from "./AccountKeysetCrypto";
import { openProfile, prepareProfile } from "./ProfilePrivacy";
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
describe("encrypted profile fields", () => {
  it("never uploads a readable private field", async () => {
    const own = await keys();
    const saved = await prepareProfile(profile(), null, uid, own);
    expect(saved.mark).toBe("locked");
    expect(saved.stored.address).toMatchObject({ line1: "", postalCode: "", city: "Ottawa" });
    for (const word of ["Sam", "At home", "Elm", "K1A"]) expect(JSON.stringify(saved.stored)).not.toContain(word);

    const opened = await openProfile(saved.stored, uid, own);
    expect(opened.profile).toMatchObject({ abuserName: "Sam", address: { line1: "1 Elm", city: "Ottawa" } });
    // Without keys the blanks are marked, and nothing private may be saved over them.
    expect((await openProfile(saved.stored, uid, null)).locked).toBe(true);
    await expect(prepareProfile(profile(), saved.stored, uid, null)).rejects.toThrow("Nothing was saved");
    await expect(prepareProfile(profile(), saved.stored, uid, await keys())).rejects.toThrow("Nothing was saved");
    // A form filled while locked does not erase what it could not show.
    const blind = { ...emptyProfile("user_one", "USER"), privateLocked: true };
    expect((await prepareProfile(blind, saved.stored, uid, null)).stored.encryptedPrivate)
      .toEqual(saved.stored.encryptedPrivate);
    expect((await openProfile((await prepareProfile(blind, saved.stored, uid, own)).stored, uid, own))
      .profile.abuserName).toBe("Sam");
    // Clearing the details with the keys open removes them.
    const cleared = await prepareProfile(emptyProfile("user_one", "USER"), saved.stored, uid, own);
    expect(cleared.mark).toBe("clean");
    expect(cleared.stored.encryptedPrivate).toBeUndefined();
  });

  it("saves nothing private without keys, and keeps what it does not understand", async () => {
    await expect(prepareProfile(profile(), null, uid, null)).rejects.toThrow("Nothing was saved");
    const blank = emptyProfile("user_one", "USER");
    expect((await prepareProfile(blank, null, uid, null)).mark).toBe("clean");
    const unknown = { version: 2, ciphertext: "x" };
    await expect(prepareProfile(profile(), { encryptedPrivate: unknown }, uid, await keys())).rejects.toThrow();
    const saved = await prepareProfile(blank, { encryptedPrivate: unknown }, uid, await keys());
    expect(saved.stored.encryptedPrivate).toEqual(unknown);
  });
});
