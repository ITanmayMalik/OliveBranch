// Web developers: checks the emergency PDF upload against the real server validation.
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { toBase64 } from "./EncryptionService";
import { uploadEmergencyReportPdf, type EmergencyAdminRecipient } from "./MediaService";

const require = createRequire(fileURLToPath(new URL("../../../functions/test-support/runtime.cjs", import.meta.url)));
const fixture = require("./runtime.cjs");

const mocks = vi.hoisted(() => ({
  callable: vi.fn(),
  getDoc: vi.fn(),
  getDocs: vi.fn(),
}));
vi.mock("./AccountService", () => ({
  firebase: async () => ({ db: {}, functions: {} }),
  accountKeysetSession: { current: () => null },
}));
vi.mock("./MessagingService", () => ({ register: async () => undefined }));
vi.mock("./FriendInviteService", () => ({ authorizeMessagingPeer: async () => undefined }));
vi.mock("firebase/firestore", () => ({
  collection: (...parts: unknown[]) => parts.join("/"),
  doc: (...parts: unknown[]) => parts.join("/"),
  getDoc: (reference: unknown) => mocks.getDoc(reference),
  getDocs: (reference: unknown) => mocks.getDocs(reference),
}));
vi.mock("firebase/functions", () => ({
  httpsCallable: (_functions: unknown, name: string) => (data: unknown) => mocks.callable(name, data),
}));

const identity = { uid: "owner-uid", username: "owner_name", role: "USER" as const };
const keyId = "123e4567-e89b-42d3-a456-426614174000";

async function publicKey(bits = 3072) {
  const pair = await crypto.subtle.generateKey(
    { name: "RSA-OAEP", modulusLength: bits, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["encrypt", "decrypt"],
  );
  return toBase64(new Uint8Array(await crypto.subtle.exportKey("spki", pair.publicKey)));
}

let key = "";
let smallKey = "";
const keyset = (value = key) => ({ keyId, epoch: 1, algorithm: "RSA-OAEP-256", publicKey: value });
const device = (value = key) => ({ deviceId: "phone", publicKey: value, mgf1Digest: "SHA-256" });

// Runs the web upload and passes its real request through the real mediaCreateUpload checks.
async function upload(recipients: EmergencyAdminRecipient[]) {
  const server = fixture({
    "firebase-functions/params": {
      defineSecret: (name: string) => ({ value: () => name === "MEDIA_RECOVERY_MASTER_KEY" ? Buffer.alloc(32, 1).toString("base64") : "fixture" }),
    },
    "@aws-sdk/s3-request-presigner": { getSignedUrl: async () => "https://fixture.invalid/signed" },
    "@aws-sdk/client-s3": { ...require("@aws-sdk/client-s3"), S3Client: class { async send() { return {}; } } },
    "./emergencyReports": { canReadEmergencyMedia: async () => false },
  }).load("mediaTickets");
  let request: any;
  mocks.callable.mockImplementation(async (name: string, data: any) => {
    if (name === "mediaCreateUpload") {
      request = data;
      return { data: await server.mediaCreateUpload({ auth: { uid: identity.uid }, data }) };
    }
    if (name === "mediaUploadPartTicket") return { data: { url: "https://fixture.invalid/upload" } };
    return { data: {} };
  });
  await uploadEmergencyReportPdf(
    new File([new Uint8Array([1, 2, 3])], "report.pdf", { type: "application/pdf" }),
    identity,
    recipients,
  );
  return request;
}

describe("emergency PDF upload against server validation", () => {
  beforeEach(async () => {
    key ||= await publicKey();
    smallKey ||= await publicKey(2048);
    mocks.getDoc.mockImplementation(async (reference: string) => {
      const fields: Record<string, unknown> = reference.includes("accountKeyDirectories")
        ? { ownerUid: identity.uid, ...keyset() }
        : { uid: identity.uid, publicKey: key };
      return { get: (field: string) => fields[field] };
    });
    mocks.getDocs.mockResolvedValue({
      docs: [{ data: () => ({ uid: identity.uid, ...device(), deviceId: "web" }) }],
    });
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 200 })));
  });
  afterEach(() => {
    vi.clearAllMocks();
    vi.unstubAllGlobals();
  });

  it("allows an administrator who has every kind of key", async () => {
    const request = await upload([{ uid: "admin", publicKey: key, devices: [device()], accountKeyset: keyset() }]);
    expect(request.allowedUsers).toEqual([identity.uid, "admin"]);
    expect(Object.keys(request.wrappedKeys)).toEqual([identity.uid, "admin"]);
    expect(request.deviceWrappedKeys["admin--phone"]).toBeTruthy();
    expect(request.accountWrappedKeys.admin).toBeTruthy();
  });

  it("falls back to a device key, then to the account key", async () => {
    const request = await upload([
      { uid: "device-only", devices: [device()] },
      { uid: "account-only", accountKeyset: keyset() },
    ]);
    expect(request.allowedUsers).toEqual([identity.uid, "device-only", "account-only"]);
    expect(request.wrappedKeys["device-only"]).toBe(request.deviceWrappedKeys["device-only--phone"]);
    expect(request.wrappedKeys["account-only"]).toBe(request.accountWrappedKeys["account-only"].wrappedKey);
  });

  it("skips administrators with no usable key without failing the upload", async () => {
    const request = await upload([
      { uid: "nothing" },
      { uid: "broken", publicKey: "bad", devices: [device("bad")], accountKeyset: keyset("bad") },
      { uid: "small", accountKeyset: keyset(smallKey) },
      { uid: "good", publicKey: key },
    ]);
    expect(request.allowedUsers).toEqual([identity.uid, "good"]);
    for (const field of ["wrappedKeys", "deviceWrappedKeys", "accountWrappedKeys"]) {
      expect(Object.keys(request[field]).filter((id) => /nothing|broken|small/.test(id))).toEqual([]);
    }
  });

  it("accepts 24 administrators", async () => {
    const admins = Array.from({ length: 24 }, (_, i) => ({ uid: `admin-${i}`, devices: [device()] }));
    expect((await upload(admins)).allowedUsers).toHaveLength(25);
  });

  it("saves for the owner when there are no administrators", async () => {
    expect((await upload([])).allowedUsers).toEqual([identity.uid]);
  });
});
