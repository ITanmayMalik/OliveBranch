// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useState } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyHistory, type Entry } from "../../../domain/DomainModels";
import type { BrowserDocument } from "../../../services/MediaService";
import type { ChatMembershipEvent, Conversation, Message, Request } from "../../../services/MessagingService";
import { createMockSession, installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  identity: { uid: "uid-1", username: "user_one", role: "USER" as const } as {
    uid: string;
    username: string;
    role: "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
  },
  cloudMode: true,
  lockedIdentity: null as object | null,
  register: vi.fn(async (..._args: unknown[]) => {}),
  prepareSupportTickets: vi.fn(async () => {}),
  subscribeSocial: vi.fn(async (..._args: unknown[]) => () => {}),
  subscribeConversations: vi.fn(async (..._args: unknown[]) => () => {}),
  roomKey: vi.fn(async (..._args: unknown[]) => ({}) as CryptoKey),
  subscribeMessages: vi.fn(async (..._args: unknown[]) => () => {}),
  acceptRequest: vi.fn(async (..._args: unknown[]) => {}),
  dismissRequest: vi.fn(async (..._args: unknown[]) => {}),
  sendMessage: vi.fn(async (..._args: unknown[]) => {}),
  unsendMessage: vi.fn(async (..._args: unknown[]) => {}),
  removeTicketFriend: vi.fn(async (..._args: unknown[]) => {}),
  requestStaffForChat: vi.fn(async (..._args: unknown[]) => "support-new"),
  createFriendInvite: vi.fn(async (..._args: unknown[]) => ({ code: "", link: "", expiresAt: 0 })),
  activeFriendInvite: vi.fn(async (..._args: unknown[]): Promise<{ code: string; link: string; expiresAt: number } | null> => null),
  claimFriendInvite: vi.fn(async (..._args: unknown[]) => ({ username: "" })),
  subscribeFriendInvite: vi.fn(async (..._args: unknown[]) => () => {}),
  listBrowserDocuments: vi.fn(async (..._args: unknown[]): Promise<BrowserDocument[]> => []),
  loadBrowserDocumentById: vi.fn(async (..._args: unknown[]): Promise<BrowserDocument | null> => null),
  openBrowserDocument: vi.fn(async (..._args: unknown[]) => "blob:media"),
  uploadBrowserDocument: vi.fn(async (..._args: unknown[]) => "voice-media-1"),
  prepareVoiceMessage: vi.fn(async (..._args: unknown[]) => ({ body: "OLIVE_VOICE:voice-media-1" })),
  publishVoiceMessage: vi.fn(async (..._args: unknown[]) => {}),
  openVoiceMessage: vi.fn(async (..._args: unknown[]) => "blob:voice-play"),
  loadSharedPrivateEntry: vi.fn(async (..._args: unknown[]): Promise<Entry | null> => null),
  timelineItems: [] as Array<
    | { kind: "message"; message: Message }
    | { kind: "membership"; event: ChatMembershipEvent }
  >,
  ticketHistory: [] as ChatMembershipEvent[],
}));

vi.mock("../../../services/LocalDataStore", () => ({
  database: Promise.resolve({ get: vi.fn(), put: vi.fn(), delete: vi.fn() }),
}));

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

vi.mock("../../../services/AccountService", () => ({
  get cloudMode() {
    return mocks.cloudMode;
  },
  accounts: {
    get lockedIdentity() {
      return mocks.lockedIdentity;
    },
    get identity() {
      return mocks.identity;
    },
  },
}));

vi.mock("../../../services/MessagingService", async () => {
  const actual = await vi.importActual<typeof import("../../../services/MessagingService")>("../../../services/MessagingService");
  return {
    ...actual,
    register: (...args: unknown[]) => mocks.register(...args),
    prepareSupportTickets: () => mocks.prepareSupportTickets(),
    subscribeSocial: (...args: unknown[]) => mocks.subscribeSocial(...args),
    subscribeConversations: (...args: unknown[]) => mocks.subscribeConversations(...args),
    roomKey: (...args: unknown[]) => mocks.roomKey(...args),
    subscribeDeviceWarning: async () => () => {},
    subscribeMessages: (...args: unknown[]) => mocks.subscribeMessages(...args),
    acceptRequest: (...args: unknown[]) => mocks.acceptRequest(...args),
    dismissRequest: (...args: unknown[]) => mocks.dismissRequest(...args),
    sendMessage: (...args: unknown[]) => mocks.sendMessage(...args),
    unsendMessage: (...args: unknown[]) => mocks.unsendMessage(...args),
    removeTicketFriend: (...args: unknown[]) => mocks.removeTicketFriend(...args),
    requestStaffForChat: (...args: unknown[]) => mocks.requestStaffForChat(...args),
  };
});

