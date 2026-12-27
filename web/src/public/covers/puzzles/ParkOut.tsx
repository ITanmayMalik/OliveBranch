// Cover users: slide the cars and trucks until the red car can drive out.
import { useEffect, useRef, useState } from "react";
import { Lightbulb, RotateCcw, Undo2 } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { PARK_SIZE, parkDriveOut, parkRange, parkSlide, parkUndo, parsePark, solvePark, type ParkPiece, type ParkPlay, type ParkPuzzle } from "./grid-rules";
import { PuzzleFrame, useMessage } from "./PuzzleFrame";
import { usePuzzle } from "./usePuzzle";

const LEVELS = ["easy", "medium", "hard", "expert"];
const levelOf = (line: string) => { const goal = Number(line.split(" ")[0]); return LEVELS[goal <= 7 ? 0 : goal <= 13 ? 1 : goal <= 20 ? 2 : 3]; };
const PAINT = ["#2f72c4", "#e2a52f", "#3f8f4d", "#8550b8", "#e07b28", "#168a86", "#cf4b87", "#6f7d8c", "#4a4fb0", "#8f5f3b", "#5aa9d6", "#a3b838"];

function Car({ piece, color }: { piece: ParkPiece; color: string }) {
  const length = piece.length * 100 - 14;
  const truck = piece.length === 3;
  return (
    <g transform={piece.horizontal ? "translate(7 12)" : "translate(88 7) rotate(90)"}>
      <g fill="#20262b">{[26, length - 58].map((x) => <g key={x}><rect x={x} y="-4" width="32" height="10" rx="4" /><rect x={x} y="70" width="32" height="10" rx="4" /></g>)}</g>
      <rect width={length} height="76" rx={truck ? 14 : 24} fill={color} />
      {truck ? (
        <>
          <rect x="10" y="9" width={length - 92} height="58" rx="7" fill="#fff" opacity=".3" />
          {[0, 1, 2].map((i) => <rect key={i} x={32 + i * 50} y="9" width="5" height="58" fill={color} opacity=".55" />)}
          <rect x={length - 50} y="13" width="22" height="50" rx="7" fill="#d9eef7" />
        </>
      ) : (
        <>
          <rect x="46" y="10" width="86" height="56" rx="14" fill="#fff" opacity=".26" />
          <rect x="30" y="14" width="16" height="48" rx="7" fill="#d9eef7" /><rect x="122" y="12" width="22" height="52" rx="8" fill="#d9eef7" />
        </>
      )}
      <g fill="#ffe9a6"><rect x={length - 9} y="10" width="7" height="14" rx="3" /><rect x={length - 9} y="52" width="7" height="14" rx="3" /></g>
      <g fill="#fff" opacity=".7"><rect x="2" y="12" width="5" height="12" rx="2" /><rect x="2" y="52" width="5" height="12" rx="2" /></g>
    </g>
  );
}

