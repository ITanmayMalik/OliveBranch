// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const mocks = vi.hoisted(() => ({
  phase: "safe", role: "USER", devices: [] as unknown[], listError: null as unknown,
  confirm: vi.fn(async (_id: string) => {}), remove: vi.fn(async (_id: string, _password: string) => {}),
  closed: vi.fn(async () => false), signOut: vi.fn(async () => {}),
  reconnect: vi.fn(async (_password: string) => {}), change: vi.fn(async (_current: string, _next: string) => {}), changed: null as null | (() => void),
}));
vi.mock("../../services/AccountService", () => ({
  accounts: { identity: { uid: "u1" }, changePassword: (current: string, next: string) => mocks.change(current, next) },
  observeAccountChanges: async (_uid: string, onChange: () => void) => { mocks.changed = onChange; return () => {}; },
}));
vi.mock("../../services/AccountDevicesService", () => {
  class SignedOutError extends Error { constructor(readonly removed: boolean) { super("signed out"); } }
  return {
    SignedOutError, accountClosed: () => mocks.closed(),
    listDevices: async () => { if (mocks.listError) throw mocks.listError; return mocks.devices; },
    confirmDevice: (id: string) => mocks.confirm(id), removeDevice: (id: string, password: string) => mocks.remove(id, password),
    reconnect: (password: string) => mocks.reconnect(password), onDevicesChanged: () => () => {},
    sessionEnded: (error: { code?: string }) => error.code === "functions/unauthenticated",
  };
});
vi.mock("../../session/SessionProvider", () => ({
  useSession: () => ({ cloudMode: true, phase: mocks.phase, profile: { role: mocks.role, username: "amy_user" }, signOut: mocks.signOut, record: async () => {} }),
}));

import { SignedOutError } from "../../services/AccountDevicesService";
import { AccountDevicesPanel, NewDeviceWarning } from "./AccountDevices";

const device = (id: string, extra = {}) =>
  ({ id, kind: "login", platform: "WEB", name: `Browser ${id}`, firstSeenAt: 1, lastSeenAt: 2, thisDevice: false, warn: false, ...extra });

beforeEach(() => {
  HTMLDialogElement.prototype.showModal ??= function showModal(this: HTMLDialogElement) { this.open = true; };
  HTMLDialogElement.prototype.close ??= function close(this: HTMLDialogElement) { this.open = false; };
  Object.assign(mocks, { phase: "safe", role: "USER", listError: null, devices: [device("1", { thisDevice: true }), device("2", { warn: true })] });
  mocks.confirm.mockReset().mockResolvedValue(undefined); mocks.remove.mockReset().mockResolvedValue(undefined);
  mocks.closed.mockReset().mockResolvedValue(false); mocks.signOut.mockReset().mockResolvedValue(undefined);
  mocks.reconnect.mockReset().mockResolvedValue(undefined);
  mocks.change.mockReset().mockResolvedValue(undefined);
});
afterEach(cleanup);
const enterPassword = () => fireEvent.change(screen.getByLabelText("Account password"), { target: { value: "Pass123!" } });

