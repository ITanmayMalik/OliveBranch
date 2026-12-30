// Ticket owners: shows phone lines when nobody has answered a support chat for a while.
import { useEffect, useState } from "react";
import { Phone } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import resources from "../../../domain/hotline-resources.json";
import type { Conversation, Message } from "../../../services/MessagingService";
import { useSession } from "../../../session/SessionProvider";
import { nearbyLines } from "./hotlineRegions";

/**
 * How long someone waits before phone lines are shown. The server looks for free staff every minute, so after two
 * minutes at least one full search found nobody. A longer silence would leave a person in danger without another choice.
 */
export const HOTLINE_WAIT_MS = 2 * 60_000;

type Row = Pick<Message, "senderUid" | "clientSentAt">;

/** Says since when nobody has answered this open ticket, or 0 when staff answered last. */
export function unansweredSince(conversation: Conversation, messages: readonly Row[] = []): number {
  if (conversation.type !== "SUPPORT" || conversation.closedAt) return 0;
  const { staffUid, adminUid } = conversation;
  let since = 0;
  for (let index = messages.length - 1; index >= 0; index--) {
    const { senderUid, clientSentAt } = messages[index];
    if (senderUid === staffUid || senderUid === adminUid) break;
    since = clientSentAt;
  }
  if (since) return since;
  // An empty list next to a saved last message means that the messages are still loading.
  if (!messages.length && !conversation.lastMessageId) return conversation.createdAt || conversation.updatedAt;
  // Nothing new to answer, but the staff member has left since then.
  return conversation.staffClockedOutAt || (staffUid ? 0 : conversation.updatedAt);
}

/** Shows two lines of the person's own province or territory once the wait gets long. Nothing here promises an answer. */
export function SupportWaitNotice({ since }: { since: number }) {
  const { profile, setPage } = useSession();
  const [now, setNow] = useState(Date.now);
  const due = since > 0 && now >= since + HOTLINE_WAIT_MS;
  useEffect(() => {
    if (!since || due) return;
    const timer = window.setTimeout(() => setNow(Date.now()), Math.max(0, since + HOTLINE_WAIT_MS - Date.now()) + 50);
    return () => window.clearTimeout(timer);
  }, [since, due, now]);
  // The status region is there from the start, so screen readers announce the lines when they appear.
  if (!since) return null;
  const lines = nearbyLines(resources, profile, 2);
  return (
    <div className={due ? "support-wait" : undefined}>
      <div role="status">
        {due && (
          <p>
            <strong>Nobody has answered yet.</strong> We do not know how long it will take.
            If you would like to talk to someone now, you can call one of these lines.
          </p>
        )}
      </div>
      {due && (
        <div className="support-wait-lines">
          {lines.map((line) => (
            <a key={line.name + line.phone} className="button outline" href={`tel:${line.phone.replace(/[^+\d]/g, "")}`}
              aria-label={`Call ${line.name}, ${line.phone}${line.hours ? `, hours: ${line.hours}` : ""}`}>
              <Phone size={17} aria-hidden="true" />
              <span>{line.name}: {line.phone}{line.hours && <small>Hours: {line.hours}</small>}</span>
            </a>
          ))}
          {!lines.length && (
            <a className="button outline" href="tel:211"><Phone size={17} aria-hidden="true" /> 211 Canada</a>
          )}
          {/* Only the User's own space has the hotline page. */}
          {profile?.role === "USER" && (
            <Button type="button" variant="quiet" onClick={() => setPage("Hotlines")}>See all hotlines</Button>
          )}
        </div>
      )}
      {due && <p>If you are in danger right now, call <a href="tel:911">911</a>.</p>}
    </div>
  );
}