export default function ParkOut() {
  const game = usePuzzle<ParkPuzzle, ParkPlay & { hints: number }>({
    id: "park", file: "park", parse: parsePark, levelOf, start: (puzzle) => ({ positions: puzzle.start, steps: [], hints: 0 }),
  });
  const { puzzle, state } = game;
  const board = useRef<SVGSVGElement>(null);
  const drag = useRef<{ id: number; piece: number; from: number; range: [number, number]; point: number; at?: number } | null>(null);
  const [offset, setOffset] = useState<{ piece: number; at: number } | null>(null);
  const [glow, setGlow] = useState(-1);
  const [message, say] = useMessage("Slide the cars. Get the red one out.");
  useEffect(() => { setGlow(-1); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const done = game.round?.done ?? false;
  const goal = puzzle?.goal ?? 0;
  const moves = state?.steps.length ?? 0;

  function slide(piece: number, to: number, hints = state?.hints ?? 0) {
    if (!state || !puzzle || (to === state.positions[piece] && hints === state.hints)) return;
    const next = parkDriveOut(puzzle.pieces, parkSlide(state, { piece, to }));
    const out = next.positions[0] === PARK_SIZE - 2;
    game.update({ ...next, hints }, out);
    setGlow(-1);
    say("");
    if (out) gameSfx.win(); else gameSfx.bounce();
  }

  function hint() {
    if (!puzzle || !state || done) return;
    const move = solvePark(puzzle.pieces, state.positions)?.[0];
    if (!move) return;
    slide(move.piece, move.to, state.hints + 1);
    setGlow(move.piece);
    say(state.hints ? "Moved one for you." : "Moved one for you. Three stars need no hints.");
  }

  const pointOf = (event: { clientX: number; clientY: number }, horizontal: boolean) => {
    const box = board.current!.getBoundingClientRect();
    return horizontal ? ((event.clientX - box.x) / box.width) * 6.6 : ((event.clientY - box.y) / box.height) * 6.3;
  };

  const stars = moves <= goal && !state?.hints ? 3 : moves <= Math.round(goal * 1.5) ? 2 : 1;
  const exitRow = puzzle?.pieces[0].line ?? 2;
  return (
    <PuzzleFrame id="park" label="Park Out" steps={GROVE_GAMES.park.steps} game={game} message={message} levels={LEVELS}
      scores={[["MOVES", moves], ["BEST POSSIBLE", goal]]}
      result={done ? { stars, title: stars === 3 ? "Perfect parking!" : undefined, detail: `Out in ${moves} moves. The fewest is ${goal}.` } : null}
      actions={!done && <>
        <Button variant="quiet" aria-label="Undo" disabled={!moves} onClick={() => state && game.update({ ...state, ...parkUndo(state) })}><Undo2 size={18} aria-hidden="true" /></Button>
        <Button variant="quiet" aria-label="Start again" disabled={!moves} onClick={game.restart}><RotateCcw size={18} aria-hidden="true" /></Button>
        <Button variant="quiet" onClick={hint}><Lightbulb size={16} aria-hidden="true" /> Hint</Button>
      </>}>
      {puzzle && state && (
        <svg className="park-board" ref={board} viewBox="-15 -15 660 630" role="group" aria-label="Car park">
          <rect x="-15" y="-15" width="630" height="630" rx="26" className="park-kerb" />
          <rect width="600" height="600" rx="12" className="park-ground" />
          <rect x="595" y={exitRow * 100 + 2} width="50" height="96" className="park-ground" />
          <path d={`M608 ${exitRow * 100 + 30}l20 20-20 20`} className="park-arrow" />
          <g className="park-lines">{Array.from({ length: 36 }, (_, i) => <rect key={i} x={(i % 6) * 100 + 9} y={Math.floor(i / 6) * 100 + 9} width="82" height="82" rx="12" />)}</g>
          {puzzle.pieces.map((piece, i) => {
            const at = offset?.piece === i ? offset.at : done && i === 0 ? 7.2 : state.positions[i];
            const move = (by: number) => {
              const [low, high] = parkRange(puzzle.pieces, state.positions, i);
              slide(i, Math.min(high, Math.max(low, state.positions[i] + by)));
            };
            return (
              <g key={i} className="park-piece" role="button" tabIndex={done ? -1 : 0} data-out={done && i === 0} data-glow={glow === i} data-drag={offset?.piece === i}
                aria-label={`${i === 0 ? "Red car" : piece.length === 3 ? `Truck ${i}` : `Car ${i}`}, ${piece.horizontal ? `row ${piece.line + 1}, slides left and right` : `column ${piece.line + 1}, slides up and down`}, at ${state.positions[i] + 1}`}
                style={{ transform: piece.horizontal ? `translate(${at * 100}px, ${piece.line * 100}px)` : `translate(${piece.line * 100}px, ${at * 100}px)` }}
                onKeyDown={(event) => {
                  const by = { ArrowLeft: piece.horizontal ? -1 : 0, ArrowRight: piece.horizontal ? 1 : 0, ArrowUp: piece.horizontal ? 0 : -1, ArrowDown: piece.horizontal ? 0 : 1 }[event.key];
                  if (by === undefined || done) return;
                  event.preventDefault();
                  if (by) move(by);
                }}
                onPointerDown={(event) => {
                  // One car at a time: a second finger waits.
                  if (done || drag.current || event.button > 0) return;
                  event.currentTarget.setPointerCapture?.(event.pointerId);
                  drag.current = { id: event.pointerId, piece: i, from: state.positions[i], range: parkRange(puzzle.pieces, state.positions, i), point: pointOf(event, piece.horizontal) };
                }}
                onPointerMove={(event) => {
                  const now = drag.current;
                  if (now?.piece !== i || now.id !== event.pointerId) return;
                  const to = now.from + pointOf(event, piece.horizontal) - now.point;
                  now.at = Math.min(now.range[1], Math.max(now.range[0], to));
                  setOffset({ piece: i, at: now.at });
                }}
                onPointerUp={(event) => {
                  // The last place comes from the finger itself, so a quick flick is never cut short.
                  const now = drag.current;
                  if (now?.id !== event.pointerId) return;
                  drag.current = null;
                  if (now.piece === i && now.at !== undefined) slide(i, Math.round(now.at));
                  setOffset(null);
                }}
                onPointerCancel={(event) => { if (drag.current?.id === event.pointerId) { drag.current = null; setOffset(null); } }}>
                <rect width={piece.horizontal ? piece.length * 100 : 100} height={piece.horizontal ? 100 : piece.length * 100} fill="transparent" />
                <Car piece={piece} color={i === 0 ? "#d63a2f" : PAINT[(i - 1) % PAINT.length]} />
              </g>
            );
          })}
        </svg>
      )}
    </PuzzleFrame>
  );
}
