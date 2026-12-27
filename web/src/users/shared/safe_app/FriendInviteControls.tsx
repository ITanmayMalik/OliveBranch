// Safe-app users: adds people with one-time invite codes.
import { useEffect, useRef, useState } from "react";
import { Copy, Link, Plus, QrCode, RefreshCw } from "lucide-react";
import { Button, Field, Form, Modal, shakeNamedFields } from "../../../components/SharedComponents";
import { accounts, cloudMode } from "../../../services/AccountService";
import { activeFriendInvite } from "../../../services/ActiveFriendInvite";
import { groupedInviteCode, spokenInviteCode } from "../../../services/FriendInviteCode";
import { claimFriendInvite, createFriendInvite, subscribeFriendInvite, type FriendInvite } from "../../../services/FriendInviteService";
import { useWalkthroughAction } from "./WalkthroughCoachmark";

export function InviteCodeEntry() {
  const touring = Boolean(useWalkthroughAction().stepId);
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [error, setError] = useState(false);
  return <div className="invite-code-entry" data-walkthrough-id="messages-invite-code"><Form onSubmit={async (_data, form) => {
    if (touring) return;
    setFeedback(""); setError(false);
    if (!code.trim()) {
      shakeNamedFields(form, ["inviteCode"]);
      setError(true); setFeedback("Enter the invite code.");
      return;
    }
    setBusy(true);
    try {
      const result = await claimFriendInvite(code);
      setCode(""); setFeedback(`Connected with ${result.username}. You can add another code.`);
    } catch (failure) {
      shakeNamedFields(form, ["inviteCode"]);
      setError(true); setFeedback(failure instanceof Error ? failure.message : "Unable to use this invite. Try again.");
    } finally { setBusy(false); }
  }}>
    <Field label="Have an invite code? (optional)" name="inviteCode" value={code}
      onChange={(event: React.ChangeEvent<HTMLInputElement>) => setCode(event.target.value)}
      maxLength={200} autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} disabled={busy || !cloudMode} />
    <Button type="submit" variant="outline" disabled={!cloudMode || busy}>
      {busy ? "Connecting…" : "Add connection"}
    </Button>
    {feedback && <p role={error ? "alert" : "status"}>{feedback}</p>}
  </Form></div>;
}

// Drawn in the browser, so the link is never sent to another service.
function InviteQrCode({ link }: { link: string }) {
  const [drawing, setDrawing] = useState<{ size: number; path: string } | null>();
  useEffect(() => {
    let active = true;
    setDrawing(undefined);
    void import("qrcode").then(({ create }) => {
      const { size, data } = create(link, { errorCorrectionLevel: "M" }).modules;
      let path = "";
      for (let index = 0; index < size * size; index++)
        if (data[index]) path += `M${index % size} ${Math.floor(index / size)}h1v1h-1z`;
      if (active) setDrawing({ size, path });
    }).catch(() => { if (active) setDrawing(null); });
    return () => { active = false; };
  }, [link]);
  if (drawing === null) return <p role="alert">Could not show the QR code. Copy the link instead.</p>;
  if (!drawing) return <p role="status">Loading…</p>;
  return <svg className="invite-qr" role="img" aria-label="QR code for your invite link"
    viewBox={`-4 -4 ${drawing.size + 8} ${drawing.size + 8}`} shapeRendering="crispEdges">
    <path d={drawing.path} />
  </svg>;
}

type HeldInvite = FriendInvite & { uid: string };

/**
 * The Add button and its sheet. The invite is held in memory only while Messages is open, so leaving,
 * locking or changing accounts forgets it.
 */
