// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Identity } from "../../../domain/DomainModels";
import {
  chatSenderName,
  formerStaffUids,
  membershipEventText,
  type Conversation,
} from "../../../services/MessagingService";
import { installDomMocks } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({ choose: vi.fn() }));

vi.mock("../../../services/LocalDataStore", () => ({
  database: Promise.resolve({ get: vi.fn(), put: vi.fn(), delete: vi.fn() }),
}));
vi.mock("../../../services/StaffShiftService", () => ({
  chooseTicketStaff: (...args: unknown[]) => mocks.choose(...args),
}));

import { StaffClockedOutPopup, StaffHandoverBar } from "./StaffHandover";

const owner = { uid: "u1", username: "owner", role: "USER" } as Identity;
const friend = { uid: "u2", username: "friend", role: "SAFE_CONTACT" } as Identity;
const ticket = (value: Partial<Conversation> = {}): Conversation => ({
  id: "t1", friendshipId: "t1", type: "SUPPORT", ownerUid: "u1", staffUid: "s1", adminUid: "",
  supportOrigin: "SUPPORT", supportTag: "SUPPORT", participantIds: ["u1", "s1"], participantUsernames: {},
  lastMessage: "", updatedAt: 0, closedAt: 0, ticketNumber: 3, staffClockedOutAt: 100,
  staffHandoverChoice: "", ...value,
});

describe("staff handover", () => {
  beforeEach(() => { installDomMocks(); vi.clearAllMocks(); });
  afterEach(cleanup);

  it("renders nothing while staff are on duty", () => {
    const { container } = render(<StaffHandoverBar conversation={ticket({ staffClockedOutAt: 0 })} identity={owner} />);
    expect(container.textContent).toBe("");
  });

  it("gives the owner both choices and other members only an information line", () => {
    const { rerender } = render(<StaffHandoverBar conversation={ticket()} identity={owner} />);
    expect(screen.getByRole("button", { name: "Wait for them" })).toBeTruthy();
    rerender(<StaffHandoverBar conversation={ticket({ staffHandoverChoice: "WAIT" })} identity={owner} />);
    expect(screen.queryByRole("button", { name: "Wait for them" })).toBeNull();
    expect(screen.getByRole("button", { name: "Request a staff member" })).toBeTruthy();
    rerender(<StaffHandoverBar conversation={ticket()} identity={friend} />);
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.getByText("The staff member for this chat has clocked out.")).toBeTruthy();
  });

  it("explains when nobody is available", async () => {
    mocks.choose.mockRejectedValue(Object.assign(new Error("x"), { code: "functions/failed-precondition" }));
    render(<StaffHandoverBar conversation={ticket()} identity={owner} />);
    fireEvent.click(screen.getByRole("button", { name: "Request a staff member" }));
    await waitFor(() => expect(screen.getByRole("alert").textContent).toMatch(/No staff member is free/));
    expect(mocks.choose).toHaveBeenCalledWith("t1", "request");
  });

  it("announces each clock out once", async () => {
    mocks.choose.mockResolvedValue({});
    const conversations = [ticket({ id: "popup" })];
    render(<StaffClockedOutPopup conversations={conversations} identity={owner} />);
    fireEvent.click(within(screen.getByRole("dialog", { hidden: true })).getByText("Accept someone new"));
    await waitFor(() => expect(screen.queryByRole("dialog", { hidden: true })).toBeNull());
    cleanup();
    render(<StaffClockedOutPopup conversations={conversations} identity={owner} />);
    expect(screen.queryByRole("dialog", { hidden: true })).toBeNull();
  });

  it("describes handover events and keeps earlier staff anonymous", () => {
    const event = { id: "e", action: "STAFF_CLOCKED_OUT" as const, actorUid: "s0", actorName: "real_name",
      participantUid: "", participantName: "", createdAt: 1 };
    expect(membershipEventText(ticket(), event, "USER")).toBe("Olive Staff clocked out");
    const former = formerStaffUids([{ kind: "membership", event }]);
    expect(chatSenderName(ticket(), { senderUid: "s0", senderUsername: "real_name" }, "USER", former))
      .toBe("Olive Staff");
  });
});
