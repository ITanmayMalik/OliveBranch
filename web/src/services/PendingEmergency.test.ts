// Web developers: checks that an unsent emergency alert is kept, retried with one id, and never sent late.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyProfile } from "../domain/DomainModels";
import {
  discardEmergency,
  observeEmergency,
  raiseLockedEmergency,
  resetPendingEmergencies,
  resumeEmergency,
  resumeSavedEmergencies,
  retryEmergency,
  sendEmergency,
  SOS_AUTO_SEND_LIMIT_MS,
  type SosStatus,
} from "./PendingEmergency";

const mocks = vi.hoisted(() => ({
  rows: new Map<string, unknown>(),
  callable: vi.fn(),
  upload: vi.fn(),
  sharePlan: vi.fn(),
  rtdbSet: vi.fn(),
  user: "one" as string | null,
  brokenStore: false,
}));

vi.mock("./LocalDataStore", () => {
  const check = () => { if (mocks.brokenStore) throw new Error("storage"); };
  const store = {
    get: async (_name: string, key: string) => { check(); return mocks.rows.get(key); },
    put: async (_name: string, value: unknown, key: string) => { check(); mocks.rows.set(key, value); },
    delete: async (_name: string, key: string) => { check(); mocks.rows.delete(key); },
  };
  return {
    database: Promise.resolve({
      ...store,
      getAllKeys: async () => { check(); return [...mocks.rows.keys()]; },
      transaction: () => ({
        store: {
          get: (key: string) => store.get("device", key),
          put: (value: unknown, key: string) => store.put("device", value, key),
        },
        done: Promise.resolve(),
      }),
    }),
  };
});
vi.mock("./AccountService", () => ({
  firebase: async () => ({
    db: {}, rtdb: {}, functions: {},
    auth: { get currentUser() { return mocks.user ? { uid: mocks.user } : null; } },
  }),
}));
vi.mock("./MediaService", () => ({ uploadEmergencyReportPdf: (...args: unknown[]) => mocks.upload(...args) }));
vi.mock("./EmergencyPlanCopy", () => ({ shareEmergencyPlanCopy: (...args: unknown[]) => mocks.sharePlan(...args) }));
vi.mock("firebase/firestore", () => ({ collection: vi.fn(), onSnapshot: vi.fn() }));
vi.mock("firebase/database", () => ({ ref: vi.fn(), onValue: vi.fn(), set: (...args: unknown[]) => mocks.rtdbSet(...args) }));
vi.mock("firebase/functions", () => ({
  httpsCallable: (_functions: unknown, name: string) => (data: unknown) => mocks.callable(name, data),
}));

const material = () => ({
  identity: { uid: "one", username: "user_one", role: "USER" as const },
  profile: { ...emptyProfile("user_one", "USER"), fullName: "Private Name" },
  entries: [],
  stillOpen: () => true,
});
const starts = () => mocks.callable.mock.calls.filter(([name]) => name === "emergencyStart");
const reply = async () => ({ data: { recipients: [], adminCount: 2 } });
const lost = async () => { throw Object.assign(new Error("lost"), { code: "functions/internal" }); };
const stored = () => mocks.rows.get("pending-emergency:one") as Record<string, unknown> | undefined;
let status: SosStatus | null;

