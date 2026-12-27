// Safe-app inbox: draws people, chat rows, message bubbles and the menu that holds the less used lists.
import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent, type ReactNode } from "react";
import { EllipsisVertical, Headset, Undo2 } from "lucide-react";
import type { Identity } from "../../../domain/DomainModels";
import { conversationName, type Conversation } from "../../../services/MessagingService";

const avatarTints = ["mint", "sun", "rose", "sky", "lilac"] as const;
const holdMs = 450;
const holdSlop = 10;

export function initials(name: string) {
  const words = name.trim().split(/\s+/).filter(Boolean);
  return words.slice(0, 2).map((word) => [...word][0]).join("").toUpperCase() || "?";
}

// The same name always gets the same colour.
export function PersonAvatar({ name }: { name: string }) {
  const tint = avatarTints[[...name].reduce((sum, letter) => sum + letter.codePointAt(0)!, 0) % avatarTints.length];
  return <span className="chat-avatar" data-tint={tint} aria-hidden="true">{initials(name)}</span>;
}

export function ChatAvatar({ conversation, identity }: { conversation: Conversation; identity: Identity }) {
  if (conversation.type === "SUPPORT")
    return <span className="chat-avatar" data-tint="sky" aria-hidden="true"><Headset /></span>;
  return <PersonAvatar name={conversationName(conversation, identity)} />;
}

// Today shows the time, the last week shows the day, and older chats show the date.
export function inboxTime(value: number, now = new Date()) {
  if (!value) return "";
  const date = new Date(value);
  const day = (from: Date) => Date.UTC(from.getFullYear(), from.getMonth(), from.getDate()) / 86_400_000;
  const age = day(now) - day(date);
  if (age <= 0) return date.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  if (age === 1) return "Yesterday";
  if (age < 7) return date.toLocaleDateString([], { weekday: "short" });
  return date.toLocaleDateString([], date.getFullYear() === now.getFullYear()
    ? { month: "short", day: "numeric" } : { year: "numeric", month: "short", day: "numeric" });
}

export function chatDay(value: number, now = new Date()) {
  const date = new Date(value);
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (date.toDateString() === now.toDateString()) return "Today";
  if (date.toDateString() === yesterday.toDateString()) return "Yesterday";
  return date.toLocaleDateString([], { weekday: "short", month: "short", day: "numeric",
    ...(date.getFullYear() === now.getFullYear() ? {} : { year: "numeric" }) });
}

export function ChatRow({ conversation, identity, selected, onOpen }: {
  conversation: Conversation;
  identity: Identity;
  selected: boolean;
  onOpen?: () => void;
}) {
  return (
    <button type="button" className={`friend-row ${selected ? "selected" : ""}`}
      aria-current={selected ? "true" : undefined} onClick={onOpen}>
      <ChatAvatar conversation={conversation} identity={identity} />
      <span className="chat-row-text">
        <strong>{conversation.type !== "SUPPORT" && "@"}{conversationName(conversation, identity)}</strong>
        <small>{conversation.closedAt ? "Archived" : conversation.lastMessage || "New conversation"}</small>
      </span>
      {conversation.updatedAt > 0 && (
        <time dateTime={new Date(conversation.updatedAt).toISOString()}>{inboxTime(conversation.updatedAt)}</time>
      )}
    </button>
  );
}

/** The round pictures at the top of the inbox, newest chat first. */
export function InboxPeople({ conversations, identity, onOpen }: {
  conversations: Conversation[];
  identity: Identity;
  onOpen?: (conversation: Conversation) => void;
}) {
  if (!conversations.length) return null;
  return (
    <div className="inbox-people" role="group" aria-label="People">
      {[...conversations].sort((a, b) => b.updatedAt - a.updatedAt).map((item) => {
        const name = conversationName(item, identity);
        return (
          <button key={item.id} type="button" className="rail-item" onClick={onOpen && (() => onOpen(item))}>
            <PersonAvatar name={name} />
            <span><span className="sr-only">Chat with </span>{name}</span>
          </button>
        );
      })}
    </div>
  );
}

/**
 * One message. Press and hold, right click or the keyboard button opens its options. A plain tap never does.
 */
