// Cover users: the tiny crossword and the longer one. Both use the same board.
import { useEffect, useRef, useState } from "react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { LetterKeys, PuzzleFrame, useMessage, useTyping } from "./PuzzleFrame";
import { clueSwipe, quickPress } from "./touch";
import { usePuzzle } from "./usePuzzle";
import { parseCross, type CrossEntry, type CrossPuzzle } from "./word-rules";

interface Play { letters: string[]; wrong: number[]; checks: number }

function CrossGame({ id, label }: { id: "quick" | "cross"; label: string }) {
  const game = usePuzzle<CrossPuzzle, Play>({
    id, file: id, parse: parseCross,
    start: (puzzle) => ({ letters: new Array<string>(puzzle.solution.length).fill(""), wrong: [], checks: 0 }),
  });
  const { puzzle, state } = game;
  const [at, setAt] = useState(0);
  const [across, setAcross] = useState(true);
  const swipe = useRef<{ id: number; x: number; y: number } | null>(null);
  const [message, say] = useMessage("Pick a square and type.");
  useEffect(() => { setAt(puzzle?.entries[0].cells[0] ?? 0); setAcross(true); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps

  const entryAt = (cell: number, way: boolean) => puzzle?.entries.find((entry) => entry.across === way && entry.cells.includes(cell));
  const entry = entryAt(at, across) ?? entryAt(at, !across);
  const done = game.round?.done ?? false;

  function choose(next: CrossEntry) {
    setAcross(next.across);
    setAt(next.cells.find((cell) => !state?.letters[cell]) ?? next.cells[0]);
  }

  function key(name: string): boolean {
    if (!puzzle || !state || !entry || done) return false;
    const place = entry.cells.indexOf(at);
    if (/^[a-z]$/.test(name)) {
      const letters = state.letters.map((letter, i) => (i === at ? name.toUpperCase() : letter));
      const full = letters.every((letter, i) => letter || puzzle.solution[i] === "#");
      const right = full && letters.every((letter, i) => puzzle.solution[i] === "#" || letter === puzzle.solution[i]);
      game.update({ ...state, letters, wrong: state.wrong.filter((cell) => cell !== at) }, right);
      const rest = [...entry.cells.slice(place + 1), ...entry.cells.slice(0, place)];
      setAt(rest.find((cell) => !letters[cell]) ?? entry.cells[place + 1] ?? at);
      say(right ? "" : full ? "The grid is full, but some letters are wrong." : "");
      if (right) gameSfx.win(); else gameSfx.tap();
      return true;
    }
    if (name === "Backspace") {
      const cell = state.letters[at] ? at : entry.cells[Math.max(0, place - 1)];
      game.update({ ...state, letters: state.letters.map((letter, i) => (i === cell ? "" : letter)), wrong: state.wrong.filter((i) => i !== cell) });
      setAt(cell);
      return true;
    }
    if (name === " ") { if (entryAt(at, !across)) setAcross(!across); return true; }
    if (name === "Enter" || name === "Tab") { step(1); return true; }
    const move = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -puzzle.size, ArrowDown: puzzle.size }[name];
    if (!move) return false;
    const sideways = Math.abs(move) === 1;
    if (sideways !== entry.across && entryAt(at, sideways)) { setAcross(sideways); return true; }
    for (let cell = at + move; cell >= 0 && cell < puzzle.solution.length && (!sideways || Math.floor(cell / puzzle.size) === Math.floor(at / puzzle.size)); cell += move)
      if (puzzle.solution[cell] !== "#") { setAt(cell); break; }
    return true;
  }
  // Tab keeps its normal job on the page, so only the other keys reach the board.
  useTyping((name) => name !== "Tab" && key(name));

  function step(by: number) {
    if (!puzzle || !entry) return;
    const count = puzzle.entries.length;
    choose(puzzle.entries[(puzzle.entries.indexOf(entry) + by + count) % count]);
  }

  function check() {
    if (!puzzle || !state) return;
    const wrong = state.letters.flatMap((letter, i) => (letter && letter !== puzzle.solution[i] ? [i] : []));
    game.update({ ...state, wrong, checks: state.checks + 1 });
    say(wrong.length ? "Wrong letters are marked." : "No wrong letters so far.");
    if (wrong.length) gameSfx.miss(); else gameSfx.match();
  }

  const checks = state?.checks ?? 0;
  return (
    <PuzzleFrame id={id} label={label} steps={GROVE_GAMES[id].steps} game={game} message={message}
      scores={[["CHECKS", checks], ["SOLVED", game.round?.solved ?? 0]]}
      result={done ? { stars: checks === 0 ? 3 : checks <= 2 ? 2 : 1 } : null}
      actions={!done && <Button variant="quiet" onClick={check}>Check</Button>}>
      {puzzle && state && (
        <div className="cross-layout" data-size={puzzle.size}>
          <div className="cross-grid" style={{ gridTemplate: `repeat(${puzzle.size}, minmax(0, 1fr)) / repeat(${puzzle.size}, minmax(0, 1fr))` }}>
            {[...puzzle.solution].map((letter, i) => letter === "#" ? <span key={i} className="cross-block" /> : (
              <button key={i} type="button" data-word={entry?.cells.includes(i)} data-at={i === at} data-wrong={state.wrong.includes(i)}
                aria-label={`Row ${Math.floor(i / puzzle.size) + 1}, column ${(i % puzzle.size) + 1}, ${state.letters[i] || "empty"}${state.wrong.includes(i) ? ", wrong letter" : ""}`}
                {...quickPress(() => {
                  if (i === at && entryAt(i, !across)) setAcross(!across);
                  else if (!entryAt(i, across)) setAcross(!across);
                  setAt(i);
                })}>
                {puzzle.numbers[i] && <small>{puzzle.numbers[i]}</small>}{state.letters[i]}
              </button>
            ))}
          </div>
          <div className="cross-clue"
            onPointerDown={(event) => { if (!swipe.current && event.pointerType !== "mouse") swipe.current = { id: event.pointerId, x: event.clientX, y: event.clientY }; }}
            onPointerUp={(event) => {
              const from = swipe.current;
              if (from?.id !== event.pointerId) return;
              swipe.current = null;
              const by = clueSwipe(event.clientX - from.x, event.clientY - from.y);
              if (by) step(by);
            }}
            onPointerCancel={() => { swipe.current = null; }}>
            <button type="button" aria-label="Previous clue" onClick={() => step(-1)}>‹</button>
            <p><b>{entry?.number} {entry?.across ? "Across" : "Down"}</b> {entry?.clue}</p>
            <button type="button" aria-label="Next clue" onClick={() => step(1)}>›</button>
          </div>
          <div className="cross-lists">
            {[true, false].map((way) => (
              <div key={String(way)}>
                <h2>{way ? "Across" : "Down"}</h2>
                <ul>
                  {puzzle.entries.filter((item) => item.across === way).map((item) => (
                    <li key={item.number}>
                      <button type="button" aria-pressed={item === entry} data-filled={item.cells.every((cell) => state.letters[cell])} onClick={() => choose(item)}>
                        <b>{item.number}</b> {item.clue}
                      </button>
                    </li>
                  ))}
                </ul>
              </div>
            ))}
          </div>
          <LetterKeys onKey={key} enter={false} touchOnly />
        </div>
      )}
    </PuzzleFrame>
  );
}

export const QuickCross = () => <CrossGame id="quick" label="Quick Cross" />;
export const BigCross = () => <CrossGame id="cross" label="Big Cross" />;
