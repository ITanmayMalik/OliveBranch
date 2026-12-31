// Admins: asks for the username before an account is locked and later erased.
import { useState } from "react";
import { Trash2 } from "lucide-react";
import { Button, Field, Modal } from "../../components/SharedComponents";
import { ShapeMark } from "../shared/safe_app/ShapeMark";
import type { ManagedAccount } from "./AdminAccountApi";

export function DeleteAccountDialog({ account, busy, deleting, message, onDelete, onClose }: {
  account: ManagedAccount;
  busy: boolean;
  deleting: boolean;
  message: string;
  onDelete: (typed: string) => void;
  onClose: () => void;
}) {
  const [typed, setTyped] = useState("");
  const matches = typed.trim().replace(/^@/, "").toLowerCase() === account.username.toLowerCase();
  return (
    <Modal title="Delete this account?" onClose={() => { if (!deleting) onClose(); }}>
      <ShapeMark shape="clover" tint="rose" solid><Trash2 size={24} /></ShapeMark>
      <p>
        @{account.username} is locked now and erased after 7 days. Until then an admin can restore the account. While
        it is locked, they cannot sign in or send an emergency alert.
      </p>
      <p>
        {account.role === "USER"
          ? "Erasing permanently destroys their safety plan, private notes and incident records, saved files and photos (including any evidence), files shared only through a safety plan, emergency reports, contacts, check-in timer, activity history, saved locations and support chats. No copy or export is made."
          : "Erasing permanently removes the account and its data."}
        {" "}Messages and files they shared in chats stay for the other people.
      </p>
      {account.role === "USER" && (
        <p>
          A check-in timer that is running keeps running, and they cannot stop it while locked. The people they chose
          are alerted when it ends, so check with them first.
        </p>
      )}
      {account.role === "STAFF" && (
        <p>
          Their support work stays assigned to them until erasure, so a restore brings it back. Staff are clocked out,
          and the people they help can ask for someone else. Hand over anything urgent.
        </p>
      )}
      {account.role === "ADMIN" && (
        <p>
          Their open escalated safety plans and support chats move to another admin at once, and a restore does not
          bring them back. The new admin can read a chat after someone already in it opens it. If no other admin is
          active and set up for messaging, the work stays held with this account until one is, or until erasure.
        </p>
      )}
      <p>An account with an open emergency cannot be deleted.</p>
      <form onSubmit={(event) => {
        event.preventDefault();
        if (matches && !busy) onDelete(typed.trim());
      }}>
        <Field
          label={`Type ${account.username} to confirm`}
          name="confirmUsername"
          value={typed}
          disabled={deleting}
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          onChange={(event: { currentTarget: HTMLInputElement }) => setTyped(event.currentTarget.value)}
        />
        {deleting && (
          <div className="modal-loading" role="status" aria-live="polite">
            <div className="modal-loading-bar" role="progressbar" aria-label={`Deleting @${account.username}`}>
              <span className="modal-loading-bar-fill" />
            </div>
            <p className="modal-loading-text">Deleting @{account.username} and cloud records…</p>
          </div>
        )}
        {message && <p role="alert" className="form-error">{message}</p>}
        <div className="modal-actions">
          <Button type="submit" variant="danger" disabled={!matches || busy}>
            {deleting ? `Deleting @${account.username}…` : `Delete @${account.username}`}
          </Button>
          <Button variant="quiet" disabled={deleting} onClick={onClose}>Cancel</Button>
        </div>
      </form>
    </Modal>
  );
}
