// All safe-app roles: shows friends and direct messages in the web safe app.
import { BlockedPeopleDialog, ConnectionDialog, connectionOther, type ConnectionRequest } from "./Connections";
import { FriendInviteControls } from "./FriendInviteControls";
import { ChatAvatar, chatDay, ChatRow, InboxMenu, InboxPeople, MessageBubble, PersonAvatar } from "./InboxParts";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";
import { Fragment, type ReactNode, useEffect, useId, useRef, useState } from "react";
import {
  ArrowLeft,
  ChevronRight,
  FileLock2,
  FileText,
  HeartHandshake,
  Info,
  MapPin,
  MessageCircle,
  Send,
  TriangleAlert,
} from "lucide-react";
import { Button, Empty, Form, Modal } from "../../../components/SharedComponents";
import { useSession } from "../../../session/SessionProvider";
import { useKeptWhileLocked } from "../../../session/useKeptWhileLocked";
import { accounts, cloudMode } from "../../../services/AccountService";
import * as messaging from "../../../services/MessagingService";
import {
  listBrowserDocuments,
  loadBrowserDocumentById,
  type BrowserDocument,
} from "../../../services/MediaService";
import { loadSharedPrivateEntry } from "../../../services/SharedPrivateEntryService";
import type { Entry } from "../../../domain/DomainModels";
import { VoiceControl, VoiceMessageBubble, VoiceMessageComposer } from "./VoiceMessages";
import { SafeMediaViewer } from "./SafeMediaViewer";
import {
  BlurredDocumentPreview,
  NoteAttachmentPreviewGrid,
} from "../../../components/BlurredDocumentPreview";
import { sharedMessage, type SharedMessage } from "./SharedMessageContent";
import { StaffClockedOutPopup, StaffHandoverBar } from "./StaffHandover";
import { SupportWaitNotice, unansweredSince } from "./SupportWait";
import { useChatDeviceKey, useChatTimeline, useMembershipHistory } from "../useChatTimeline";
import { useDecryptedFile } from "../useDecryptedFile";
import { useWalkthroughAction } from "./WalkthroughCoachmark";
import type {
  Friend,
  Request,
  Message,
  Conversation,
} from "../../../services/MessagingService";

const chatTabs = [
  { id: "dms", label: "DMs" },
  { id: "tickets", label: "Ticket chats" },
] as const;
type ChatTab = (typeof chatTabs)[number]["id"];
type InboxView = "chats" | "archived" | "sent";

const sharedMarks: Record<Exclude<SharedMessage["kind"], "voice">, [Shape, Tint, typeof FileText]> = {
  media: ["clover", "rose", FileLock2],
  incident: ["clover", "rose", TriangleAlert],
  note: ["cookie", "sun", FileText],
  "safety-plan": ["cookie", "mint", HeartHandshake],
  location: ["circle", "teal", MapPin],
};
function SharedMark({ kind }: { kind: SharedMessage["kind"] }) {
  if (kind === "voice") return null;
  const [shape, tint, Icon] = sharedMarks[kind];
  return <ShapeMark shape={shape} tint={tint} solid><Icon size={18} /></ShapeMark>;
}

const itemTime = (item: ReturnType<typeof useChatTimeline>[number]) =>
  item.kind === "message" ? item.message.clientSentAt : item.event.createdAt;

const itemKey = (item: ReturnType<typeof useChatTimeline>[number]) =>
  item.kind === "message" ? item.message.id : item.event.id;

function ChatHeading({ avatar, name, subtitle, onBack, onInfo, children }: {
  avatar: ReactNode;
  name: string;
  subtitle: string;
  onBack?: () => void;
  onInfo?: () => void;
  children?: ReactNode;
}) {
  return (
    <header className="chat-heading">
      <button
        className="icon-button"
        onClick={onBack}
        aria-label="Back to conversations"
      >
        <ArrowLeft size={22} aria-hidden="true" />
      </button>
      {avatar}
      <div className="chat-heading-title">
        <h2>{name}</h2>
        <small>{subtitle}</small>
      </div>
      {children}
      <button type="button" className="icon-button chat-info-open" aria-label="Chat info" aria-haspopup="dialog"
        onClick={onInfo}>
        <Info size={22} aria-hidden="true" />
      </button>
    </header>
  );
}

