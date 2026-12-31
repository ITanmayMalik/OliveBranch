// Safe Contacts, Staff and Admins: the app lock, and the page that chooses its PIN. Neither shows private details.
import { lazy, Suspense, useEffect, useRef, useState } from "react";
import { ShieldCheck } from "lucide-react";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import { Button, Logo, Modal } from "../../../components/SharedComponents";
import { friendlyError, validPin, type Enrollment } from "../../../domain/DomainModels";
import { accounts } from "../../../services/AccountService";
import { SessionContext, useSession } from "../../../session/SessionContext";
import BrowserPinGate from "./BrowserPinGate";
import { PinSetup } from "./PinSetup";

const AdminLockAlerts = lazy(() => import("../../admin/AdminLockAlerts"));

export function AppLockPage() {
  const session = useSession();
  // Work that was running when the tab locked must not block the PIN or write on this page.
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [leaving, setLeaving] = useState(false);
  const working = useRef(false);
  const [saved, setSaved] = useState<Enrollment | null | undefined>(undefined);
  useEffect(() => {
    let active = true;
    // Another tab may have changed the PIN, or signed out and removed it.
    void accounts.appLock().then((value) => { if (active) setSaved(value ?? null); })
      .catch(() => { if (active) setSaved(null); });
    return () => { active = false; };
  }, []);
  async function perform(work: () => Promise<void>) {
    if (working.current) return;
    working.current = true;
    setBusy(true);
    setMessage("");
    try {
      await work();
    } catch (error) {
      setMessage(friendlyError(error));
    } finally {
      working.current = false;
      setBusy(false);
    }
  }
  const signOut = () => void session.signOut().catch(() => undefined);
  const admin = session.profile?.role === "ADMIN" && session.cloudMode;
  const alerts = admin && <Suspense fallback={null}><AdminLockAlerts username={session.profile?.username} /></Suspense>;
  if (saved === undefined) return <main id="main" role="status" className="app-loading"><p>Locked</p>{alerts}</main>;
  if (saved === null) return (
    <main id="main" className="error-page">
      <h1>Sign in again</h1>
      <p>This browser no longer has a PIN for this account.</p>
      {alerts}
      <Button onClick={signOut}>Sign in</Button>
    </main>
  );
  return (
    <SessionContext.Provider value={{
      ...session, busy, message, perform, enrollment: saved, clearMessage: () => setMessage(""), unlock: session.unlockApp,
    }}>
      <BrowserPinGate appLock={{ onSignOut: () => setLeaving(true), children: alerts }} />
      {leaving && (
        <Modal title="Forgot your PIN?" onClose={() => setLeaving(false)}>
          <p>
            Sign out, then sign in with your password and choose a new PIN. Text you have not sent or saved in this tab will be lost.
            {admin && " This tab gets no alerts until you sign in again."}
          </p>
          <div className="modal-actions">
            <Button onClick={signOut}>Sign out</Button>
            <Button variant="quiet" onClick={() => setLeaving(false)}>Cancel</Button>
          </div>
        </Modal>
      )}
    </SessionContext.Provider>
  );
}

export function AppLockSetup() {
  const session = useSession();
  const [pin, setPin] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [repeating, setRepeating] = useState(false);
  const matched = validPin(pin) && confirmation === pin;
  const askPin = (again: boolean) => {
    setConfirmation("");
    setRepeating(again);
  };
  return (
    <div className="setup-page access-page">
      <header className="site-header" data-settings-header="true">
        <Logo small />
        <div className="access-header-actions">
          <button className="text-link" onClick={() => void session.signOut().catch(() => undefined)}>Sign out</button>
        </div>
        <ThemePullChain />
      </header>
      <main id="main" className="setup-main">
        <div className="step-card">
          <div className="setup-step">
            <div className="setup-title">
              <span className="entry-cookie"><ShieldCheck size={26} aria-hidden="true" /></span>
              <p>Olive Branch</p>
              <h1>Set up an app lock</h1>
              <p id="pin-only-here">You will need this PIN after a minute away from this tab. Only for this browser. Do not reuse your phone PIN.</p>
            </div>
            <form className="setup-form" onSubmit={(event) => {
              event.preventDefault();
              if (!repeating) { if (validPin(pin)) askPin(true); return; }
              if (matched) void session.perform(() => session.saveAppLock(pin));
            }}>
              <div className="entry-fields" data-page="pin">
                <PinSetup pin={pin} confirmation={confirmation} repeating={repeating} busy={session.busy} onRepeating={askPin}
                  onPin={(value) => { session.clearMessage(); setPin(value); askPin(false); }}
                  onConfirmation={(value) => { session.clearMessage(); setConfirmation(value); setRepeating(true); }} />
              </div>
              {session.message && <p role="alert" className="form-error">{session.message}</p>}
              <div className="setup-controls">
                <Button type="submit" disabled={session.busy || (repeating ? !matched : !validPin(pin))}>
                  {session.busy ? "Saving…" : repeating ? "Save PIN" : "Continue"}
                </Button>
              </div>
            </form>
          </div>
        </div>
      </main>
    </div>
  );
}
