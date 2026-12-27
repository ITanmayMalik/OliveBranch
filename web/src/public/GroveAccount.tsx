// Cover users: the Account page of Little Grove. It only looks like an account: nothing leaves this browser,
// and the typed password is dropped at once and never saved.
import { useEffect, useRef, useState, type CSSProperties, type FormEvent, type KeyboardEvent, type MouseEvent } from "react";
import { ArrowLeft, Check, Leaf, Sprout } from "lucide-react";
import { Button } from "../components/SharedComponents";
import { readCover, writeCover } from "../services/CoverStateStore";
import { ChoiceRow } from "./covers/puzzles/Pickers";
import { GROVE_GAMES, GROVE_GAME_IDS } from "./covers/grove-games";

interface Account { email: string; open: boolean }
type Mode = "up" | "in";
type Motif = "leaf" | "leaf2" | "sprig";
interface BackdropPiece {
  side: "left" | "right";
  tone?: "a" | "b";
  accent?: true;
  motif?: Motif;
  mobile?: "top" | "bottom";
  style: CSSProperties;
}

/** Loose blank game pieces behind the account form; CSS custom properties place and drift each piece. */
const BACKDROP_PIECES: BackdropPiece[] = [
  { side: "left", tone: "a", motif: "leaf", mobile: "top", style: { "--s": "112px", "--x": 0, "--xo": "-30px", "--y": "7%", "--r": "-14deg", "--dx": "6px", "--dy": "7px", "--dr": "2.4deg", "--dur": "19s", "--delay": "-4s", "--ms": "46px", "--mx": "-12px", "--my": "-14px" } as CSSProperties },
  { side: "left", tone: "b", style: { "--s": "50px", "--x": 0.58, "--y": "27%", "--r": "15deg", "--dx": "-7px", "--dy": "6px", "--dr": "-2.8deg", "--dur": "15s", "--delay": "-11s" } as CSSProperties },
  { side: "left", accent: true, mobile: "bottom", style: { "--s": "76px", "--x": 0.24, "--y": "54%", "--r": "-11deg", "--dx": "8px", "--dy": "-5px", "--dr": "2.2deg", "--dur": "17s", "--delay": "-7s", "--flip-delay": "0ms", "--ms": "48px", "--mx": "-10px", "--my": "-16px" } as CSSProperties },
  { side: "left", tone: "a", style: { "--s": "58px", "--x": 0.68, "--y": "76%", "--r": "12deg", "--dx": "-6px", "--dy": "-7px", "--dr": "-2.6deg", "--dur": "21s", "--delay": "-15s" } as CSSProperties },
  { side: "left", tone: "b", style: { "--s": "96px", "--x": 0, "--xo": "-18px", "--y": "86%", "--r": "-17deg", "--dx": "5px", "--dy": "-6px", "--dr": "1.8deg", "--dur": "22s", "--delay": "-2s" } as CSSProperties },
  { side: "right", accent: true, mobile: "top", style: { "--s": "84px", "--x": 0.16, "--y": "9%", "--r": "14deg", "--dx": "-7px", "--dy": "6px", "--dr": "-2.4deg", "--dur": "18s", "--delay": "-9s", "--flip-delay": "110ms", "--ms": "50px", "--mx": "-10px", "--my": "-12px" } as CSSProperties },
  { side: "right", tone: "b", mobile: "top", style: { "--s": "46px", "--x": 0.64, "--y": "22%", "--r": "-16deg", "--dx": "6px", "--dy": "-7px", "--dr": "2.9deg", "--dur": "14s", "--delay": "-5s", "--ms": "44px", "--mx": "56px", "--my": "2px" } as CSSProperties },
  { side: "right", tone: "a", motif: "sprig", style: { "--s": "118px", "--x": 0, "--xo": "-34px", "--y": "44%", "--r": "10deg", "--dx": "-6px", "--dy": "-6px", "--dr": "-1.9deg", "--dur": "21s", "--delay": "-13s" } as CSSProperties },
  { side: "right", tone: "a", style: { "--s": "66px", "--x": 0.5, "--y": "66%", "--r": "-9deg", "--dx": "7px", "--dy": "6px", "--dr": "2.5deg", "--dur": "16s", "--delay": "-10s" } as CSSProperties },
  { side: "right", tone: "b", motif: "leaf2", mobile: "bottom", style: { "--s": "92px", "--x": 0.1, "--y": "83%", "--r": "17deg", "--dx": "-6px", "--dy": "-5px", "--dr": "-2.1deg", "--dur": "20s", "--delay": "-3s", "--ms": "46px", "--mx": "-10px", "--my": "-15px" } as CSSProperties },
];

