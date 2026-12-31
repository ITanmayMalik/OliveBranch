import { readFile } from "node:fs/promises";
import { describe, expect, it } from "vitest";
import { fromBase64, type UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import { isSealed, openSealed } from "./SafetyPlanSeal";

const fixture = JSON.parse(await readFile(
  new URL("../../../app/src/test/resources/safety-plan-seal-v1.json", import.meta.url), "utf8"));
const rsa = { name: "RSA-OAEP", hash: "SHA-256" };
const keyset: UnlockedAccountKeyset = {
  accountId: fixture.ownerUid, keyId: fixture.keyId, epoch: fixture.epoch,
  publicKey: await crypto.subtle.importKey("spki", fromBase64(fixture.publicKey) as BufferSource, rsa, false, ["encrypt"]),
  privateKey: await crypto.subtle.importKey("pkcs8", fromBase64(fixture.privateKey) as BufferSource, rsa, false, ["decrypt"]),
};
const open = (ownerUid = fixture.ownerUid, section = fixture.section, value = fixture.value,
  viewer = fixture.ownerUid, keys: UnlockedAccountKeyset | null = keyset) =>
  openSealed(ownerUid, section, value, viewer, keys);

describe("encrypted safety plan sections", () => {
  it("opens the fixture shared with Android", async () => {
    expect(isSealed(fixture.value)).toBe(true);
    expect(await open()).toBe(fixture.text);
  });

  it("opens nothing for another owner, section, account, locked keys or damage", async () => {
    expect(await open("someone-else")).toBeNull();
    expect(await open(fixture.ownerUid, "backup_destination")).toBeNull();
    expect(await open(fixture.ownerUid, fixture.section, fixture.value, "friend")).toBeNull();
    expect(await open(fixture.ownerUid, fixture.section, fixture.value, fixture.ownerUid, null)).toBeNull();
    expect(await open(fixture.ownerUid, fixture.section, fixture.value.replace('"payload":"', '"payload":"AAAA'))).toBeNull();
    expect(isSealed("Readable text")).toBe(false);
    expect(await open(fixture.ownerUid, fixture.section, "Readable text")).toBeNull();
  });
});
