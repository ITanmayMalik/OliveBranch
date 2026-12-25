// Safe-app inbox: draws one chat row and the menu that holds the less used lists.
import { useEffect, useRef, useState } from "react";
import { EllipsisVertical, Headset } from "lucide-react";
import type { Identity } from "../../../domain/DomainModels";
import { conversationName, type Conversation } from "../../../services/MessagingService";

const avatarColours = 5;

export function initials(name: string) {
  const words = name.trim().split(/\s+/).filter(Boolean);
  return words.slice(0, 2).map((word) => [...word][0]).join("").toUpperCase() || "?";
}

export function ChatAvatar({ conversation, identity }: { conversation: Conversation; identity: Identity }) {
  if (conversation.type === "SUPPORT")
    return <span className="avatar chat-avatar support" aria-hidden="true"><Headset size={20} /></span>;
  const name = conversationName(conversation, identity);
  const colour = [...name].reduce((sum, letter) => sum + letter.codePointAt(0)!, 0) % avatarColours;
  return <span className={`avatar chat-avatar tone-${colour}`} aria-hidden="true">{initials(name)}</span>;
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
  onOpen: () => void;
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
