// Cover users: trace theme words through touching letters.
import { useEffect, useRef, useState } from "react";
import { Lightbulb } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { PuzzleFrame, useMessage } from "./PuzzleFrame";
import { usePuzzle } from "./usePuzzle";
import { TRAIL_COLUMNS, parseTrail, trailDrag, trailTouch, type TrailPuzzle } from "./word-rules";

interface Play { found: number[]; bonus: string[]; hints: number; hinted: number; level: number }

export default function WordTrail() {
  const game = usePuzzle<TrailPuzzle, Play>({
    id: "trail", file: "trail", parse: parseTrail,
    start: () => ({ found: [], bonus: [], hints: 0, hinted: -1, level: 0 }),
  });
  const { puzzle, state } = game;
  const [path, setPath] = useState<number[]>([]);
  const drag = useRef<{ id: number; before: number[]; path: number[]; moved: boolean } | null>(null);
  const [message, say] = useMessage("Drag across letters to spell a word.");
  const done = game.round?.done ?? false;
  useEffect(() => { drag.current = null; setPath([]); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const ready = state ? Math.floor(state.bonus.length / 3) - state.hints : 0;

  function judge(cells: number[]) {
    setPath([]);
    if (!puzzle || !state) return;
    const text = cells.map((cell) => puzzle.letters[cell]).join("");
    const index = puzzle.words.findIndex((word) => word.text === text);
    if (text.length < 4) { say("Too short"); return; }
    if (index >= 0 && !state.found.includes(index)) {
      const found = [...state.found, index];
      const all = found.length === puzzle.words.length;
      game.update({ ...state, found }, all);
      say(puzzle.words[index].key ? "That is the key word!" : "Found it!");
      if (all) gameSfx.win(); else gameSfx.match();
    } else if (index >= 0 || state.bonus.includes(text)) say("Already found");
    else if (puzzle.others.has(text)) {
      game.update({ ...state, bonus: [...state.bonus, text] });
      say("Bonus word");
      gameSfx.coin();
    } else { say("Not in the word list"); gameSfx.miss(); }
  }

  /** A tap on the last letter sends the word. A tap on an earlier one goes back to it. */
  function tap(before: number[], cell: number) {
    const place = before.indexOf(cell);
    if (place >= 0 && place === before.length - 1) judge(before);
    else if (place >= 0) setPath(before.slice(0, place + 1));
    else setPath(before.length && trailTouch(before.at(-1)!, cell) ? [...before, cell] : [cell]);
  }

  const cellUnder = (x: number, y: number) => {
    const cell = document.elementFromPoint(x, y)?.closest<HTMLElement>("[data-cell]");
    if (!cell) return -1;
    // Only the middle of a square counts, which makes diagonal steps easy.
    const box = cell.getBoundingClientRect();
    return Math.hypot(x - box.x - box.width / 2, y - box.y - box.height / 2) < box.width * 0.46 ? Number(cell.dataset.cell) : -1;
  };

  function hint() {
    if (!puzzle || !state) return;
    if (ready <= 0) { say("Three bonus words earn a hint."); return; }
    const open = puzzle.words.map((_, i) => i).filter((i) => !state.found.includes(i));
    const again = open.includes(state.hinted);
    const hinted = again ? state.hinted : open.find((i) => !puzzle.words[i].key) ?? open[0];
    game.update({ ...state, hints: state.hints + 1, hinted, level: again ? 2 : 1 });
    say("Look for the outlined word.");
  }

  const centre = (cell: number) => [(cell % TRAIL_COLUMNS) + 0.5, Math.floor(cell / TRAIL_COLUMNS) + 0.5];
  const line = (cells: number[]) => cells.map((cell) => centre(cell).join()).join(" ");
  const hinted = state && state.hinted >= 0 && !state.found.includes(state.hinted) ? puzzle?.words[state.hinted] : undefined;
  const hints = state?.hints ?? 0;
  return (
    <PuzzleFrame id="trail" label="Word Trail" steps={GROVE_GAMES.trail.steps} game={game} message={message}
      scores={[["FOUND", `${state?.found.length ?? 0}/${puzzle?.words.length ?? 0}`], ["BONUS", `${(state?.bonus.length ?? 0) % 3}/3`]]}
      result={done ? { stars: hints === 0 ? 3 : hints <= 2 ? 2 : 1 } : null}
      actions={!done && <Button variant="quiet" onClick={hint}><Lightbulb size={16} aria-hidden="true" /> Hint{ready > 0 ? ` (${ready})` : ""}</Button>}>
      {puzzle && state && (
        <div className="trail-layout">
          <div className="trail-side">
            <small>Theme</small>
            <h2>{puzzle.clue}</h2>
            <p className="trail-word" aria-live="polite">{path.map((cell) => puzzle.letters[cell]).join("") || "\u00a0"}</p>
            <ul>{puzzle.words.map((word, i) => <li key={word.text} data-found={state.found.includes(i)} data-key={word.key && state.found.includes(i)}>{state.found.includes(i) ? word.text : "•".repeat(word.text.length)}</li>)}</ul>
          </div>
          <div className="trail-grid"
            onPointerDown={(event) => {
              const cell = Number((event.target as HTMLElement).closest<HTMLElement>("[data-cell]")?.dataset.cell ?? -1);
              // A second finger waits, and a finger that leaves the letters can come back.
              if (cell < 0 || done || drag.current || event.button > 0) return;
              try { event.currentTarget.setPointerCapture?.(event.pointerId); } catch { /* The pointer is already gone. */ }
              drag.current = { id: event.pointerId, before: path, path: [cell], moved: false };
            }}
            onPointerMove={(event) => {
              const now = drag.current;
              if (now?.id !== event.pointerId) return;
              // The button was let go outside the letters.
              if (event.buttons === 0) { drag.current = null; return; }
              const cell = cellUnder(event.clientX, event.clientY);
              if (cell < 0 || cell === now.path.at(-1)) return;
              now.moved = true;
              now.path = trailDrag(now.path, cell);
              setPath(now.path);
            }}
            onPointerUp={(event) => {
              const now = drag.current;
              if (now?.id !== event.pointerId) return;
              drag.current = null;
              if (now.moved) judge(now.path); else tap(now.before, now.path[0]);
            }}
            onPointerCancel={(event) => {
              if (drag.current?.id !== event.pointerId) return;
              setPath(drag.current.before);
              drag.current = null;
            }}>
            <svg viewBox="0 0 6 8" aria-hidden="true">
              {state.found.map((i) => <polyline key={i} points={line(puzzle.words[i].cells)} data-key={puzzle.words[i].key} />)}
              {hinted && state.level === 2 && <polyline className="hint" points={line(hinted.cells)} />}
              <polyline className="now" points={line(path)} />
            </svg>
            {[...puzzle.letters].map((letter, cell) => {
              const word = state.found.find((i) => puzzle.words[i].cells.includes(cell));
              return (
                <button key={cell} type="button" data-cell={cell} data-found={word !== undefined} data-key={word !== undefined && puzzle.words[word].key}
                  data-path={path.includes(cell)} data-hint={hinted?.cells.includes(cell)}
                  aria-label={`${letter}, row ${Math.floor(cell / 6) + 1}, column ${(cell % 6) + 1}`}
                  onClick={(event) => { if (event.detail === 0 && !done) tap(path, cell); }}>
                  <span>{letter}</span>
                </button>
              );
            })}
          </div>
        </div>
      )}
    </PuzzleFrame>
  );
}
