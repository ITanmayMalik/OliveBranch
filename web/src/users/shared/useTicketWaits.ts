// Staff and admins: keeps track of how long each open ticket has been waiting for an answer.
import { useEffect, useMemo, useRef, useState } from "react";
import { ticketWaitingSince, type Conversation } from "../../services/MessagingService";

export function useTicketWaits(conversations: Conversation[]) {
  const [found, setFound] = useState<Record<string, number>>({});
  const [now, setNow] = useState(Date.now);
  const asked = useRef<Record<string, string>>({});
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 60_000);
    return () => window.clearInterval(timer);
  }, []);
  useEffect(() => {
    // A ticket is looked up again only when its last message or its staff changed.
    for (const ticket of conversations) {
      const key = [ticket.lastMessageId, ticket.staffUid, ticket.adminUid].join("|");
      if (ticket.closedAt || asked.current[ticket.id] === key) continue;
      asked.current[ticket.id] = key;
      void ticketWaitingSince(ticket).catch(() => {
        // Without an answer the ticket still counts as waiting, so nobody is overlooked. The next update tries again.
        if (asked.current[ticket.id] === key) delete asked.current[ticket.id];
        return ticket.updatedAt;
      }).then((since) => {
        // A newer message arrived meanwhile, and its own lookup is on the way.
        if ((asked.current[ticket.id] ?? key) !== key) return;
        setNow(Date.now());
        setFound((old) => ({ ...old, [ticket.id]: since }));
      });
    }
  }, [conversations]);
  const since = useMemo(() => Object.fromEntries(conversations.map((ticket) =>
    [ticket.id, found[ticket.id] ?? ticket.updatedAt])), [conversations, found]);
  return { since, now };
}