vi.mock("../../../services/FriendInviteService", () => ({
  createFriendInvite: (...args: unknown[]) => mocks.createFriendInvite(...args),
  claimFriendInvite: (...args: unknown[]) => mocks.claimFriendInvite(...args),
  subscribeFriendInvite: (...args: unknown[]) => mocks.subscribeFriendInvite(...args),
}));

vi.mock("../../../services/ActiveFriendInvite", () => ({
  activeFriendInvite: (...args: unknown[]) => mocks.activeFriendInvite(...args),
}));

vi.mock("../../../services/MediaService", () => ({
  listBrowserDocuments: (...args: unknown[]) => mocks.listBrowserDocuments(...args),
  loadBrowserDocumentById: (...args: unknown[]) => mocks.loadBrowserDocumentById(...args),
  openBrowserDocument: (...args: unknown[]) => mocks.openBrowserDocument(...args),
  uploadBrowserDocument: (...args: unknown[]) => mocks.uploadBrowserDocument(...args),
  prepareVoiceMessage: (...args: unknown[]) => mocks.prepareVoiceMessage(...args),
  publishVoiceMessage: (...args: unknown[]) => mocks.publishVoiceMessage(...args),
  openVoiceMessage: (...args: unknown[]) => mocks.openVoiceMessage(...args),
}));

vi.mock("../../../services/SharedPrivateEntryService", () => ({
  loadSharedPrivateEntry: (...args: unknown[]) => mocks.loadSharedPrivateEntry(...args),
}));

vi.mock("../useChatTimeline", () => ({
  useChatDeviceKey: () => false,
  useChatTimeline: () => mocks.timelineItems,
  useMembershipHistory: () => mocks.ticketHistory,
}));

vi.mock("../../../components/BlurredDocumentPreview", () => ({
  BlurredDocumentPreview: ({ documentId }: { documentId?: string }) => <div>Blur:{documentId}</div>,
  NoteAttachmentPreviewGrid: ({ attachmentIds, onOpen }: { attachmentIds?: string[]; onOpen?: (id: string) => void }) => (
    <div>
      {attachmentIds?.map((id) => (
        <button key={id} type="button" onClick={() => onOpen?.(id)}>
          Attach:{id}
        </button>
      ))}
    </div>
  ),
}));

import { SessionContext } from "../../../session/SessionContext";
import Messages from "./FriendsAndMessagesPage";
import { FriendInviteControls, InviteCodeEntry } from "./FriendInviteControls";
import { chatDay, inboxTime, initials } from "./InboxParts";
import { SafeMediaViewer } from "./SafeMediaViewer";
import { VoiceMessageBubble, VoiceMessageComposer } from "./VoiceMessages";
import { WalkthroughActionContext, WalkthroughCoachmark } from "./WalkthroughCoachmark";

const dmConv: Conversation = {
  id: "dm-1",
  friendshipId: "fr-dm",
  type: "DIRECT",
  ownerUid: "uid-1",
  staffUid: "",
  adminUid: "",
  supportOrigin: "",
  supportTag: "",
  updatedAt: 1000,
  closedAt: 0,
  participantIds: ["uid-1", "friend-1"],
  participantUsernames: { "uid-1": "user_one", "friend-1": "sam" },
  lastMessage: "Hello",
};

const ticketConv: Conversation = {
  id: "ticket-1",
  friendshipId: "",
  type: "SUPPORT",
  ownerUid: "uid-1",
  staffUid: "staff-1",
  adminUid: "",
  supportOrigin: "SUPPORT",
  supportTag: "SUPPORT",
  updatedAt: 2000,
  closedAt: 0,
  ticketNumber: 12,
  participantIds: ["uid-1", "staff-1", "friend-1"],
  participantUsernames: { "uid-1": "user_one", "staff-1": "Olive Staff", "friend-1": "sam" },
  lastMessage: "Support active",
};

const sharedDoc: BrowserDocument = {
  id: "doc-1",
  name: "photo.jpg",
  mimeType: "image/jpeg",
  ownerUid: "uid-1",
  createdAt: 1000,
  approved: true,
  approvalMessage: "",
  ciphertextSize: 120,
  ciphertextSha256: "a".repeat(64),
  evidence: false,
};

