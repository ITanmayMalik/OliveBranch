// @vitest-environment happy-dom
import { act, cleanup, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { emptyProfile } from "../../../domain/DomainModels";
import type { Conversation } from "../../../services/MessagingService";
import { renderWithSession } from "../../../test-utils/domTestHarness";

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

import { HOTLINE_WAIT_MS, SupportWaitNotice, unansweredSince } from "./SupportWait";

const ticket: Conversation = {
  id: "t", friendshipId: "", type: "SUPPORT", ownerUid: "owner", staffUid: "staff", adminUid: "", supportOrigin: "SUPPORT",
  supportTag: "SUPPORT", createdAt: 100, updatedAt: 900, closedAt: 0, lastMessage: "", participantIds: ["owner", "staff"],
  participantUsernames: {},
};
const from = (senderUid: string, clientSentAt: number) => ({ senderUid, clientSentAt });

afterEach(() => { cleanup(); vi.useRealTimers(); });

describe("waiting for support staff", () => {
  it("counts from the first message nobody answered", () => {
    expect(unansweredSince(ticket)).toBe(100);
    expect(unansweredSince({ ...ticket, staffUid: "" })).toBe(100);
    expect(unansweredSince(ticket, [from("owner", 200), from("staff", 300), from("owner", 400), from("owner", 500)])).toBe(400);
    expect(unansweredSince(ticket, [from("owner", 200), from("staff", 300)])).toBe(0);
    expect(unansweredSince({ ...ticket, staffClockedOutAt: 350 }, [from("owner", 200), from("staff", 300)])).toBe(350);
    expect(unansweredSince({ ...ticket, lastMessageId: "loading" })).toBe(0);
    expect(unansweredSince({ ...ticket, closedAt: 1 })).toBe(0);
    expect(unansweredSince({ ...ticket, type: "DIRECT" })).toBe(0);
  });

  it("shows lines of the own province after the wait, without promising an answer", () => {
    vi.useFakeTimers();
    const profile = { ...emptyProfile("user_one", "USER"), region: "AB" };
    const { session, container } = renderWithSession(<SupportWaitNotice since={Date.now()} />, { profile });
    act(() => { vi.advanceTimersByTime(HOTLINE_WAIT_MS - 1000); });
    expect(screen.queryAllByRole("link")).toHaveLength(0);
    act(() => { vi.advanceTimersByTime(2000); });
    expect(screen.getByRole("status").textContent).toContain("Nobody has answered yet");
    expect(screen.getByRole("link", { name: /^Call True North, 1-877-934-6634/ }).getAttribute("href")).toBe("tel:18779346634");
    expect(screen.getByRole("link", { name: "911" })).toBeTruthy();
    expect(container.textContent).not.toMatch(/on the way|soon|shortly|in a moment/i);
    screen.getByRole("button", { name: "See all hotlines" }).click();
    expect(session.setPage).toHaveBeenCalledWith("Hotlines");
  });

  it("gives a general number when the province is unknown and no hotline page to Safe Contacts", () => {
    renderWithSession(<SupportWaitNotice since={1} />, { profile: emptyProfile("friend", "SAFE_CONTACT") });
    expect(screen.getByRole("link", { name: "211 Canada" }).getAttribute("href")).toBe("tel:211");
    expect(screen.queryByRole("button", { name: "See all hotlines" })).toBeNull();
  });
});
