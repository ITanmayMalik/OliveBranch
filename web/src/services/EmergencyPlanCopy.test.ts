import { readFile } from "node:fs/promises";
import { beforeEach, expect, it, vi } from "vitest";
import { fromBase64, type UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import { openSealed, sealText } from "./SafetyPlanSeal";
import { openEmergencyPlanCopy, shareEmergencyPlanCopy } from "./EmergencyPlanCopy";

const fixture = JSON.parse(await readFile(
  new URL("../../../app/src/test/resources/safety-plan-seal-v1.json", import.meta.url), "utf8"));
const rsa = { name: "RSA-OAEP", hash: "SHA-256" };
const keyset: UnlockedAccountKeyset = {
  accountId: fixture.ownerUid, keyId: fixture.keyId, epoch: fixture.epoch,
  publicKey: await crypto.subtle.importKey("spki", fromBase64(fixture.publicKey) as BufferSource, rsa, false, ["encrypt"]),
  privateKey: await crypto.subtle.importKey("pkcs8", fromBase64(fixture.privateKey) as BufferSource, rsa, false, ["decrypt"]),
};
const reader = {
  uid: fixture.ownerUid,
  accountKeyset: { keyId: fixture.keyId, epoch: fixture.epoch, algorithm: "RSA-OAEP-256", publicKey: fixture.publicKey },
};

const mocks = vi.hoisted(() => ({ plan: vi.fn(), callable: vi.fn(), keyset: vi.fn() }));
vi.mock("./AccountService", () => ({
  firebase: async () => ({ db: {}, functions: {} }),
  accountKeysetSession: { current: mocks.keyset },
}));
vi.mock("firebase/firestore", () => ({
  doc: vi.fn(),
  getDocFromServer: async () => ({ exists: () => true, data: mocks.plan }),
}));
vi.mock("firebase/functions", () => ({
  httpsCallable: (_functions: unknown, name: string) => (payload: unknown) => mocks.callable(name, payload),
}));

beforeEach(() => {
  vi.resetAllMocks();
  mocks.keyset.mockReturnValue(keyset);
  mocks.callable.mockResolvedValue({ data: { saved: true } });
});

it("encrypts text only its readers can open", async () => {
  const value = await sealText("owner", "emergency_1", "text", [reader, { uid: "no-keys" }]);
  expect(value.startsWith('{"oliveSealed":1,')).toBe(true);
  expect(await openSealed("owner", "emergency_1", value, fixture.ownerUid, keyset)).toBe("text");
  await expect(sealText("owner", "emergency_1", "text", [{ uid: "no-keys" }])).rejects.toThrow();
});

it("sends a copy that names what it could not open, and asks to try again", async () => {
  const uid = fixture.ownerUid;
  mocks.plan.mockReturnValue({
    fields: { primary_travel: { value: "Bus" }, primary_destination: { value: '{"oliveSealed":1,"payload":"x","keys":{}}' } },
  });
  expect(await shareEmergencyPlanCopy(uid, "1", [reader])).toBe(false);
  const [name, sent] = mocks.callable.mock.calls[0];
  expect(name).toBe("emergencyPlanShare");
  expect(sent.complete).toBe(false);
  expect(sent.value).not.toContain("Bus");
  mocks.callable.mockResolvedValue({ data: { ownerUid: uid, value: sent.value, savedAt: 5 } });
  expect(await openEmergencyPlanCopy("1", uid)).toEqual(
    { fields: { primary_travel: "Bus" }, conflicts: {}, locked: ["primary_destination"], savedAt: 5 });
});
