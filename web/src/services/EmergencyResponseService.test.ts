import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { emptyProfile, type Entry } from "../domain/DomainModels";
import { onSnapshot } from "firebase/firestore";
import { buildEmergencyReportPdf } from "./EmergencyReportPdf";
import {
  observeEmergencyAssignments,
  parseAdminLiveLocation,
  parseEmergencyReport,
  respondToEmergency,
  setEmergencyResolved,
  submitEmergencyAlert,
} from "./EmergencyResponseService";

const mocks = vi.hoisted(() => ({
  callable: vi.fn(),
  locate: vi.fn(),
  rtdbSet: vi.fn(),
  uploadEmergencyReportPdf: vi.fn(),
}));
vi.mock("./EmergencyReportPdf", { spy: true });
vi.mock("./AccountService", () => ({
  firebase: async () => ({ db: {}, rtdb: {}, functions: {} }),
}));
vi.mock("./MediaService", () => ({
  loadBrowserDocumentById: vi.fn(),
  openBrowserDocument: vi.fn(),
  uploadEmergencyReportPdf: (...args: unknown[]) => mocks.uploadEmergencyReportPdf(...args),
}));
vi.mock("firebase/firestore", () => ({
  collection: vi.fn(),
  onSnapshot: vi.fn(),
  query: vi.fn(),
  where: vi.fn(),
}));
vi.mock("firebase/database", () => ({
  ref: (_rtdb: unknown, path: string) => ({ path }),
  onValue: vi.fn(),
  set: (...args: unknown[]) => mocks.rtdbSet(...args),
}));
vi.mock("firebase/functions", () => ({
  httpsCallable: (_functions: unknown, name: string) => (payload: unknown) => mocks.callable(name, payload),
}));

