// Cover users: lay every domino so each coloured area keeps its rule.
import { useEffect, useRef, useState, type CSSProperties, type PointerEvent } from "react";
import { createPortal } from "react-dom";
import { Lightbulb, RotateCw } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { dotsAreaState, dotsAt, dotsHint, dotsOf, dotsPlace, dotsSolved, dotsValues, parseDots, seededRandom, shuffled, type DotsArea, type DotsPlaced, type DotsPuzzle } from "./grid-rules";
import { PuzzleFrame, useMessage } from "./PuzzleFrame";
import { quickPress } from "./touch";
import { usePuzzle } from "./usePuzzle";

interface Play { placed: DotsPlaced[]; hints: number; turns: number[] }

const PIPS = [[], [4], [0, 8], [0, 4, 8], [0, 2, 6, 8], [0, 2, 4, 6, 8], [0, 2, 3, 5, 6, 8]];
const Pips = ({ n }: { n: number }) => (
  <svg className="pips" viewBox="0 0 30 30" aria-hidden="true">{PIPS[n].map((p) => <circle key={p} cx={7 + (p % 3) * 8} cy={7 + Math.floor(p / 3) * 8} r="2.9" />)}</svg>
);
const badge = ({ rule, arg }: DotsArea) => ({ s: `${arg}`, e: "=", d: "≠", g: `>${arg}`, l: `<${arg}` })[rule] ?? "";
const spoken = ({ rule, arg }: DotsArea) => ({ s: `total of ${arg}`, e: "all equal", d: "all different", g: `each more than ${arg}`, l: `each less than ${arg}` })[rule] ?? "no rule";

