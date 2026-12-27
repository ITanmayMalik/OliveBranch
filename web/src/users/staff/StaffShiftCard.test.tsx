// @vitest-environment happy-dom
import { cleanup, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { nextTimeOfDay, timeLeftLabel, type StaffShift } from "../../services/StaffShiftService";
import { installDomMocks, renderWithSession } from "../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  status: vi.fn(),
  start: vi.fn(),
  clockOut: vi.fn(),
}));

vi.mock("../../services/LocalDataStore", () => ({
  database: Promise.resolve({ get: vi.fn(), put: vi.fn(), delete: vi.fn() }),
}));
vi.mock("../../session/SessionProvider", async () => {
  const { useSession } = await import("../../session/SessionContext");
  return { useSession };
});
vi.mock("../../services/AccountService", () => ({ cloudMode: true, firebase: vi.fn() }));
vi.mock("../../services/StaffShiftService", async () => ({
  ...(await vi.importActual<typeof import("../../services/StaffShiftService")>("../../services/StaffShiftService")),
  staffShiftStatus: () => mocks.status(),
  startStaffShift: (endsAt: number) => mocks.start(endsAt),
  clockOutStaffShift: () => mocks.clockOut(),
}));

import { StaffShiftCard } from "./StaffShiftCard";

const MINUTE = 60_000;
const shift = (value: Partial<StaffShift>): StaffShift =>
  ({ available: true, shiftEndsAt: 0, clockedOutAt: 0, openChats: 0, ...value });
const button = (name: RegExp | string) => screen.getByRole("button", { name }) as HTMLButtonElement;

describe("StaffShiftCard", () => {
  beforeEach(() => { installDomMocks(); vi.clearAllMocks(); });
  afterEach(cleanup);

  it("starts a shift from a quick end time", async () => {
    mocks.status.mockResolvedValue(shift({}));
    mocks.start.mockImplementation(async (endsAt: number) => shift({ shiftEndsAt: endsAt }));
    renderWithSession(<StaffShiftCard />);
    await screen.findByText("Start your shift");
    const before = Date.now();
    fireEvent.click(button(/^8 hours/));
    await screen.findByText(/On shift until/);
    expect(mocks.start.mock.calls[0][0]).toBeGreaterThanOrEqual(before + 8 * 60 * MINUTE);
  });

  it("starts a shift that ends at a chosen time", async () => {
    mocks.status.mockResolvedValue(shift({}));
    mocks.start.mockImplementation(async (endsAt: number) => shift({ shiftEndsAt: endsAt }));
    renderWithSession(<StaffShiftCard />);
    fireEvent.click(await screen.findByRole("button", { name: "Start shift" }));
    expect(screen.getByRole("alert").textContent).toMatch(/within the next 16 hours/);
    expect(mocks.start).not.toHaveBeenCalled();
    // The wheels stand at the full hour before eight hours from now.
    fireEvent.click(screen.getByLabelText("Or end at"));
    fireEvent.click(button("Done"));
    expect(screen.queryByRole("alert")).toBeNull();
    fireEvent.click(button("Start shift"));
    await screen.findByText(/On shift until/);
    const endsAt = mocks.start.mock.calls[0][0] as number;
    expect(new Date(endsAt).getMinutes()).toBe(0);
    expect(endsAt - Date.now()).toBeGreaterThan(6.9 * 60 * MINUTE);
    expect(endsAt - Date.now()).toBeLessThanOrEqual(8 * 60 * MINUTE);
  });

  it("keeps clock out disabled until ten minutes before the end", async () => {
    mocks.status.mockResolvedValue(shift({ shiftEndsAt: Date.now() + 60 * MINUTE }));
    renderWithSession(<StaffShiftCard />);
    await screen.findByText(/On shift until/);
    expect(button("Clock out").disabled).toBe(true);
    expect(screen.getByText(/Clock out opens at/)).toBeTruthy();
  });

  it("confirms before clocking out and then welcomes the staff member back", async () => {
    mocks.status.mockResolvedValue(shift({ shiftEndsAt: Date.now() + 5 * MINUTE, openChats: 2 }));
    mocks.clockOut.mockResolvedValue(shift({ clockedOutAt: Date.now(), openChats: 2 }));
    const onChange = vi.fn();
    renderWithSession(<StaffShiftCard onChange={onChange} />);
    await screen.findByText(/On shift until/);
    fireEvent.click(button("Clock out"));
    expect(mocks.clockOut).not.toHaveBeenCalled();
    fireEvent.click(within(screen.getByRole("dialog", { hidden: true })).getByText("Yes, clock out"));
    await screen.findByText("Welcome back");
    await waitFor(() => expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ openChats: 2 })));
  });

  it("formats remaining time and rolls a past time of day to tomorrow", () => {
    expect(timeLeftLabel(125 * MINUTE, 0)).toBe("2 h 5 min left");
    expect(timeLeftLabel(0, 1)).toBe("Your shift time is over");
    const noon = new Date(2026, 0, 1, 12).getTime();
    expect(nextTimeOfDay("11:00", noon) - noon).toBe(23 * 60 * MINUTE);
    expect(nextTimeOfDay("", noon)).toBe(0);
  });
});