describe("FriendsAndMessagesPage, FriendInviteControls, and VoiceMessages", () => {
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    mocks.identity = { uid: "uid-1", username: "user_one", role: "USER" };
    mocks.cloudMode = true;
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn(async () => {}) },
    });
    mocks.createFriendInvite.mockResolvedValue({
      code: "INV12345",
      link: "https://yourolivebranch.ca/get?invite=INV12345",
      expiresAt: Date.now() + 60_000,
    });
    mocks.activeFriendInvite.mockResolvedValue(null);
    mocks.subscribeFriendInvite.mockResolvedValue(() => {});
    mocks.subscribeSocial.mockImplementation(async (_uid, cb) => {
      (cb as (s: { friends: []; incoming: Request[]; outgoing: Request[] }) => void)({
        friends: [],
        incoming: [{ id: "req-1", senderUid: "f2", senderUsername: "alex", recipientUid: "uid-1", recipientUsername: "user_one", friendshipId: "fr-1" }],
        outgoing: [{ id: "req-2", senderUid: "uid-1", senderUsername: "user_one", recipientUid: "f3", recipientUsername: "pat", friendshipId: "fr-2" }],
      });
      return () => {};
    });
    mocks.subscribeConversations.mockImplementation(async (_uid, cb) => {
      (cb as (c: Conversation[]) => void)([dmConv, ticketConv, { ...dmConv, id: "dm-arch", closedAt: 999 }]);
      return () => {};
    });
    mocks.subscribeMessages.mockImplementation(async (_cid, _key, cb) => {
      (cb as (m: Message[]) => void)([
        { id: "m1", senderUid: "uid-1", senderUsername: "user_one", body: "Hello there", deleted: false, clientSentAt: 1000 },
        { id: "m2", senderUid: "friend-1", senderUsername: "sam", body: "[Shared doc](olive://media/doc-1)", deleted: false, clientSentAt: 2000 },
        { id: "m3", senderUid: "friend-1", senderUsername: "sam", body: "[Shared note](olive://note/note-shared)", deleted: false, clientSentAt: 3000 },
        { id: "m4", senderUid: "friend-1", senderUsername: "sam", body: "[Voice](olive://voice/voice-1)", deleted: false, clientSentAt: 4000 },
      ]);
      return () => {};
    });
    mocks.loadBrowserDocumentById.mockResolvedValue(sharedDoc);
    mocks.timelineItems = [
      { kind: "message", message: { id: "m1", senderUid: "uid-1", senderUsername: "user_one", body: "Hello there", deleted: false, clientSentAt: 1000 } },
      { kind: "message", message: { id: "m2", senderUid: "friend-1", senderUsername: "sam", body: "SHARED_MEDIA:doc-1:photo.jpg", deleted: false, clientSentAt: 2000 } },
      { kind: "message", message: { id: "m3", senderUid: "friend-1", senderUsername: "sam", body: "SHARED_INCIDENT:note-shared:MyNote", deleted: false, clientSentAt: 3000 } },
      { kind: "message", message: { id: "m4", senderUid: "friend-1", senderUsername: "sam", body: "SHARED_VOICE:voice-1:Voice", deleted: false, clientSentAt: 4000 } },
      {
        kind: "membership",
        event: { id: "ev-1", action: "ADDED", actorUid: "uid-1", actorName: "user_one", participantUid: "friend-1", participantName: "sam", createdAt: 1500 },
      },
    ];
    mocks.ticketHistory = [
      { id: "ev-1", action: "ADDED", actorUid: "uid-1", actorName: "user_one", participantUid: "friend-1", participantName: "sam", createdAt: 1500 },
    ];
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("protects tour forms while preserving the dialog exit and restores controls on skip", () => {
    const save = vi.fn();
    const exit = vi.fn();
    const page = (step: string | null) => <>
      <main id="main">
        <div data-walkthrough-id="active-modal">
          <form onSubmit={event => { event.preventDefault(); save(); }}>
            <button type="submit">Save contact</button>
          </form>
          <button className="modal-exit" onClick={exit}>Quick Exit</button>
        </div>
      </main>
      <WalkthroughCoachmark role="USER" activeStepId={step} onAdvance={vi.fn()}
        onOpenContents={vi.fn()} onSkip={vi.fn()} />
    </>;
    const view = render(page("contacts_add_modal"));
    const button = screen.getByText("Save contact");
    expect(button.hasAttribute("inert")).toBe(true);
    fireEvent.submit(button.closest("form")!);
    expect(save).not.toHaveBeenCalled();
    fireEvent.click(screen.getByText("Quick Exit"));
    expect(exit).toHaveBeenCalledOnce();
    view.rerender(page(null));
    expect(button.hasAttribute("inert")).toBe(false);
    fireEvent.submit(button.closest("form")!);
    expect(save).toHaveBeenCalledOnce();
  });

  it("shows the shared chat UI without live services and returns directly to tickets", () => {
    const tour = (stepId: string, action: string) => (
      <WalkthroughActionContext.Provider value={{ stepId, action }}>
        <Messages />
      </WalkthroughActionContext.Provider>
    );
    const view = renderWithSession(tour("chat_in_chat_tools", "messages_tab_dms"));
    const chat = screen.getByText("Example chat").closest(".messages-layout.chat-open")!;
    expect(chat.hasAttribute("inert")).toBe(true);
    expect(chat.querySelector(".friend-row.selected")?.textContent).toContain("Sam");
    expect(chat.querySelectorAll(".chat-message time")).toHaveLength(7);
    expect(chat.querySelectorAll(".chat-message.own")).toHaveLength(3);
    fireEvent.click(chat.querySelector(".voice-control")!);
    fireEvent.submit(chat.querySelector(".chat-compose")!);
    expect(mocks.sendMessage).not.toHaveBeenCalled();
    expect(mocks.register).not.toHaveBeenCalled();
    expect(mocks.activeFriendInvite).not.toHaveBeenCalled();
    expect(mocks.roomKey).not.toHaveBeenCalled();
    expect(mocks.subscribeConversations).not.toHaveBeenCalled();
    view.rerender(<SessionContext.Provider value={view.session}>{tour("chat_tickets_tab", "messages_tab_tickets")}</SessionContext.Provider>);
    expect(screen.queryByText("Example chat")).toBeNull();
    expect(screen.getByRole("tab", { name: "Ticket chats" }).getAttribute("aria-selected")).toBe("true");
  });

  it("drives FriendInviteControls and InviteCodeEntry", async () => {
    mocks.claimFriendInvite
      .mockResolvedValueOnce({ username: "pat" })
      .mockRejectedValueOnce(new Error("Expired code"));

    renderWithSession(
      <WalkthroughActionContext.Provider value={{ stepId: "msg-inv", action: "messages_open_invite" }}>
        <FriendInviteControls />
      </WalkthroughActionContext.Provider>,
    );

    expect(screen.getByText("000 000").closest("[inert]")).toBeTruthy();
    fireEvent.click(screen.getByText("Refresh invite code"));
    fireEvent.submit(screen.getByLabelText(/Have an invite code/i).closest("form")!);
    expect(mocks.createFriendInvite).not.toHaveBeenCalled();
    expect(mocks.claimFriendInvite).not.toHaveBeenCalled();
    expect(mocks.activeFriendInvite).not.toHaveBeenCalled();
    cleanup();
    renderWithSession(<FriendInviteControls />);
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    await waitFor(() => expect(screen.getByText("INV12345")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Copy code" }));
    await waitFor(() => expect(screen.getByText("Copied.")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Refresh invite code" }));
    await waitFor(() => expect(mocks.createFriendInvite).toHaveBeenCalledWith(true));

    cleanup();
    renderWithSession(<InviteCodeEntry />);
    const input = screen.getByLabelText(/Have an invite code/i);
    fireEvent.change(input, { target: { value: "CODE1" } });
    fireEvent.submit(input.closest("form")!);
    await waitFor(() => expect(screen.getByText(/Connected with pat/i)).toBeTruthy());

    fireEvent.change(input, { target: { value: "BAD" } });
    fireEvent.submit(input.closest("form")!);
    await waitFor(() => expect(screen.getByText("Expired code")).toBeTruthy());
  });

  it("opens the invite sheet at once with a code that still works, and does not ask for it again", async () => {
    mocks.activeFriendInvite.mockResolvedValue({
      code: "12345678", link: "https://yourolivebranch.ca/get/?invite=12345678", expiresAt: Date.now() + 60_000,
    });
    renderWithSession(<FriendInviteControls />);
    await waitFor(() => expect(mocks.subscribeFriendInvite).toHaveBeenCalled());
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(screen.getByText("1234 5678")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Copy code" }));
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith("12345678");
    fireEvent.click(screen.getByRole("button", { name: "Copy link" }));
    expect(navigator.clipboard.writeText).toHaveBeenCalledWith("https://yourolivebranch.ca/get/?invite=12345678");
    fireEvent.click(screen.getByRole("button", { name: "Show QR code" }));
    await waitFor(() => expect(screen.getByRole("img", { name: "QR code for your invite link" })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(screen.getByText("1234 5678")).toBeTruthy();
    expect(mocks.createFriendInvite).not.toHaveBeenCalled();

    // A used code is never shown again.
    act(() => (mocks.subscribeFriendInvite.mock.calls[0][1] as (value: object) => void)({ code: "12345678", claimedBy: "friend" }));
    expect(screen.queryByText("1234 5678")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    await waitFor(() => expect(screen.getByText("INV12345")).toBeTruthy());
    expect(mocks.createFriendInvite).toHaveBeenCalledTimes(1);
  });

  it("never shows one account's code to another, even when it arrives late", async () => {
    let deliver!: (value: { code: string; link: string; expiresAt: number }) => void;
    mocks.createFriendInvite.mockReturnValueOnce(new Promise((resolve) => { deliver = resolve; }));
    const { rerender } = render(<FriendInviteControls />);
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(screen.getByRole("dialog", { name: "Add someone" })).toBeTruthy();
    expect(screen.getByText("Getting your code…")).toBeTruthy();
    mocks.identity = { uid: "uid-2", username: "user_two", role: "USER" };
    rerender(<FriendInviteControls showButton />);
    await act(async () => deliver({ code: "11112222", link: "", expiresAt: Date.now() + 60_000 }));
    expect(screen.queryByText("1111 2222")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Add" }));
    await waitFor(() => expect(screen.getByText("INV12345")).toBeTruthy());
    expect(screen.queryByText("1111 2222")).toBeNull();
  });

  it("asks for a code before connecting", async () => {
    renderWithSession(<InviteCodeEntry />);
    fireEvent.submit(screen.getByLabelText(/Have an invite code/i).closest("form")!);
    expect(screen.getByRole("alert").textContent).toBe("Enter the invite code.");
    expect(mocks.claimFriendInvite).not.toHaveBeenCalled();
  });

  it("keeps archived chats in the menu and shows Add only for DMs", async () => {
    renderWithSession(<Messages />);
    await waitFor(() => expect(screen.getAllByRole("button", { name: /@sam/ })).toHaveLength(1));
    expect(screen.queryByText("Archived")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Messages options" }));
    fireEvent.click(screen.getByRole("button", { name: "Archived chats (1)" }));
    fireEvent.click(screen.getByRole("button", { name: /@sam.*Archived/ }));
    expect(screen.queryByLabelText("Write a message")).toBeNull();
    expect(screen.getByRole("button", { name: "Add" })).toBeTruthy();
    fireEvent.click(screen.getByRole("tab", { name: "Ticket chats" }));
    expect(screen.queryByRole("button", { name: "Add" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: /Support Ticket #12/ }));
    expect(screen.queryByRole("button", { name: /call/i })).toBeNull();
  });

  it("opens message options on a long press only, and lists people and shared items in Chat info", async () => {
    renderWithSession(<Messages />, { history: { ...emptyHistory(), private_entries: [] } });
    fireEvent.click(await screen.findByRole("button", { name: "Chat with sam" }));
    const message = await screen.findByText("Hello there");
    vi.useFakeTimers();
    try {
      fireEvent.pointerDown(message, { pointerType: "touch", clientX: 5, clientY: 5 });
      fireEvent.pointerUp(message, { pointerType: "touch" });
      act(() => { vi.advanceTimersByTime(1000); });
      expect(screen.queryByRole("button", { name: "Unsend" })).toBeNull();
      fireEvent.pointerDown(message, { pointerType: "touch", clientX: 5, clientY: 5 });
      act(() => { vi.advanceTimersByTime(1000); });
      expect(screen.getByRole("button", { name: "Unsend" })).toBeTruthy();
    } finally { vi.useRealTimers(); }
    fireEvent.keyDown(document, { key: "Escape" });
    expect(screen.queryByRole("button", { name: "Unsend" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Chat info" }));
    const info = screen.getByRole("dialog", { name: "Chat info" });
    expect(info.textContent).toContain("user_oneYou");
    expect(info.textContent).toContain("photo.jpg");
    expect(info.textContent).toContain("MyNote");
  });

  it("says that unsending a note or incident does not take it back", async () => {
    mocks.timelineItems = [{ kind: "message", message: { id: "m9", senderUid: "uid-1", senderUsername: "user_one",
      body: "SHARED_NOTE:note-mine:Mine", deleted: false, clientSentAt: 5000 } }];
    renderWithSession(<Messages />, { history: { ...emptyHistory(), private_entries: [] } });
    fireEvent.click(await screen.findByRole("button", { name: "Chat with sam" }));
    fireEvent.contextMenu(await screen.findByText("Mine"));
    fireEvent.click(screen.getByRole("button", { name: "Unsend" }));
    await waitFor(() => expect(screen.getByText(/may still be able to open it/)).toBeTruthy());
  });

  it("requests staff from a private chat in a new ticket, and never from a ticket", async () => {
    const setRequestedConversation = vi.fn();
    mocks.subscribeConversations.mockImplementation(async (_uid, cb) => {
      (cb as (c: Conversation[]) => void)([dmConv, ticketConv]);
      return () => {};
    });
    renderWithSession(<Messages />, { setRequestedConversation });
    await waitFor(() => expect(screen.getByRole("button", { name: /Hello/ })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: /Hello/ }));
    fireEvent.click(screen.getByRole("button", { name: "Chat info" }));
    mocks.requestStaffForChat.mockRejectedValueOnce(Object.assign(new Error("x"), { code: "functions/failed-precondition" }));
    fireEvent.click(screen.getByRole("button", { name: "Request staff" }));
    expect((await screen.findByRole("alert")).textContent).toContain("No staff member is free right now");
    expect(setRequestedConversation).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Request staff" }));
    await waitFor(() => expect(setRequestedConversation).toHaveBeenCalledWith({ id: "support-new", uid: "uid-1" }));
    expect(mocks.requestStaffForChat).toHaveBeenLastCalledWith("dm-1");
    expect(screen.queryByRole("dialog", { name: "Chat info" })).toBeNull();

    fireEvent.click(screen.getByRole("tab", { name: "Ticket chats" }));
    fireEvent.click(screen.getByRole("button", { name: /Support Ticket #12/ }));
    fireEvent.click(screen.getByRole("button", { name: "Chat info" }));
    expect(screen.queryByRole("button", { name: "Request staff" })).toBeNull();
  });

  it("writes short initials, times and day labels", () => {
    const now = new Date(2026, 11, 24, 15, 0);
    expect(initials("Safe Contact")).toBe("SC");
    expect(initials("alex_safe")).toBe("A");
    expect(inboxTime(0, now)).toBe("");
    expect(inboxTime(new Date(2026, 11, 23, 23, 0).getTime(), now)).toBe("Yesterday");
    expect(inboxTime(new Date(2026, 11, 24, 9, 5).getTime(), now)).toContain("05");
    expect(chatDay(new Date(2026, 11, 24, 0, 1).getTime(), now)).toBe("Today");
    expect(chatDay(new Date(2026, 11, 23).getTime(), now)).toBe("Yesterday");
  });

  it("drops a file that finishes decrypting after the page or chat closes", async () => {
    const revoke = vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
    let finish!: (url: string) => void;
    const start = async () => {
      mocks.openBrowserDocument.mockClear();
      mocks.openBrowserDocument.mockReturnValueOnce(new Promise((resolve) => { finish = resolve; }));
      fireEvent.click((await screen.findByText("photo.jpg", { selector: "strong" })).closest("button")!);
      await waitFor(() => expect(mocks.openBrowserDocument).toHaveBeenCalledTimes(1));
    };
    const page = renderWithSession(<Messages />);
    fireEvent.click(await screen.findByRole("button", { name: /@sam/ }));

    // Another chat is opened first.
    await start();
    fireEvent.click(screen.getByRole("tab", { name: "Ticket chats" }));
    fireEvent.click(screen.getByRole("button", { name: /Support Ticket #12/ }));
    await act(async () => finish("blob:late-chat"));
    expect(revoke).toHaveBeenCalledWith("blob:late-chat");
    expect(screen.queryByAltText("photo.jpg")).toBeNull();

    // A file on screen is dropped when the page closes, and so is one still decrypting.
    await start();
    await act(async () => finish("blob:shown"));
    expect(screen.getByAltText("photo.jpg")).toBeTruthy();
    expect(revoke).not.toHaveBeenCalledWith("blob:shown");
    await start();
    expect(revoke).toHaveBeenCalledWith("blob:shown");
    page.unmount();
    expect(revoke).not.toHaveBeenCalledWith("blob:late-exit");
    await act(async () => finish("blob:late-exit"));
    expect(revoke).toHaveBeenCalledWith("blob:late-exit");
  });

  it("zooms pictures between fit and the limit", () => {
    renderWithSession(<SafeMediaViewer document={sharedDoc} url="blob:1" onClose={vi.fn()} />);
    const image = screen.getByAltText("photo.jpg") as HTMLImageElement;
    const zoomIn = screen.getByRole("button", { name: "Zoom in" }) as HTMLButtonElement;
    const zoomOut = screen.getByRole("button", { name: "Zoom out" }) as HTMLButtonElement;
    expect(zoomOut.disabled).toBe(true);
    fireEvent.click(zoomIn);
    expect(image.style.width).toBe("150%");
    for (let press = 0; press < 12; press++) fireEvent.click(zoomIn);
    expect(image.style.width).toBe("500%");
    expect(zoomIn.disabled).toBe(true);
    fireEvent.click(zoomOut);
    expect(image.style.width).toBe("450%");
    fireEvent.click(screen.getByRole("button", { name: "Fit to screen" }));
    expect(image.style.width).toBe("100%");
  });

  it("drives VoiceMessageComposer recording/draft/send/discard and VoiceMessageBubble playback", async () => {
    let lastRecorder!: {
      state: string;
      ondataavailable?: (e: { data: Blob }) => void;
      onstop?: () => void;
      onerror?: () => void;
      start: () => void;
      stop: () => void;
    };
    const trackStop = vi.fn();
    class MockMediaRecorder {
      static isTypeSupported = vi.fn((mime: string) => mime.includes("webm"));
      state = "inactive";
      ondataavailable?: (e: { data: Blob }) => void;
      onstop?: () => void;
      onerror?: () => void;
      constructor() {
        lastRecorder = this;
      }
      start = () => {
        this.state = "recording";
      };
      stop = () => {
        this.state = "inactive";
        this.ondataavailable?.({ data: new Blob(["audio"], { type: "audio/webm" }) });
        this.onstop?.();
      };
    }
    Object.defineProperty(globalThis, "MediaRecorder", { configurable: true, value: MockMediaRecorder });
    Object.defineProperty(navigator, "mediaDevices", {
      configurable: true,
      value: {
        getUserMedia: vi.fn(async () => ({ getTracks: () => [{ stop: trackStop }] })),
      },
    });

    renderWithSession(
      <div>
        <VoiceMessageComposer conversation={dmConv} identity={mocks.identity} roomKey={{} as CryptoKey} disabled={false} />
        <VoiceMessageBubble mediaId="voice-1" identity={mocks.identity} />
      </div>,
    );

    // Record -> Stop -> Send.
    fireEvent.click(screen.getByRole("button", { name: "Record a voice message" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Stop recording" })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Stop recording" }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Send voice message" })).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Send voice message" }));
    await waitFor(() => expect(mocks.publishVoiceMessage).toHaveBeenCalled());

    // Record -> Discard on visibilitychange hidden branch.
    fireEvent.click(screen.getByRole("button", { name: "Record a voice message" }));
    await waitFor(() => expect(lastRecorder.state).toBe("recording"));
    act(() => {
      lastRecorder.onerror?.();
    });
    expect(screen.getByText(/Could not record audio/i)).toBeTruthy();

    // VoiceMessageBubble playback success & failure.
    mocks.openVoiceMessage
      .mockRejectedValueOnce(new Error("Missing key"))
      .mockResolvedValueOnce("blob:voice-ok");
    fireEvent.click(screen.getByRole("button", { name: "Play voice message" }));
    await waitFor(() => expect(screen.getByText(/Could not open this voice message/i)).toBeTruthy());

    fireEvent.click(screen.getByRole("button", { name: "Play voice message" }));
    await waitFor(() => expect(screen.getByLabelText("Voice message")).toBeTruthy());
  });

  it("brings back the open chat and unsent text after the app lock, but not after an ordinary page change", async () => {
    mocks.subscribeConversations.mockImplementation(async (...args: unknown[]) => {
      (args[1] as (value: Conversation[]) => void)([dmConv]);
      return () => {};
    });
    function Page() {
      const [requestedConversation, setRequestedConversation] = useState<{ id: string; uid: string } | null>(null);
      return (
        <SessionContext.Provider value={{ ...createMockSession(), requestedConversation, setRequestedConversation }}>
          <Messages />
        </SessionContext.Provider>
      );
    }
    const box = () => screen.queryByLabelText("Write a message") as HTMLTextAreaElement | null;
    const first = render(<Page />);
    fireEvent.click((await screen.findAllByRole("button", { name: /sam/i }))[0]);
    await waitFor(() => expect(box()).toBeTruthy());
    fireEvent.change(box()!, { target: { value: "not sent" } });
    mocks.lockedIdentity = {};
    first.unmount();
    mocks.lockedIdentity = null;
    const second = render(<Page />);
    await waitFor(() => expect(box()?.value).toBe("not sent"));
    second.unmount();
    render(<Page />);
    await act(async () => {});
    expect(box()?.value ?? "").toBe("");
  });

  it("drives FriendsAndMessagesPage DMs, requests, tickets, shared previews, and compose", async () => {
    const sharedEntry: Entry = {
      id: "note-shared",
      timestamp: 100,
      updatedAt: 100,
      kind: "Incident",
      title: "Incident Note",
      body: "Details",
      incidentDate: "2026-11-24",
      incidentLocation: "Edmonton",
      attachmentIds: ["doc-1"],
      pinned: false,
      edits: [],
    };
    mocks.loadSharedPrivateEntry.mockResolvedValue(sharedEntry);

    renderWithSession(<Messages />, {
      history: { ...emptyHistory(), private_entries: [] },
    });

    await waitFor(() => expect(screen.getByText("@alex")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Accept" }));
    fireEvent.click(screen.getByRole("button", { name: "Decline" }));
    // Sent requests are kept in the menu.
    expect(screen.queryByText("@pat")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Messages options" }));
    fireEvent.click(screen.getByRole("button", { name: "Sent requests (1)" }));
    expect(screen.getByText("@pat")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    fireEvent.click(screen.getByRole("button", { name: "Back to chats" }));
    await waitFor(() => expect(mocks.acceptRequest).toHaveBeenCalled());
    expect(mocks.dismissRequest).toHaveBeenCalledTimes(2);

    // Open DM conversation, send message, unsend, open shared doc and shared note.
    fireEvent.click(screen.getByRole("button", { name: /@sam/i }));
    await waitFor(() => expect(screen.getByRole("button", { name: "Send message" })).toBeTruthy());

    fireEvent.change(screen.getByLabelText("Write a message"), { target: { value: "Stay safe" } });
    fireEvent.submit(screen.getByRole("button", { name: "Send message" }).closest("form")!);
    await waitFor(() => expect(mocks.sendMessage).toHaveBeenCalled());

    // A plain tap shows no options. A right click or a long press does.
    fireEvent.click(screen.getByText("Hello there"));
    expect(screen.queryByRole("button", { name: "Unsend" })).toBeNull();
    fireEvent.contextMenu(screen.getByText("Hello there"));
    fireEvent.click(screen.getByRole("button", { name: "Unsend" }));
    await waitFor(() => expect(mocks.unsendMessage).toHaveBeenCalled());

    // Open shared entry modal & attachment.
    const sharedButtons = document.querySelectorAll(".shared-message-card");
    if (sharedButtons[0]) fireEvent.click(sharedButtons[0]);
    if (sharedButtons[1]) fireEvent.click(sharedButtons[1]);
    await waitFor(() => expect(mocks.loadSharedPrivateEntry).toHaveBeenCalled());

    // Switch to Ticket chats tab and manage added friends.
    const ticketsTab = screen.getByRole("tab", { name: "Ticket chats" });
    fireEvent.click(ticketsTab);
    fireEvent.click(screen.getByRole("button", { name: /Support Ticket #12/i }));
    fireEvent.click(screen.getByRole("button", { name: "Manage added friends" }));
    fireEvent.click(screen.getByRole("button", { name: "Remove sam" }));
    await waitFor(() => expect(mocks.removeTicketFriend).toHaveBeenCalledWith("ticket-1", "friend-1"));

    // Local preview empty guard when cloudMode = false.
    cleanup();
    mocks.cloudMode = false;
    renderWithSession(<Messages />);
    expect(screen.getByText("Browser-only account")).toBeTruthy();
  });
});