export default function DominoDots() {
  const game = usePuzzle<DotsPuzzle, Play>({ id: "dots", file: "dots", parse: parseDots, start: (puzzle) => ({ placed: [], hints: 0, turns: puzzle.pairs.map(() => 0) }) });
  const { puzzle, state, round } = game;
  const [chosen, setChosen] = useState(-1);
  const [ghost, setGhost] = useState<{ domino: number; x: number; y: number } | null>(null);
  const press = useRef<{ id: number; domino: number; x: number; y: number; lift: number; moved: boolean; tap: () => void } | null>(null);
  const dragged = useRef(false);
  const board = useRef<HTMLDivElement>(null);
  const [message, say] = useMessage("Drag a domino to the board. Tap it to turn it.");
  useEffect(() => { setChosen(-1); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const done = round?.done ?? false;
  const order = puzzle ? shuffled(puzzle.pairs.map((_, i) => i), seededRandom(round?.seed || 7)) : [];
  // Four turns: across, down, and both the other way round. The count keeps growing, so a domino always spins forward.
  const upright = (domino: number) => (state?.turns[domino] ?? 0) % 2 === 1;
  const flipped = (domino: number) => (state?.turns[domino] ?? 0) % 4 >= 2;
  const body = (domino: number) => {
    const [a, b] = dotsOf(puzzle!, domino);
    return <span className="domino-body" style={{ rotate: `${(state?.turns[domino] ?? 0) * 90}deg` }}><Pips n={a} /><Pips n={b} /></span>;
  };

  function commit(placed: DotsPlaced[], hints = state?.hints ?? 0) {
    if (!puzzle || !state) return;
    const solved = dotsSolved(puzzle, placed);
    game.update({ ...state, placed, hints }, solved);
    say(!solved && placed.length === puzzle.pairs.length ? "Every domino is down, but a rule is broken." : "");
    if (solved) gameSfx.win(); else gameSfx.bounce();
  }

  function layAt(domino: number, row: number, col: number, shifts = [0, -1]) {
    if (!puzzle || !state) return false;
    const down = upright(domino);
    // The square that was tapped can be either half of the domino.
    for (const shift of shifts) {
      const first = dotsAt(puzzle, row + (down ? shift : 0), col + (down ? 0 : shift));
      const second = dotsAt(puzzle, row + (down ? shift + 1 : 0), col + (down ? 0 : shift + 1));
      const placed = first >= 0 && second >= 0 ? dotsPlace(puzzle, state.placed, { domino, first, second, flip: flipped(domino) }) : null;
      if (placed) { commit(placed); setChosen(-1); return true; }
    }
    say("That domino does not fit there.");
    gameSfx.miss();
    return false;
  }

  function turn(domino: number) {
    if (!state || done) return;
    gameSfx.tap();
    game.update({ ...state, turns: state.turns.map((n, i) => (i === domino ? n + 1 : n)) });
    setChosen(domino);
  }

  const start = (domino: number, tap: () => void) => (event: PointerEvent<HTMLElement>) => {
    // One domino at a time: a second finger waits.
    if (done || press.current || event.button > 0) return;
    event.currentTarget.setPointerCapture?.(event.pointerId);
    // Under a finger the domino floats a little higher, so it stays in view.
    const lift = event.pointerType === "touch" && puzzle && board.current ? (board.current.offsetWidth / puzzle.columns) * 0.9 : 0;
    press.current = { id: event.pointerId, domino, x: event.clientX, y: event.clientY, lift, moved: false, tap };
  };
  const move = (event: PointerEvent) => {
    const now = press.current;
    if (now?.id !== event.pointerId || (!now.moved && Math.hypot(event.clientX - now.x, event.clientY - now.y) < (now.lift ? 10 : 6))) return;
    now.moved = true;
    setGhost({ domino: now.domino, x: event.clientX, y: event.clientY - now.lift });
  };
  const end = (event: PointerEvent) => {
    const now = press.current;
    if (now?.id !== event.pointerId) return;
    press.current = null;
    setGhost(null);
    // A finger taps the moment it lifts. The click that follows is not a second tap.
    dragged.current = now.moved || now.lift > 0;
    if (!now.moved && now.lift) now.tap();
    if (!now.moved || !puzzle || !state || !board.current) return;
    const box = board.current.getBoundingClientRect();
    const cell = box.width / puzzle.columns;
    const x = (event.clientX - box.x) / cell, y = (event.clientY - now.lift - box.y) / cell;
    if (x < -0.5 || y < -0.5 || x > puzzle.columns + 0.5 || y > puzzle.rows + 0.5) {
      if (state.placed.some((item) => item.domino === now.domino)) commit(state.placed.filter((item) => item.domino !== now.domino));
      return;
    }
    const down = upright(now.domino);
    layAt(now.domino, Math.floor(down ? y - 0.5 : y), Math.floor(down ? x : x - 0.5), [0]);
  };
  const handlers = (domino: number, tap: () => void) => ({
    onPointerDown: start(domino, tap), onClick: tap, onPointerMove: move, onPointerUp: end, onPointerCancel: (event: PointerEvent) => { if (press.current?.id === event.pointerId) { press.current = null; setGhost(null); } },
  });

  function pick(domino: number) {
    if (done) return;
    if (chosen === domino) { turn(domino); return; }
    setChosen(domino);
    gameSfx.tap();
    say("Tap a square to place it, or tap it again to turn it.");
  }

  function lift(item: DotsPlaced) {
    if (!state || done) return;
    commit(state.placed.filter((other) => other !== item));
    setChosen(item.domino);
  }

  function hint() {
    if (!puzzle || !state || done) return;
    const placed = dotsHint(puzzle, state.placed);
    if (placed) { commit(placed, state.hints + 1); say("One domino is placed for you."); }
  }

  const values = puzzle && state ? dotsValues(puzzle, state.placed) : [];
  const hints = state?.hints ?? 0;
  const halves = (domino: number) => { const [a, b] = dotsOf(puzzle!, domino); return flipped(domino) ? [b, a] : [a, b]; };
  return (
    <PuzzleFrame id="dots" label="Domino Dots" steps={GROVE_GAMES.dots.steps} game={game} message={message}
      scores={[["PLACED", `${state?.placed.length ?? 0}/${puzzle?.pairs.length ?? 0}`], ["HINTS", hints]]}
      result={done ? { stars: hints === 0 ? 3 : hints <= 2 ? 2 : 1 } : null}
      actions={!done && <>
        {chosen >= 0 && <Button variant="quiet" onClick={() => turn(chosen)}><RotateCw size={16} aria-hidden="true" /> Turn</Button>}
        <Button variant="quiet" onClick={hint}><Lightbulb size={16} aria-hidden="true" /> Hint</Button>
      </>}>
      {puzzle && state && (
        <div className="dots-layout" style={{ "--columns": puzzle.columns, "--rows": puzzle.rows } as CSSProperties}
          onPointerDownCapture={() => { dragged.current = false; }}
          onClickCapture={(event) => {
            // The click that a browser sends after a drag is not a tap.
            if (dragged.current && event.detail > 0) event.stopPropagation();
            dragged.current = false;
          }}>
          <div className="dots-board" ref={board} style={{ gridTemplateColumns: `repeat(${puzzle.columns}, 1fr)`, aspectRatio: `${puzzle.columns} / ${puzzle.rows}` }}>
            {puzzle.cells.map((cell, i) => {
              const area = puzzle.areas[cell.area];
              const placed = state.placed.find((item) => item.first === i || item.second === i);
              const same = (row: number, col: number) => { const other = dotsAt(puzzle, row, col); return other >= 0 && puzzle.cells[other].area === cell.area; };
              const ends = placed && (placed.second === placed.first + 1 && puzzle.cells[placed.first].row === puzzle.cells[placed.second].row ? "across" : "down");
              return (
                <button key={i} type="button" className="dots-cell" data-area={area.rule === "f" ? "free" : cell.area % 7}
                  data-state={String(dotsAreaState(area, values))}
                  style={{ gridRow: cell.row + 1, gridColumn: cell.col + 1 }}
                  data-up={same(cell.row - 1, cell.col)} data-down={same(cell.row + 1, cell.col)} data-left={same(cell.row, cell.col - 1)} data-right={same(cell.row, cell.col + 1)}
                  aria-label={`Row ${cell.row + 1}, column ${cell.col + 1}, ${spoken(area)}, ${values[i] < 0 ? "empty" : `${values[i]} dots`}`}
                  {...(placed ? handlers(placed.domino, () => lift(placed)) : quickPress(() => {
                    if (done) return;
                    if (chosen >= 0) layAt(chosen, cell.row, cell.col);
                    else say("Tap a domino in the tray first.");
                  }))}>
                  {placed && <span className="dots-half" data-way={ends} data-end={placed.first === i ? "a" : "b"} style={{ "--spin": `${(ends === "down" ? 90 : 0) + (placed.flip ? 180 : 0)}deg` } as CSSProperties}><Pips n={values[i]} /></span>}
                  {area.cells.at(-1) === i && area.rule !== "f" && <b className="dots-rule">{badge(area)}</b>}
                </button>
              );
            })}
          </div>
          <div className="dots-tray" role="group" aria-label="Dominoes">
            {order.filter((domino) => !state.placed.some((item) => item.domino === domino)).map((domino) => {
              const [a, b] = halves(domino);
              return (
                <button key={domino} type="button" className="domino" data-upright={upright(domino)} aria-pressed={chosen === domino} data-ghosted={ghost?.domino === domino}
                  aria-label={`Domino with ${a} and ${b} dots, ${upright(domino) ? "upright" : "flat"}`} {...handlers(domino, () => pick(domino))}>
                  {body(domino)}
                </button>
              );
            })}
          </div>
          {ghost && createPortal(
            <span className="domino domino-ghost" data-upright={upright(ghost.domino)} aria-hidden="true"
              style={{ left: ghost.x, top: ghost.y, "--d": `${(board.current?.offsetWidth ?? 0) / puzzle.columns}px` } as CSSProperties}>
              {body(ghost.domino)}
            </span>,
            document.body,
          )}
        </div>
      )}
    </PuzzleFrame>
  );
}
