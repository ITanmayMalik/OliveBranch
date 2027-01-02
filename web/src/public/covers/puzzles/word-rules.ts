// Cover users: rules of the word puzzles. The puzzle files are the same ones the phone app uses.

/* Five Letters */
export type Mark = "right" | "near" | "miss";
export const FIVE_TRIES = 6;

/** Right places are taken first, so a letter that is in the answer once is never marked twice. */
export function fiveMarks(guess: string, answer: string): Mark[] {
  const spare = new Map<string, number>();
  const marks: Mark[] = [...guess].map((letter, i) => {
    if (letter === answer[i]) return "right";
    spare.set(answer[i], (spare.get(answer[i]) ?? 0) + 1);
    return "miss";
  });
  [...guess].forEach((letter, i) => {
    const left = spare.get(letter) ?? 0;
    if (marks[i] === "right" || left === 0) return;
    marks[i] = "near";
    spare.set(letter, left - 1);
  });
  return marks;
}

export function fiveBestMarks(guesses: string[], answer: string) {
  const order: Mark[] = ["right", "near", "miss"];
  const best: Record<string, Mark> = {};
  for (const guess of guesses)
    fiveMarks(guess, answer).forEach((mark, i) => {
      const old = best[guess[i]];
      if (!old || order.indexOf(mark) < order.indexOf(old)) best[guess[i]] = mark;
    });
  return best;
}

/* Four Groups */
export interface GroupsPuzzle { groups: { name: string; words: string[] }[]; words: string[] }

export function parseGroups(line: string): GroupsPuzzle | null {
  const groups = line.split("|").map((part) => {
    const cut = part.indexOf(":");
    return { name: part.slice(0, cut).trim(), words: part.slice(cut + 1).split(",").map((word) => word.trim().toUpperCase()) };
  });
  const words = groups.flatMap((group) => group.words);
  return groups.length === 4 && words.length === 16 && new Set(words).size === 16 ? { groups, words } : null;
}

/** The group all four words share, "near" when three match, or null. */
export function guessGroups(picked: number[]): number | "near" | null {
  const counts = [0, 0, 0, 0];
  picked.forEach((word) => { counts[Math.floor(word / 4)] += 1; });
  const most = Math.max(...counts);
  return most === 4 ? counts.indexOf(4) : most === 3 ? "near" : null;
}

/* Crosswords */
export interface CrossEntry { number: number; across: boolean; cells: number[]; clue: string }
export interface CrossPuzzle { size: number; solution: string; entries: CrossEntry[]; numbers: Record<number, number> }

export function parseCross(line: string): CrossPuzzle | null {
  const [grid, acrossText, downText] = line.split("|");
  if (!downText) return null;
  const rows = grid.toUpperCase().split("/");
  const size = rows.length;
  if (rows.some((row) => row.length !== size)) return null;
  const solution = rows.join("");
  const white = (row: number, col: number) => row < size && col < size && solution[row * size + col] !== "#";
  const clues = { across: acrossText.split("~"), down: downText.split("~") };
  const across: CrossEntry[] = [], down: CrossEntry[] = [], numbers: Record<number, number> = {};
  let number = 0;
  for (let i = 0; i < size * size; i++) {
    const row = Math.floor(i / size), col = i % size;
    if (!white(row, col)) continue;
    const startsAcross = (col === 0 || !white(row, col - 1)) && white(row, col + 1);
    const startsDown = (row === 0 || !white(row - 1, col)) && white(row + 1, col);
    if (!startsAcross && !startsDown) continue;
    numbers[i] = ++number;
    if (startsAcross) {
      const cells = [];
      for (let c = col; white(row, c); c++) cells.push(row * size + c);
      across.push({ number, across: true, cells, clue: clues.across[across.length] ?? "" });
    }
    if (startsDown) {
      const cells = [];
      for (let r = row; white(r, col); r++) cells.push(r * size + col);
      down.push({ number, across: false, cells, clue: clues.down[down.length] ?? "" });
    }
  }
  if (across.length !== clues.across.length || down.length !== clues.down.length) return null;
  return { size, solution, entries: [...across, ...down], numbers };
}

/* Word Wheel */
export interface WheelPuzzle { centre: string; outer: string[]; common: Set<string>; extra: Set<string>; total: number }

export function wheelPoints(word: string, letters: string) {
  return (word.length === 4 ? 1 : word.length) + ([...letters].every((letter) => word.includes(letter)) ? 7 : 0);
}

export function parseWheel(line: string): WheelPuzzle | null {
  const [letters, common, extra] = line.split("|");
  if (letters.length !== 7 || extra === undefined) return null;
  const list = (text: string) => new Set(text.split(" ").filter((word) => word.length >= 4));
  const words = list(common);
  return {
    centre: letters[0], outer: [...letters.slice(1)], common: words, extra: list(extra),
    total: [...words].reduce((sum, word) => sum + wheelPoints(word, letters), 0),
  };
}

/** Share of the total points, in percent, that earns each star. The last one finishes the wheel. */
export const WHEEL_MARKS = [25, 45, 70];

export function wheelProblem(word: string, puzzle: WheelPuzzle, found: string[]): string | null {
  if (word.length < 4) return "Too short";
  if ([...word].some((letter) => letter !== puzzle.centre && !puzzle.outer.includes(letter))) return "Use only these letters";
  if (!word.includes(puzzle.centre)) return `Use the centre letter ${puzzle.centre.toUpperCase()}`;
  if (found.includes(word)) return "Already found";
  return puzzle.common.has(word) || puzzle.extra.has(word) ? null : "Not in the word list";
}

