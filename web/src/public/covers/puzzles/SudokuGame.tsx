// Cover users: Sudoku with notes, hints and three levels.
import { useEffect, useState } from "react";
import { Eraser, Lightbulb, Pencil } from "lucide-react";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { parseSudoku, sudokuShares, type SudokuPuzzle } from "./grid-rules";
import { PuzzleFrame, useMessage, useTyping } from "./PuzzleFrame";
import { quickPress } from "./touch";
import { usePuzzle } from "./usePuzzle";

interface Play { values: number[]; notes: number[][]; mistakes: number }

export default function SudokuGame() {
  const game = usePuzzle<SudokuPuzzle, Play>({
    id: "sudoku", file: "sudoku", parse: parseSudoku, levelOf: (line) => line.split("|")[2],
    start: (puzzle) => ({ values: puzzle.clues, notes: puzzle.clues.map(() => []), mistakes: 0 }),
  });
  const { puzzle, state } = game;
  const [at, setAt] = useState(-1);
  const [pencil, setPencil] = useState(false);
  const [message, say] = useMessage("Pick a square, then a number.");
  useEffect(() => { setAt(-1); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const done = game.round?.done ?? false;

  function put(cell: number, digit: number, mistakes: number) {
    if (!puzzle || !state) return;
    const values = state.values.map((value, i) => (i === cell ? digit : value));
    const notes = state.notes.map((marks, i) => (i === cell ? [] : sudokuShares(i, cell) ? marks.filter((mark) => mark !== digit) : marks));
    const solved = values.every((value, i) => value === puzzle.solution[i]);
    game.update({ values, notes, mistakes }, solved);
    if (solved) gameSfx.win(); else if (digit === puzzle.solution[cell]) gameSfx.tap(); else gameSfx.miss();
  }

  function enter(digit: number) {
    if (!puzzle || !state || done) return;
    if (at < 0) { say("Pick a square first."); return; }
    if (puzzle.clues[at]) return;
    if (digit === 0) {
      game.update({ ...state, values: state.values.map((value, i) => (i === at ? 0 : value)), notes: state.notes.map((marks, i) => (i === at ? [] : marks)) });
    } else if (pencil) {
      if (state.values[at]) return;
      game.update({ ...state, notes: state.notes.map((marks, i) => (i !== at ? marks : marks.includes(digit) ? marks.filter((mark) => mark !== digit) : [...marks, digit])) });
    } else if (state.values[at] !== digit) {
      const wrong = digit !== puzzle.solution[at];
      say(wrong ? "That number is not the answer." : "");
      put(at, digit, state.mistakes + (wrong ? 1 : 0));
    }
  }

  function hint() {
    if (!puzzle || !state || done) return;
    const open = state.values.flatMap((value, i) => (value === puzzle.solution[i] ? [] : [i]));
    const cell = open.includes(at) ? at : open[0];
    setAt(cell);
    say("Filled in for you. It counts as a mistake.");
    put(cell, puzzle.solution[cell], state.mistakes + 1);
  }

  useTyping((key) => {
    if (/^[1-9]$/.test(key)) { enter(Number(key)); return true; }
    if (key === "Backspace" || key === "Delete" || key === "0") { enter(0); return true; }
    if (key === "n") { setPencil((on) => !on); return true; }
    const move = { ArrowLeft: [0, -1], ArrowRight: [0, 1], ArrowUp: [-1, 0], ArrowDown: [1, 0] }[key];
    if (!move) return false;
    const from = at < 0 ? 40 : at;
    setAt(((Math.floor(from / 9) + move[0] + 9) % 9) * 9 + ((from % 9) + move[1] + 9) % 9);
    return true;
  });

  const mistakes = state?.mistakes ?? 0;
  const chosen = at >= 0 ? state?.values[at] : 0;
  return (
    <PuzzleFrame id="sudoku" label="Sudoku" steps={GROVE_GAMES.sudoku.steps} game={game} message={message} levels={["easy", "medium", "hard"]}
      scores={[["LEVEL", <span key="level" className="capital">{puzzle?.level ?? "—"}</span>], ["MISTAKES", mistakes]]}
      result={done ? { stars: mistakes <= 1 ? 3 : mistakes <= 4 ? 2 : 1 } : null}>
      {puzzle && state && (
        <div className="sudoku-layout">
          <div className="sudoku-grid">
            {state.values.map((value, i) => (
              <button key={i} type="button" data-given={puzzle.clues[i] > 0} data-at={i === at} data-near={at >= 0 && sudokuShares(i, at)}
                data-same={Boolean(chosen) && value === chosen} data-wrong={value > 0 && value !== puzzle.solution[i]}
                aria-label={`Row ${Math.floor(i / 9) + 1}, column ${(i % 9) + 1}, ${value || "empty"}${value && value !== puzzle.solution[i] ? ", not the answer" : ""}`}
                {...quickPress(() => setAt(i))}>
                {value || (state.notes[i].length > 0 && <small>{[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => <i key={n}>{state.notes[i].includes(n) ? n : ""}</i>)}</small>)}
              </button>
            ))}
          </div>
          <div className="sudoku-side">
            <div className="sudoku-tools">
              <button type="button" aria-pressed={pencil} {...quickPress(() => setPencil(!pencil))}><Pencil size={20} aria-hidden="true" /> Notes</button>
              <button type="button" {...quickPress(() => enter(0))}><Eraser size={20} aria-hidden="true" /> Erase</button>
              <button type="button" onClick={hint}><Lightbulb size={20} aria-hidden="true" /> Hint</button>
            </div>
            <div className="sudoku-pad">
              {[1, 2, 3, 4, 5, 6, 7, 8, 9].map((digit) => {
                const left = 9 - state.values.filter((value, i) => value === digit && puzzle.solution[i] === digit).length;
                return <button key={digit} type="button" disabled={left === 0} aria-label={`${digit}, ${left} left`} {...quickPress(() => enter(digit))}>{digit}<small>{left}</small></button>;
              })}
            </div>
          </div>
        </div>
      )}
    </PuzzleFrame>
  );
}
