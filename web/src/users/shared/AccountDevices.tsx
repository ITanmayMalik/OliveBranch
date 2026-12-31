// All signed-in roles: the account's devices in Settings, and the warning when a new one joins.
import { useCallback, useEffect, useRef, useState } from "react";
import { Button, Field, Modal, shakeFormElement } from "../../components/SharedComponents";
import { friendlyError, newEvent, passwordExcludesUsername, validPassword } from "../../domain/DomainModels";
import { accounts, observeAccountChanges } from "../../services/AccountService";
import {
  accountClosed, confirmDevice, listDevices, onDevicesChanged, reconnect, removeDevice, sessionEnded, SignedOutError, type AccountDevice,
} from "../../services/AccountDevicesService";
import { useSession } from "../../session/SessionProvider";

const nameOf = (device: AccountDevice) =>
  device.name || (device.platform === "APP" ? "Phone app" : device.platform === "WEB" ? "Web browser" : "Unknown device");
const when = (at: number | null) =>
  at ? new Date(at).toLocaleString([], { dateStyle: "medium", timeStyle: "short" }) : "not known";

/**
 * Asks for the password and explains, before anything happens, what removing a device does and does not do.
 * Without a device it only signs this browser in again, after its session was ended from somewhere else.
 */
function RemoveDevice({ device, onClose }: { device: AccountDevice | null; onClose: (removed: boolean) => void }) {
  const s = useSession();
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [working, setWorking] = useState(false);
  // Set when the sessions ended but this browser could not sign in again.
  const [signedOut, setSignedOut] = useState<{ removed: boolean } | null>(device ? null : { removed: false });
  return (
    <Modal
      title={!device ? "Sign in again" : signedOut ? "This browser is signed out" : `Remove ${nameOf(device)}?`}
      onClose={working || signedOut ? undefined : () => onClose(false)}
    >
      {!device ? (
        <p role="alert">
          A device was removed from your account, so every other phone and browser was signed out. Enter your password to
          keep using this one.
        </p>
      ) : signedOut ? (
        <p role="alert">
          {signedOut.removed ? "The device was removed, but this" : "The removal may not have finished, and this"} browser
          could not sign in again. Nothing you do here is saved or sent until you sign in. Enter your password to sign in now.
        </p>
      ) : (
        <>
          <p>It loses access to your account and gets no new messages.</p>
          <p>
            <strong>All your other phones and browsers must sign in again too.</strong> Only this one stays signed in.
            {s.profile?.role === "USER" && " A phone cannot send an SOS from the app until you sign in on it again. Anything it has not sent yet, including an SOS, is lost."}
          </p>
          <p className="help-note">
            The removed device may keep messages, files and chat keys it already has. A few parts of the account can stay open
            on it for up to an hour. If it is not yours, also change your password: anyone who knows it can sign in again.
          </p>
        </>
      )}
      <form
        onSubmit={(event) => {
          event.preventDefault();
          const form = event.currentTarget, entered = password;
          setPassword("");
          setError("");
          setWorking(true);
          void (signedOut || !device ? reconnect(entered) : removeDevice(device.id, entered))
            .then(() => onClose(signedOut?.removed ?? true))
            .catch((failure: unknown) => {
              if (failure instanceof SignedOutError) setSignedOut({ removed: failure.removed });
              else {
                setError(friendlyError(failure));
                shakeFormElement(form.querySelector(".field"));
              }
            })
            .finally(() => setWorking(false));
        }}
      >
        <Field
          label="Account password"
          type="password"
          autoComplete="off"
          value={password}
          disabled={working}
          required
          maxLength={128}
          onChange={(event: { target: { value: string } }) => setPassword(event.target.value)}
        />
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="modal-actions">
          <Button type="submit" disabled={working || !password}>
            {working ? "Working…" : signedOut ? "Sign in" : "Remove device"}
          </Button>
          {signedOut ? (
            <Button type="button" variant="quiet" disabled={working} onClick={() => void s.signOut()}>Sign out</Button>
          ) : (
            <Button type="button" variant="quiet" disabled={working} onClick={() => onClose(false)}>Cancel</Button>
          )}
        </div>
      </form>
    </Modal>
  );
}

