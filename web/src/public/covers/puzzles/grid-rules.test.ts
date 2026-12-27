// Cover developers: checks the grid puzzle rules, their puzzle files and how the next puzzle is picked.
import { readFileSync } from "node:fs";
import { describe, expect, it, vi } from "vitest";
import {
  dotsHint, dotsOf, dotsSolved, parkDriveOut, parkRange, parkSlide, parkUndo, parsePark, parseDots, parseSudoku, parseTiles, solvePark,
  sudokuShares, tilesTap, type DotsPlaced, type ParkPiece, type ParkPlay, type SudokuPuzzle, type TilesPlay, type TilesPuzzle,
} from "./grid-rules";
import { epochDay, nextRound, type Round } from "./usePuzzle";

// The saved-game store opens IndexedDB as soon as it is imported, which node does not have.
vi.mock("../../../services/CoverStateStore", () => ({ readCover: vi.fn(), writeCover: vi.fn() }));

const lines = (file: string) => readFileSync(new URL(`../../../../public/games/${file}.txt`, import.meta.url), "utf8")
  .split(/\r?\n/).filter((line) => line && !line.startsWith("#"));

/** Runs a check over every line of a file and lists the failing line numbers (counted without comments). */
function every(file: string, check: (line: string, i: number) => boolean) {
  const all = lines(file);
  expect(all.length).toBeGreaterThan(0);
  expect(all.flatMap((line, i) => (check(line, i) ? [] : [`${file}.txt puzzle ${i + 1}: ${line.slice(0, 60)}`]))).toEqual([]);
}

const peers = Array.from({ length: 81 }, (_, i) => Array.from({ length: 81 }, (_, j) => j).filter((j) => sudokuShares(i, j)));

/** How many answers the clues allow, counting no further than two. */
function answers(grid: number[]): number {
  let at = -1, options: number[] = [];
  for (let i = 0; i < 81; i++) {
    if (grid[i]) continue;
    let used = 0;
    for (const j of peers[i]) used |= 1 << grid[j];
    const free = [1, 2, 3, 4, 5, 6, 7, 8, 9].filter((n) => !(used & (1 << n)));
    if (at < 0 || free.length < options.length) { at = i; options = free; }
    if (free.length < 2) break;
  }
  if (at < 0) return 1;
  let count = 0;
  for (const n of options) {
    grid[at] = n;
    count += answers(grid);
    if (count > 1) break;
  }
  grid[at] = 0;
  return count;
}

const sound = (p: SudokuPuzzle | null) => !!p
  && p.solution.every((n, i) => n >= 1 && n <= 9 && peers[i].every((j) => p.solution[j] !== n))
  && p.clues.every((n, i) => n === 0 || n === p.solution[i])
  && answers([...p.clues]) === 1;

/** Always taps a tile that shares a layer with the chosen one. */
function clears(puzzle: TilesPuzzle | null) {
  if (!puzzle) return false;
  let play: TilesPlay = { gone: puzzle.tiles.map(() => [false, false, false]), selected: -1, run: 0, best: 0 };
  let cleared = 0;
  for (let step = 0; step < 200; step++) {
    if (play.gone.every((layers) => layers.every(Boolean))) return cleared === puzzle.matches;
    if (play.selected < 0) play = tilesTap(puzzle, play, play.gone.findIndex((layers) => !layers.every(Boolean))).play;
    const next = puzzle.tiles.map((_, i) => tilesTap(puzzle, play, i)).find((result) => result.cleared > 0);
    if (!next) return false;
    cleared += next.cleared;
    play = next.play;
  }
  return false;
}

describe("puzzle files", () => {
  it("sudoku: valid solution, agreeing clues and one answer, also when reshuffled", () => {
    every("sudoku", (line, i) => sound(parseSudoku(line)) && sound(parseSudoku(line, i + 1)));
    const line = lines("sudoku")[0];
    for (let seed = 1; seed <= 20; seed++) expect(sound(parseSudoku(line, seed))).toBe(true);
  }, 15_000);

  it("tiles: every board can be cleared, also when reshuffled", () => {
    every("tiles", (line, i) => clears(parseTiles(line)) && clears(parseTiles(line, i + 1)));
  }, 15_000);

  it("dots: the answer solves it, and so do hints alone", () => every("dots", (line) => {
    const p = parseDots(line);
    if (!p) return false;
    const answer = p.pairs.map(([first, second], domino) => ({ domino, first, second, flip: false }));
    let placed: DotsPlaced[] = [];
    for (let step = 0, next; step <= p.pairs.length && (next = dotsHint(p, placed)); step++) placed = next;
    return p.answer.length === p.pairs.length * 2 && dotsSolved(p, answer) && dotsSolved(p, placed);
  }));

  it("dots: a hint never takes a twin domino out of its right place", () => every("dots", (line) => {
    const p = parseDots(line)!;
    const kind = (i: number) => [...dotsOf(p, i)].sort().join();
    const twin = p.pairs.findIndex((_, i) => p.pairs.slice(0, i).some((_pair, j) => kind(i) === kind(j)));
    if (twin < 0) return true;
    // Every domino is right except the twin, which lies where a different domino belongs.
    const other = p.pairs.findIndex((_, i) => kind(i) !== kind(twin));
    const right = p.pairs.map(([first, second], domino) => ({ domino, first, second, flip: false }));
    let placed: DotsPlaced[] = [...right.filter(({ domino }) => domino !== twin && domino !== other), { ...right[other], domino: twin }];
    for (let step = 0, next; step < 4 && (next = dotsHint(p, placed)); step++) placed = next;
    return dotsSolved(p, placed);
  }));

  it("park: every line parses", () => every("park", (line) => {
    const p = parsePark(line);
    return !!p && p.goal > 0 && p.pieces[0].horizontal && p.pieces[0].line === 2 && p.pieces.every((piece) => piece.length >= 2);
  }));

  // A sample spread over all difficulties: solving every board takes about half a minute.
  it("park: the shortest way out matches the goal, also upside down", () => {
    const sorted = lines("park").sort((a, b) => parseInt(a) - parseInt(b));
    for (let n = 0; n < 15; n++) {
      const line = sorted[Math.round((n * (sorted.length - 1)) / 14)];
      for (const seed of [0, 1]) {
        const p = parsePark(line, seed)!;
        expect(solvePark(p.pieces, p.start)?.length, `seed ${seed}: ${line}`).toBe(p.goal);
      }
    }
  }, 120_000);
});

