// Ticket owners: choose to wait or get someone new when their staff member has clocked out.
import { useState } from "react";
import { Headset } from "lucide-react";
import { Button, Modal } from "../../../components/SharedComponents";
import type { Identity } from "../../../domain/DomainModels";
import { conversationName, type Conversation } from "../../../services/MessagingService";
import { chooseTicketStaff } from "../../../services/StaffShiftService";
import { ShapeMark } from "./ShapeMark";

// Remembers which clock outs were already announced, so the popup appears only once each.
const announced = new Set<string>();

const ownsTicket = (conversation: Conversation, identity: Identity) =>
  conversation.type === "SUPPORT" && !conversation.closedAt && conversation.ownerUid === identity.uid &&
  (identity.role === "USER" || identity.role === "SAFE_CONTACT");

function useStaffChoice() {
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState<{ id: string; text: string }>();
  const choose = async (conversationId: string, action: "wait" | "request") => {
    setSaving(true);
    setFailure(undefined);
    try {
      await chooseTicketStaff(conversationId, action);
      return true;
    } catch (error) {
      const nobody = action === "request" &&
        (error as { code?: string })?.code === "functions/failed-precondition";
      setFailure({
        id: conversationId,
        text: nobody
          ? "No staff member is free right now. Your chat has not changed. You can wait or try again later."
          : "That did not go through. Please try again.",
      });
      return false;
    } finally {
      setSaving(false);
    }
  };
  return { saving, failure, choose };
}

export function StaffHandoverBar({ conversation, identity }: { conversation: Conversation; identity: Identity }) {
  const { saving, failure, choose } = useStaffChoice();
  if (conversation.type !== "SUPPORT" || conversation.closedAt) return null;
  const clockedOut = conversation.staffClockedOutAt! > 0;
  const owner = ownsTicket(conversation, identity);
  if (!clockedOut && (!owner || conversation.staffUid)) return null;
  const waiting = conversation.staffHandoverChoice === "WAIT";
  return (
    <div className="staff-handover">
      <ShapeMark shape="flower" tint="sky" solid><Headset size={20} /></ShapeMark>
      <p role="status">
        {!clockedOut ? "No staff member is on this ticket right now."
          : !owner ? "The staff member for this chat has clocked out."
            : waiting ? "You are waiting for your staff member. You can still ask for someone new."
              : "Your staff member has clocked out."}
      </p>
      {owner && (
        <div className="staff-handover-actions">
          {clockedOut && !waiting && (
            <Button type="button" variant="quiet" disabled={saving}
              onClick={() => void choose(conversation.id, "wait")}>Wait for them</Button>
          )}
          <Button type="button" variant="outline" disabled={saving}
            onClick={() => void choose(conversation.id, "request")}>Request a staff member</Button>
        </div>
      )}
      {failure?.id === conversation.id && <p role="alert" className="form-error">{failure.text}</p>}
    </div>
  );
}

export function StaffClockedOutPopup({ conversations, identity }: {
  conversations: Conversation[];
  identity: Identity;
}) {
  const { saving, failure, choose } = useStaffChoice();
  const [, setDismissals] = useState(0);
  const key = (item: Conversation) => `${identity.uid}:${item.id}:${item.staffClockedOutAt}`;
  const ticket = conversations.find((item) =>
    ownsTicket(item, identity) && item.staffClockedOutAt! > 0 &&
    item.staffHandoverChoice !== "WAIT" && !announced.has(key(item)));
  if (!ticket) return null;
  const dismiss = () => {
    announced.add(key(ticket));
    setDismissals((value) => value + 1);
  };
  const answer = async (action: "wait" | "request") => {
    if (await choose(ticket.id, action)) dismiss();
  };
  return (
    <Modal title="Your staff member has clocked out" onClose={dismiss}>
      <p>
        Your messages in {conversationName(ticket, identity)} stay right here.
        Would you like to wait for them, or have someone new help you?
      </p>
      {failure?.id === ticket.id && <p role="alert" className="form-error">{failure.text}</p>}
      <div className="staff-handover-actions">
        <Button type="button" disabled={saving} onClick={() => void answer("wait")}>Wait for them</Button>
        <Button type="button" variant="outline" disabled={saving}
          onClick={() => void answer("request")}>Accept someone new</Button>
      </div>
    </Modal>
  );
}