function ChatLog({ children }: { children: ReactNode }) {
  return (
    <div
      className="chat-messages"
      aria-label="Conversation messages"
      role="log"
      aria-live="polite"
    >
      {children}
    </div>
  );
}

function ChatComposer({ children, draft, onChange, disabled, onSubmit }: {
  children: ReactNode;
  draft: string;
  onChange?: (value: string) => void;
  disabled: boolean;
  onSubmit?: () => Promise<void>;
}) {
  return (
    <div className="chat-composer-dock">
      {children}
      <Form
        className="chat-compose"
        onSubmit={onSubmit ?? (async () => {})}
      >
        <label className="sr-only" htmlFor="message-draft">
          Write a message
        </label>
        <textarea
          id="message-draft"
          value={draft}
          readOnly={!onChange}
          onChange={(e) => onChange?.(e.target.value)}
          maxLength={2000}
          rows={1}
          placeholder="Message"
          required
        />
        <Button
          type="submit"
          disabled={disabled}
        >
          <Send size={20} aria-hidden="true" />
          <span className="sr-only">Send message</span>
        </Button>
      </Form>
    </div>
  );
}

const exampleMessages = [
  "Walk in the park tomorrow?",
  "Sounds good. What time?",
  "How about ten?",
  "Ten works for me.",
  "Meet by the fountain?",
  "Yes, I?ll bring coffee.",
  "Great, see you there!",
];

const exampleIdentity = { uid: "example", username: "You", role: "USER" as const };

function exampleThread(start: number): Conversation {
  return {
    id: "example-chat", friendshipId: "", type: "DIRECT",
    participantIds: [exampleIdentity.uid, "sam"],
    participantUsernames: { [exampleIdentity.uid]: exampleIdentity.username, sam: "Sam" },
    lastMessage: exampleMessages[exampleMessages.length - 1],
    updatedAt: start + (exampleMessages.length - 1) * 60_000,
    ownerUid: "", staffUid: "", adminUid: "", supportOrigin: "", supportTag: "", closedAt: 0,
  };
}

function ExampleChat({ start }: { start: number }) {
  return <>
    <ChatHeading avatar={<PersonAvatar name="Sam" />} name="Sam" subtitle="Example chat" />
    <ChatLog>
      <p className="chat-day">{chatDay(start)}</p>
      {exampleMessages.map((body, index) => (
        <MessageBubble key={body} own={index % 2 === 1} follows={false} ends
          sender={index % 2 ? "You" : "Sam"} time={start + index * 60_000}>
          <p>{body}</p>
        </MessageBubble>
      ))}
    </ChatLog>
    <ChatComposer draft="" disabled>
      <div className="voice-compose"><VoiceControl /></div>
    </ChatComposer>
  </>;
}

export default function Messages() {
  const wt = useWalkthroughAction();
  const example = wt.stepId === "chat_in_chat_tools";
  return <>
    {example && <span className="sr-only">Example chat with Sam about a walk. Messaging controls are inactive.</span>}
    <Inbox key={wt.stepId ? "tour" : "live"} example={example} />
  </>;
}