describe("edge cases", () => {
  it("a seed gives the same puzzle every time", () => {
    const [sudoku] = lines("sudoku"), [tiles] = lines("tiles");
    expect(parseSudoku(sudoku, 7)).toEqual(parseSudoku(sudoku, 7));
    expect(parseSudoku(sudoku, 7)).not.toEqual(parseSudoku(sudoku, 8));
    expect(parseTiles(tiles, 7)).toEqual(parseTiles(tiles, 7));
    expect(parseTiles(tiles, 7)).not.toEqual(parseTiles(tiles, 8));
  });

  it("park: repeat slides count once, sliding back counts nothing, undo restores", () => {
    const start: ParkPlay = { positions: [0, 0], steps: [] };
    const once = parkSlide(start, { piece: 0, to: 1 });
    const again = parkSlide(once, { piece: 0, to: 3 });
    expect(again).toEqual({ positions: [3, 0], steps: [[0, 0]] });
    expect(parkSlide(again, { piece: 0, to: 0 })).toEqual(start);
    expect(parkSlide(once, { piece: 0, to: 1 })).toBe(once);
    const two = parkSlide(again, { piece: 1, to: 2 });
    expect(two.steps).toHaveLength(2);
    expect(parkUndo(two)).toEqual(again);
    expect(parkUndo(start)).toBe(start);
  });

  it("park: the red car drives out by itself, but only when its whole way is clear", () => {
    const pieces: ParkPiece[] = [{ line: 2, length: 2, horizontal: true }, { line: 4, length: 2, horizontal: false }];
    const blocked: ParkPlay = { positions: [0, 1], steps: [] };
    expect(parkDriveOut(pieces, blocked)).toBe(blocked);
    const clear = parkSlide(blocked, { piece: 1, to: 3 });
    expect(parkDriveOut(pieces, clear)).toEqual({ positions: [4, 3], steps: [[1, 1], [0, 0]] });
  });

  it("park: a car never passes another", () => {
    const car: ParkPiece = { line: 2, length: 2, horizontal: true };
    const pieces = [car, { ...car }, { line: 5, length: 3, horizontal: false }];
    expect(parkRange(pieces, [0, 3, 0], 0)).toEqual([0, 1]);
    expect(parkRange(pieces, [0, 3, 3], 1)).toEqual([2, 4]);
    expect(parkRange(pieces, [0, 2, 0], 2)).toEqual([0, 3]);
  });
});

describe("next puzzle", () => {
  it("counts days on the local calendar", () => {
    expect(epochDay(new Date(1970, 0, 1, 23, 59))).toBe(0);
    expect(epochDay(new Date(1970, 0, 2, 0, 1))).toBe(1);
  });

  it("daily picks the day modulo the number of puzzles", () => {
    expect(nextRound([0, 1, 2, 3, 4], null, 12, true)).toMatchObject({ index: 2, seed: 0, number: 0, seen: [2] });
    expect(nextRound([3, 8, 9], null, 4, true).index).toBe(8);
  });

  it("unlimited plays every allowed puzzle before repeating, never the last one twice", () => {
    for (const allowed of [[0, 1, 2, 3, 4], [2, 5, 7]]) {
      // Both ends of the random range, so the choice at each reshuffle is covered.
      for (const value of [0, 0.999999]) {
        let round: Round<unknown> | null = null;
        const played: number[] = [];
        for (let i = 0; i < allowed.length * 3; i++) {
          round = nextRound(allowed, round, 1, false, () => value);
          expect(round.number).toBe(i + 1);
          expect(round.seed).toBeGreaterThan(0);
          expect(round.index).not.toBe(played.at(-1));
          played.push(round.index);
        }
        for (let at = 0; at < played.length; at += allowed.length)
          expect(played.slice(at, at + allowed.length).sort((a, b) => a - b)).toEqual(allowed);
      }
    }
  });

  it("a level filter keeps what was seen in other levels", () => {
    const old = nextRound([0, 1], null, 1, false, () => 0);
    const hard = nextRound([2, 3], old, 1, false, () => 0);
    expect(hard).toMatchObject({ index: 2, seen: [0, 2] });
    const last = nextRound([2, 3], nextRound([2, 3], hard, 1, false, () => 0), 1, false, () => 0);
    expect(last).toMatchObject({ index: 2, seen: [0, 2] });
  });
});