export function MessageBubble({ own, follows, ends, sender, time, onUnsend, children }: {
  own: boolean;
  /** The message above is from the same person. */
  follows: boolean;
  /** The last message of a run carries the time and the pointed corner. */
  ends: boolean;
  sender: string;
  time: number;
  onUnsend?: () => void;
  children: ReactNode;
}) {
  const root = useRef<HTMLElement>(null);
  const bubble = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const unsend = useRef<HTMLButtonElement>(null);
  const hold = useRef<{ timer: number; x: number; y: number }>(undefined);
  const held = useRef(false);
  const [menu, setMenu] = useState<"above" | "below" | null>(null);
  const cancelHold = () => { window.clearTimeout(hold.current?.timer); hold.current = undefined; };
  useEffect(() => cancelHold, []);
  useEffect(() => {
    if (!menu) return;
    unsend.current?.focus({ preventScroll: true });
    const onPointer = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setMenu(null);
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      setMenu(null);
      trigger.current?.focus({ preventScroll: true });
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onPointer);
      document.removeEventListener("keydown", onKey);
    };
  }, [menu]);
  const openMenu = () => {
    const top = bubble.current?.getBoundingClientRect().top ?? 0;
    const log = root.current?.closest(".chat-messages")?.getBoundingClientRect().top ?? 0;
    setMenu(top - log > 72 ? "above" : "below");
  };
  const actions = onUnsend && {
    onContextMenu: (event: { preventDefault: () => void }) => { event.preventDefault(); cancelHold(); openMenu(); },
    onPointerDown: (event: ReactPointerEvent) => {
      held.current = false;
      if (event.pointerType === "mouse") return;
      cancelHold();
      const timer = window.setTimeout(() => { held.current = true; openMenu(); }, holdMs);
      hold.current = { timer, x: event.clientX, y: event.clientY };
    },
    onPointerMove: (event: ReactPointerEvent) => {
      if (hold.current && Math.hypot(event.clientX - hold.current.x, event.clientY - hold.current.y) > holdSlop) cancelHold();
    },
    onPointerUp: cancelHold,
    onPointerCancel: cancelHold,
    // Lifting the finger after a hold is not a tap on what is inside.
    onClickCapture: (event: { preventDefault: () => void; stopPropagation: () => void }) => {
      if (!held.current) return;
      held.current = false;
      event.preventDefault();
      event.stopPropagation();
    },
  };
  const date = new Date(time);
  return (
    <article ref={root} className={`chat-message ${own ? "own" : ""} ${follows ? "follows" : ""} ${ends ? "ends" : ""}`}>
      <small className={own || follows ? "sr-only" : undefined}>{sender}</small>
      <div ref={bubble} className={`chat-bubble ${own ? "own" : ""} ${menu ? "held" : ""}`}
        data-actions={onUnsend ? "" : undefined} {...actions}>
        {children}
      </div>
      {onUnsend && (
        <button ref={trigger} type="button" className="message-options" aria-label="Message options"
          aria-expanded={Boolean(menu)} onClick={() => menu ? setMenu(null) : openMenu()}>
          <EllipsisVertical size={18} aria-hidden="true" />
        </button>
      )}
      {menu && onUnsend && (
        <div className="message-menu" data-side={menu}>
          <button ref={unsend} type="button" onClick={() => { setMenu(null); onUnsend(); }}>
            <Undo2 size={18} aria-hidden="true" /> Unsend
          </button>
        </div>
      )}
      <time className={ends ? undefined : "sr-only"} dateTime={date.toISOString()}>
        {date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}
      </time>
    </article>
  );
}

export function InboxMenu({ items }: { items: { label: string; onSelect: () => void }[] }) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const onPointer = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", onPointer);
    return () => document.removeEventListener("pointerdown", onPointer);
  }, [open]);
  return (
    <div className="inbox-menu" ref={root} onBlur={(event) => {
      if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpen(false);
    }}>
      <button type="button" className="icon-button" aria-label="Messages options" aria-expanded={open}
        onClick={() => setOpen(!open)}>
        <EllipsisVertical size={20} aria-hidden="true" />
      </button>
      {open && (
        <div className="inbox-menu-list">
          {items.map(({ label, onSelect }) => (
            <button key={label} type="button" onClick={() => { setOpen(false); onSelect(); }}>{label}</button>
          ))}
        </div>
      )}
    </div>
  );
}
