// Cover users: rules of Sudoku, Tile Pairs, Domino Dots and Park Out.

/** A small repeatable random source, so a saved puzzle opens the same way again. */
export function seededRandom(seed: number) {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export function shuffled<T>(items: readonly T[], random: () => number): T[] {
  const list = [...items];
  for (let i = list.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [list[i], list[j]] = [list[j], list[i]];
  }
  return list;
}

/* Sudoku */
export interface SudokuPuzzle { clues: number[]; solution: number[]; level: string }

/** With a seed, the numbers, rows and columns are swapped around, which makes a new puzzle that still has one answer. */
export function parseSudoku(line: string, seed = 0): SudokuPuzzle | null {
  const [clues, solution, level] = line.split("|");
  if (clues.length !== 81 || solution?.length !== 81) return null;
  if (!seed) return { clues: [...clues].map(Number), solution: [...solution].map(Number), level };
  const random = seededRandom(seed);
  const digits = [0, ...shuffled([1, 2, 3, 4, 5, 6, 7, 8, 9], random)];
  const lines = () => shuffled([0, 1, 2], random).flatMap((band) => shuffled([0, 1, 2], random).map((i) => band * 3 + i));
  const rows = lines(), columns = lines(), turn = random() < 0.5;
  const change = (text: string) => Array.from({ length: 81 }, (_, i) => {
    const row = rows[Math.floor(i / 9)], column = columns[i % 9];
    return digits[Number(text[turn ? column * 9 + row : row * 9 + column])];
  });
  return { clues: change(clues), solution: change(solution), level };
}

export const sudokuBox = (i: number) => Math.floor(i / 27) * 3 + Math.floor((i % 9) / 3);
export const sudokuShares = (a: number, b: number) =>
  a !== b && (Math.floor(a / 9) === Math.floor(b / 9) || a % 9 === b % 9 || sudokuBox(a) === sudokuBox(b));

/* Tile Pairs */
export type TileShape = "circle" | "square" | "triangle" | "diamond" | "half" | "ring" | "petal" | "leaf" | "wave" | "star";
const PATTERNS: { shapes: TileShape[]; hues: string[] }[] = [
  { shapes: ["circle", "square", "triangle", "diamond", "ring"], hues: ["red", "blue", "teal", "gold", "purple", "brown"] },
  { shapes: ["petal", "leaf", "circle", "half", "star"], hues: ["pink", "green", "orange", "purple", "gold", "teal"] },
  { shapes: ["wave", "circle", "ring", "half", "triangle"], hues: ["blue", "teal", "indigo", "pink", "gold", "green"] },
  { shapes: ["square", "triangle", "diamond", "ring", "star"], hues: ["red", "orange", "gold", "green", "blue", "purple"] },
  { shapes: ["leaf", "petal", "wave", "circle", "diamond"], hues: ["green", "teal", "gold", "brown", "pink", "red"] },
  { shapes: ["half", "star", "wave", "ring", "square"], hues: ["indigo", "purple", "pink", "orange", "gold", "blue"] },
];
export interface TileLayer { shape: TileShape; hue: string }
export interface TilesPuzzle { tiles: TileLayer[][]; matches: number }
export interface TilesPlay { gone: boolean[][]; selected: number; run: number; best: number }

/** With a seed, the board takes another look: its own set of shapes and colours, and its tiles in new places. */
export function parseTiles(line: string, seed = 0): TilesPuzzle | null {
  const [set, body] = line.split("|");
  const codes = body?.trim().split(/\s+/) ?? [];
  if (codes.length !== 36) return null;
  const random = seededRandom(seed);
  const base = seed ? PATTERNS[Math.floor(random() * PATTERNS.length)] : PATTERNS[Number(set)];
  const shapes = seed ? shuffled(base.shapes, random) : base.shapes;
  const hues = seed ? shuffled(base.hues, random) : base.hues;
  const tiles = (seed ? shuffled(codes, random) : codes).map((code) =>
    [0, 1, 2].map((layer) => ({ shape: shapes[Number(code[layer * 2])], hue: hues[Number(code[layer * 2 + 1])] })));
  return { tiles, matches: 54 };
}

/** Picks a tile. Layers it shares with the chosen tile clear from both, and the run goes on from the new tile. */
export function tilesTap(puzzle: TilesPuzzle, play: TilesPlay, index: number): { play: TilesPlay; cleared: number; missed: boolean } {
  const empty = (tile: number) => play.gone[tile].every(Boolean);
  const same = { play, cleared: 0, missed: false };
  if (index === play.selected || empty(index)) return same;
  if (play.selected < 0) return { ...same, play: { ...play, selected: index, run: 0 } };
  const from = play.selected;
  const gone = play.gone.map((layers) => [...layers]);
  let cleared = 0;
  puzzle.tiles[from].forEach((a, i) => puzzle.tiles[index].forEach((b, j) => {
    if (gone[from][i] || gone[index][j] || a.shape !== b.shape || a.hue !== b.hue) return;
    gone[from][i] = gone[index][j] = true;
    cleared += 1;
  }));
  if (!cleared) return { play: { ...play, selected: index, run: 0 }, cleared, missed: true };
  const run = play.run + cleared;
  return { play: { gone, selected: gone[index].every(Boolean) ? -1 : index, run, best: Math.max(play.best, run) }, cleared, missed: false };
}

/* Domino Dots */
export interface DotsArea { rule: string; arg: number; cells: number[] }
export interface DotsPuzzle {
  rows: number; columns: number; cells: { row: number; col: number; area: number }[];
  areas: DotsArea[]; answer: number[]; pairs: [number, number][];
}
/** A domino on the board. `flip` puts its second half on the first square. */
export interface DotsPlaced { domino: number; first: number; second: number; flip: boolean }

export const dotsAt = (p: DotsPuzzle, row: number, col: number) => p.cells.findIndex((cell) => cell.row === row && cell.col === col);

export function parseDots(line: string): DotsPuzzle | null {
  const [layout, rules, values, tiling] = line.split("|");
  if (!tiling) return null;
  const grid = layout.split("/");
  const cells = grid.flatMap((text, row) => [...text].flatMap((ch, col) => (ch === "." ? [] : [{ row, col, area: ch.charCodeAt(0) - 97 }])));
  const areas = rules.split(",").map((text, area) => ({
    rule: text[0], arg: Number(text.slice(1)), cells: cells.flatMap((cell, i) => (cell.area === area ? [i] : [])),
  }));
  const puzzle: DotsPuzzle = { rows: grid.length, columns: Math.max(...grid.map((row) => row.length)), cells, areas, answer: [...values].map(Number), pairs: [] };
  const covered = new Set<number>();
  let step = 0;
  for (let i = 0; i < cells.length; i++) {
    if (covered.has(i)) continue;
    const down = tiling[step++] === "D";
    const other = dotsAt(puzzle, cells[i].row + (down ? 1 : 0), cells[i].col + (down ? 0 : 1));
    if (other < 0 || covered.has(other)) return null;
    covered.add(i).add(other);
    puzzle.pairs.push([i, other]);
  }
  return values.length === cells.length ? puzzle : null;
}

export const dotsOf = (p: DotsPuzzle, domino: number) => p.pairs[domino].map((cell) => p.answer[cell]) as [number, number];

export function dotsValues(p: DotsPuzzle, placed: DotsPlaced[]) {
  const values = new Array<number>(p.cells.length).fill(-1);
  for (const { domino, first, second, flip } of placed) {
    const [a, b] = dotsOf(p, domino);
    values[first] = flip ? b : a;
    values[second] = flip ? a : b;
  }
  return values;
}

/** True when a full area keeps its rule, false when it breaks it, null while it has empty squares. */
export function dotsAreaState({ rule, arg, cells }: DotsArea, values: number[]): boolean | null {
  const dots = cells.map((cell) => values[cell]);
  if (dots.includes(-1)) return null;
  switch (rule) {
    case "s": return dots.reduce((sum, n) => sum + n, 0) === arg;
    case "e": return dots.every((n) => n === dots[0]);
    case "d": return new Set(dots).size === dots.length;
    case "g": return dots.every((n) => n > arg);
    case "l": return dots.every((n) => n < arg);
    default: return true;
  }
}

/** Puts a domino on two free squares side by side, or returns null when it does not fit. */
export function dotsPlace(p: DotsPuzzle, placed: DotsPlaced[], next: DotsPlaced): DotsPlaced[] | null {
  const a = p.cells[next.first], b = p.cells[next.second];
  if (!a || !b || Math.abs(a.row - b.row) + Math.abs(a.col - b.col) !== 1) return null;
  const others = placed.filter((item) => item.domino !== next.domino);
  const taken = others.flatMap((item) => [item.first, item.second]);
  return taken.includes(next.first) || taken.includes(next.second) ? null : [...others, next];
}

export const dotsSolved = (p: DotsPuzzle, placed: DotsPlaced[]) =>
  placed.length === p.pairs.length && p.areas.every((area) => dotsAreaState(area, dotsValues(p, placed)));

/** Puts one domino where the answer has it, moving others out of the way. */
export function dotsHint(p: DotsPuzzle, placed: DotsPlaced[]): DotsPlaced[] | null {
  const values = dotsValues(p, placed);
  const target = p.pairs.find(([first, second]) => values[first] !== p.answer[first] || values[second] !== p.answer[second]);
  if (!target) return null;
  const [first, second] = target;
  const wanted = [p.answer[first], p.answer[second]];
  const matches = p.pairs.map((_, i) => i).filter((i) => {
    const [a, b] = dotsOf(p, i);
    return (a === wanted[0] && b === wanted[1]) || (b === wanted[0] && a === wanted[1]);
  });
  // Of two equal dominoes, take the one in the tray, or else the one that is not yet in a right place.
  const settled = (domino: number) => placed.some((item) => item.domino === domino && p.pairs.some((pair) =>
    pair.includes(item.first) && pair.includes(item.second) && pair.every((cell) => values[cell] === p.answer[cell])));
  const domino = matches.find((i) => !placed.some((item) => item.domino === i)) ?? matches.find((i) => !settled(i)) ?? matches[0];
  const rest = placed.filter((item) => item.domino !== domino && ![item.first, item.second].some((cell) => cell === first || cell === second));
  return [...rest, { domino, first, second, flip: dotsOf(p, domino)[0] !== wanted[0] }];
}

/* Park Out */
export const PARK_SIZE = 6;
export interface ParkPiece { line: number; length: number; horizontal: boolean }
export interface ParkPuzzle { pieces: ParkPiece[]; start: number[]; goal: number }
export interface ParkMove { piece: number; to: number }

/** Boards are 36 characters, row by row; "A" is the red car. An odd seed turns the board upside down. */
export function parsePark(line: string, seed = 0): ParkPuzzle | null {
  const [goal, text] = line.split(" ");
  if (text?.length !== 36) return null;
  const board = seed % 2 ? [5, 4, 3, 2, 1, 0].map((row) => text.slice(row * 6, row * 6 + 6)).join("") : text;
  const letters = [...new Set(board)].filter((ch) => ch !== ".").sort();
  const found = letters.map((letter) => {
    const cells = [...board].flatMap((ch, i) => (ch === letter ? [i] : []));
    const horizontal = cells[1] - cells[0] === 1;
    const row = Math.floor(cells[0] / 6), column = cells[0] % 6;
    return { piece: { line: horizontal ? row : column, length: cells.length, horizontal }, at: horizontal ? column : row };
  });
  return { pieces: found.map((item) => item.piece), start: found.map((item) => item.at), goal: Number(goal) };
}

const parkCells = (piece: ParkPiece, at: number) =>
  Array.from({ length: piece.length }, (_, i) => (piece.horizontal ? piece.line * 6 + at + i : (at + i) * 6 + piece.line));

export function parkRange(pieces: ParkPiece[], positions: number[], index: number): [number, number] {
  const taken = new Set(pieces.flatMap((piece, i) => (i === index ? [] : parkCells(piece, positions[i]))));
  const free = (at: number) => parkCells(pieces[index], at).every((cell) => !taken.has(cell));
  let low = positions[index], high = positions[index];
  while (low > 0 && free(low - 1)) low--;
  while (high + pieces[index].length < PARK_SIZE && free(high + 1)) high++;
  return [low, high];
}

/** A shortest way out, found by trying every board that can be reached. */
export function solvePark(pieces: ParkPiece[], positions: number[]): ParkMove[] | null {
  const start = positions.join("");
  const before = new Map<string, [string, ParkMove] | null>([[start, null]]);
  const queue = [start];
  for (let head = 0; head < queue.length; head++) {
    const places = [...queue[head]].map(Number);
    if (places[0] === PARK_SIZE - 2) {
      const moves: ParkMove[] = [];
      for (let step = before.get(queue[head]); step; step = before.get(step[0])) moves.unshift(step[1]);
      return moves;
    }
    pieces.forEach((_, piece) => {
      const [low, high] = parkRange(pieces, places, piece);
      for (let to = low; to <= high; to++) {
        const next = [...places];
        next[piece] = to;
        const key = next.join("");
        if (before.has(key)) continue;
        before.set(key, [queue[head], { piece, to }]);
        queue.push(key);
      }
    });
  }
  return null;
}

export interface ParkPlay { positions: number[]; steps: [number, number][] }

/** Sliding the same car twice in a row counts once, and sliding it back counts as nothing. */
export function parkSlide(play: ParkPlay, { piece, to }: ParkMove): ParkPlay {
  const from = play.positions[piece];
  if (from === to) return play;
  const positions = play.positions.map((at, i) => (i === piece ? to : at));
  const last = play.steps.at(-1);
  if (last?.[0] !== piece) return { positions, steps: [...play.steps, [piece, from]] };
  return { positions, steps: last[1] === to ? play.steps.slice(0, -1) : play.steps };
}

/** Once nothing stands between the red car and the exit, it drives out by itself. That counts as its move. */
export function parkDriveOut(pieces: ParkPiece[], play: ParkPlay): ParkPlay {
  const far = parkRange(pieces, play.positions, 0)[1];
  return far === PARK_SIZE - 2 ? parkSlide(play, { piece: 0, to: far }) : play;
}

export const parkUndo = (play: ParkPlay): ParkPlay => {
  const last = play.steps.at(-1);
  return last ? { positions: play.positions.map((at, i) => (i === last[0] ? last[1] : at)), steps: play.steps.slice(0, -1) } : play;
};
