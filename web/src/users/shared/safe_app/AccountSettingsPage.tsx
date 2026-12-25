// All safe-app roles: shows account and privacy settings.
import { useEffect, useState, type ReactNode } from "react";
import {
  ChevronDown, ChevronRight, Copy, KeyRound, Link2, LockKeyhole, RefreshCw, Search, ShieldCheck, Timer,
} from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { idleTimeoutOptions } from "../../../session/useSessionSecurity";
import { Button, Field, Form, Modal, shakeNamedFields } from "../../../components/SharedComponents";
import { newEvent, passwordExcludesUsername, validPassword, validPin } from "../../../domain/DomainModels";
import { accounts, triggerHash } from "../../../services/AccountService";
import { issueEntryLink, savedEntryLink } from "../../../services/PrivateEntryLinks";
import { PasswordRecoveryCard } from "../PasswordRecoveryCard";
import { ProfileAvatar } from "../auth/ProfilePhoto";
import { useWalkthroughAction } from "./WalkthroughCoachmark";
type RowProps = {
  title: string;
  note?: string;
  icon: typeof KeyRound;
  tone: "olive" | "info" | "plum" | "gold";
};
// Draws the icon and words at the start of a settings row.
function RowLabel({ title, note, icon: Icon, tone }: RowProps) {
  return (
    <>
      <span className="settings-icon" data-tone={tone}><Icon size={22} aria-hidden="true" /></span>
      <span className="settings-copy">
        <strong>{title}</strong>
        {note && <small>{note}</small>}
      </span>
    </>
  );
}
// A settings row that opens to show its form. The walkthrough opens it when it reaches that step.
function FoldRow({ stepId, walkthroughId, children, ...label }: RowProps & {
  stepId?: string;
  walkthroughId?: string;
  children: ReactNode;
}) {
  const wt = useWalkthroughAction();
  const [open, setOpen] = useState(false);
  useEffect(() => {
    if (stepId && wt.stepId === stepId) setOpen(true);
  }, [stepId, wt.stepId]);
  return (
    <details
      className="settings-fold"
      data-walkthrough-id={walkthroughId}
      open={open}
      onToggle={(event) => setOpen(event.currentTarget.open)}
    >
      <summary className="settings-item">
        <RowLabel {...label} />
        <ChevronDown className="settings-chevron" size={20} aria-hidden="true" />
      </summary>
      <div className="settings-fold-body">{children}</div>
    </details>
  );
}
export default function Settings() {
  const s = useSession();
  const p = s.profile!;
  const [link, setLink] = useState<string | null>(null);
  const [confirmRotation, setConfirmRotation] = useState(false);
  const [wtOpened, setWtOpened] = useState(false);
  const wt = useWalkthroughAction();
  const [copied, setCopied] = useState(false);
  const [notice, setNotice] = useState("");
  useEffect(() => {
    if (wt.action === "settings_open_replace_link") {
      setConfirmRotation(true);
      setWtOpened(true);
    } else if (wtOpened) {
      setConfirmRotation(false);
      setWtOpened(false);
    }
  }, [wt.stepId, wt.action]);
  // Update the form when another device changes this account profile.
  useEffect(() => {
    let live = true;
    void savedEntryLink(accounts.identity!.uid)
      .then((value) => {
        if (live) setLink(value);
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, []);
  useEffect(() => {
    if (!copied) return;
    const timer = window.setTimeout(() => setCopied(false), 2000);
    return () => window.clearTimeout(timer);
  }, [copied]);
  return (
    <div className="settings-sections settings-screen">
      {notice && (
        <div className="status-banner status-success full" role="status">
          <span>{notice}</span>
          <Button variant="quiet" onClick={() => setNotice("")}>Dismiss</Button>
        </div>
      )}
      <button type="button" className="settings-profile-card" onClick={() => s.setPage("Profile")}>
        <ProfileAvatar uid={accounts.identity?.uid} name={p.fullName || p.username} />
        <span className="settings-copy">
          <strong>{p.fullName.trim() || `@${p.username}`}</strong>
          <small>My profile</small>
        </span>
        <ChevronRight className="settings-chevron" size={20} aria-hidden="true" />
      </button>
      <section className="settings-group" aria-labelledby="settings-privacy-title">
        <h2 id="settings-privacy-title">Privacy</h2>
        <div className="settings-card">
          {p.role === "USER" && (
            <div className="settings-item" data-walkthrough-id="settings-privacy">
              <span className="settings-icon" data-tone="olive"><Timer size={22} aria-hidden="true" /></span>
              <label className="settings-copy" htmlFor="idle-lock-delay"><strong>Idle lock delay</strong></label>
              <select
                id="idle-lock-delay"
                value={s.idleTimeoutSeconds}
                disabled={s.busy}
                onChange={(event) => {
                  const seconds = Number(event.currentTarget.value);
                  void s.perform(() => s.setIdleTimeoutSeconds(seconds));
                }}
              >
                {idleTimeoutOptions.map((seconds) => (
                  <option key={seconds} value={seconds}>
                    {seconds === 450 ? "7 min 30 sec" : `${seconds / 60} min`}
                    {seconds <= 120 ? " (Recommended)" : ""}
                  </option>
                ))}
              </select>
            </div>
          )}
          <div data-walkthrough-id="settings-entry-link">
            <div className="settings-item">
              <RowLabel title="Your private link" note="Opens your sign-in page." icon={Link2} tone="info" />
            </div>
            <div className="settings-fold-body">
              {link && (
                <Field label="Personal entry link" value={link} readOnly />
              )}
              <div className="toolbar-actions">
                {link && (
                  <Button
                    variant="outline"
                    onClick={() =>
                      void navigator.clipboard
                        .writeText(link)
                        .then(() => setCopied(true))
                        .catch(() => {})
                    }
                  >
                    <Copy size={18} aria-hidden="true" />
                    {copied ? "Copied" : "Copy link"}
                  </Button>
                )}
                <Button variant="outline" onClick={() => setConfirmRotation(true)}>
                  <RefreshCw size={18} aria-hidden="true" /> Create a replacement link
                </Button>
              </div>
            </div>
          </div>
        </div>
        {p.role === "USER" && (
          <p className="settings-note">Quick Exit does not clear browser history or prevent screen recording.</p>
        )}
      </section>
      <section className="settings-group" aria-labelledby="settings-security-title">
        <h2 id="settings-security-title">Password and access</h2>
        <div className="settings-card">
          <FoldRow title="Account password" icon={KeyRound} tone="plum"
            stepId="settings_password" walkthroughId="settings-password">
            <Form
              onSubmit={async (data, form) => {
                await s.perform(async () => {
                  const next = String(data.get("next"));
                  if (!validPassword(next) || next !== data.get("confirmation")) {
                    shakeNamedFields(form, ["next", "confirmation"]);
                    throw new Error(
                      "Use matching 8–24 character passwords with a letter, number, and special character.",
                    );
                  }
                  if (!passwordExcludesUsername(next, p.username)) {
                    shakeNamedFields(form, ["next", "confirmation"]);
                    throw new Error("Your new password must not contain your username.");
                  }
                  try {
                    await accounts.changePassword(String(data.get("current")), next);
                  } catch (failure) {
                    shakeNamedFields(form, ["current"]);
                    throw failure;
                  }
                  await s.record("settings", newEvent("Changed account password"));
                  s.clearMessage();
                  setNotice("Password updated.");
                });
              }}
            >
              <Field
                label="Current password"
                name="current"
                type="password"
                autoComplete="current-password"
                required
              />
              <Field
                label="New password"
                name="next"
                type="password"
                autoComplete="new-password"
                required
                maxLength={24}
              />
              <Field
                label="Confirm new password"
                name="confirmation"
                type="password"
                autoComplete="new-password"
                required
                maxLength={24}
              />
              <Button type="submit" disabled={s.busy}>
                Change password
              </Button>
            </Form>
          </FoldRow>
          {p.role === "USER" && (
            <FoldRow title="Browser PIN" note="Unlocks this browser." icon={LockKeyhole} tone="olive"
              stepId="settings_browser_pin" walkthroughId="settings-browser-pin">
              <Form
                onSubmit={async (data, form) => {
                  await s.perform(async () => {
                    const next = String(data.get("next"));
                    if (!validPin(next) || next !== data.get("confirmation")) {
                      shakeNamedFields(form, ["next", "confirmation"]);
                      throw new Error("Enter matching PINs with 4–6 digits.");
                    }
                    try {
                      await accounts.changePin(
                        String(data.get("current")),
                        next,
                        p,
                      );
                    } catch (failure) {
                      shakeNamedFields(form, ["current"]);
                      throw failure;
                    }
                    await s.record("settings", newEvent("Changed browser PIN"));
                    setNotice("Browser PIN updated.");
                  });
                }}
              >
                <Field
                  label="Current PIN"
                  name="current"
                  type="password"
                  inputMode="numeric"
                  required
                  maxLength={6}
                />
                <Field
                  label="New PIN"
                  name="next"
                  type="password"
                  inputMode="numeric"
                  pattern="[0-9]{4,6}"
                  required
                  maxLength={6}
                />
                <Field
                  label="Confirm new PIN"
                  name="confirmation"
                  type="password"
                  inputMode="numeric"
                  pattern="[0-9]{4,6}"
                  required
                  maxLength={6}
                />
                <Button type="submit" disabled={s.busy}>
                  Change PIN
                </Button>
              </Form>
            </FoldRow>
          )}
          {p.role === "USER" && (
            <FoldRow title="Android cover trigger" note="Opens your private space on your phone." icon={Search} tone="gold"
              stepId="settings_android_trigger" walkthroughId="settings-android-trigger">
              <Form
                onSubmit={async (data, form) => {
                  await s.perform(async () => {
                    const value = String(data.get("trigger"));
                    if (value.trim().length < 3 || value.trim().length > 64) {
                      shakeNamedFields(form, ["trigger"]);
                      throw new Error("Choose 3–64 characters.");
                    }
                    try {
                      await s.saveProfile(
                        { ...p, triggerHash: await triggerHash(value) },
                        "Updated private entry trigger",
                      );
                    } catch (failure) {
                      shakeNamedFields(form, ["trigger"]);
                      throw failure;
                    }
                    setNotice("Cover trigger updated.");
                  });
                }}
              >
                <Field
                  label="New trigger phrase"
                  name="trigger"
                  type="password"
                  minLength={3}
                  maxLength={64}
                  required
                  autoComplete="off"
                />
                <Button type="submit" disabled={s.busy}>
                  Save trigger
                </Button>
              </Form>
            </FoldRow>
          )}
          {s.cloudMode && (
            <FoldRow title="Password recovery" icon={ShieldCheck} tone="info">
              <PasswordRecoveryCard onNotice={setNotice} />
            </FoldRow>
          )}
        </div>
      </section>
      <section className="settings-group" aria-labelledby="settings-sync-title">
        <h2 id="settings-sync-title">Account sync</h2>
        <div className="settings-card">
          <div className="settings-item" data-walkthrough-id="settings-account-sync">
            <RowLabel
              title={s.cloudMode ? "Synced with your phone" : "Saved in this browser only"}
              note={s.cloudMode ? undefined : "Separate from your phone account."}
              icon={RefreshCw}
              tone="info"
            />
            <Button variant="outline" disabled={s.busy} onClick={() => void s.perform(s.refresh)}>
              Refresh account
            </Button>
          </div>
        </div>
      </section>
      {confirmRotation && (
        <Modal
          title="Replace your personal link?"
          nonModal={wtOpened}
          onClose={() => { setConfirmRotation(false); setWtOpened(false); }}
        >
          <p>
            Your previous link will stop working. Save the replacement before
            you leave.
          </p>
          <div className="modal-actions">
            <Button
              disabled={s.busy}
              onClick={() =>
                void s.perform(async () => {
                  setLink(await issueEntryLink(accounts.identity!.uid));
                  setConfirmRotation(false);
                  setNotice("Replacement personal link created.");
                })
              }
            >
              Create replacement
            </Button>
            <Button variant="quiet" onClick={() => setConfirmRotation(false)}>
              Keep current link
            </Button>
          </div>
        </Modal>
      )}
    </div>
  );
}

