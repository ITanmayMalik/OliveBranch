// Cover users: the shared parts of every puzzle: scores, message line, new-puzzle button, keyboard and result card.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { CircleHelp, Delete, RefreshCw, Star, X } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { gameSfx } from "../game-audio";
import { ChoiceMenu } from "./Pickers";
import { quickPress } from "./touch";
import type { usePuzzle } from "./usePuzzle";

export interface PuzzleResult { stars: number; title?: string; detail?: string }

export function PuzzleFrame({ id, label, steps, game, scores, message, result, actions, options, levels, children }: {
  id: string;
  label: string;
  steps: readonly string[];
  game: Pick<ReturnType<typeof usePuzzle<unknown, unknown>>, "failed" | "retry" | "round" | "puzzle" | "next" | "restart">;
  scores: [string, ReactNode][];
  message: string;
  result: PuzzleResult | null;
  actions?: ReactNode;
  options?: ReactNode;
  levels?: string[];
  children: ReactNode;
}) {
  const [help, setHelp] = useState(false);
  const [closed, setClosed] = useState(false);
  const { round } = game;
  const puzzleKey = `${round?.index}-${round?.seed}`;
  const finished = result !== null;
  const frame = useRef<HTMLElement>(null);
  const arena = useRef<HTMLDivElement>(null);
  // A quick press is over when the finger lifts. Its late click must not hit what has appeared there since.
  useEffect(() => {
    const lift = (event: TouchEvent) => {
      if (event.cancelable && (event.target as Element).closest?.("[data-quick]")) event.preventDefault();
    };
    const box = arena.current;
    box?.addEventListener("touchend", lift, { passive: false });
    return () => box?.removeEventListener("touchend", lift);
  }, []);
  useEffect(() => { setClosed(false); setHelp(false); }, [puzzleKey, finished]);
  function closeHelp() {
    setHelp(false);
    frame.current?.querySelector<HTMLElement>(".game-buttons [aria-label='How to play']")?.focus();
  }

  const won = (result?.stars ?? 0) > 0;
  return (
    <section ref={frame} className="grove-game puzzle-game" data-game={id} aria-label={`${label} game`}>
      <div className="game-score">
        <span>PUZZLE <strong>{!round ? "—" : round.number === 0 ? "Today" : `#${round.number + 1}`}</strong></span>
        {scores.map(([name, value]) => <span key={name}>{name} <strong>{value}</strong></span>)}
      </div>
      <div className="puzzle-arena" ref={arena} onContextMenu={(event) => event.preventDefault()}>
        {game.failed ? (
          <div className="puzzle-empty">
            <p>This puzzle could not load.</p>
            <Button onClick={game.retry}>Try again</Button>
          </div>
        ) : !game.puzzle ? <div className="puzzle-empty"><p>Setting up the puzzle…</p></div> : (
          <div className="puzzle-stage" key={puzzleKey}>{children}</div>
        )}
        {help && (
          <div className="puzzle-sheet" role="dialog" aria-label={`How to play ${label}`} onKeyDown={(event) => { if (event.key === "Escape") closeHelp(); }}>
            <button type="button" className="puzzle-sheet-close" aria-label="Close" autoFocus onClick={closeHelp}><X size={22} aria-hidden="true" /></button>
            <h2>How to play</h2>
            <ol>{steps.map((step) => <li key={step}>{step}</li>)}</ol>
          </div>
        )}
        {result && !closed && !help && (
          <div className="puzzle-result-wrap">
            <div className="puzzle-result" data-won={won}>
              {won && <Confetti />}
              <div className="puzzle-stars" role="img" aria-label={`${result.stars} of 3 stars`}>
                {[1, 2, 3].map((n) => <Star key={n} size={n === 2 ? 58 : 44} data-on={n <= result.stars} aria-hidden="true" />)}
              </div>
              <h2>{result.title ?? (won ? ["You got there!", "Nicely done!", "Brilliant!"][result.stars - 1] : "Not this time")}</h2>
              {result.detail && <p>{result.detail}</p>}
              <Button onClick={() => game.next()}>Play another</Button>
              <button type="button" className="puzzle-look" onClick={() => setClosed(true)}>See the puzzle</button>
            </div>
          </div>
        )}
      </div>
      <div className="game-bottom">
        <div className="game-note">
          <p role="status">{message}</p>
          {options}
          {levels && round && (
            <ChoiceMenu label="Level" value={round.level} onPick={(level) => game.next(level)}
              choices={[{ value: "", label: "Any" }, ...levels.map((level) => ({ value: level, label: level[0].toUpperCase() + level.slice(1) }))]} />
          )}
        </div>
        <div className="game-buttons">
        {actions}
        <Button variant="quiet" aria-label="How to play" onClick={() => setHelp((open) => !open)}><CircleHelp size={18} aria-hidden="true" /></Button>
        <Button variant="quiet" onClick={() => { gameSfx.tap(); game.next(); }} disabled={!round}>
          <RefreshCw size={16} aria-hidden="true" /> New puzzle
        </Button>
        </div>
      </div>
    </section>
  );
}

function Confetti() {
  return <span className="puzzle-confetti" aria-hidden="true">{Array.from({ length: 22 }, (_, i) => <i key={i} />)}</span>;
}

/** A short message that a new move replaces. */
export function useMessage(fallback: string): [string, (text: string) => void] {
  const [text, setText] = useState("");
  return [text || fallback, setText];
}

/** Typing on a real keyboard. Letters arrive in lower case, with "Enter" and "Backspace" as they are. */
export function useTyping(onKey: (key: string) => boolean | void) {
  const latest = useRef(onKey);
  latest.current = onKey;
  useEffect(() => {
    const listen = (event: KeyboardEvent) => {
      const target = event.target as HTMLElement;
      if (event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey || target.closest?.("input, select, textarea, [role=dialog], [popover]")) return;
      // Nothing changes on the board behind the open instructions.
      if (document.querySelector(".puzzle-sheet")) return;
      const key = event.key.length === 1 ? event.key.toLowerCase() : event.key;
      // Enter and Space keep working on a focused button.
      if ((key === "Enter" || key === " ") && target.closest?.("button")) return;
      if (!latest.current(key)) return;
      event.preventDefault();
      // After typing, Enter should send the word and not press the last clicked button.
      if (/^[a-z]$/.test(key) && target.closest?.("button")) target.blur();
    };
    window.addEventListener("keydown", listen);
    return () => window.removeEventListener("keydown", listen);
  }, []);
}

export function LetterKeys({ onKey, marks = {}, enter = true, touchOnly = false }: {
  onKey: (key: string) => void; marks?: Record<string, string>; enter?: boolean; touchOnly?: boolean;
}) {
  const key = (letter: string) => (
    <button key={letter} type="button" data-mark={marks[letter]} aria-label={marks[letter] ? `${letter}, ${marks[letter]}` : letter} {...quickPress(() => onKey(letter))}>
      {letter}
    </button>
  );
  return (
    <div className={`letter-keys ${touchOnly ? "touch-only" : ""}`} role="group" aria-label="Letters">
      <div>{[..."qwertyuiop"].map(key)}</div>
      <div>{[..."asdfghjkl"].map(key)}</div>
      <div>
        {enter && <button type="button" className="wide" {...quickPress(() => onKey("Enter"))}>Enter</button>}
        {[..."zxcvbnm"].map(key)}
        <button type="button" className="wide" aria-label="Delete" {...quickPress(() => onKey("Backspace"))}><Delete size={20} aria-hidden="true" /></button>
      </div>
    </div>
  );
}
