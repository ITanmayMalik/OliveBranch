// Cover users: rules for Minesweeper. Boards are always stored lying down; a tall phone only shows them turned.

export type MinesLevel = "easy" | "medium" | "hard";
export const MINES_LEVELS: Record<MinesLevel, { cols: number; rows: number; mines: number; stars: [number, number] }> = {
  // Clearing the board within the first time (seconds) earns three stars, within the second time two.
  easy: { cols: 9, rows: 9, mines: 10, stars: [60, 150] },
  medium: { cols: 16, rows: 16, mines: 40, stars: [240, 480] },
  hard: { cols: 30, rows: 16, mines: 99, stars: [600, 1200] },
};

export interface MinesPlay {
  level: MinesLevel;
  /** Empty until the first square is opened, so that square is always safe. */
  mines: boolean[];
  open: boolean[];
  flags: boolean[];
  status: "new" | "on" | "won" | "lost";
  /** The last square acted on. The animations spread from here. */
  from: number;
  ms: number;
}

const tables = new Map<string, number[][]>();

/** The squares touching each square, diagonals included. */
export function minesAround(cols: number, rows: number): number[][] {
  const key = `${cols}x${rows}`;
  let table = tables.get(key);
  if (!table) {
    table = Array.from({ length: cols * rows }, (_, i) => {
      const x = i % cols, y = Math.floor(i / cols), near: number[] = [];
      for (let ny = Math.max(0, y - 1); ny <= Math.min(rows - 1, y + 1); ny++)
        for (let nx = Math.max(0, x - 1); nx <= Math.min(cols - 1, x + 1); nx++)
          if (nx !== x || ny !== y) near.push(ny * cols + nx);
      return near;
    });
    tables.set(key, table);
  }
  return table;
}

const aroundOf = (level: MinesLevel) => minesAround(MINES_LEVELS[level].cols, MINES_LEVELS[level].rows);

export function newMines(level: MinesLevel): MinesPlay {
  const size = MINES_LEVELS[level].cols * MINES_LEVELS[level].rows;
  return { level, mines: [], open: Array(size).fill(false), flags: Array(size).fill(false), status: "new", from: -1, ms: 0 };
}

export function countNear(mines: boolean[], around: number[][]): number[] {
  return around.map((near, i) => (mines[i] ? -1 : near.reduce((sum, j) => sum + (mines[j] ? 1 : 0), 0)));
}

/** Opens a safe square and, from an empty one, everything it reaches. */
function flood(start: number, near: number[], around: number[][], closed: (i: number) => boolean, open: (i: number) => void) {
  const stack = [start];
  while (stack.length) {
    const i = stack.pop()!;
    if (!closed(i)) continue;
    open(i);
    if (near[i] === 0) stack.push(...around[i]);
  }
}

/** True when careful thinking alone clears the board from this first square, without ever guessing. */
export function minesSolvable(mines: boolean[], around: number[][], first: number): boolean {
  const near = countNear(mines, around);
  // 0 covered, 1 open, 2 known to hide a mine.
  const known = new Uint8Array(mines.length);
  let left = mines.length - mines.filter(Boolean).length;
  const reveal = (i: number) => flood(i, near, around, (j) => known[j] === 0, (j) => { known[j] = 1; left--; });
  reveal(first);
  while (left > 0) {
    let moved = false;
    // What each number still says about its covered neighbours.
    const facts: { at: number; cells: number[]; count: number }[] = [];
    for (let i = 0; i < near.length; i++) {
      if (known[i] !== 1 || near[i] === 0) continue;
      const cells: number[] = [];
      let count = near[i];
      for (const j of around[i]) if (known[j] === 0) cells.push(j); else if (known[j] === 2) count--;
      if (!cells.length) continue;
      if (count === 0) { cells.forEach(reveal); moved = true; }
      else if (count === cells.length) { for (const j of cells) known[j] = 2; moved = true; }
      else facts.push({ at: i, cells, count });
    }
    if (moved) continue;
    // Two numbers together: if one needs all of its own squares, the other one's own squares are safe.
    const byCell = new Map<number, typeof facts>();
    for (const fact of facts) for (const cell of fact.cells) { const list = byCell.get(cell); if (list) list.push(fact); else byCell.set(cell, [fact]); }
    search: for (const a of facts) {
      for (const b of new Set(a.cells.flatMap((cell) => byCell.get(cell)!))) {
        if (a === b) continue;
        const onlyA = a.cells.filter((cell) => !b.cells.includes(cell));
        if (a.count - b.count !== onlyA.length) continue;
        const onlyB = b.cells.filter((cell) => !a.cells.includes(cell));
        if (!onlyA.length && !onlyB.length) continue;
        for (const cell of onlyA) known[cell] = 2;
        onlyB.forEach(reveal);
        moved = true;
        break search;
      }
    }
    if (!moved) return false;
  }
  return true;
}

