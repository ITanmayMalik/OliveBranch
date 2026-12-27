// The public cover owns no private session; private entry opens a fresh document.
import { useEffect, useRef, useState } from "react";
import { CircleUserRound } from "lucide-react";
import { ThemePullChain } from "../components/AppearanceSettings";
import Game from "./covers/OliveGamesCover";
import GroveAccount from "./GroveAccount";

/** The account page has its own step in the browser history, so Back returns to the game that was open. */
const onAccount = () => (window.history.state as { groveAccount?: boolean } | null)?.groveAccount === true;

/** Two clicks count as one double click only this close together. A later one starts over. */
const DOUBLE_CLICK_MS = 450;

export default function PublicCoverPage({ onPrivateEntry }: { onPrivateEntry: () => void }) {
  const [account, setAccount] = useState(onAccount);
  const lastOliveTap = useRef(0);
  const goingBack = useRef(false);
  const tapOlive = () => {
    const now = Date.now();
    if (now - lastOliveTap.current > DOUBLE_CLICK_MS) {
      lastOliveTap.current = now;
      return;
    }
    lastOliveTap.current = 0;
    // Whoever comes back to the cover sees the games, not this page.
    window.history.replaceState(null, "");
    onPrivateEntry();
  };

  useEffect(() => {
    const move = () => { goingBack.current = false; setAccount(onAccount()); };
    window.addEventListener("popstate", move);
    return () => window.removeEventListener("popstate", move);
  }, []);

  function open() {
    if (account) return;
    window.history.pushState({ groveAccount: true }, "");
    setAccount(true);
  }
  function back() {
    if (goingBack.current) return;
    goingBack.current = true;
    window.history.back();
  }
  return (
    <div className="cover-container game-cover grove-site">
      <header className="cover-top-bar" data-settings-header="true">
        <span className="cover-brand">
          <img src="/icons/game.svg" width={32} height={32} alt="" className="grove-mark" />
          Little Grove
        </span>
        <button type="button" className="grove-account-tab" aria-label="Account" aria-pressed={account} onClick={account ? back : open}>
          <CircleUserRound size={20} aria-hidden="true" /><span>Account</span>
        </button>
        <ThemePullChain />
      </header>
      <main id="main">{account ? <GroveAccount onLastTile={tapOlive} onBack={back} /> : <Game />}</main>
    </div>
  );
}