describe("account devices on the web", () => {
  it("warns inside the open app until the person answers", async () => {
    render(<NewDeviceWarning />);
    expect(await screen.findByText(/Browser 2/)).toBeTruthy();
    fireEvent.click(screen.getByText("Yes, this was me"));
    await waitFor(() => expect(screen.queryByText(/Browser 2/)).toBeNull());
    expect(mocks.confirm).toHaveBeenCalledWith("2");
  });

  it("keeps the warning when the answer was not saved", async () => {
    mocks.confirm.mockRejectedValue(new Error("offline"));
    render(<NewDeviceWarning />);
    fireEvent.click(await screen.findByText("Yes, this was me"));
    expect(await screen.findByText(/was not saved/)).toBeTruthy();
    expect(screen.getByText(/Browser 2/)).toBeTruthy();
  });

  it("shows nothing on a cover, at the PIN or before sign-in", async () => {
    for (const phase of ["public", "pin", "setup"]) {
      mocks.phase = phase;
      const { container, unmount } = render(<NewDeviceWarning />);
      await act(async () => { await new Promise((resolve) => setTimeout(resolve, 600)); });
      expect(container.innerHTML).toBe("");
      unmount();
    }
  });

  it("lists every device and explains the limits before removing one", async () => {
    const notice = vi.fn();
    mocks.devices.push(device("3", { kind: "key", name: "", platform: "" }));
    render(<AccountDevicesPanel onNotice={notice} />);
    expect(await screen.findByText(/This device/)).toBeTruthy();
    expect(screen.getByText("Unknown device")).toBeTruthy();
    expect(screen.queryByLabelText("Remove Browser 1")).toBeNull();
    fireEvent.click(screen.getByLabelText("Remove Browser 2"));
    expect(screen.getByText(/must sign in again too/)).toBeTruthy();
    expect(screen.getByText(/cannot send an SOS/)).toBeTruthy();
    expect(screen.getByText(/may keep messages, files and chat keys/)).toBeTruthy();
    expect(mocks.remove).not.toHaveBeenCalled();
    enterPassword();
    fireEvent.click(screen.getByText("Remove device"));
    await waitFor(() => expect(notice).toHaveBeenCalledWith(expect.stringMatching(/change your password/)));
    expect(mocks.remove).toHaveBeenCalledWith("2", "Pass123!");
  });

  it("stays open and asks for the password when this browser was left signed out", async () => {
    const notice = vi.fn();
    mocks.remove.mockRejectedValue(new SignedOutError(true));
    render(<AccountDevicesPanel onNotice={notice} />);
    fireEvent.click(await screen.findByLabelText("Remove Browser 2"));
    enterPassword();
    fireEvent.click(screen.getByText("Remove device"));
    expect(await screen.findByText("This browser is signed out")).toBeTruthy();
    expect(notice).not.toHaveBeenCalled();
    enterPassword();
    fireEvent.click(screen.getByText("Sign in"));
    await waitFor(() => expect(notice).toHaveBeenCalled());
    expect(mocks.reconnect).toHaveBeenCalledWith("Pass123!");
  });

  it("asks for the password when another device ended this session", async () => {
    mocks.listError = { code: "functions/unauthenticated" };
    render(<NewDeviceWarning />);
    expect(await screen.findByText("Sign in again")).toBeTruthy();
    expect(mocks.signOut).not.toHaveBeenCalled();
  });

  it("closes the page of a removed staff member without asking for a password", async () => {
    Object.assign(mocks, { phase: "portal", role: "STAFF", listError: { code: "functions/unauthenticated" } });
    mocks.closed.mockResolvedValue(true);
    render(<NewDeviceWarning />);
    await waitFor(() => expect(mocks.signOut).toHaveBeenCalledTimes(1));
    expect(screen.queryByText("Sign in again")).toBeNull();
  });

  const fill = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } });

  it("offers a password change after a removal, and can be declined", async () => {
    const notice = vi.fn();
    render(<AccountDevicesPanel onNotice={notice} />);
    fireEvent.click(await screen.findByLabelText("Remove Browser 2"));
    enterPassword();
    fireEvent.click(screen.getByText("Remove device"));
    expect(await screen.findByText("Change your password?")).toBeTruthy();
    fireEvent.click(screen.getByText("Not now"));
    expect(screen.queryByText("Change your password?")).toBeNull();
    expect(mocks.change).not.toHaveBeenCalled();
  });

  it("offers a password change to someone who was signed out by another device", async () => {
    mocks.listError = { code: "functions/unauthenticated" };
    render(<NewDeviceWarning />);
    await screen.findByText("Sign in again");
    enterPassword();
    fireEvent.click(screen.getByText("Sign in"));
    expect(await screen.findByText(/did not remove a device yourself/)).toBeTruthy();
    fill("Current password", "Pass123!");
    fill("New password", "Newer456!");
    fill("Confirm new password", "Newer456!");
    fireEvent.click(screen.getByText("Change password"));
    await waitFor(() => expect(mocks.change).toHaveBeenCalledWith("Pass123!", "Newer456!"));
    expect(await screen.findByText("Password updated.")).toBeTruthy();
  });
});