const REMOVED = "Device removed. If it was not yours, change your password now.";
const AFTER_REMOVAL = "If that device was not yours, whoever used it may know your password.";
const AFTER_SIGN_OUT = "You are signed in again. If you did not remove a device yourself, someone else may know your password.";

/** Offered after a removal. The device can come back until the password is changed. */
function ChangePassword({ intro, onClose }: { intro: string; onClose: (changed: boolean) => void }) {
  const s = useSession();
  const [error, setError] = useState("");
  const [working, setWorking] = useState(false);
  return (
    <Modal title="Change your password?" onClose={working ? undefined : () => onClose(false)}>
      <p>{intro}</p>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          const data = new FormData(event.currentTarget);
          const next = String(data.get("next"));
          if (!validPassword(next) || !passwordExcludesUsername(next, s.profile?.username ?? "") || next !== data.get("confirmation")) {
            setError("Use matching 8–24 character passwords with a letter, number, and special character (without your username).");
            return;
          }
          setError("");
          setWorking(true);
          void accounts.changePassword(String(data.get("current")), next)
            .then(async () => {
              await s.record("settings", newEvent("Changed account password")).catch(() => undefined);
              onClose(true);
            })
            .catch((failure: unknown) => setError(friendlyError(failure)))
            .finally(() => setWorking(false));
        }}
      >
        <Field label="Current password" name="current" type="password" autoComplete="current-password" disabled={working} required />
        <Field label="New password" name="next" type="password" autoComplete="new-password" disabled={working} required maxLength={24} />
        <Field label="Confirm new password" name="confirmation" type="password" autoComplete="new-password" disabled={working} required maxLength={24} />
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="modal-actions">
          <Button type="submit" disabled={working}>{working ? "Working…" : "Change password"}</Button>
          <Button type="button" variant="quiet" disabled={working} onClick={() => onClose(false)}>Not now</Button>
        </div>
      </form>
    </Modal>
  );
}

