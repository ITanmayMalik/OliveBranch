// Cover users: join all twelve letters into words around a circle.
import { useEffect, useRef, useState } from "react";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { PuzzleFrame, useMessage, useTyping } from "./PuzzleFrame";
import { WordBox } from "./WordBox";
import { useLetterSlide } from "./touch";
import { usePuzzle } from "./usePuzzle";
import { loopArc, loopDelete, loopSlide, loopSubmit, loopTap, loopUsed, loopWord, parseLoop, type LoopPlay, type LoopPuzzle } from "./word-rules";

// Each arc of three letters sits together, with a gap before the next arc.
const place = (i: number, radius: number) => {
  const angle = ((loopArc(i) * 90 + (i % 3 - 1) * 25) * Math.PI) / 180;
  return [50 + radius * Math.sin(angle), 50 - radius * Math.cos(angle)] as const;
};
const points = (path: number[]) => path.map((i) => place(i, 33).join()).join(" ");

export default function LetterLoop() {
  const game = usePuzzle<LoopPuzzle, LoopPlay>({ id: "loop", file: "loop", parse: parseLoop, start: () => ({ words: [], draft: [] }) });
  const { puzzle, state } = game;
  const [message, say] = useMessage("Tap letters, or slide across them.");
  useEffect(() => { say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const [wrong, setWrong] = useState(0);
  const done = game.round?.done ?? false;
  const used = state ? loopUsed(state) : new Set<number>();

  function pick(position: number) {
    if (!state || done) return;
    const next = loopTap(state, position);
    if (typeof next === "string") { say(next); gameSfx.miss(); return; }
    say("");
    gameSfx.tap();
    game.update(next);
  }

  function key(name: string): boolean {
    if (!puzzle || !state || done) return false;
    if (name === "Backspace") { game.update(loopDelete(state)); say(""); return true; }
    if (/^[a-z]$/.test(name)) {
      // A letter can be on the ring twice. Prefer one that may come next and is not used yet.
      const spots = [...puzzle.letters].flatMap((letter, i) => (letter === name ? [i] : []));
      const allowed = spots.filter((i) => typeof loopTap(state, i) !== "string");
      if (!spots.length) say("That letter is not on the ring"); else pick(allowed.find((i) => !used.has(i)) ?? allowed[0] ?? spots[0]);
      return true;
    }
    if (name !== "Enter") return false;
    send(state);
    return true;
  }
  useTyping(key);

  function send(play: LoopPlay) {
    if (!puzzle) return;
    const next = loopSubmit(play, puzzle);
    if (typeof next === "string") { say(next); gameSfx.miss(); setWrong((n) => n + 1); return; }
    const complete = loopUsed(next).size === 12;
    game.update(next, complete);
    say("");
    if (complete) gameSfx.win(); else gameSfx.match();
  }

  // The finger can pass several letters before the page draws again, so the slide keeps its own word.
  const slide = useRef<{ before: LoopPlay; play: LoopPlay } | null>(null);
  const ring = useLetterSlide({
    onStart: (spot) => {
      if (!state || done) return;
      const next = state.draft.at(-1) === spot ? state : loopTap(state, spot);
      if (typeof next === "string") { say(next); gameSfx.miss(); }
      slide.current = { before: state, play: typeof next === "string" ? state : next };
      if (next === state || typeof next === "string") return;
      say("");
      gameSfx.tap();
      game.update(next);
    },
    onEnter: (spot) => {
      const now = slide.current;
      if (!now) return;
      const next = loopSlide(now.play, spot);
      if (next === now.play) return;
      now.play = next;
      say("");
      gameSfx.tap();
      game.update(next);
    },
    // Lifting the finger sends the word, but a very short one stays for more letters.
    onEnd: (slid) => {
      const now = slide.current;
      slide.current = null;
      if (slid && now && now.play !== now.before && now.play.draft.length > 2) send(now.play);
    },
    onCancel: () => { if (slide.current) game.update(slide.current.before); slide.current = null; },
  });

  const count = state?.words.length ?? 0;
  return (
    <PuzzleFrame id="loop" label="Letter Loop" steps={GROVE_GAMES.loop.steps} game={game} message={message}
      scores={[["LETTERS", `${used.size}/12`], ["WORDS", count]]}
      result={done && puzzle ? { stars: count <= 3 ? 3 : count === 4 ? 2 : 1, detail: `One way in two words: ${puzzle.solution.join(", ").toUpperCase()}.` } : null}>
      {puzzle && state && (
        <div className="loop-layout">
          <div className="loop-ring" {...ring}>
            <svg viewBox="0 0 100 100" aria-hidden="true">
              <circle cx="50" cy="50" r="33" />
              {state.words.map((path, i) => <polyline key={i} points={points(path)} data-word={i % 4} />)}
              <polyline className="now" points={points(state.draft)} />
            </svg>
            {[...puzzle.letters].map((letter, i) => {
              const [x, y] = place(i, 42.5);
              return (
                <button key={i} type="button" data-spot={i} data-used={used.has(i)} data-draft={state.draft.includes(i)} data-last={state.draft.at(-1) === i}
                  style={{ left: `${x}%`, top: `${y}%` }} aria-label={`${letter}, arc ${loopArc(i) + 1}${used.has(i) ? ", in a word" : ""}`} onClick={(event) => { if (event.detail === 0) pick(i); }}>
                  {letter}
                </button>
              );
            })}
          </div>
          <div className="loop-side">
            <WordBox word={loopWord(puzzle.letters, state.draft)} wrong={wrong} disabled={done} onKey={key} />
            <ol>{state.words.map((path, i) => <li key={i} data-word={i % 4}>{loopWord(puzzle.letters, path)}</li>)}</ol>
          </div>
        </div>
      )}
    </PuzzleFrame>
  );
}
