// Staff and admins: filters support inbox categories by organization role.
import type { Role } from "../../domain/DomainModels";
import type { Conversation } from "../../services/MessagingService";

export type TicketCategory = "PLAN_CONSULT" | "SUPPORT" | "NEEDS_ADMIN";

export const allTicketCategories: { id: TicketCategory; label: string }[] = [
  { id: "PLAN_CONSULT", label: "Plan Consults" },
  { id: "SUPPORT", label: "Support" },
  { id: "NEEDS_ADMIN", label: "Need Admins" },
];

export function categoryOfTicket(conversation: Pick<Conversation, "supportTag" | "supportOrigin">): TicketCategory {
  if (conversation.supportTag === "NEEDS_ADMIN") return "NEEDS_ADMIN";
  return conversation.supportOrigin === "PLAN_CONSULT" ? "PLAN_CONSULT" : "SUPPORT";
}

export function visibleCategoriesForRole(role?: Role): { id: TicketCategory; label: string }[] {
  return role === "ADMIN"
    ? allTicketCategories.filter((item) => item.id === "NEEDS_ADMIN")
    : allTicketCategories;
}

export function roleConversationsForInbox<
  T extends Pick<Conversation, "supportTag" | "supportOrigin" | "closedAt">,
>(conversations: T[], role?: Role): T[] {
  return role === "ADMIN"
    ? conversations.filter((item) => categoryOfTicket(item) === "NEEDS_ADMIN")
    : conversations;
}

/** Puts whoever has waited longest for an answer first. Answered tickets follow, with the newest activity first. */
export function sortByLongestWait<T extends Pick<Conversation, "id" | "updatedAt">>(
  tickets: T[], waitingSince: Readonly<Record<string, number>>,
): T[] {
  return [...tickets].sort((first, second) => {
    const [a, b] = [waitingSince[first.id] || 0, waitingSince[second.id] || 0];
    if (a && b) return a - b;
    if (a || b) return a ? -1 : 1;
    return second.updatedAt - first.updatedAt;
  });
}

/** Says a wait in words, such as "Waiting 1 h 5 min for a reply". */
export function waitLabel(since: number, now: number): string {
  if (!since) return "Answered";
  const minutes = Math.max(0, Math.floor((now - since) / 60_000));
  const days = Math.floor(minutes / 1440), hours = Math.floor(minutes / 60) % 24;
  const time = days ? `${days} ${days === 1 ? "day" : "days"}${hours ? ` ${hours} h` : ""}`
    : hours ? `${hours} h${minutes % 60 ? ` ${minutes % 60} min` : ""}`
      : minutes ? `${minutes} min` : "less than a minute";
  return `Waiting ${time} for a reply`;
}

export function filterSupportTickets<
  T extends Pick<Conversation, "supportTag" | "supportOrigin" | "closedAt">,
>(
  conversations: T[],
  role: Role | undefined,
  category: TicketCategory,
  showArchived: boolean,
): T[] {
  const roleTickets = roleConversationsForInbox(conversations, role);
  const activeCategory: TicketCategory = role === "ADMIN" ? "NEEDS_ADMIN" : category;
  return roleTickets
    .filter((item) => (showArchived ? Boolean(item.closedAt) : !item.closedAt))
    .filter((item) => showArchived || categoryOfTicket(item) === activeCategory);
}