function scatter(size: number, count: number, free: Set<number>, random: () => number) {
  const spots = Array.from({ length: size }, (_, i) => i).filter((i) => !free.has(i));
  for (let i = 0; i < count; i++) {
    const j = i + Math.floor(random() * (spots.length - i));
    [spots[i], spots[j]] = [spots[j], spots[i]];
  }
  const mines: boolean[] = Array(size).fill(false);
  for (let i = 0; i < count; i++) mines[spots[i]] = true;
  return mines;
}

/** Hides the mines away from the first square and its neighbours. Looks for a board without guessing for as long as `budget` ms. */
export function layMines(level: MinesLevel, first: number, random = Math.random, budget = 500) {
  const { cols, rows, mines: count } = MINES_LEVELS[level];
  const around = minesAround(cols, rows);
  const free = new Set([first, ...around[first]]);
  const end = performance.now() + budget;
  for (;;) {
    const mines = scatter(cols * rows, count, free, random);
    if (minesSolvable(mines, around, first)) return { mines, fair: true };
    if (performance.now() > end) return { mines, fair: false };
  }
}

export const flagsLeft = (play: MinesPlay) => MINES_LEVELS[play.level].mines - play.flags.filter(Boolean).length;

function openSquares(play: MinesPlay, squares: number[], from: number): MinesPlay {
  const around = aroundOf(play.level);
  const open = [...play.open];
  const hit = squares.find((i) => play.mines[i]);
  if (hit !== undefined) {
    open[hit] = true;
    return { ...play, open, status: "lost", from: hit };
  }
  const near = countNear(play.mines, around);
  for (const i of squares) flood(i, near, around, (j) => !open[j] && !play.flags[j], (j) => { open[j] = true; });
  const won = open.every((shown, i) => shown || play.mines[i]);
  return { ...play, open, status: won ? "won" : "on", from, flags: won ? play.mines : play.flags };
}

/** Opens a covered square, or the neighbours of a number that already has all its flags. Returns the same play when nothing happens. */
export function openMine(play: MinesPlay, at: number, random = Math.random): MinesPlay {
  if (play.status === "won" || play.status === "lost" || play.flags[at]) return play;
  const ready = play.status === "new" ? { ...play, mines: layMines(play.level, at, random).mines, status: "on" as const } : play;
  if (!ready.open[at]) return openSquares(ready, [at], at);
  const near = aroundOf(ready.level)[at];
  const need = near.filter((i) => ready.mines[i]).length;
  const covered = near.filter((i) => !ready.open[i] && !ready.flags[i]);
  if (!need || !covered.length || near.filter((i) => ready.flags[i]).length !== need) return play;
  return openSquares(ready, covered, at);
}

export function flagMine(play: MinesPlay, at: number): MinesPlay {
  if (play.status === "won" || play.status === "lost" || play.open[at]) return play;
  return { ...play, flags: play.flags.map((flag, i) => (i === at ? !flag : flag)), from: at };
}

export function minesStars(level: MinesLevel, ms: number) {
  const [three, two] = MINES_LEVELS[level].stars;
  return ms <= three * 1000 ? 3 : ms <= two * 1000 ? 2 : 1;
}

/** A saved board is only used when it still has the right shape. */
export function minesFit(play: MinesPlay | undefined, level: MinesLevel): play is MinesPlay {
  const { cols, rows } = MINES_LEVELS[level];
  const size = cols * rows;
  return play?.level === level && play.open?.length === size && play.flags?.length === size && Number.isFinite(play.ms)
    && (play.status === "new" ? play.mines?.length === 0 : play.status === "on" && play.mines?.length === size);
}

/** The largest whole-pixel square for this box, lying or standing. Fingers get a board that slides when squares would be too small. `zoom` is the size chosen by pinching. */
export function minesLayout(level: MinesLevel, width: number, height: number, touch: boolean, zoom = 0) {
  const { cols, rows } = MINES_LEVELS[level];
  const fit = (c: number, r: number) => Math.min(width / c, height / r);
  const tall = fit(rows, cols) > fit(cols, rows);
  const least = Math.max(8, Math.min(56, Math.floor(tall ? fit(rows, cols) : fit(cols, rows))));
  const size = zoom ? Math.max(least, Math.min(56, zoom)) : touch && least < 24 ? 32 : least;
  return { tall, least, size, slides: size > least };
}

export function minesTime(ms: number) {
  const seconds = Math.min(5999, Math.floor(ms / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}