/* Letter Loop */
export interface LoopPuzzle { letters: string; solution: string[]; words: Set<string> }
export interface LoopPlay { words: number[][]; draft: number[] }

export function parseLoop(line: string): LoopPuzzle | null {
  const [letters, solution, words] = line.split("|").map((part) => part.trim());
  const ring = letters.replace(/\s+/g, "");
  return ring.length === 12 && words ? { letters: ring, solution: solution.split(/\s+/), words: new Set(words.split(/\s+/)) } : null;
}

export const loopArc = (position: number) => Math.floor(position / 3);
export const loopWord = (letters: string, path: number[]) => path.map((i) => letters[i]).join("");
export const loopUsed = (play: LoopPlay) => new Set(play.words.flat());

export function loopTap(play: LoopPlay, position: number): LoopPlay | string {
  const last = play.draft.at(-1);
  if (play.draft.includes(position)) return "That letter is already in this word";
  if (last !== undefined && loopArc(last) === loopArc(position)) return "Pick a letter from another arc";
  return { ...play, draft: [...play.draft, position] };
}

/**
 * A typed letter. It can be on the ring twice, so the typed words are placed again as a whole: on whichever copies
 * spell them all and use the most letters, moving as few as possible.
 */
export function loopType(play: LoopPlay, letters: string, letter: string): LoopPlay | string {
  const spots = [...letters].flatMap((item, i) => (item === letter ? [i] : []));
  if (!spots.length) return "That letter is not on the ring";
  const before = [...play.words, play.draft];
  const texts = before.map((path) => loopWord(letters, path));
  texts[texts.length - 1] += letter;
  let best: number[][] | undefined, bestScore = -1;
  const paths: number[][] = before.map(() => []);
  const place = (word: number, at: number) => {
    if (word === texts.length) {
      const moved = before.flatMap((path, i) => path.filter((spot, j) => paths[i][j] !== spot)).length;
      const score = new Set(paths.flat()).size * 100 - moved;
      if (score > bestScore) { bestScore = score; best = paths.map((path) => [...path]); }
      return;
    }
    if (at === texts[word].length) { place(word + 1, 0); return; }
    const path = paths[word];
    // Every word after the first starts where the one before it ended.
    const start = word && !at ? paths[word - 1].at(-1)! : undefined;
    for (let i = 0; i < letters.length; i++) {
      if (letters[i] !== texts[word][at] || (start !== undefined && i !== start)) continue;
      if (path.includes(i) || (at && loopArc(path[at - 1]) === loopArc(i))) continue;
      path.push(i);
      place(word, at + 1);
      path.pop();
    }
  };
  place(0, 0);
  if (best) return { words: best.slice(0, -1), draft: best.at(-1)! };
  // No copy can follow, so say why the first one cannot.
  return loopTap(play, spots[0]);
}

/** One step of a slide. Going back over the letter before the last one takes the last step back. Letters that cannot follow are passed over. */
export function loopSlide(play: LoopPlay, position: number): LoopPlay {
  if (play.draft.length >= 2 && play.draft.at(-2) === position) return { ...play, draft: play.draft.slice(0, -1) };
  const next = loopTap(play, position);
  return typeof next === "string" ? play : next;
}

/** Takes the last letter away. On the bare start of a word, the word before comes back. */
export function loopDelete(play: LoopPlay): LoopPlay {
  if (play.draft.length > (play.words.length ? 1 : 0)) return { ...play, draft: play.draft.slice(0, -1) };
  return play.words.length ? { words: play.words.slice(0, -1), draft: play.words.at(-1)! } : play;
}

export function loopSubmit(play: LoopPlay, puzzle: LoopPuzzle): LoopPlay | string {
  const word = loopWord(puzzle.letters, play.draft);
  if (word.length < 3) return "Too short";
  if (!puzzle.words.has(word)) return "Not in the word list";
  if (play.words.some((path) => loopWord(puzzle.letters, path) === word)) return "Already found";
  return { words: [...play.words, play.draft], draft: [play.draft.at(-1)!] };
}

/* Word Trail */
export const TRAIL_COLUMNS = 6;
export interface TrailPuzzle { clue: string; letters: string; words: { text: string; cells: number[]; key: boolean }[]; others: Set<string> }

export function parseTrail(line: string): TrailPuzzle | null {
  const [clue, grid, words, others] = line.split("|");
  if (others === undefined) return null;
  return {
    clue, letters: grid.replaceAll("/", ""), others: new Set(others.split(",")),
    words: words.split(";").map((entry) => {
      const [text, cells] = entry.replace("*", "").split(":");
      return { text, cells: cells.split(",").map(Number), key: entry.startsWith("*") };
    }),
  };
}

export function trailTouch(a: number, b: number) {
  return a !== b && Math.abs(Math.floor(a / TRAIL_COLUMNS) - Math.floor(b / TRAIL_COLUMNS)) <= 1
    && Math.abs((a % TRAIL_COLUMNS) - (b % TRAIL_COLUMNS)) <= 1;
}

/** One step of a drag. Going back over the cell before the last one takes the last step back. */
export function trailDrag(path: number[], cell: number) {
  if (path.length >= 2 && cell === path.at(-2)) return path.slice(0, -1);
  if (path.includes(cell)) return path;
  return !path.length || trailTouch(path.at(-1)!, cell) ? [...path, cell] : path;
}
