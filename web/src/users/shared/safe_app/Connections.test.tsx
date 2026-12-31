// @vitest-environment happy-dom
import { cleanup, fireEvent, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Conversation } from "../../../services/MessagingService";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const call = vi.hoisted(() => vi.fn());
vi.mock("../../../services/AccountService", () => ({
  accounts: { identity: { uid: "ann" } },
  firebase: async () => ({ functions: {}, auth: null, db: {} }),
}));
vi.mock("firebase/functions", () => ({ httpsCallable: (_: unknown, name: string) => (data: unknown) => call(name, data) }));
vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

import { BlockedPeopleDialog, ConnectionDialog, connectionOther } from "./Connections";
import { callProtected } from "../../../services/FriendInviteService";

const person = { uid: "bob", name: "bob_b" };
const chat = (over: object) => ({
  id: "ann--bob", type: "DIRECT", participantIds: ["ann", "bob"], participantUsernames: { ann: "ann_a", bob: "bob_b" },
  closedAt: 0, ...over,
}) as unknown as Conversation;

describe("removing and blocking someone", () => {
  beforeEach(() => { installDomMocks(); call.mockReset(); });
  afterEach(cleanup);

  it("offers it only for a private chat between two people", () => {
    expect(connectionOther(chat({}), { uid: "ann", role: "USER" })).toEqual(person);
    expect(connectionOther(chat({}), { uid: "ann", role: "SAFE_CONTACT" })).toEqual(person);
    expect(connectionOther(chat({}), { uid: "ann", role: "STAFF" })).toBeNull();
    expect(connectionOther(chat({ id: "ticket", type: "SUPPORT" }), { uid: "ann", role: "USER" })).toBeNull();
    expect(connectionOther(chat({ id: "group" }), { uid: "ann", role: "USER" })).toBeNull();
  });

  it("explains first, never calls a failure done, and then names what is left", async () => {
    const onClose = vi.fn();
    renderWithSession(<ConnectionDialog request={{ person, block: false }} role="USER" onClose={onClose} />);
    const text = screen.getByRole("dialog").textContent ?? "";
    for (const part of ["Live location", "safety plans", "Notes, photos", "Check-in", "they may notice", "fear them", "SOS keeps working"]) {
      expect(text).toContain(part);
    }
    expect(call).not.toHaveBeenCalled();
    call.mockRejectedValueOnce(new Error("offline"));
    fireEvent.click(screen.getByRole("button", { name: "Remove" }));
    expect((await screen.findByRole("alert")).textContent).toContain("not finished");
    call.mockResolvedValueOnce({ data: { done: true, groups: [{ conversationId: "g", names: ["bob_b", "cy"] }], checkIn: "nobody" } });
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    await screen.findByText("bob_b was removed");
    expect(call).toHaveBeenLastCalledWith("connectionRemove", { uid: "bob" });
    expect(screen.getByText("bob_b, cy")).toBeTruthy();
    expect(screen.getByText(/nobody is left to alert/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "OK" }));
    expect(onClose).toHaveBeenCalled();
  });

  it("treats an answer without a clear done as not finished", async () => {
    call.mockResolvedValue({ data: {} });
    renderWithSession(<ConnectionDialog request={{ person, block: true }} role="SAFE_CONTACT" onClose={vi.fn()} />);
    expect(screen.queryByText(/SOS keeps working/)).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Block" }));
    await screen.findByRole("alert");
    expect(call).toHaveBeenCalledWith("connectionBlock", { uid: "bob" });
  });

  it("lists blocked people and unblocks after a question", async () => {
    call.mockResolvedValueOnce({ data: { people: [{ uid: "bob", username: "bob_b", blockedAt: 1 }] } });
    renderWithSession(<BlockedPeopleDialog onClose={vi.fn()} />);
    fireEvent.click(await screen.findByRole("button", { name: "Unblock bob_b" }));
    expect(screen.getByRole("dialog").textContent).toContain("does not reconnect you");
    call.mockResolvedValueOnce({ data: { done: true } });
    fireEvent.click(screen.getByRole("button", { name: "Unblock" }));
    await screen.findByText("You have not blocked anyone.");
    expect(call).toHaveBeenLastCalledWith("connectionUnblock", { uid: "bob" });
  });

  it("does not show a failed load as an empty list", async () => {
    call.mockRejectedValueOnce(new Error("offline"));
    renderWithSession(<BlockedPeopleDialog onClose={vi.fn()} />);
    await screen.findByRole("alert");
    expect(screen.queryByText("You have not blocked anyone.")).toBeNull();
  });

  it("tells the blocker why a code does not work", async () => {
    call.mockRejectedValueOnce(Object.assign(new Error("x"), { code: "functions/failed-precondition", details: { reason: "blocked_by_you" } }));
    await expect(callProtected("friendInviteClaim", {})).rejects.toThrow("Unblock them");
  });
});