/** Every device on the account. */
export function AccountDevicesPanel({ onNotice }: { onNotice: (notice: string) => void }) {
  const [devices, setDevices] = useState<AccountDevice[] | null>(null);
  const [error, setError] = useState("");
  const [removing, setRemoving] = useState<AccountDevice | null>(null);
  const [offerPassword, setOfferPassword] = useState(false);
  const refresh = useCallback(() => {
    setError("");
    listDevices().then(setDevices, () => setError("Your devices could not be loaded. Check your connection."));
  }, []);
  useEffect(() => {
    refresh();
    return onDevicesChanged(refresh);
  }, [refresh]);
  return (
    <div className="account-devices">
      <p>Phones and browsers that signed in to your account.</p>
      {error && (
        <div role="alert">
          <p className="form-error">{error}</p>
          <Button variant="outline" onClick={refresh}>Try again</Button>
        </div>
      )}
      {!devices && !error && <p className="help-note" role="status">Loading your devices…</p>}
      {devices && (
        <ul>
          {devices.map((device) => (
            <li key={device.id}>
              <div>
                <strong>{nameOf(device)}</strong>
                {device.thisDevice && <span> (This device)</span>}
                {device.warn && <span> (New)</span>}
                <small>
                  {device.kind === "key"
                    ? `Can open your chats, but its sign-in was not recorded. It may be an older app. Added: ${when(device.firstSeenAt)}`
                    : `First used: ${when(device.firstSeenAt)}. Last used: ${when(device.lastSeenAt)}`}
                </small>
              </div>
              {!device.thisDevice && (
                <Button variant="outline" aria-label={`Remove ${nameOf(device)}`} onClick={() => setRemoving(device)}>
                  Remove
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
      {removing && (
        <RemoveDevice device={removing} onClose={(removed) => {
          setRemoving(null);
          if (!removed) return;
          onNotice(REMOVED);
          setOfferPassword(true);
        }} />
      )}
      {offerPassword && (
        <ChangePassword intro={AFTER_REMOVAL} onClose={(changed) => {
          setOfferPassword(false);
          if (changed) onNotice("Password updated.");
        }} />
      )}
    </div>
  );
}

/** Shown on top of the open app, never on a cover, until somebody answers. */
export function NewDeviceWarning() {
  const s = useSession();
  const uid = accounts.identity?.uid;
  const open = s.cloudMode && Boolean(uid) && (s.phase === "safe" || s.phase === "portal");
  const [waiting, setWaiting] = useState<AccountDevice[]>([]);
  const [removing, setRemoving] = useState<AccountDevice | null>(null);
  const [ended, setEnded] = useState(false);
  const [message, setMessage] = useState("");
  const [offerPassword, setOfferPassword] = useState("");
  const organization = s.phase === "portal";
  const signOut = useRef(s.signOut);
  signOut.current = s.signOut;
  useEffect(() => {
    if (!open || !uid) return;
    let active = true, timer = 0;
    let stop: (() => void) | undefined;
    // A failed check shows nothing here. It runs again on the next change, and Settings says that it failed.
    const refresh = () => {
      window.clearTimeout(timer);
      timer = window.setTimeout(() => {
        listDevices().then(
          (devices) => { if (active) setWaiting(devices.filter((device) => device.warn)); },
          async (failure) => {
            if (!active || !sessionEnded(failure)) return;
            // Staff and admins may have been removed. Their page holds other people's details, so it closes at once.
            if (organization && await accountClosed()) {
              if (active) void signOut.current().catch(() => undefined);
            } else if (active) setEnded(true);
          },
        );
      }, 500);
    };
    refresh();
    const forget = onDevicesChanged(refresh);
    void observeAccountChanges(uid, refresh, () => undefined)
      .then((cleanup) => { if (active) stop = cleanup; else cleanup(); }, () => undefined);
    return () => {
      active = false;
      window.clearTimeout(timer);
      forget();
      stop?.();
      setWaiting([]);
      setRemoving(null);
      setEnded(false);
      setMessage("");
      setOfferPassword("");
    };
  }, [open, uid, organization]);
  if (!open) return null;
  const device = waiting[0];
  return (
    <>
      {device && (
        <section className="status-banner status-error device-warning" role="alert" aria-label="New device">
          <div>
            <strong>A new device joined your account: {nameOf(device)}</strong>
            <p>First used: {when(device.firstSeenAt)}. Was this you?</p>
          </div>
          <div className="device-warning-actions">
            <Button variant="outline" onClick={() => {
              setMessage("");
              confirmDevice(device.id).then(
                () => setWaiting((old) => old.filter((item) => item.id !== device.id)),
                () => setMessage("Your answer was not saved. Try again."),
              );
            }}>Yes, this was me</Button>
            <Button onClick={() => setRemoving(device)}>No, remove it</Button>
          </div>
        </section>
      )}
      {message && <p className="status-banner device-warning" role="status">{message}</p>}
      {ended && !removing && (
        // This dialog closes only once this browser is signed in again.
        <RemoveDevice device={null} onClose={() => {
          setEnded(false);
          setOfferPassword(AFTER_SIGN_OUT);
        }} />
      )}
      {offerPassword && (
        <ChangePassword intro={offerPassword} onClose={(changed) => {
          setOfferPassword("");
          if (changed) setMessage("Password updated.");
        }} />
      )}
      {removing && (
        <RemoveDevice device={removing} onClose={(removed) => {
          setRemoving(null);
          if (removed) {
            setWaiting((old) => old.filter((item) => item.id !== removing.id));
            setMessage(REMOVED);
            setOfferPassword(AFTER_REMOVAL);
          }
        }} />
      )}
    </>
  );
}
