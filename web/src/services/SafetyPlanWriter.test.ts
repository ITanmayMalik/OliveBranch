// Encrypted plan writers (issue #32), run against the server's own merge rules.
import { createRequire } from "node:module";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { createAccountKeysetEnvelope, type UnlockedAccountKeyset } from "./AccountKeysetCrypto";
import { mergeChecklist } from "./SafetyChecklistMerge";
import { writeSafetyChecklist, type SafetyChecklistItem } from "./SafetyChecklistCodec";
import { isSealed, openSealed } from "./SafetyPlanSeal";
import { openPlan, type SafetyPlan } from "./SafetyPlanOpening";

const require = createRequire(import.meta.url);
const server = require("../../../functions/src/safetyChecklistMerge.js") as { mergeChecklist: typeof mergeChecklist };
const { mergeFields } = require("../../../functions/src/safetyPlanPolicy.js") as {
  mergeFields: (fields: object, defaults: object, changes: any[], actor: string, refuseReadable?: boolean) =>
    { fields: any; conflicts: string[]; conflictValues: object };
};

const mocks = vi.hoisted(() => ({
  viewer: "owner", keysets: new Map<string, unknown>(), directories: new Map<string, object>(),
  call: vi.fn(), switches: vi.fn(),
}));
vi.mock("./AccountService", () => ({
  firebase: async () => ({ db: {}, functions: {}, auth: { currentUser: { uid: mocks.viewer } } }),
  accountKeysetSession: { current: (uid: string) => mocks.keysets.get(uid) ?? null },
}));
vi.mock("./EncryptionSwitches", () => ({ encryptionSwitches: () => mocks.switches() }));
vi.mock("firebase/functions", () => ({ httpsCallable: (_: unknown, name: string) =>
  async (data: unknown) => ({ data: mocks.call(name, data) }) }));
vi.mock("firebase/firestore", () => ({
  doc: (_: unknown, __: string, id: string) => id,
  getDocFromServer: async (id: string) =>
    ({ exists: () => mocks.directories.has(id), data: () => mocks.directories.get(id) }),
}));

type Writer = typeof import("./SafetyPlanWriter");
let writer: Writer;
let record: any;
let sent: any[];
const key = "primary_documents";
const row = (id: string, text: string, extra: Partial<SafetyChecklistItem> = {}) =>
  ({ id, text, checked: false, ...extra });
const list = (...items: SafetyChecklistItem[]) => writeSafetyChecklist(items);
const read = async (uid: string, value: string = record.fields[key].value) =>
  openSealed("owner", key, value, uid, mocks.keysets.get(uid) as UnlockedAccountKeyset);
const view = (): Promise<SafetyPlan> => openPlan(structuredClone(record));
// A fresh module is another device: it writes under its own writer ID.
const otherDevice = async () => {
  vi.resetModules();
  return await import("./SafetyPlanWriter") as Writer;
};

beforeAll(async () => {
  for (const uid of ["owner", "staff", "friend"]) {
    const { envelope, keyset } = await createAccountKeysetEnvelope(uid, crypto.getRandomValues(new Uint8Array(32)));
    mocks.keysets.set(uid, keyset);
    mocks.directories.set(uid, { ownerUid: uid, keyId: envelope.keyId, epoch: 1, algorithm: "RSA-OAEP-256",
      publicKey: envelope.publicKey });
  }
}, 30_000);

beforeEach(async () => {
  const storage = new Map<string, string>();
  vi.stubGlobal("localStorage", {
    getItem: (name: string) => storage.get(name) ?? null,
    setItem: (name: string, value: string) => storage.set(name, value),
  });
  vi.resetModules();
  writer = await otherDevice();
  mocks.viewer = "owner";
  mocks.switches.mockResolvedValue({ encryptPlans: true });
  sent = [];
  record = { ownerUid: "owner", ownerName: "", staffUid: "", staffName: "", consultationRequested: false,
    safeContactUids: ["friend"], safeContactNames: {},
    fields: { [key]: { value: list(row("a", "Passport", { attachmentIds: ["file"] })), revision: 1 } } };
  mocks.call.mockReset().mockImplementation((_name: string, data: any) => {
    sent.push(data);
    const merged = mergeFields(record.fields, {}, data.changes ?? [], mocks.viewer);
    record.fields = merged.fields;
    return structuredClone({ plan: record, ...merged,
      ...(data.readableCopies ? { readableCopies: { [key]: { value: list(row("a", "Passport",
        { attachmentIds: ["file"] })), revision: 2 } } } : {}) });
  });
});

