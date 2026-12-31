// Admins: asks for the reason before an administrator who is not assigned reads a safety plan in an emergency.
import { useState } from "react";
import { Button, Modal } from "../../components/SharedComponents";
import { friendlyError } from "../../domain/DomainModels";

export function PlanReasonDialog({ busy, onSubmit, onClose }: {
  busy: boolean;
  onSubmit: (reason: string) => Promise<void>;
  onClose: () => void;
}) {
  const [reason, setReason] = useState("");
  const [error, setError] = useState("");
  const [opening, setOpening] = useState(false);
  const length = reason.trim().length;
  return (
    <Modal title="Read this safety plan" onClose={onClose}>
      <form onSubmit={(event) => {
        event.preventDefault();
        setOpening(true);
        setError("");
        void onSubmit(reason.trim())
          .catch((failure) => setError(friendlyError(failure)))
          .finally(() => setOpening(false));
      }}>
        <p>
          You are not assigned to this plan. You can read it for 30 minutes during the open emergency, and you cannot
          change it. This person will see your name, your reason and each section you open.
        </p>
        <label className="field">
          <span>Reason (10 to 300 characters)</span>
          <textarea rows={4} maxLength={300} value={reason} autoComplete="off"
            onChange={(event) => setReason(event.currentTarget.value)} />
        </label>
        {error && <p className="error" role="alert">{error}</p>}
        <div className="modal-actions">
          <Button type="button" variant="outline" onClick={onClose}>Cancel</Button>
          <Button type="submit" disabled={busy || opening || length < 10}>Read plan</Button>
        </div>
      </form>
    </Modal>
  );
}