beforeEach(() => {
  vi.resetAllMocks();
  vi.stubGlobal("navigator", { geolocation: { getCurrentPosition: mocks.locate } });
  mocks.callable.mockResolvedValue(response);
  mocks.uploadEmergencyReportPdf.mockResolvedValue({ jobId: "job" });
  mocks.rtdbSet.mockResolvedValue(undefined);
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("parses Firestore emergency reports with optional resolved timestamps", () => {
  expect(parseEmergencyReport("em-1", {
    ownerUid: "user-1",
    ownerName: "alice",
    createdAt: { toMillis: () => 1_700_000_000_000 },
    mediaId: "pdf-1",
    status: "ready",
  })).toEqual({
    id: "em-1",
    ownerUid: "user-1",
    ownerName: "alice",
    createdAt: 1_700_000_000_000,
    mediaId: "pdf-1",
    status: "ready",
    resolvedAt: 0,
    resolvedBy: "",
  });

  expect(parseEmergencyReport("em-bad", { ownerUid: "" })).toBeNull();
});

it("never shows who is working on an emergency from the cache as current", async () => {
  const onUpdate = vi.fn(), onError = vi.fn();
  await observeEmergencyAssignments(onUpdate, onError);
  const receive = vi.mocked(onSnapshot).mock.calls[0][2] as unknown as (snapshot: unknown) => void;
  const rows = (fromCache: boolean) => ({
    metadata: { fromCache },
    docs: [{ id: "em-1", data: () => ({ round: 2, assignedUid: "a", assignedName: "Ana", assignedAt: 5,
      suggestedUid: "b", suggestedName: "Ben", readersKnown: true, readers: [{ uid: "b", name: "Ben" }] }) }],
  });
  receive(rows(true));
  expect(onUpdate).not.toHaveBeenCalled();
  expect(onError).not.toHaveBeenCalled();
  receive(rows(false));
  expect(onUpdate).toHaveBeenCalledWith({
    "em-1": { id: "em-1", round: 2, uid: "a", name: "Ana", since: 5, askedAt: 0, answerBy: 0, unanswered: false,
      suggestedUid: "b", suggestedName: "Ben", readers: [{ uid: "b", name: "Ben" }] },
  });
  receive(rows(true));
  expect(onError).toHaveBeenCalledTimes(1);
});

it("sends an administrator's answer to the server and passes its refusal on", async () => {
  await respondToEmergency("em-1", "emergencyTake");
  expect(mocks.callable).toHaveBeenCalledWith("emergencyTake", { id: "em-1" });
  mocks.callable.mockRejectedValueOnce(new Error("Someone else took it first: Ana"));
  await expect(respondToEmergency("em-1", "emergencyTake")).rejects.toThrow("Ana");
});

it("validates coordinates on admin live location points", () => {
  expect(parseAdminLiveLocation("user-1", {
    name: "Alice",
    latitude: 53.5461,
    longitude: -113.4938,
    accuracy: 12,
    updatedAt: 1_700_000_000_000,
    active: true,
  })).toEqual({
    uid: "user-1",
    name: "Alice",
    latitude: 53.5461,
    longitude: -113.4938,
    accuracy: 12,
    updatedAt: 1_700_000_000_000,
    active: true,
  });

  expect(parseAdminLiveLocation("user-bad", {
    latitude: 95,
    longitude: -113,
    updatedAt: 1000,
  })).toBeNull();
});

it("calls emergencyResolve and emergencyReopen callables", async () => {
  mocks.callable.mockResolvedValue({ data: { resolved: true } });
  await setEmergencyResolved("em-1", true);
  await setEmergencyResolved("em-1", false);
  expect(mocks.callable.mock.calls).toEqual([
    ["emergencyResolve", { id: "em-1" }],
    ["emergencyReopen", { id: "em-1" }],
  ]);
});

it("builds a valid PDF 1.4 emergency report with profile, location, and incidents", () => {
  const profile = {
    ...emptyProfile("alice_user", "USER"),
    fullName: "Alice Rivera",
    dob: "1994-05-12",
    phone: "555-0101",
    region: "Edmonton",
  };
  const incident: Entry = {
    id: "inc-1",
    timestamp: 1_700_000_000_000,
    updatedAt: 1_700_000_000_000,
    kind: "Incident",
    title: "Doorstep encounter",
    body: "Documented outside apartment building.",
    incidentLocation: "Jasper Ave",
    pinned: false,
    edits: [],
  };
  const bytes = buildEmergencyReportPdf(profile, [incident], {
    latitude: 53.5461,
    longitude: -113.4938,
    accuracy: 10,
    timestamp: 1_700_000_000_000,
  });
  const text = new TextDecoder().decode(bytes);
  expect(text.startsWith("%PDF-1.4")).toBe(true);
  expect(text.trimEnd().endsWith("%%EOF")).toBe(true);
  expect(text).toContain("Alice Rivera");
  expect(text).toContain("53.54610, -113.49380");
  expect(text).toContain("Doorstep encounter");
});

it("submits emergency alerts in cloud and local modes with location and PDF upload", async () => {
  const profile = {
    ...emptyProfile("alice_user", "USER"),
    fullName: "Alice Rivera",
  };
  const identity = { uid: "user-1", username: "alice_user", role: "USER" as const };
  const recipients = [{ uid: "admin-1", publicKey: "pk" }];

  mocks.callable
    .mockResolvedValueOnce({ data: { id: "em-id", recipients } })
    .mockResolvedValueOnce({ data: { queued: true } });
  mocks.rtdbSet.mockResolvedValue(undefined);
  mocks.uploadEmergencyReportPdf.mockResolvedValue({ mediaId: "media-1", jobId: "job-1" });

  mocks.locate.mockImplementationOnce((success) => success(position));

  const cloudResult = await submitEmergencyAlert({
    identity,
    profile,
    entries: [],
    cloudMode: true,
  });
  expect(cloudResult.locationShared).toBe(true);
  expect(cloudResult.pdfAttached).toBe(true);
  expect(mocks.callable.mock.calls[0]?.[0]).toBe("emergencyStart");
  expect(mocks.rtdbSet).toHaveBeenCalledWith(
    { path: "adminLiveLocations/user-1" },
    expect.objectContaining({
      name: "Alice Rivera",
      latitude: 53.5461,
      longitude: -113.4938,
      active: false,
    }),
  );
  expect(mocks.uploadEmergencyReportPdf).toHaveBeenCalled();
  expect(mocks.callable.mock.calls[1]).toEqual([
    "emergencyAttachUpload",
    { id: cloudResult.emergencyId, jobId: "job-1" },
  ]);

  mocks.callable.mockReset();
  const localResult = await submitEmergencyAlert({
    identity,
    profile,
    entries: [],
    cloudMode: false,
  });
  expect(localResult.pdfAttached).toBe(false);
  expect(localResult.locationShared).toBe(false);
  expect(mocks.locate).toHaveBeenCalledOnce();
  expect(mocks.callable).not.toHaveBeenCalled();
});

const request = {
  profile: emptyProfile("user", "USER"), entries: [], cloudMode: true,
  identity: { uid: "one", username: "user", role: "USER" as const },
  stillOpen: () => true,
};
const response = { data: { recipients: [{ uid: "admin" }] } };
const position = {
  coords: { latitude: 53.5461, longitude: -113.4938, accuracy: 8 },
  timestamp: 1_700_000_000_000,
};

it("waits for acknowledgement, then gives an open prompt eight seconds and shares a late fix", async () => {
  vi.useFakeTimers();
  let acknowledge!: (value: typeof response) => void;
  mocks.callable.mockReturnValueOnce(new Promise((resolve) => { acknowledge = resolve; }));
  const result = submitEmergencyAlert(request);
  await vi.dynamicImportSettled();
  expect(mocks.callable).toHaveBeenCalledExactlyOnceWith("emergencyStart", { id: expect.any(String) });
  expect(buildEmergencyReportPdf).not.toHaveBeenCalled();
  expect(mocks.locate).not.toHaveBeenCalled();
  acknowledge(response);
  await vi.advanceTimersByTimeAsync(7999);
  expect(mocks.locate).toHaveBeenCalledOnce();
  expect(buildEmergencyReportPdf).not.toHaveBeenCalled();
  await vi.advanceTimersByTimeAsync(1);
  const emergencyId = mocks.callable.mock.calls[0][1].id;
  expect(await result).toEqual({ emergencyId, locationShared: false, pdfAttached: true });
  expect(buildEmergencyReportPdf).toHaveBeenCalledExactlyOnceWith(request.profile, [], null);
  expect(mocks.uploadEmergencyReportPdf).toHaveBeenCalledWith(expect.any(File), request.identity, response.data.recipients);
  expect(mocks.callable.mock.calls[1]).toEqual(["emergencyAttachUpload", { id: emergencyId, jobId: "job" }]);
  mocks.locate.mock.calls[0][0](position);
  await vi.advanceTimersByTimeAsync(0);
  expect(mocks.rtdbSet).toHaveBeenCalledWith({ path: "adminLiveLocations/one" }, expect.objectContaining(position.coords));
  expect(mocks.uploadEmergencyReportPdf).toHaveBeenCalledOnce();
});

it("includes a fix at seven seconds without waiting for the live write", async () => {
  vi.useFakeTimers();
  mocks.locate.mockImplementationOnce((success) => setTimeout(() => success(position), 7000));
  mocks.rtdbSet.mockReturnValueOnce(new Promise(() => {}));
  const result = submitEmergencyAlert(request);
  await vi.dynamicImportSettled();
  await vi.advanceTimersByTimeAsync(7000);
  expect((await result).pdfAttached).toBe(true);
  expect(mocks.rtdbSet).toHaveBeenCalledBefore(vi.mocked(buildEmergencyReportPdf));
  expect(buildEmergencyReportPdf).toHaveBeenCalledExactlyOnceWith(request.profile, [], {
    ...position.coords, timestamp: position.timestamp,
  });
});

it("saves without a location when access is denied", async () => {
  mocks.locate.mockImplementationOnce((_, deny) => deny());
  expect((await submitEmergencyAlert(request)).pdfAttached).toBe(true);
  expect(buildEmergencyReportPdf).toHaveBeenCalledWith(request.profile, [], null);
  expect(mocks.rtdbSet).not.toHaveBeenCalled();
});

it("propagates a failed start without attempting location or a PDF", async () => {
  mocks.callable.mockRejectedValueOnce(new Error("offline"));
  await expect(submitEmergencyAlert(request)).rejects.toThrow("offline");
  expect(mocks.locate).not.toHaveBeenCalled();
  expect(buildEmergencyReportPdf).not.toHaveBeenCalled();
  expect(mocks.uploadEmergencyReportPdf).not.toHaveBeenCalled();
  expect(mocks.callable).toHaveBeenCalledOnce();
});

it("keeps the confirmed alert when PDF generation throws", async () => {
  mocks.locate.mockImplementationOnce((_, deny) => deny());
  vi.mocked(buildEmergencyReportPdf).mockImplementationOnce(() => { throw new Error("PDF failed"); });
  expect((await submitEmergencyAlert(request)).pdfAttached).toBe(false);
  expect(mocks.callable).toHaveBeenCalledExactlyOnceWith("emergencyStart", { id: expect.any(String) });
  expect(mocks.uploadEmergencyReportPdf).not.toHaveBeenCalled();
});

it("distinguishes upload failure from alert failure after exit without a permissions API", async () => {
  mocks.uploadEmergencyReportPdf.mockRejectedValueOnce(new Error("upload"));
  expect((await submitEmergencyAlert({ ...request, stillOpen: () => false })).pdfAttached).toBe(false);
  expect(mocks.callable).toHaveBeenCalledOnce();
  expect(mocks.locate).not.toHaveBeenCalled();
});

it.each(["prompt", "denied", "granted"])("after Quick exit uses only existing permission (%s)", async (state) => {
  const query = vi.fn().mockResolvedValue({ state });
  vi.stubGlobal("navigator", { permissions: { query }, geolocation: { getCurrentPosition: mocks.locate } });
  mocks.locate.mockImplementationOnce((success) => success(position));
  const result = await submitEmergencyAlert({ ...request, stillOpen: () => false });
  expect(query).toHaveBeenCalledWith({ name: "geolocation" });
  expect(mocks.locate).toHaveBeenCalledTimes(state === "granted" ? 1 : 0);
  expect(mocks.rtdbSet).toHaveBeenCalledTimes(state === "granted" ? 1 : 0);
  expect(result.locationShared).toBe(state === "granted");
  expect(result.pdfAttached).toBe(true);
});

it("writes a one-time position that the rules accept and never calls it live", async () => {
  mocks.locate.mockImplementationOnce((success) => success({ coords: { latitude: 1, longitude: 2 }, timestamp: 1 }));
  await submitEmergencyAlert({ ...request, profile: { ...request.profile, fullName: "x".repeat(200) } });
  expect(mocks.rtdbSet).toHaveBeenCalledWith(expect.anything(), expect.objectContaining({
    name: "x".repeat(120), accuracy: 0, active: false,
  }));
  expect(parseAdminLiveLocation("one", { latitude: 1, longitude: 2, accuracy: 0, updatedAt: 1 })?.accuracy).toBeNull();
});

it("reports a failed location write and the administrator count", async () => {
  mocks.callable.mockResolvedValue({ data: { recipients: [], adminCount: 0 } });
  mocks.locate.mockImplementationOnce((success) => success(position));
  mocks.rtdbSet.mockRejectedValueOnce(new Error("PERMISSION_DENIED"));
  const onProgress = vi.fn(async () => {});
  await submitEmergencyAlert({ ...request, onProgress });
  await vi.waitFor(() => expect(onProgress).toHaveBeenCalledWith({ location: "failed" }));
  expect(onProgress).toHaveBeenCalledWith({ alert: "sent", adminCount: 0 });
  expect(onProgress).not.toHaveBeenCalledWith({ location: "sent" });
});