export function FriendInviteControls({ showButton = true }: { showButton?: boolean }) {
  const wt = useWalkthroughAction();
  const uid = wt.stepId ? undefined : accounts.identity?.uid;
  const [opened, setOpened] = useState(false);
  const touring = Boolean(wt.stepId);
  const wtOpened = wt.action === "messages_open_invite" || wt.stepId === "chat_enter_code";
  const [held, setHeld] = useState<HeldInvite>();
  const [unavailable, setUnavailable] = useState(false);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [showQr, setShowQr] = useState(false);
  // Only the newest request may change what is shown.
  const request = useRef(0);
  const creating = useRef(false);
  const invite = held && held.uid === uid ? held : undefined;
  const shown = wtOpened ? { code: "000 000", link: "", expiresAt: 0 } : invite && !unavailable ? invite : undefined;

  async function generate(owner: string, refresh: boolean) {
    if (touring) return;
    const turn = ++request.current;
    creating.current = true;
    // The old code goes first, so a failed refresh never leaves a cancelled code on screen.
    setBusy(true); setFeedback(""); setHeld(undefined); setUnavailable(false); setShowQr(false);
    try {
      const next = await createFriendInvite(refresh);
      if (turn === request.current) setHeld({ ...next, uid: owner });
    } catch (failure) {
      if (turn === request.current) setFeedback(failure instanceof Error ? failure.message : "Unable to create an invite.");
    } finally {
      if (turn === request.current) { creating.current = false; setBusy(false); }
    }
  }
  // Shows the sheet at once. A code that still works is reused.
  function open() {
    if (touring) return;
    setOpened(true); setFeedback("");
    if (!cloudMode || !uid || creating.current) return;
    if (!shown || shown.expiresAt <= Date.now()) void generate(uid, false);
  }
  useEffect(() => {
    const turn = ++request.current;
    creating.current = false;
    setOpened(false); setHeld(undefined); setUnavailable(false);
    setBusy(false); setFeedback(""); setShowQr(false);
    // Finds an invite that is already active. It never creates one.
    if (!touring && cloudMode && uid) void activeFriendInvite(uid).then((found) => {
      if (found && turn === request.current) setHeld({ ...found, uid });
    }).catch(() => undefined);
    return () => { request.current++; };
  }, [uid, touring]);
  useEffect(() => {
    if (touring || !uid || !invite) return;
    let active = true;
    let stop: (() => void) | undefined;
    void subscribeFriendInvite(uid, value => {
      if (active && (value.code !== invite.code || value.claimedBy)) setUnavailable(true);
    }).then(cleanup => { if (active) stop = cleanup; else cleanup(); }).catch(() => undefined);
    return () => { active = false; stop?.(); };
  }, [uid, invite?.code, touring]);
  useEffect(() => {
    if (!invite) return;
    const timer = setTimeout(() => setUnavailable(true), Math.max(0, invite.expiresAt - Date.now()));
    return () => clearTimeout(timer);
  }, [invite]);
  async function copy(value: string) {
    if (touring) return;
    try { await navigator.clipboard.writeText(value); setFeedback("Copied."); }
    catch { setFeedback("Could not copy. Select the code above instead."); }
  }
  return <>
    {showButton && <button type="button" className="rail-item" aria-haspopup="dialog" onClick={open}>
      <span className="rail-add"><Plus size={30} aria-hidden="true" /></span> <span>Add</span>
    </button>}
    {(wtOpened || opened) && <Modal title="Add someone" nonModal={wtOpened} onClose={() => { setOpened(false); setShowQr(false); }}>
      <div className="invite-sheet" inert={wtOpened}>
        {!cloudMode && !wtOpened ? <p className="help-note">Invites need an online account.</p> : <section aria-label="Your invite code">
          <h3>Your invite code</h3>
          {unavailable && invite && <p role="status">This invite has expired or been used. Refresh to create another.</p>}
          {(shown || busy) && <p className="invite-code-display">
            {shown ? <>
              <strong aria-hidden="true">{groupedInviteCode(shown.code)}</strong>
              <span className="sr-only">{spokenInviteCode(shown.code)}</span>
            </> : <span role="status">Getting your code…</span>}
          </p>}
          {(shown || busy) && <div className="invite-actions">
            <Button disabled={!shown} onClick={() => shown && void copy(shown.code)}>
              <Copy size={18} aria-hidden="true" /> Copy code</Button>
            <Button variant="outline" disabled={!shown} onClick={() => shown && void copy(shown.link)}>
              <Link size={18} aria-hidden="true" /> Copy link</Button>
            <Button variant="outline" disabled={!shown} aria-expanded={showQr} onClick={() => !touring && setShowQr(!showQr)}>
              <QrCode size={18} aria-hidden="true" /> {showQr ? "Hide QR code" : "Show QR code"}</Button>
          </div>}
          {feedback && <p role="status">{feedback}</p>}
          {shown && showQr && <InviteQrCode link={shown.link} />}
          {shown && !wtOpened && <p className="invite-note">
            One use. Expires {new Date(shown.expiresAt).toLocaleString([], { dateStyle: "medium", timeStyle: "short" })}.
          </p>}
          <Button variant="quiet" disabled={busy || !uid} onClick={() => uid && void generate(uid, true)}>
            <RefreshCw size={16} aria-hidden="true" /> Refresh invite code</Button>
        </section>}
        <InviteCodeEntry />
      </div>
    </Modal>}
  </>;
}