function BackdropMotif({ kind }: { kind: Motif }) {
  if (kind === "sprig") {
    return (
      <svg viewBox="0 0 48 48" fill="currentColor" aria-hidden="true" focusable="false">
        <path d="M22.8 18.5h2.4V40a1.2 1.2 0 0 1-2.4 0Z" />
        <path d="M24 20c-4-5.5-3-11.5 0-15 3 3.5 4 9.5 0 15Z" />
        <path d="M23.5 30.5c-8.5 0-14-5-15-11.5 6.5 0 12 4.5 15 11.5Z" />
        <path d="M24.5 26.5c8.5-.5 14-5.5 15-12-6.5 0-12 4.5-15 12Z" />
      </svg>
    );
  }
  if (kind === "leaf2") {
    return (
      <svg viewBox="0 0 48 48" fill="currentColor" aria-hidden="true" focusable="false">
        <path d="M34 34c3-11-5-21-22-23 2 17 12 25 22 23Z" />
        <path d="M32.8 32.8 38 38a1.3 1.3 0 0 1-1.8 1.8L31 34.6Z" />
      </svg>
    );
  }
  return (
    <svg viewBox="0 0 48 48" fill="currentColor" aria-hidden="true" focusable="false">
      <path d="M14 34c-3-11 5-21 22-23-2 17-12 25-22 23Z" />
      <path d="M15.2 32.8 10 38a1.3 1.3 0 0 0 1.8 1.8l5.2-5.2Z" />
    </svg>
  );
}

/** Saved names of the puzzle rounds that belong to each game. */
const ROUNDS: Record<string, string[]> = { five: ["five", "letters6", "letters7", "letters8"], tiles: ["tiles-36"] };

async function solvedCounts() {
  return Promise.all(GROVE_GAME_IDS.map(async (id) => {
    const rounds = await Promise.all((ROUNDS[id] ?? [id]).map((name) => readCover<{ solved?: number } | null>(`puzzle-${name}`, null).catch(() => null)));
    return { id, solved: rounds.reduce((sum, round) => sum + (round?.solved ?? 0), 0) };
  }));
}