function Inbox({ example }: { example: boolean }) {
  const session = useSession();
  const [social, setSocial] = useState<{
    friends: Friend[];
    incoming: Request[];
    outgoing: Request[];
  }>({ friends: [], incoming: [], outgoing: [] });
  const [conversation, setConversation] = useState<Conversation | null>(null);
  const [selectedTab, setChatTab] = useState<ChatTab>("dms");
  const [view, setView] = useState<InboxView>("chats");
  const wt = useWalkthroughAction();
  const touring = Boolean(wt.stepId);
  const chatTab = touring ? wt.action === "messages_tab_tickets" ? "tickets" : "dms" : selectedTab;
  const tabsId = useId();
  const tabButtons = useRef<Partial<Record<ChatTab, HTMLButtonElement>>>({});
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [rows, setRows] = useState<Message[]>([]);

  const [feedback, setFeedback] = useState("");
  const [keyWarning, setKeyWarning] = useState("");
  const [deviceWarning, setDeviceWarning] = useState(false);
  const [draft, setDraft] = useState("");
  // The open chat and its unsent text come back after the app lock.
  const [openChat, setOpenChat] = useKeptWhileLocked<{ id: string; text: string } | null>("open-chat", null);
  const returning = useRef(openChat);
  const identity = touring ? exampleIdentity : accounts.identity;
  const roomScope = conversation ? JSON.stringify([
    identity?.uid, conversation.id, conversation.participantIds, conversation.keyGeneration, conversation.roomKeyGeneration,
  ]) : "";
  const [room, setRoom] = useState<{ scope: string; key: CryptoKey } | null>(null);
  const roomKey = room?.scope === roomScope ? room.key : null;
  const media = useDecryptedFile(JSON.stringify([identity?.uid, conversation?.id]));
  const [viewerEntry, setViewerEntry] = useState<Entry | null>(null);
  const messageEnd = useRef<HTMLDivElement>(null);
  const deviceKeyAvailable = useChatDeviceKey(conversation?.id, identity?.uid);
  const [infoFor, setInfoFor] = useState<string>();
  const [ending, setEnding] = useState<ConnectionRequest | null>(null);
  const [showBlocked, setShowBlocked] = useState(false);
  const [requestingStaff, setRequestingStaff] = useState(false);
  const [staffRequestError, setStaffRequestError] = useState("");
  const timeline = useChatTimeline(conversation?.id, identity?.uid, rows);
  const [managingTicket, setManagingTicket] = useState<string>();
  const [removingTicketFriend, setRemovingTicketFriend] = useState(false);
  const ownsOpenTicket = conversation?.type === "SUPPORT" && !conversation.closedAt &&
    (identity?.role === "USER" || identity?.role === "SAFE_CONTACT") && identity.uid === conversation.ownerUid;
  const isManagingTicket = ownsOpenTicket && managingTicket === conversation?.id;
  const ticketHistory = useMembershipHistory(isManagingTicket ? conversation?.id : undefined, identity?.uid, identity?.uid);
  const latestChanges = new Map(
    [...ticketHistory].sort((a, b) => a.createdAt - b.createdAt).map((event) => [event.participantUid, event]),
  );
  const removableFriends = [...latestChanges.values()].filter((event) =>
    event.action === "ADDED" && conversation?.participantIds.includes(event.participantUid) &&
    ![identity?.uid, conversation.staffUid, conversation.adminUid].includes(event.participantUid));
  useEffect(() => {
    if (touring) return;
    const requested = session.requestedConversation;
    if (!requested || requested.uid !== identity?.uid) return;
    const ticket = conversations.find((item) => item.id === requested.id);
    if (!ticket) return;
    setChatTab(ticket.type === "SUPPORT" ? "tickets" : "dms");
    setView(ticket.closedAt ? "archived" : "chats");
    setConversation(ticket);
    session.setRequestedConversation(null);
  }, [conversations, identity?.uid, session.requestedConversation, session.setRequestedConversation]);
  useEffect(() => {
    if (returning.current && identity) session.setRequestedConversation({ id: returning.current.id, uid: identity.uid });
  }, []);
  useEffect(() => {
    if (!returning.current) setOpenChat(conversation && { id: conversation.id, text: draft });
  }, [conversation?.id, draft]);
  useEffect(() => {
    messageEnd.current?.scrollIntoView({ block: "end" });
  }, [timeline, conversation?.id]);
  // Restart secure-message listeners when the signed-in account changes.
  useEffect(() => {
    if (touring || !cloudMode || !identity) return;
    let active = true;
    const stops: (() => void)[] = [];
    void messaging
      .register(identity)
      .then(() => messaging.prepareSupportTickets())
      .then(() =>
        messaging.subscribeSocial(
          identity.uid,
          (value) => {
            if (active) setSocial(value);
          },
          (error) => {
            if (active) setFeedback(error.message);
          },
        ),
      )
      .then((cleanup) => {
        if (!active) cleanup();
        else stops.push(cleanup);
      })
      .catch(() => {
        if (active)
          setFeedback(
            "Unable to connect. Sign in again to reconnect to messaging.",
          );
      });
    void messaging.subscribeConversations(
      identity.uid,
      (value) => {
        if (!active) return;
        setConversations(value);
        setConversation((current) => value.find((item) => item.id === current?.id) ?? null);
      },
      (error) => { if (active) setFeedback(error.message); },
    ).then((cleanup) => {
      if (!active) cleanup(); else stops.push(cleanup);
    });
    return () => {
      active = false;
      stops.forEach((stop) => stop());
    };
  }, [identity?.uid]);
  // Close every Firebase listener when the messaging page leaves.
  useEffect(() => {
    setRows([]);
    const back = returning.current?.id === conversation?.id ? returning.current : null;
    if (back) returning.current = null;
    setDraft(back?.text ?? "");
    setRoom(null);
    media.close();
    setViewerEntry(null);
    setKeyWarning("");
    setDeviceWarning(false);
    if (touring || !conversation || !identity || conversation.participantIds.length < 2) return;
    let active = true;
    let stop: (() => void) | undefined;
    let stopWarning: (() => void) | undefined;
    void messaging.subscribeDeviceWarning(conversation, (found) => { if (active) setDeviceWarning(found); })
      .then((cleanup) => {
        if (active) stopWarning = cleanup;
        else cleanup();
      })
      .catch(() => undefined);
    void messaging
      .roomKey(conversation.id, identity, conversation, (text) => { if (active) setKeyWarning(text); })
      .then((key) => {
        if (!active) return undefined;
        setRoom({ scope: roomScope, key });
        return messaging.subscribeMessages(
          conversation.id,
          key,
          (value) => {
            if (active) setRows(value);
          },
          (error) => {
            if (active) setFeedback(error.message);
          },
        );
      })
      .then((cleanup) => {
        if (!cleanup) return;
        if (!active) cleanup();
        else stop = cleanup;
      })
      .catch((error) => {
        if (active)
          setFeedback(
            error instanceof Error
              ? error.message
              : "Unable to open secure messages.",
          );
      });
    return () => {
      active = false;
      stop?.();
      stopWarning?.();
    };
  }, [roomScope, deviceKeyAvailable]);
  if (!cloudMode && !touring)
    return (
      <section className="panel messages-offline">
        <Empty
          title="Messages need an online account"
          action={<span className="mode-pill">Browser-only account</span>}
        >
          This account stays in this browser.
        </Empty>
      </section>
    );
  if (!identity) return null;
  // Runs a messaging request through the shared busy and error handling.
  const action = (work: () => Promise<void>) => session.perform(work);
  // Opens a shared encrypted file with the same in-app viewer used by the Documents page.
  const openMedia = (id: string, preloaded?: BrowserDocument) =>
    void action(() => media.open(async () => {
      const document =
        preloaded ??
        await loadBrowserDocumentById(identity, id).catch(() => null) ??
        (await listBrowserDocuments(identity)).find((item) => item.id === id);
      if (!document)
        throw new Error("This shared file is not available to this account.");
      return document;
    }));
  // Opens an incident or note owned by this account or shared through Firestore `privateEntries`.
  const openEntry = (id: string) => {
    const localEntry = session.history.private_entries.find((item) => item.id === id);
    if (localEntry) {
      setViewerEntry(localEntry);
      return;
    }
    void action(async () => {
      const sharedEntry = await loadSharedPrivateEntry(id, identity);
      if (sharedEntry) setViewerEntry(sharedEntry);
      else
        setFeedback(
          "This protected record could not be opened on this device yet.",
        );
    });
  };
  const openShared = (shared: SharedMessage) => {
    if (shared.kind === "media") openMedia(shared.id);
    else if (shared.kind === "incident" || shared.kind === "note") openEntry(shared.id);
    else if (shared.kind === "safety-plan") session.setPage("SafetyPlan");
    else if (shared.kind === "location") session.setPage("Location");
  };
  const other = conversation && cloudMode ? connectionOther(conversation, identity) : null;
  const askToEnd = (block: boolean) => {
    if (!other) return;
    setInfoFor(undefined);
    setEnding({ person: other, block });
  };
  const canRequestStaff = conversation?.type === "DIRECT" && !conversation.closedAt &&
    conversation.participantIds.length >= 2 && (identity.role === "USER" || identity.role === "SAFE_CONTACT");
  // Only the new ticket opens. The private chat stays as it is.
  const requestStaff = async (conversationId: string) => {
    setRequestingStaff(true);
    setStaffRequestError("");
    try {
      const id = await messaging.requestStaffForChat(conversationId);
      setInfoFor(undefined);
      session.setRequestedConversation({ id, uid: identity.uid });
    } catch (error) {
      setStaffRequestError((error as { code?: string })?.code === "functions/failed-precondition"
        ? "No staff member is free right now. Nothing was sent. You can try again later."
        : "Could not request staff. Check your connection and try again.");
    } finally {
      setRequestingStaff(false);
    }
  };
  const formerStaff = messaging.formerStaffUids(timeline);
  const nameOf = (uid: string, stored: string) => messaging.knownName(uid, stored, identity!, social.friends);
  const sharedItems = timeline.flatMap((item) => {
    const shared = item.kind === "message" && !item.message.deleted ? sharedMessage(item.message.body) : null;
    return shared && shared.kind !== "voice" ? [{ key: itemKey(item), shared }] : [];
  });
  const start = new Date().setHours(9, 12, 0, 0);
  const tabConversations = example ? [exampleThread(start)] : conversations.filter((item) => (item.type === "SUPPORT") === (chatTab === "tickets"));
  const activeConversations = tabConversations.filter((item) => !item.closedAt);
  const archivedConversations = tabConversations.filter((item) => item.closedAt);
  function selectTab(tab: ChatTab) {
    if (tab !== chatTab) {
      setConversation(null);
      setView("chats");
    }
    setChatTab(tab);
  }
  const showArchived = view === "archived";
  const showSent = view === "sent" && chatTab === "dms";
  const listed = showArchived ? archivedConversations : activeConversations;
  const menuItems = [
    { label: `Archived chats (${archivedConversations.length})`, onSelect: () => setView("archived") },
    ...(chatTab === "dms"
      ? [{ label: `Sent requests (${social.outgoing.length})`, onSelect: () => setView("sent") }] : []),
    ...(chatTab === "dms" && cloudMode && (identity.role === "USER" || identity.role === "SAFE_CONTACT")
      ? [{ label: "Blocked people", onSelect: () => setShowBlocked(true) }] : []),
  ];
  return (
    <div inert={example} className={`messages-layout ${example || conversation ? "chat-open" : ""}`}>
      <aside className="conversation-sidebar">
        <div className={`inbox-rail ${chatTab === "dms" ? "" : "is-empty"}`}>
          <FriendInviteControls showButton={chatTab === "dms"} />
          {chatTab === "dms" && (
            <InboxPeople conversations={activeConversations} identity={identity} onOpen={touring ? undefined : setConversation} />
          )}
        </div>
        <div className="message-tabs" role="tablist" aria-label="Chat type">
          {chatTabs.map(({ id, label }) => (
            <button
              key={id}
              ref={(node) => { if (node) tabButtons.current[id] = node; }}
              id={`${tabsId}-${id}`}
              type="button"
              role="tab"
              aria-selected={chatTab === id}
              aria-controls={`${tabsId}-${id}-panel`}
              tabIndex={chatTab === id ? 0 : -1}
              onClick={() => selectTab(id)}
              onKeyDown={(event) => {
                const target = event.key === "Home" ? "dms" : event.key === "End" ? "tickets"
                  : event.key === "ArrowLeft" || event.key === "ArrowRight"
                    ? id === "dms" ? "tickets" : "dms"
                    : null;
                if (!target) return;
                event.preventDefault();
                selectTab(target);
                tabButtons.current[target]?.focus();
              }}
            >
              {label}
            </button>
          ))}
        </div>
        <div className="inbox-heading">
          <h2>Chats</h2>
          <InboxMenu key={chatTab} items={menuItems} />
        </div>
        {chatTabs.filter(({ id }) => id !== chatTab).map(({ id }) => (
          <div key={id} role="tabpanel" id={`${tabsId}-${id}-panel`} aria-labelledby={`${tabsId}-${id}`} hidden />
        ))}
        <div role="tabpanel" id={`${tabsId}-${chatTab}-panel`} aria-labelledby={`${tabsId}-${chatTab}`} tabIndex={0}>
          {view !== "chats" && (
            <button type="button" className="inbox-back" onClick={() => setView("chats")}>
              <ArrowLeft size={18} aria-hidden="true" /> Back to chats
            </button>
          )}
          {chatTab === "dms" && view === "chats" && social.incoming.length > 0 && <>
            <h3>Friend requests</h3>
            {social.incoming.map((request) => (
              <div className="request-row" key={request.id}>
                <PersonAvatar name={request.senderUsername} />
                <strong>@{request.senderUsername}</strong>
                <div>
                  <Button
                    onClick={() =>
                      void action(() => messaging.acceptRequest(identity, request))
                    }
                  >
                    Accept
                  </Button>
                  <Button
                    variant="outline"
                    onClick={() =>
                      void action(() => messaging.dismissRequest(request))
                    }
                  >
                    Decline
                  </Button>
                </div>
              </div>
            ))}
          </>}
          {showSent && <>
            <h3>Sent requests</h3>
            {social.outgoing.map((request) => (
              <div className="request-row" key={request.id}>
                <PersonAvatar name={request.recipientUsername} />
                <strong>@{request.recipientUsername}</strong>
                <Button
                  variant="outline"
                  onClick={() =>
                    void action(() => messaging.dismissRequest(request))
                  }
                >
                  Cancel
                </Button>
              </div>
            ))}
            {!social.outgoing.length && <p className="help-note">No sent requests.</p>}
          </>}
          {!showSent && (
            <div className="conversation-list">
              {showArchived && <h3>Archived chats</h3>}
              {listed.map((item) => (
                <ChatRow key={item.id} conversation={item} identity={identity}
                  selected={example || conversation?.id === item.id} onOpen={touring ? undefined : () => setConversation(item)} />
              ))}
              {!listed.length && (
                <p className="help-note">
                  {showArchived ? "No archived chats."
                    : chatTab === "tickets" ? "No ticket chats yet." : "Add someone you trust to start a chat."}
                </p>
              )}
            </div>
          )}
        </div>
      </aside>
      <section className="chat-panel">
        {example ? <ExampleChat start={start} /> : conversation ? (
          <>
            <ChatHeading avatar={<ChatAvatar conversation={conversation} identity={identity} />}
              name={messaging.conversationName(conversation, identity)}
              subtitle={conversation.type === "SUPPORT" ? "Support conversation"
                : conversation.participantIds.length > 2 ? "Group chat" : "Direct message"}
              onBack={() => setConversation(null)}
              onInfo={() => { setStaffRequestError(""); setInfoFor(conversation.id); }}>
              {ownsOpenTicket && (
                <Button type="button" variant="outline"
                  onClick={() => setManagingTicket(isManagingTicket ? undefined : conversation.id)}>
                  {isManagingTicket ? "Hide added friends" : "Manage added friends"}
                </Button>
              )}
            </ChatHeading>
            {isManagingTicket && (
              <div className="organization-ticket-actions" aria-label="Friends added to this ticket">
                {removableFriends.length === 0 && <p className="help-note">No added friends to remove.</p>}
                {removableFriends.map((event) => (
                  <Button key={event.participantUid} type="button" variant="outline" disabled={removingTicketFriend}
                    onClick={async () => {
                      setRemovingTicketFriend(true);
                      setFeedback("");
                      try {
                        await messaging.removeTicketFriend(conversation.id, event.participantUid);
                      } catch (error) {
                        setFeedback(error instanceof Error ? error.message : "Could not remove this friend.");
                      } finally {
                        setRemovingTicketFriend(false);
                      }
                    }}>
                    Remove {event.participantName || "friend"}
                  </Button>
                ))}
              </div>
            )}
            <ChatLog>
              {timeline.map((item, index) => {
                const previous = timeline[index - 1];
                const day = chatDay(itemTime(item));
                const newDay = !previous || chatDay(itemTime(previous)) !== day;
                const dayLabel = newDay && <p className="chat-day">{day}</p>;
                if (item.kind === "membership") return (
                  <Fragment key={`membership-${item.event.id}`}>
                    {dayLabel}
                    <p className="chat-membership-event">
                      {messaging.membershipEventText(conversation, {
                        ...item.event, actorName: nameOf(item.event.actorUid, item.event.actorName),
                        participantName: nameOf(item.event.participantUid, item.event.participantName),
                      }, identity.role)}
                    </p>
                  </Fragment>
                );
                const { message } = item;
                const own = message.senderUid === identity.uid;
                const next = timeline[index + 1];
                // A run of messages from one person shows the name and the time once.
                const sameSender = !newDay && previous.kind === "message" && previous.message.senderUid === message.senderUid;
                const ends = next?.kind !== "message" || next.message.senderUid !== message.senderUid ||
                  chatDay(itemTime(next)) !== day;
                const shared = !message.deleted ? sharedMessage(message.body) : null;
                return (
                  <Fragment key={message.id}>
                    {dayLabel}
                    <MessageBubble own={own} follows={sameSender} ends={ends} time={message.clientSentAt}
                      sender={messaging.chatSenderName(conversation, {
                        senderUid: message.senderUid, senderUsername: nameOf(message.senderUid, message.senderUsername),
                      }, identity.role, formerStaff)}
                      onUnsend={own && !message.deleted
                        ? () => void action(async () => {
                          await messaging.unsendMessage(conversation.id, message, identity);
                          // A note or incident is not shared by the message itself, so unsending cannot take it back.
                          setFeedback(shared?.kind === "note" || shared?.kind === "incident"
                            ? "Message unsent. People who received this note or report may still be able to open it."
                            : "");
                        })
                        : undefined}>
                      {shared?.kind === "voice" ? (
                        <VoiceMessageBubble key={identity.uid + shared.id} mediaId={shared.id} identity={identity} />
                      ) : shared ? (
                        <button
                          type="button"
                          className={`shared-message-card ${shared.kind === "media" ? "with-preview" : ""}`}
                          onClick={() => openShared(shared)}
                        >
                          {shared.kind === "media" && (
                            <BlurredDocumentPreview
                              documentId={shared.id}
                              identity={identity}
                              className="shared-message-preview"
                            />
                          )}
                          <div className="shared-message-row">
                            <SharedMark kind={shared.kind} />
                            <span>
                              <small>{shared.kind.replace("-", " ")}</small>
                              <strong>{shared.title}</strong>
                              <span>Open</span>
                            </span>
                          </div>
                          {(shared.kind === "note" || shared.kind === "incident") && (() => {
                            const linked = session.history.private_entries.find((e) => e.id === shared.id);
                            return linked?.attachmentIds?.length ? (
                              <NoteAttachmentPreviewGrid
                                attachmentIds={linked.attachmentIds}
                                identity={identity}
                                compact
                              />
                            ) : null;
                          })()}
                        </button>
                      ) : (
                        <p className={message.deleted ? "is-unsent" : undefined}>{message.deleted ? "Message unsent" : message.body}</p>
                      )}
                    </MessageBubble>
                  </Fragment>
                );
              })}
              {!rows.length && (
                <div className="chat-empty-state">
                  <ShapeMark shape="flower" tint="sky" solid><MessageCircle size={34} /></ShapeMark>
                  <strong>No messages yet</strong>
                  <span>Send a message when you are ready.</span>
                </div>
              )}
              <div ref={messageEnd} />
            </ChatLog>
            <StaffHandoverBar conversation={conversation} identity={identity} />
            {/* Before the chat is open its messages are unknown, and a wait could be shown that is not there. */}
            {ownsOpenTicket && (roomKey || conversation.participantIds.length < 2) && (
              <SupportWaitNotice key={conversation.id} since={unansweredSince(conversation, rows)} />
            )}
            {!conversation.closedAt && (
              <ChatComposer draft={draft} onChange={setDraft}
                disabled={session.busy || !draft.trim() || !roomKey || conversation.participantIds.length < 2}
                onSubmit={async () => {
                  await action(async () => {
                    await messaging.sendMessage(
                      conversation.id,
                      identity,
                      draft,
                      roomKey!,
                      conversation,
                    );
                    setDraft("");
                  });
                }}
              >
                <VoiceMessageComposer
                  key={`${identity.uid}:${conversation.id}`}
                  identity={identity}
                  conversation={conversation}
                  roomKey={roomKey}
                  disabled={session.busy || !roomKey || conversation.participantIds.length < 2}
                />
              </ChatComposer>
            )}
          </>
        ) : (
          <Empty title={chatTab === "tickets" ? "Select a ticket chat" : "Your chats"}>
            {chatTab === "tickets" ? "Choose a ticket from the list to open it."
              : "Choose a chat, or add someone you trust."}
          </Empty>
        )}
      </section>
      {[keyWarning, deviceWarning && messaging.CHAT_NEW_DEVICE_WARNING].filter(Boolean).map((text) => (
        <p key={String(text)} className="form-error message-feedback" role="alert">{text}</p>
      ))}
      {feedback && (
        <p className="form-error message-feedback" role="status">
          {feedback}
        </p>
      )}
      {conversation && infoFor === conversation.id && (
        <Modal title="Chat info" onClose={() => setInfoFor(undefined)}>
          <div className="chat-info">
            <div className="chat-info-top">
              <ChatAvatar conversation={conversation} identity={identity} />
              <strong>{messaging.conversationName(conversation, identity)}</strong>
              <span>{conversation.participantIds.length === 1 ? "1 person" : `${conversation.participantIds.length} people`}</span>
            </div>
            <section>
              <h3>People in this chat</h3>
              <ul className="chat-info-list">
                {conversation.participantIds.map((uid) => {
                  const name = messaging.chatSenderName(conversation, {
                    senderUid: uid, senderUsername: nameOf(uid, conversation.participantUsernames[uid] || "Chat member"),
                  }, identity.role, formerStaff);
                  return (
                    <li key={uid}>
                      <PersonAvatar name={name} />
                      <span><strong>{name}</strong>{uid === identity.uid && <small>You</small>}</span>
                    </li>
                  );
                })}
              </ul>
            </section>
            {canRequestStaff && (
              <section>
                <h3>Staff support</h3>
                <p>Opens a separate support chat for you and staff. Others in this chat are not added, and staff cannot see the messages here.</p>
                <Button type="button" variant="outline" disabled={requestingStaff}
                  onClick={() => void requestStaff(conversation.id)}>
                  <HeartHandshake size={18} aria-hidden="true" /> {requestingStaff ? "Requesting staff…" : "Request staff"}
                </Button>
                {staffRequestError && <p role="alert" className="form-error">{staffRequestError}</p>}
              </section>
            )}
            <section>
              <h3>Shared items</h3>
              {sharedItems.length ? (
                <ul className="chat-info-list">
                  {sharedItems.map(({ key, shared }) => (
                    <li key={key}>
                      <button type="button" onClick={() => { setInfoFor(undefined); openShared(shared); }}>
                        <SharedMark kind={shared.kind} />
                        <span><strong>{shared.title}</strong></span>
                        <ChevronRight size={20} aria-hidden="true" />
                      </button>
                    </li>
                  ))}
                </ul>
              ) : <p>Nothing shared yet.</p>}
            </section>
            {other && (
              <section className="modal-actions">
                {!conversation.closedAt && (
                  <Button variant="outline" onClick={() => askToEnd(false)}>Remove {other.name}</Button>
                )}
                <Button variant="outline" onClick={() => askToEnd(true)}>Block {other.name}</Button>
              </section>
            )}
          </div>
        </Modal>
      )}
      {ending && <ConnectionDialog request={ending} role={identity.role} onClose={() => setEnding(null)} />}
      {showBlocked && <BlockedPeopleDialog onClose={() => setShowBlocked(false)} />}
      {!wt.stepId && <StaffClockedOutPopup conversations={conversations} identity={identity} />}
      {media.file && (
        <SafeMediaViewer
          document={media.file.document}
          url={media.file.url}
          allowAudioPlayback
          onClose={media.close}
        />
      )}
      {viewerEntry && (
        <Modal title={viewerEntry.title} wide onClose={() => setViewerEntry(null)}>
          <article className="shared-entry-viewer">
            <span className="mode-pill">{viewerEntry.kind}</span>
            {viewerEntry.incidentDate && <p><strong>Date:</strong> {viewerEntry.incidentDate}</p>}
            {viewerEntry.incidentTime && <p><strong>Approximate time:</strong> {viewerEntry.incidentTime}</p>}
            {viewerEntry.incidentLocation && <p><strong>Location:</strong> {viewerEntry.incidentLocation}</p>}
            <p className="shared-entry-body">{viewerEntry.body}</p>
            {(viewerEntry.attachmentIds?.length ?? 0) > 0 && (
              <>
                <h3>Attachments ({viewerEntry.attachmentIds!.length})</h3>
                <NoteAttachmentPreviewGrid
                  attachmentIds={viewerEntry.attachmentIds}
                  identity={identity}
                  onOpen={(id, doc) => openMedia(id, doc)}
                />
              </>
            )}
          </article>
        </Modal>
      )}
    </div>
  );
}
