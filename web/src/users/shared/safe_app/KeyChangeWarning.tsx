// All safe-app roles: asks before plan text is encrypted for a key that changed (issue #32).
import { useSyncExternalStore } from "react";
import { Button } from "../../../components/SharedComponents";
import { acceptKeyChange, keyChanges, keyPinsRevision, subscribeKeyPins } from "../../../services/KeyPins";
import type { SafetyPlan } from "../../../services/SafetyPlanOpening";
import { readerUids } from "../../../services/SafetyPlanSealing";

/** Shown only inside plan pages, never on a cover screen or in a notification. */
export default function KeyChangeWarning({ plan, viewerUid, onAccepted }: {
  plan: SafetyPlan; viewerUid: string; onAccepted?: () => void;
}) {
  useSyncExternalStore(subscribeKeyPins, keyPinsRevision);
  const owner = viewerUid === plan.ownerUid;
  const readers = readerUids(plan);
  // The owner also hears about an administrator whose key changed when an SOS copy was sent.
  const changes = keyChanges(viewerUid).filter((change) => owner || readers.includes(change.uid));
  const name = (uid: string) =>
    (uid === viewerUid ? "your own account" : "") ||
    (uid === plan.ownerUid ? plan.ownerName : "") ||
    (uid === plan.staffUid ? plan.staffName : "") ||
    plan.safeContactNames?.[uid] ||
    "someone who can read this plan";
  return (
    <>
      {changes.map((change) => (
        <div className="panel" role="alert" key={change.uid}>
          <h3>Check before sharing</h3>
          <p>
            The encryption key for {name(change.uid)} has changed. This can happen after a password reset. Until you
            accept it, new changes are not encrypted for the new key, so they may not be able to open them. If you are
            not sure, check with them another way first.
          </p>
          <Button onClick={() => { acceptKeyChange(viewerUid, change.uid, change.publicKey); onAccepted?.(); }}>
            Accept new key
          </Button>
        </div>
      ))}
    </>
  );
}
