// @vitest-environment happy-dom
// Admins: a locked tab signals a new alert without any detail.
import { act, cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { EmergencyReport } from "../../services/EmergencyResponseService";

const mocks = vi.hoisted(() => ({ observe: vi.fn(), assignments: vi.fn(), tone: vi.fn(), stop: vi.fn(), acknowledged: new Set<string>() }));
vi.mock("../../services/EmergencyResponseService", () => ({
  observeEmergencyReports: mocks.observe, observeEmergencyAssignments: mocks.assignments,
}));
vi.mock("../../services/AccountService", () => ({ accounts: { lockedIdentity: { uid: "me" } } }));
vi.mock("../../public/covers/game-audio", () => ({ playTone: mocks.tone }));
vi.mock("./AdminDashboardPage", () => ({
  acknowledgedEmergenciesKey: () => "key", readAcknowledgedEmergencyIds: () => mocks.acknowledged,
}));
import AdminLockAlerts from "./AdminLockAlerts";
import { parseEmergencyAssignment, type EmergencyAssignments } from "../../domain/EmergencyAssignment";

const report = (id: string, resolvedAt = 0): EmergencyReport => ({
  id, resolvedAt, ownerUid: "uid-9", ownerName: "Alex Example", createdAt: 5, mediaId: "", status: "", resolvedBy: "",
});
let send!: (reports: EmergencyReport[]) => void;
let fail!: (message: string) => void;
let assign!: (rows: NonNullable<EmergencyAssignments>) => void;
let failAssignments!: () => void;
const row = (data: Record<string, unknown>) => ({ one: parseEmergencyAssignment("one", data) });
beforeEach(() => {
  vi.clearAllMocks();
  mocks.acknowledged.clear();
  document.title = "Olive Branch Workspace";
  mocks.observe.mockImplementation(async (update: typeof send, error: typeof fail) => { send = update; fail = error; return mocks.stop; });
  mocks.assignments.mockImplementation(async (update: typeof assign, error: typeof failAssignments) => { assign = update; failAssignments = error; return mocks.stop; });
});
afterEach(cleanup);

it("sounds once for each new alert and shows no name", async () => {
  const view = render(<AdminLockAlerts username="admin_one" />);
  await act(async () => {});
  mocks.acknowledged.add("seen");
  act(() => send([report("seen"), report("done", 9)]));
  expect(mocks.tone).not.toHaveBeenCalled();
  act(() => send([report("new"), report("seen")]));
  act(() => send([report("new"), report("seen")]));
  expect(mocks.tone).toHaveBeenCalledOnce();
  expect(screen.getByRole("alert").textContent).toBe("New alert. Unlock to see it.");
  expect(document.title).toBe("(!) New alert · Olive Branch Workspace");
  expect(document.documentElement.outerHTML).not.toContain("Alex");
  act(() => send([report("new", 10)]));
  expect(document.title).toBe("Olive Branch Workspace");
  view.unmount();
  expect(mocks.stop).toHaveBeenCalledTimes(2);
});

it("says when alerts cannot be checked", async () => {
  render(<AdminLockAlerts />);
  await act(async () => {});
  act(() => fail("permission-denied for uid-9"));
  expect(screen.getByRole("alert").textContent).toBe("This tab cannot check for alerts. Unlock it to try again.");
});

it("sounds again each time an alert is repeated because nobody took it", async () => {
  render(<AdminLockAlerts />);
  await act(async () => {});
  mocks.acknowledged.add("one");
  act(() => send([report("one")]));
  expect(mocks.tone).not.toHaveBeenCalled();
  act(() => assign(row({ round: 2 })));
  act(() => assign(row({ round: 2 })));
  expect(mocks.tone).toHaveBeenCalledTimes(1);
  act(() => assign(row({ round: 3 })));
  expect(mocks.tone).toHaveBeenCalledTimes(2);
  expect(screen.getByRole("alert").textContent).toBe("New alert. Unlock to see it.");
  act(() => assign(row({ round: 3, assignedUid: "other" })));
  expect(screen.getByRole("alert").textContent).toBe("");
});

it("asks the administrator who has the emergency when an answer is due", async () => {
  render(<AdminLockAlerts />);
  await act(async () => {});
  act(() => { assign(row({ assignedUid: "me" })); send([report("one")]); });
  expect(mocks.tone).not.toHaveBeenCalled();
  act(() => assign(row({ assignedUid: "me", askedAt: 50 })));
  expect(mocks.tone).toHaveBeenCalledOnce();
});

it("says so when only repeated alerts cannot be checked, and still signals a new one", async () => {
  render(<AdminLockAlerts />);
  await act(async () => {});
  act(() => failAssignments());
  act(() => send([report("one")]));
  expect(mocks.tone).toHaveBeenCalledOnce();
  expect(screen.getByRole("alert").textContent).toContain("cannot check for alerts");
});