beforeEach(() => {
  vi.useFakeTimers();
  vi.resetAllMocks();
  resetPendingEmergencies();
  mocks.rows.clear();
  mocks.user = "one";
  mocks.brokenStore = false;
  mocks.callable.mockImplementation(reply);
  mocks.upload.mockResolvedValue({ jobId: "job" });
  vi.stubGlobal("navigator", { onLine: true });
  observeEmergency("one", (next) => { status = next; });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe("pending emergency alerts", () => {
  it("saves only ids, times and steps before the first request", async () => {
    let atFirstCall: Record<string, unknown> | undefined;
    mocks.callable.mockImplementation(async () => { atFirstCall = { ...stored() }; return lost(); });
    await sendEmergency(material());
    expect(Object.keys(atFirstCall!).sort()).toEqual(["alert", "attempted", "createdAt", "id", "location", "pdf", "uid"]);
    expect(JSON.stringify(stored())).not.toMatch(/Private|user_one/);
  });

  it("retries a lost reply with the same id, then forgets it", async () => {
    mocks.callable.mockImplementationOnce(lost);
    const first = await sendEmergency(material());
    expect(first).toMatchObject({ alert: "waiting", unconfirmed: true });
    await vi.advanceTimersByTimeAsync(2_000);
    expect(starts()).toHaveLength(2);
    expect(starts()[1][1]).toEqual(starts()[0][1]);
    expect(status).toMatchObject({ alert: "sent", adminCount: 2 });
  });

  it("raises a new alert when the person asks again and the old one was already resolved", async () => {
    mocks.callable.mockImplementationOnce(lost)
      .mockImplementationOnce(async () => ({ data: { recipients: [], closed: true } }));
    await sendEmergency(material());
    const again = await sendEmergency(material());
    const ids = starts().map(([, data]) => (data as { id: string }).id);
    expect(ids[1]).toBe(ids[0]);
    expect(ids[2]).not.toBe(ids[0]);
    expect(again).toMatchObject({ id: ids[2], alert: "sent", adminCount: 2 });
  });

  it("does not raise a new alert by itself when the old one was already resolved", async () => {
    mocks.callable.mockImplementationOnce(lost)
      .mockImplementationOnce(async () => ({ data: { recipients: [], closed: true } }));
    await sendEmergency(material());
    await vi.advanceTimersByTimeAsync(10 * 60_000);
    expect(starts()).toHaveLength(2);
    expect(stored()).toBeUndefined();
    expect(status).toBeNull();
  });

  it("keeps trying the plan copy after the alert arrived, without sending the report twice", async () => {
    mocks.callable.mockImplementation(async () => ({ data: { recipients: [], adminCount: 2, planCopy: true } }));
    mocks.sharePlan.mockRejectedValueOnce(new Error("offline")).mockResolvedValue(true);
    expect(await sendEmergency(material())).toMatchObject({ alert: "sent" });
    await vi.advanceTimersByTimeAsync(60_000);
    expect(mocks.sharePlan).toHaveBeenCalledTimes(2);
    expect(mocks.upload).toHaveBeenCalledTimes(1);
  });

  it("calls an offline failure not sent", async () => {
    vi.stubGlobal("navigator", { onLine: false });
    mocks.callable.mockImplementation(lost);
    expect(await sendEmergency(material())).toMatchObject({ alert: "waiting", unconfirmed: false });
  });

  it("uses bounded backoff and stops at the age limit until the person chooses", async () => {
    mocks.callable.mockImplementation(lost);
    await sendEmergency(material());
    await vi.advanceTimersByTimeAsync(SOS_AUTO_SEND_LIMIT_MS + 120_000);
    const sent = starts().length;
    expect(sent).toBeLessThan(40);
    expect(status).toMatchObject({ alert: "expired" });
    await resumeEmergency("one");
    await vi.advanceTimersByTimeAsync(600_000);
    expect(starts()).toHaveLength(sent);
    mocks.callable.mockImplementation(reply);
    await retryEmergency("one");
    expect(starts()).toHaveLength(sent + 1);
    expect(starts().at(-1)![1]).toEqual(starts()[0][1]);
    expect(status).toMatchObject({ alert: "sent" });
  });

  it.each([
    ["SOS", () => sendEmergency(material())],
    ["the PIN screen's leaf", () => raiseLockedEmergency("one")],
    ["Try again", () => retryEmergency("one")],
  ])("restarts the age limit of an unsent alert when the person presses %s", async (_name, press) => {
    mocks.callable.mockImplementation(lost);
    await sendEmergency(material());
    const id = stored()!.id;
    await vi.advanceTimersByTimeAsync(SOS_AUTO_SEND_LIMIT_MS - 60_000);
    await press();
    await vi.advanceTimersByTimeAsync(SOS_AUTO_SEND_LIMIT_MS - 60_000);
    expect(status).toMatchObject({ id, alert: "waiting" });
    const sent = starts().length;
    await vi.advanceTimersByTimeAsync(180_000);
    expect(starts().length).toBeGreaterThan(sent);
    expect(status).toMatchObject({ id, alert: "expired" });
    expect(new Set(starts().map(([, data]) => (data as { id: string }).id))).toEqual(new Set([id]));
  });

  it("does not let a restarted limit raise a second alert after the first was sent", async () => {
    mocks.rows.set("pending-emergency:one", {
      id: "saved-id", uid: "one", createdAt: Date.now() - SOS_AUTO_SEND_LIMIT_MS - 60_000, requestedAt: Date.now() - 120_000,
      again: true, alert: "sent", attempted: true, location: "failed", pdf: "pending",
    });
    mocks.callable.mockImplementation(async () => ({ data: { closed: true } }));
    await resumeEmergency("one");
    await vi.advanceTimersByTimeAsync(120_000);
    expect(starts()).toHaveLength(1);
    expect(stored()).toBeUndefined();
  });

  it.each(["permission-denied", "invalid-argument"])("stops retrying after %s", async (code) => {
    mocks.callable.mockRejectedValue({ code: `functions/${code}` });
    expect(await sendEmergency(material())).toMatchObject({ alert: "refused", unconfirmed: false });
    await vi.advanceTimersByTimeAsync(600_000);
    expect(starts()).toHaveLength(1);
  });

  it("never sends under another account and deletes on discard", async () => {
    mocks.callable.mockImplementationOnce(lost);
    await sendEmergency(material());
    mocks.user = "two";
    await vi.advanceTimersByTimeAsync(120_000);
    await resumeEmergency("two");
    expect(starts()).toHaveLength(1);
    await discardEmergency("one");
    mocks.user = "one";
    await vi.advanceTimersByTimeAsync(120_000);
    await resumeEmergency("one");
    expect(starts()).toHaveLength(1);
    expect(stored()).toBeUndefined();
    expect(status).toBeNull();
  });

  it("resumes a stored alert after a reload without the PDF, then sends the PDF once unlocked", async () => {
    mocks.rows.set("pending-emergency:one", {
      id: "saved-id", uid: "one", createdAt: Date.now(), alert: "pending", attempted: false, location: "pending", pdf: "pending",
    });
    await resumeEmergency("one");
    expect(starts()[0][1]).toEqual({ id: "saved-id" });
    expect(mocks.upload).not.toHaveBeenCalled();
    expect(status).toMatchObject({ alert: "sent", pdf: "pending" });
    const { attachEmergencyMaterial } = await import("./PendingEmergency");
    attachEmergencyMaterial("one", material);
    await vi.advanceTimersByTimeAsync(0);
    expect(mocks.upload).toHaveBeenCalledOnce();
    expect(status).toMatchObject({ alert: "sent", pdf: "sent" });
  });

  it("resumes a saved alert with no PIN enrollment in this browser", async () => {
    mocks.rows.set("pending-emergency:one", {
      id: "saved-id", uid: "one", createdAt: Date.now(), alert: "pending", attempted: false, location: "pending", pdf: "pending",
    });
    await resumeSavedEmergencies();
    await vi.advanceTimersByTimeAsync(0);
    expect(starts()[0][1]).toEqual({ id: "saved-id" });
  });

  it("runs one attempt at a time and takes the browser lock", async () => {
    const request = vi.fn((_name: string, work: () => Promise<void>) => work());
    vi.stubGlobal("navigator", { onLine: true, locks: { request } });
    let answer!: (value: unknown) => void;
    mocks.callable.mockReturnValueOnce(new Promise((resolve) => { answer = resolve; }));
    const first = sendEmergency(material());
    await vi.advanceTimersByTimeAsync(0);
    const again = retryEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    expect(starts()).toHaveLength(1);
    answer({ data: { recipients: [] } });
    await Promise.all([first, again]);
    expect(request).toHaveBeenCalledExactlyOnceWith(expect.stringContaining("olive-sos-"), expect.any(Function));
  });

  it("still sends when browser storage fails", async () => {
    mocks.brokenStore = true;
    expect(await sendEmergency(material())).toMatchObject({ alert: "sent" });
  });
});

describe("an alert raised from the PIN screen", () => {
  const starts = () => mocks.callable.mock.calls.filter(([name]) => name === "emergencyStart");

  it("sends at once, without the profile or notes", async () => {
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    expect(starts()).toHaveLength(1);
    expect(mocks.upload).not.toHaveBeenCalled();
  });

  it("saves the alert and returns without waiting for the server", async () => {
    mocks.callable.mockReturnValue(new Promise(() => undefined));
    await raiseLockedEmergency("one");
    expect(stored()).toMatchObject({ alert: "pending" });
  });

  it("joins an unsent alert when tapped again", async () => {
    mocks.callable.mockImplementationOnce(lost);
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    const id = stored()!.id;
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    expect(starts().map((call) => call[1])).toEqual([{ id }, { id }]);
  });

  it("does not raise a second alert right after one was sent, but does later", async () => {
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    expect(starts()).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(10_000);
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    expect(starts()).toHaveLength(2);
  });

  it("reports sent only when the server accepts, also after a retry", async () => {
    const onSent = vi.fn();
    mocks.callable.mockImplementationOnce(lost).mockImplementation(reply);
    await raiseLockedEmergency("one", onSent);
    await vi.advanceTimersByTimeAsync(0);
    expect(onSent).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(120_000);
    expect(onSent).toHaveBeenCalledOnce();
  });

  it("sends a new alert when tapping again joins one already resolved, even on a later retry", async () => {
    const resolved = async () => ({ data: { closed: true } });
    mocks.callable.mockImplementationOnce(lost).mockImplementationOnce(lost)
      .mockImplementationOnce(resolved).mockImplementation(reply);
    const onSent = vi.fn();
    await raiseLockedEmergency("one");
    await vi.advanceTimersByTimeAsync(0);
    const id = stored()!.id;
    await raiseLockedEmergency("one", onSent);
    await vi.advanceTimersByTimeAsync(120_000);
    const ids = starts().map((call) => (call[1] as { id: string }).id);
    expect(ids.slice(0, 3)).toEqual([id, id, id]);
    expect(ids).toHaveLength(4);
    expect(ids[3]).not.toBe(id);
    expect(onSent).toHaveBeenCalledOnce();
  });
});