describe("checklist merge", () => {
  it("answers like the server", () => {
    const base = list(row("a", "one"), row("b", "two", { attachmentIds: ["x"] }));
    const cases = [
      [list(row("a", "mine"), row("b", "two", { attachmentIds: ["x", "y"] })), list(row("a", "one"), row("b", "two"))],
      [list(row("a", "mine")), list(row("a", "theirs"), row("c", "new"))],
      [list(row("a", "one"), row("b", "two", { attachmentIds: ["x"] })), list()],
    ];
    for (const [local, remote] of cases) {
      expect(mergeChecklist(base, local, remote)).toEqual(server.mergeChecklist(base, local, remote));
    }
    expect(mergeChecklist("free text", base, base)).toBeNull();
  });
});

describe("encrypting plan sections", () => {
  it("encrypts for the current readers, publishes file IDs and confirms the copy", async () => {
    const next = await writer.keepPlanSealed(await view());
    expect(isSealed(record.fields[key].value)).toBe(true);
    expect(await read("friend")).toBe(next!.fields[key].value);
    expect(await read("staff")).toBeNull();
    expect(record.fields[key]).toMatchObject({ attachmentIds: ["file"] });
    expect(sent.at(-1)).toEqual({ ownerUid: "owner", verified: [{ key, revision: 2 }] });
  });

  it.each([
    ["the switch is off", () => mocks.switches.mockResolvedValue({ encryptPlans: false })],
    ["the server cannot be asked", () => mocks.switches.mockResolvedValue(null)],
    ["a reader has no account key", () => { record.safeContactUids = ["nobody"]; }],
  ])("leaves the plan readable when %s", async (_, arrange) => {
    arrange();
    expect(await writer.keepPlanSealed(await view())).toBeNull();
    await writer.savePlanSection(await view(), key, list(row("a", "Edited")));
    expect(record.fields[key].value).toBe(list(row("a", "Edited")));
  });

  it("records nothing as checked when the uploaded copy differs, and tries again after a failure", async () => {
    const plan = await view();
    const serve = mocks.call.getMockImplementation()!;
    mocks.call.mockImplementation((name: string, data: any) => {
      if (data.verified) throw new Error("offline");
      return serve(name, data);
    });
    expect(await writer.keepPlanSealed(plan)).toBeNull();
    mocks.call.mockImplementation((name: string, data: any) => {
      const result = serve(name, data);
      if (result.readableCopies) result.readableCopies[key].value = list(row("a", "Something else"));
      return result;
    });
    sent = [];
    await writer.keepPlanSealed(await view());
    expect(sent).toHaveLength(1);
    expect(sent[0].readableCopies).toBe(true);
    mocks.call.mockImplementation(serve);
    sent = [];
    record.fields[key].revision = 2;
    await (await otherDevice()).keepPlanSealed(await view());
    expect(sent.at(-1)).toEqual({ ownerUid: "owner", verified: [{ key, revision: 2 }] });
  });

  it("uploads nothing that this device cannot open again", async () => {
    const real = mocks.directories.get("owner")!;
    mocks.directories.set("owner", { ...mocks.directories.get("friend"), ownerUid: "owner" });
    try {
      expect(await writer.keepPlanSealed(await view())).toBeNull();
      expect(sent).toEqual([]);
    } finally {
      mocks.directories.set("owner", real);
    }
  });

  it("applies an edit made while a free text section was being encrypted", async () => {
    record.fields[key].value = "Free text";
    const stale = await view();
    await (await otherDevice()).keepPlanSealed(await view());
    const result = await writer.savePlanSection(stale, key, "Newer free text");
    expect(result.conflicts).toEqual([]);
    expect(await read("owner")).toBe("Newer free text");
  });

  it("wraps a new key when a reader is assigned or removed", async () => {
    await writer.keepPlanSealed(await view());
    const first = record.fields[key].value;
    record.staffUid = "staff";
    record.consultationRequested = true;
    record.safeContactUids = [];
    await writer.keepPlanSealed(await view());
    expect(await read("staff")).toContain("Passport");
    expect(await read("friend")).toBeNull();
    expect(record.fields[key].value).not.toBe(first);
  });

  it("merges independent edits to an encrypted section on this device", async () => {
    await writer.keepPlanSealed(await view());
    const stale = await view();
    await (await otherDevice()).savePlanSection(await view(), key, list(row("a", "Passport"), row("b", "Theirs")));
    const result = await writer.savePlanSection(stale, key, list(row("a", "Mine")));
    expect(result.conflicts).toEqual([]);
    expect(await read("owner")).toBe(list(row("a", "Mine"), row("b", "Theirs")));
  });

  it("shows the owner both versions of one step, and keeps a staff version as a proposal", async () => {
    record.staffUid = "staff";
    record.consultationRequested = true;
    await writer.keepPlanSealed(await view());
    const stale = await view();
    await (await otherDevice()).savePlanSection(await view(), key, list(row("a", "Theirs")));
    const owner = await writer.savePlanSection(stale, key, list(row("a", "Mine")));
    expect(owner.conflicts).toEqual([key]);
    expect(owner.conflictValues?.[key]).toContain("Mine");
    expect(await read("owner")).toContain("Theirs");

    mocks.viewer = "staff";
    sent = [];
    await writer.savePlanSection({ ...stale, readerUids: ["owner", "friend", "staff"] }, key, list(row("a", "Staff")));
    const proposal = sent.at(-1).changes[0];
    expect(proposal.deviceMerges).toBeUndefined();
    expect(proposal.baseValue).toBeUndefined();
    expect(await read("owner", proposal.value)).toContain("Staff");
  });

  it("refuses a staff save when only the owner's wrapping fails", async () => {
    record.staffUid = "staff";
    record.consultationRequested = true;
    await writer.keepPlanSealed(await view());
    mocks.viewer = "staff";
    const real = mocks.directories.get("owner")!;
    mocks.directories.set("owner", { ...real, publicKey: "invalid" });
    sent = [];
    try {
      await expect(writer.savePlanSection(await view(), key, "Staff edit")).rejects.toThrow("Could not encrypt for every intended reader. Nothing was saved.");
      expect(sent).toEqual([]);
      expect(await read("owner")).toContain("Passport");
    } finally {
      mocks.directories.set("owner", real);
    }
  });

  it("does not confirm a different revision after rewrapping incomplete text", async () => {
    record.fields[key].value = "Incomplete";
    await writer.keepPlanSealed(await view());
    record.safeContactUids = [];
    await writer.keepPlanSealed(await view());
    expect(record.fields[key].revision).toBe(3);
    expect(sent.some(request => request.verified)).toBe(false);
  });

  it("keeps the later edit when the first save finishes encryption last", async () => {
    await writer.keepPlanSealed(await view());
    const plan = await view();
    const { accountKeysetWrappers } = await import("./AccountKeysetCrypto");
    const wrap = accountKeysetWrappers.wrap.bind(accountKeysetWrappers);
    let resume!: () => void;
    const gate = new Promise<void>(resolve => { resume = resolve; });
    const spy = vi.spyOn(accountKeysetWrappers, "wrap").mockImplementationOnce(async (...args) => {
      await gate;
      return wrap(...args);
    });
    try {
      const first = writer.savePlanSection(plan, key, "Earlier");
      await vi.waitFor(() => expect(spy).toHaveBeenCalled());
      await writer.savePlanSection(plan, key, "Later");
      resume();
      await first;
      expect(await read("owner")).toBe("Later");
    } finally {
      resume();
      spy.mockRestore();
    }
  });

  it("never sends readable text for an encrypted section", async () => {
    await writer.keepPlanSealed(await view());
    mocks.switches.mockResolvedValue({ encryptPlans: false });
    await writer.savePlanSection(await view(), key, list(row("a", "Secret")));
    expect(isSealed(record.fields[key].value)).toBe(true);
    expect(JSON.stringify(sent)).not.toContain("Secret");
  });

  it("keeps a changed key waiting until it is accepted", async () => {
    await writer.keepPlanSealed(await view());
    const original = mocks.directories.get("friend")!;
    const { envelope } = await createAccountKeysetEnvelope("friend", crypto.getRandomValues(new Uint8Array(32)));
    mocks.directories.set("friend", { ...original, keyId: envelope.keyId, publicKey: envelope.publicKey });
    // The same module as the writer, so this is the record the writer reads.
    const pins = await import("./KeyPins");
    const wrappedFor = () => JSON.parse(record.fields[key].value).keys.friend.keyId;
    await writer.savePlanSection(await view(), key, list(row("a", "Edited")));
    expect(wrappedFor()).toBe((original as { keyId: string }).keyId);
    const [change] = pins.keyChanges("owner");
    expect(change).toEqual({ uid: "friend", keyId: envelope.keyId, epoch: 1, publicKey: envelope.publicKey });
    pins.acceptKeyChange("owner", change);
    await writer.keepPlanSealed(await view());
    expect(wrappedFor()).toBe(envelope.keyId);
    mocks.directories.set("friend", original);
  }, 30_000);

  it("keeps the switch-off save unchanged with a pending key warning", async () => {
    const pins = await import("./KeyPins");
    pins.pinKey("owner", "friend", { keyId: "old", epoch: 1, publicKey: "old" });
    pins.pinKey("owner", "friend", mocks.directories.get("friend"));
    mocks.switches.mockResolvedValue({ encryptPlans: false });
    await writer.savePlanSection(await view(), key, "Readable");
    expect(record.fields[key].value).toBe("Readable");
    expect(pins.keyChanges("owner")).toHaveLength(1);
  });

  it("does not fall back to a readable save when pins cannot be read", async () => {
    localStorage.setItem("olive.keyPins.owner", "{");
    await expect(writer.savePlanSection(await view(), key, "Secret")).rejects.toThrow("Nothing was saved");
    expect(sent).toHaveLength(0);
    expect(localStorage.getItem("olive.keyPins.owner")).toBe("{");
  });

  it("saves new and readable edits under remembered keys while a metadata change waits", async () => {
    const original = mocks.directories.get("friend")!;
    const pins = await import("./KeyPins");
    pins.pinKey("owner", "friend", original);
    mocks.directories.set("friend", { ...original, epoch: 2 });
    try {
      await writer.savePlanSection(await view(), key, list(row("a", "Secret edit")));
      expect(await read("friend")).toContain("Secret edit");
      const old = structuredClone(record.fields);
      await writer.savePlanSection(await view(), "primary_travel", "Secret route");
      const changes = sent.at(-1).changes;
      expect(mergeFields(old, {}, changes, "owner", true).conflicts).toEqual([]);
      expect(await openSealed("owner", "primary_travel", changes[0].value, "owner",
        mocks.keysets.get("owner") as UnlockedAccountKeyset)).toBe("Secret route");
      expect(JSON.stringify(sent)).not.toContain("Secret");
      expect(JSON.stringify(sent)).not.toContain("Passport");
    } finally {
      mocks.directories.set("friend", original);
    }
  });

  it("never writes for a substituted public key carrying the unlocked owner metadata", async () => {
    const original = mocks.directories.get("owner")!;
    const friend = mocks.directories.get("friend") as { publicKey: string };
    const pins = await import("./KeyPins");
    pins.pinKey("owner", "owner", mocks.directories.get("staff"));
    mocks.directories.set("owner", { ...original, publicKey: friend.publicKey });
    try {
      await expect(writer.savePlanSection(await view(), key, "Secret")).rejects.toThrow();
      expect(sent).toHaveLength(0);
      expect(pins.keyChanges("owner")[0].publicKey).toBe(friend.publicKey);
      mocks.directories.set("owner", original);
      await writer.savePlanSection(await view(), key, "Safe again");
      expect(await read("owner")).toBe("Safe again");
      expect(pins.keyChanges("owner")).toEqual([]);
    } finally {
      mocks.directories.set("owner", original);
    }
  });

  it("does not convert, or let staff write, while a key change waits", async () => {
    const pins = await import("./KeyPins");
    const original = mocks.directories.get("owner") as { keyId: string };
    pins.pinKey("owner", "friend", { keyId: "old", epoch: 1, publicKey: "old" });
    expect(await writer.keepPlanSealed(await view())).toBeNull();
    expect(isSealed(record.fields[key].value)).toBe(false);
    for (const change of pins.keyChanges("owner")) pins.acceptKeyChange("owner", change);

    record.staffUid = "staff";
    record.consultationRequested = true;
    await writer.keepPlanSealed(await view());
    const before = record.fields[key].value;
    mocks.viewer = "staff";
    pins.pinKey("staff", "owner", { ...original, epoch: 1, publicKey: "remembered" });
    await expect(writer.savePlanSection({ ...await view(), readerUids: ["owner", "staff"] }, key,
      list(row("a", "Staff")))).rejects.toThrow("Nothing was saved");
    expect(record.fields[key].value).toBe(before);
  });
});
