// Users and safe contacts: the questions, results and block list for removing or blocking someone.
import { useEffect, useState } from "react";
import { Button, Modal } from "../../../components/SharedComponents";
import {
  blockedPeople, endConnection, unblockPerson, type ConnectionEnd, type ConnectionPerson,
} from "../../../services/ConnectionService";
import type { Conversation } from "../../../services/MessagingService";

export interface ConnectionRequest { person: ConnectionPerson; block: boolean }

/** The other person in a private chat between two people. Groups, tickets and staff views have none. */
export function connectionOther(
  conversation: Conversation, identity: { uid: string; role: string },
): ConnectionPerson | null {
  if (identity.role !== "USER" && identity.role !== "SAFE_CONTACT") return null;
  // The web app reads a group as "DIRECT" too, so the chat's own id decides.
  const uid = conversation.participantIds.find((id) => id !== identity.uid);
  return uid && [`${identity.uid}--${uid}`, `${uid}--${identity.uid}`].includes(conversation.id) ? { uid, name: conversation.participantUsernames[uid] || "this person" } : null;
}

/** Stays open while the chat behind it closes, so the person always learns how it ended. */
export function ConnectionDialog({ request, role, onClose }: {
  request: ConnectionRequest; role: string; onClose: () => void;
}) {
  const { person, block } = request;
  const [working, setWorking] = useState(false);
  const [unfinished, setUnfinished] = useState(false);
  const [end, setEnd] = useState<ConnectionEnd | null>(null);
  async function confirm() {
    setWorking(true);
    setUnfinished(false);
    try {
      setEnd(await endConnection(person.uid, block));
    } catch {
      // Even a lost answer counts as not finished. A second try is safe.
      setUnfinished(true);
    } finally {
      setWorking(false);
    }
  }
  if (end) return (
    <Modal title={`${person.name} was ${block ? "blocked" : "removed"}`} onClose={onClose}>
      <div role="status">
        {end.checkIn === "nobody" && (
          <p className="form-error">
            The check-in timer on your phone was stopped because nobody is left to alert. Start a new one with someone else
            if you still need it.
          </p>
        )}
        {end.checkIn === "fewer" && (
          <p className="form-error">The check-in timer on your phone is still running, but it will not alert this person.</p>
        )}
        {end.groups.length === 0 ? <p>Everything between you has ended. You share no group chats.</p> : (
          <>
            <p><strong>You are both still in these group chats:</strong></p>
            <ul>{end.groups.map((names, index) => <li key={index}>{names.join(", ")}</li>)}</ul>
            <p>They can still read and write there. You can leave a group in Chat info in the phone app.</p>
          </>
        )}
      </div>
      <Button onClick={onClose}>OK</Button>
    </Modal>
  );
  return (
    <Modal title={`${block ? "Block" : "Remove"} ${person.name}?`} onClose={working ? undefined : onClose}>
      {unfinished && (
        <p className="form-error" role="alert">
          This is not finished, so some things may still be shared. Check your internet connection and try again.
        </p>
      )}
      <p><strong>This ends for both of you:</strong></p>
      <ul>
        <li>Live location and the last known location.</li>
        <li>Your private chat and calls. Old messages stay readable for both of you.</li>
        <li>Access to each other's safety plans.</li>
        <li>Notes, photos and files you shared with each other. If you need something they shared, save it first.</li>
        <li>Support tickets where one of you added the other.</li>
        <li>Check-in timer alerts between you.</li>
        <li>Your current invite code also stops working. You can make a new one.</li>
      </ul>
      {block && <p>They also cannot use your invite codes or be added to your group chats, until you unblock them.</p>}
      <p>Group chats stay as they are. Next, you will see which ones you are both still in.</p>
      {role === "USER" && <p>SOS keeps working and still alerts administrators.</p>}
      <p>The app does not tell this person, but they may notice.</p>
      <p>
        <strong>
          If you live with this person or fear them, a sudden change may be noticed, so choose a moment that is safe for you.
        </strong>
      </p>
      {working && <p role="status">Ending everything you shared…</p>}
      <div className="modal-actions">
        <Button variant="outline" disabled={working} onClick={onClose}>Cancel</Button>
        <Button disabled={working} onClick={() => void confirm()}>
          {unfinished ? "Try again" : block ? "Block" : "Remove"}
        </Button>
      </div>
    </Modal>
  );
}

export function BlockedPeopleDialog({ onClose }: { onClose: () => void }) {
  const [people, setPeople] = useState<ConnectionPerson[] | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [asking, setAsking] = useState<ConnectionPerson | null>(null);
  const [working, setWorking] = useState(false);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true;
    setLoadFailed(false);
    blockedPeople().then((rows) => { if (active) setPeople(rows); }, () => { if (active) setLoadFailed(true); });
    return () => { active = false; };
  }, [attempt]);
  async function unblock(person: ConnectionPerson) {
    setWorking(true);
    setFailed(false);
    try {
      await unblockPerson(person.uid);
      setPeople((rows) => rows?.filter(({ uid }) => uid !== person.uid) ?? null);
      setAsking(null);
    } catch {
      setFailed(true);
    } finally {
      setWorking(false);
    }
  }
  if (asking) return (
    <Modal key="unblock" title={`Unblock ${asking.name}?`} onClose={working ? undefined : () => setAsking(null)}>
      <p>
        This does not reconnect you, and nothing is shared again. To connect, one of you needs a new invite code from the other.
      </p>
      {failed && <p className="form-error" role="alert">Not unblocked. Check your internet connection and try again.</p>}
      <div className="modal-actions">
        <Button variant="outline" disabled={working} onClick={() => setAsking(null)}>Cancel</Button>
        <Button disabled={working} onClick={() => void unblock(asking)}>Unblock</Button>
      </div>
    </Modal>
  );
  return (
    <Modal key="blocked" title="Blocked people" onClose={onClose}>
      <p>People you blocked cannot connect with you, message you or call you in a private chat. The app does not tell them.</p>
      {loadFailed ? (
        <>
          <p className="form-error" role="alert">Your blocked people could not be loaded. Check your internet connection.</p>
          <Button variant="outline" onClick={() => setAttempt(attempt + 1)}>Try again</Button>
        </>
      ) : !people ? <p role="status">Loading…</p> : people.length === 0 ? <p>You have not blocked anyone.</p> : (
        <ul className="chat-info-list">
          {people.map((person) => (
            <li key={person.uid}>
              <button type="button" onClick={() => { setFailed(false); setAsking(person); }}>Unblock {person.name}</button>
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}
