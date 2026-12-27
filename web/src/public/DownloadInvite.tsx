import { useState } from "react";
import { Button, Modal } from "../components/SharedComponents";
import { cleanInviteCode, groupedInviteCode, isInviteCode, spokenInviteCode } from "../services/FriendInviteCode";

export function DownloadInvite() {
  const [code] = useState(() => {
    const value = cleanInviteCode(new URLSearchParams(location.search).get("invite") ?? "");
    return isInviteCode(value) ? value : "";
  });
  const [opened, setOpened] = useState(Boolean(code));
  const [copied, setCopied] = useState("");
  if (!code) return null;
  return <>
    <p className="get-invite-summary"><span>Your invite code is <strong className="invite-code-inline">{groupedInviteCode(code)}</strong>.</span> <Button variant="quiet" onClick={() => setOpened(true)}>View invite</Button></p>
    {opened && <Modal title="You have an invite" onClose={() => setOpened(false)}>
      <div className="invite-sheet download-invite-sheet">
        <section>
          <p>Enter this code when you set up Olive Branch.</p>
          <p className="invite-code-display">
            <strong aria-hidden="true">{groupedInviteCode(code)}</strong>
            <span className="sr-only">{spokenInviteCode(code)}</span>
          </p>
          <Button onClick={() => { void navigator.clipboard.writeText(code)
            .then(() => setCopied("Code copied."), () => setCopied("Select the code above to copy it.")); }}>Copy code</Button>
          <p role="status">{copied}</p>
        </section>
        <section>
          <p>Already installed? Open Messages, then Add.</p>
          <p className="invite-note">One use. Valid for 48 hours.</p>
          <a className="button outline" href="/download/android">Download Android app</a>
        </section>
      </div>
    </Modal>}
  </>;
}
