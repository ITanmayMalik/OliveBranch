// All signed-in roles: manages OPAQUE password recovery and ARK access.
import { useState } from "react";
import { ShieldCheck } from "lucide-react";
import { Button, Field } from "../../components/SharedComponents";
import { useSession } from "../../session/SessionProvider";

/** Renders password recovery setup or browser-tab ARK unlock inside account settings. */
export function PasswordRecoveryCard({
  onNotice,
}: {
  onNotice?: (message: string) => void;
}) {
  const s = useSession();
  const [password, setPassword] = useState("");

  if (!s.cloudMode) return null;

  return (
    <section className="panel" data-walkthrough-id="settings-password-recovery">
      <h2>Password recovery</h2>
      <p>
        Open your documents, notes and messages on any device with your account password.
      </p>
      <p className="help-note">
        Anyone who knows this password can do the same. The sign-in service receives it when you sign in, so this is not
        a “zero knowledge” system. Choose a strong password and do not share it.
      </p>
      {s.passwordRecoveryEnrolled === null ? (
        <p className="help-note">Checking recovery status…</p>
      ) : s.passwordRecoveryEnrolled ? (
        <>
          <p className="help-note">
            <ShieldCheck size={16} aria-hidden="true" /> Password recovery is active for this account.
          </p>
          {s.hasEncryptedAccess && (
            <p className="help-note">Unlocked in this tab. Enter your password to finish a pending update.</p>
          )}
            <form
              onSubmit={(event) => {
                event.preventDefault();
                const entered = password;
                setPassword("");
                void s.perform(async () => {
                  await s.recoverEncryptedAccess(entered, s.hasEncryptedAccess);
                  s.clearMessage();
                  onNotice?.("Documents and messages are unlocked in this tab.");
                });
              }}
            >
              <Field
                label="Account password"
                type="password"
                autoComplete="off"
                value={password}
                disabled={s.busy}
                required
                onChange={(event: { target: { value: string } }) =>
                  setPassword(event.target.value)
                }
              />
              <Button type="submit" disabled={s.busy || !password}>
                {s.busy ? "Verifying…" : s.hasEncryptedAccess ? "Verify and synchronize recovery" : "Unlock encrypted access"}
              </Button>
            </form>
        </>
      ) : s.passwordRecoveryKeysetExists ? (
        <p className="help-note">
          Your data already exists on another device. Turn on password recovery there first.
        </p>
      ) : (
        <form
          onSubmit={(event) => {
            event.preventDefault();
            const entered = password;
            setPassword("");
            void s.perform(async () => {
              await s.enablePasswordRecovery(entered);
              s.clearMessage();
              onNotice?.("Password recovery enabled.");
            });
          }}
        >
          <Field
            label="Account password"
            type="password"
            autoComplete="current-password"
            value={password}
            disabled={s.busy}
            required
            onChange={(event: { target: { value: string } }) =>
              setPassword(event.target.value)
            }
          />
          <Button type="submit" disabled={s.busy || !password}>
            {s.busy ? "Enabling…" : "Enable password recovery"}
          </Button>
        </form>
      )}
    </section>
  );
}
