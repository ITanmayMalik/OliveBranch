// Safe-app users: a quiet leaf on the PIN screen. Three quick taps raise an SOS without unlocking.
import { useRef, useState } from "react";
import { Leaf } from "lucide-react";
import { firebase } from "../../../services/AccountService";

const WINDOW_MS = 2_000;
const HOLD_MS = 800;

// Nothing is written on screen: the leaf fills for a moment, and a phone gives a short vibration.
export default function LockedSos({ uid }: { uid: string }) {
  const taps = useRef<number[]>([]);
  const hold = useRef<number | undefined>(undefined);
  const cancel = useRef<(() => Promise<boolean>) | undefined>(undefined);
  const busy = useRef(false);
  const [filled, setFilled] = useState(false);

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
      cancel.current = await raiseLockedEmergency(uid) ?? cancel.current;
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

  const release = () => window.clearTimeout(hold.current);
  return (
    <button
      className="text-link"
      type="button"
      aria-label="Leaf"
      data-filled={filled}
      onClick={tap}
      onPointerDown={() => {
        release();
        // Holding the leaf takes back an alert raised a moment ago.
        hold.current = window.setTimeout(() => {
          taps.current = [];
          void cancel.current?.().then((done) => {
            if (!done) return;
            navigator.vibrate?.([50, 80, 50]);
            setFilled(false);
          });
        }, HOLD_MS);
      }}
      onPointerUp={release}
      onPointerLeave={release}
      onPointerCancel={release}
      onContextMenu={(event) => event.preventDefault()}
    >
      <Leaf size={18} aria-hidden="true" fill={filled ? "currentColor" : "none"} />
    </button>
  );
}
