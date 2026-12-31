// Safe-app users: a quiet leaf on the PIN screen. Three quick taps send an SOS at once, without unlocking.
import { useRef, useState } from "react";
import { Leaf } from "lucide-react";
import { firebase } from "../../../services/AccountService";

const WINDOW_MS = 2_000;

// Nothing is written on screen. The leaf fills and a phone vibrates once when the alert is saved; when the server
// has it, the leaf shakes slightly and the phone vibrates twice.
export default function LockedSos({ uid }: { uid: string }) {
  const taps = useRef<number[]>([]);
  const busy = useRef(false);
  const [filled, setFilled] = useState(false);
  const [sent, setSent] = useState(false);

  // Waits a moment so it stays apart from the vibration for "saved".
  function showSent() {
    window.setTimeout(() => {
      navigator.vibrate?.([50, 80, 50]);
      setSent(true);
      window.setTimeout(() => setSent(false), 600);
    }, 300);
  }

  async function raise() {
    if (busy.current) return;
    busy.current = true;
    try {
      const { auth } = await firebase();
      await auth?.authStateReady?.();
      // Signed out: no alert can be sent for this account, so nothing is claimed.
      if (auth?.currentUser?.uid !== uid) return;
      // Loaded on use, so the PIN screen opens without the alert store.
      const { raiseLockedEmergency } = await import("../../../services/PendingEmergency");
      await raiseLockedEmergency(uid, showSent);
      navigator.vibrate?.(80);
      setFilled(true);
      window.setTimeout(() => setFilled(false), 3_000);
    } catch {
      // The page stays quiet; without the filled leaf the person can try again.
    } finally {
      busy.current = false;
    }
  }

  function tap() {
    const now = performance.now();
    taps.current = [...taps.current.filter((at) => now - at <= WINDOW_MS), now];
    if (taps.current.length < 3) return;
    taps.current = [];
    void raise();
  }

  return (
    <button
      className="text-link"
      type="button"
      aria-label="Leaf"
      data-filled={filled}
      data-sent={sent}
      onClick={tap}
      onContextMenu={(event) => event.preventDefault()}
    >
      <Leaf size={18} aria-hidden="true" fill={filled ? "currentColor" : "none"} />
    </button>
  );
}
