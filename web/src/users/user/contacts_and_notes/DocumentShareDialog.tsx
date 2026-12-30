// Safe-app users: chooses which friends can open one document.
import { useEffect, useState } from "react";
import { UserPlus } from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { Button, Modal } from "../../../components/SharedComponents";
import { accounts } from "../../../services/AccountService";
import { shareBrowserDocument, type BrowserDocument } from "../../../services/MediaService";
import { subscribeSocial, type Friend } from "../../../services/MessagingService";

const MAX_RECIPIENTS = 10;

// Says who can really open the file after a change. The server keeps access that comes from the safety plan.
function sharingResult(added: number, chosen: Friend[], removed: Friend[], allowed: string[] | null, ownerUid: string) {
  if (!allowed) return "Sharing was updated.";
  const kept = removed.filter(({ friendUid }) => allowed.includes(friendUid)).map(({ friendUsername }) => friendUsername);
  const start = added > 0 ? "File shared. " : "";
  if (kept.length) return `${start}${kept.join(", ")} can still open this file through your safety plan.`;
  if (added > 0) return "File shared.";
  if (chosen.length) return "Sharing was updated.";
  const others = allowed.filter((uid) => uid !== ownerUid).length;
  return others
    ? `Your friends can no longer open this file. ${others} other ${others === 1 ? "person" : "people"} still can.`
    : "This file is no longer shared.";
}

export function DocumentShareDialog({
  document,
  onClose,
  onShared,
}: {
  document: BrowserDocument;
  onClose: () => void;
  onShared: (message: string) => void;
}) {
  const s = useSession();
  const [friends, setFriends] = useState<Friend[] | null>(null);
  const [selected, setSelected] = useState<ReadonlySet<string>>(new Set(document.allowedUsers));
  const [error, setError] = useState("");
  useEffect(() => {
    const identity = accounts.identity;
    if (!identity) return;
    let active = true;
    let stop: (() => void) | undefined;
    const failed = () => {
      if (active) setError("Your friends could not be loaded. Check your connection and try again.");
    };
    void subscribeSocial(identity.uid, (value) => {
      if (active) setFriends(value.friends);
    }, failed).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    }).catch(failed);
    return () => {
      active = false;
      stop?.();
    };
  }, []);
  const had = (uid: string) => Boolean(document.allowedUsers?.includes(uid));
  const chosen = (friends ?? []).filter(({ friendUid }) => selected.has(friendUid));
  const removed = (friends ?? []).filter(({ friendUid }) => had(friendUid) && !selected.has(friendUid));
  const others = (document.allowedUsers ?? []).filter((uid) =>
    uid !== accounts.identity?.uid && !friends?.some(({ friendUid }) => friendUid === uid)).length;
  const changed = removed.length > 0 || chosen.some(({ friendUid }) => !had(friendUid));
  const share = () => s.perform(async () => {
    const identity = accounts.identity;
    if (!identity) return;
    setError("");
    try {
      const allowed = await shareBrowserDocument(
        document.id,
        identity,
        chosen.map(({ friendUid, friendUsername }) => ({ uid: friendUid, username: friendUsername })),
        removed.map(({ friendUid }) => friendUid),
      );
      const added = chosen.filter(({ friendUid }) => !had(friendUid)).length;
      onShared(sharingResult(added, chosen, removed, allowed, identity.uid));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "This file could not be shared.");
    }
  });
  return (
    <Modal title="Share this file" onClose={onClose}>
      <div className="file-share">
        <strong className="file-share-name">{document.name}</strong>
        {error && <p className="form-error" role="alert">{error}</p>}
        {friends === null ? !error && <p role="status">Loading your friends…</p> : friends.length === 0 ? (
          <>
            <p>You need a friend before you can share this file. Add someone in Messages and wait for them to accept.</p>
            <Button onClick={() => { onClose(); s.setPage("Messages"); }}>
              <UserPlus size={17} aria-hidden="true" /> Add a friend
            </Button>
          </>
        ) : (
          <>
            <p>
              {others
                ? `Choose which friends can open it. ${others} other ${others === 1 ? "person" : "people"} can open it too.`
                : "The friends you choose can open it. If you add it to your safety plan, safe contacts who see the plan and staff assigned to it can open it too."}
            </p>
            <div className="file-share-list">
              {friends.map(({ friendUid, friendUsername }) => {
                const checked = selected.has(friendUid);
                return (
                  <label className={checked ? "selected" : ""} key={friendUid}>
                    <input
                      type="checkbox"
                      checked={checked}
                      disabled={s.busy || (!checked && chosen.length >= MAX_RECIPIENTS)}
                      onChange={() => setSelected((current) => {
                        const next = new Set(current);
                        if (!next.delete(friendUid)) next.add(friendUid);
                        return next;
                      })}
                    />
                    <span>{friendUsername}</span>
                  </label>
                );
              })}
            </div>
            <Button disabled={s.busy || !changed} onClick={() => void share()}>
              {s.busy ? "Saving…" : chosen.length === 0 && removed.length > 0 ? "Stop sharing" : "Share"}
            </Button>
          </>
        )}
      </div>
    </Modal>
  );
}