export default function GroveAccount({ onLastTile, onBack }: { onLastTile: () => void; onBack: () => void }) {
  const [account, setAccount] = useState<Account | null>(null);
  const [mode, setMode] = useState<Mode>("up");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [problem, setProblem] = useState("");
  const [busy, setBusy] = useState(false);
  const [solved, setSolved] = useState<Awaited<ReturnType<typeof solvedCounts>>>([]);
  const tiles = useRef<HTMLDivElement>(null);
  const [flipping, setFlipping] = useState(false);
  const live = useRef(true);

  useEffect(() => {
    live.current = true;
    void readCover<Account | null>("account", null).catch(() => null).then((saved) => {
      if (!live.current || !saved) return;
      setAccount(saved);
      setMode("in");
    });
    void solvedCounts().then((counts) => { if (live.current) setSolved(counts); });
    return () => { live.current = false; };
  }, []);

  function keep(next: Account) {
    setAccount(next);
    void writeCover("account", next).catch(() => {});
  }

  function reject(message: string) {
    setProblem(message);
    if (!window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      tiles.current?.animate({ transform: [0, -5, 4, -3, 0].map((x) => `translateX(${x}px)`) }, 240);
    }
  }

  async function send(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    const address = email.trim().toLowerCase();
    const long = password.length >= 8;
    setPassword("");
    if (!/^\S+@\S+\.\S+$/.test(address)) { reject("Enter your email address."); return; }
    if (!long) { reject("Use a password with at least 8 characters."); return; }
    setProblem("");
    setBusy(true);
    await new Promise((done) => setTimeout(done, 700));
    if (!live.current) return;
    if (mode === "in" && account?.email !== address) { setBusy(false); reject("That email and password do not match."); return; }
    setEmail("");
    keep({ email: address, open: true });
    if (!window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      setFlipping(true);
      await new Promise((done) => setTimeout(done, 420));
      if (!live.current) return;
      setFlipping(false);
    }
    setBusy(false);
  }

  const played = solved.filter((game) => game.solved > 0);
  return (
    <div className="grove-account" data-mode={mode}>
      <div className="account-backdrop" aria-hidden="true">
        {BACKDROP_PIECES.map((piece, index) => (
          <span
            key={index}
            className="account-bg-piece"
            data-side={piece.side}
            data-tone={piece.tone}
            data-accent={piece.accent ? "true" : undefined}
            data-mobile={piece.mobile}
            style={piece.style}
          >
            <span className="account-bg-drift">
              <span className="account-bg-body">
                {piece.accent ? (
                  <>
                    <span className="account-bg-face is-up" />
                    <span className="account-bg-face is-in" />
                  </>
                ) : (
                  <span className="account-bg-face">
                    {piece.motif && <BackdropMotif kind={piece.motif} />}
                  </span>
                )}
              </span>
            </span>
          </span>
        ))}
      </div>
      <div className="account-card">
        <button type="button" className="play-icon account-back" aria-label="Back to the games" title="Back to the games" onClick={onBack}><ArrowLeft size={21} aria-hidden="true" /></button>
        <Sprout className="account-logo" size={48} strokeWidth={1.7} aria-hidden="true" />
        <div ref={tiles} className="account-tiles" data-wait={busy && !flipping} data-saved={!!account?.open}>
          {Array.from("SIGNUP", (letter, index) => {
            // The way in: two taps on the last tile. It hops like the others, so nothing gives it away.
            const last = index === 5;
            const Tile = last ? "button" : "span";
            return (
              <Tile className="account-tile" key={index} style={{ "--i": index } as CSSProperties}
                {...(last ? { type: "button" as const, "aria-label": mode === "up" ? "P" : "N" } : { "aria-hidden": true })}
                // A key held down repeats its click, which is not two presses.
                onKeyDown={(event: KeyboardEvent<HTMLElement>) => { if (event.repeat) event.preventDefault(); }}
                onClick={({ currentTarget }: MouseEvent<HTMLElement>) => {
                  if (!window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
                    currentTarget.animate?.({ translate: ["0", "0 -5px", "0"] }, 220);
                  }
                  if (last) onLastTile();
                }}>
                <span className="account-piece">
                  <span className="account-letter">
                    <span>{letter}</span>
                    {index >= 4 && <span>{"IN"[index - 4]}</span>}
                  </span>
                  <span className="account-leaf"><Leaf size={21} strokeWidth={2.3} /></span>
                </span>
              </Tile>
            );
          })}
        </div>
        {account?.open && !flipping ? (
          <>
            <h1>Your progress is saved</h1>
            <p className="account-email"><Check size={17} aria-hidden="true" /> {account.email}</p>
            {played.length > 0
              ? <ul className="account-games">{played.map((game) => <li key={game.id}><span>{GROVE_GAMES[game.id].label}</span><strong>{game.solved} solved</strong></li>)}</ul>
              : <p>Solve a puzzle and it shows up here.</p>}
            <Button variant="quiet" onClick={() => { keep({ ...account, open: false }); setMode("in"); }}>Sign out</Button>
          </>
        ) : (
          <>
            <h1>
              <span aria-hidden={mode !== "up"}>Save your progress</span>
              <span aria-hidden={mode !== "in"}>Welcome back</span>
            </h1>
            <ChoiceRow label="Account" title="" value={mode} choices={[{ value: "up", label: "Sign up" }, { value: "in", label: "Sign in" }]}
              onPick={(next) => { setMode(next); setProblem(""); setPassword(""); }} />
            {/* Plain text fields with hidden characters: a browser must never offer or save a real password here. */}
            <form onSubmit={(event) => void send(event)} noValidate autoComplete="off">
              <label>Email
                <input type="text" inputMode="email" name="grove-contact" value={email} onChange={(event) => setEmail(event.target.value)}
                  autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} data-1p-ignore data-lpignore="true" data-bwignore />
              </label>
              <label>Password
                <input type="text" className="account-hidden-text" name="grove-word" value={password} onChange={(event) => setPassword(event.target.value)}
                  autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} data-1p-ignore data-lpignore="true" data-bwignore />
              </label>
              <p className="account-problem" role="alert">{problem}</p>
              <Button type="submit" disabled={busy}>
                {busy ? "One momentâ€¦" : (
                  <span className="account-action">
                    <span aria-hidden={mode !== "up"}>Sign up</span>
                    <span aria-hidden={mode !== "in"}>Sign in</span>
                  </span>
                )}
              </Button>
            </form>
          </>
        )}
      </div>
    </div>
  );
}
