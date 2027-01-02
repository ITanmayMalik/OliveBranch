// Cover developers: checks the word puzzle rules and every line of their puzzle files.
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import {
  fiveBestMarks, fiveMarks, guessGroups, loopDelete, loopSubmit, loopTap, loopType, loopUsed, parseCross, parseGroups,
  parseLoop, parseTrail, parseWheel, trailDrag, wheelProblem, type LoopPlay, type LoopPuzzle,
} from "./word-rules";

const lines = (file: string) => readFileSync(new URL(`../../../../public/games/${file}.txt`, import.meta.url), "utf8")
  .split(/\r?\n/).filter((line) => line && !line.startsWith("#"));

/** Runs a check over every line of a file and lists the failing line numbers (counted without comments). */
function every(file: string, check: (line: string) => boolean) {
  const all = lines(file);
  expect(all.length).toBeGreaterThan(0);
  expect(all.flatMap((line, i) => (check(line) ? [] : [`${file}.txt puzzle ${i + 1}: ${line.slice(0, 60)}`]))).toEqual([]);
}

/** Every way to type a word on the ring with the game's own tap rules. */
function typings(puzzle: LoopPuzzle, play: LoopPlay, word: string): LoopPlay[] {
  if (play.draft.length === word.length) return [play];
  return [...puzzle.letters].flatMap((letter, position) => {
    if (letter !== word[play.draft.length]) return [];
    const next = loopTap(play, position);
    return typeof next === "string" ? [] : typings(puzzle, next, word);
  });
}

function loopSolves(puzzle: LoopPuzzle, play: LoopPlay, words: string[]): boolean {
  if (!words.length) return loopUsed(play).size === 12;
  return typings(puzzle, play, words[0]).some((typed) => {
    const next = loopSubmit(typed, puzzle);
    return typeof next !== "string" && loopSolves(puzzle, next, words.slice(1));
  });
}

describe("puzzle files", () => {
  it("cross and quick: a clue for every word, every square in a word", () => {
    for (const file of ["cross", "quick"]) every(file, (line) => {
      const p = parseCross(line);
      if (!p) return false;
      const used = new Set(p.entries.flatMap((entry) => entry.cells));
      return /^[A-Z#]+$/.test(p.solution) && p.entries.every((entry) => entry.clue.trim() !== "")
        && [...p.solution].every((ch, i) => ch === "#" || used.has(i));
    });
  });

  it("groups: four groups of four", () => every("groups", (line) => {
    const p = parseGroups(line);
    return !!p && p.groups.every((group) => group.name !== "" && group.words.length === 4 && group.words.every(Boolean));
  }));

  it("five: answers are five letters", () => {
    every("five", (line) => /^[a-z]{5}$/.test(line.trim()));
    every("five_words", (line) => line.trim().split(" ").every((word) => /^[a-z]{5}$/.test(word)));
  });

  it("wheel: common words are accepted and score", () => every("wheel", (line) => {
    const p = parseWheel(line);
    return !!p && new Set([p.centre, ...p.outer]).size === 7 && p.total > 0
      && [...p.common].every((word) => wheelProblem(word, p, []) === null);
  }));

  it("loop: the two solution words use all twelve letters", () => every("loop", (line) => {
    const p = parseLoop(line);
    return !!p && p.solution.length === 2 && loopSolves(p, { words: [], draft: [] }, p.solution);
  }));

  it("trail: theme words trace their letters and cover all 48 squares", () => every("trail", (line) => {
    const p = parseTrail(line);
    if (!p || p.letters.length !== 48 || !p.words.some((word) => word.key)) return false;
    const cells = p.words.flatMap((word) => word.cells);
    return cells.length === 48 && new Set(cells).size === 48 && cells.every((cell) => cell >= 0 && cell < 48)
      && p.words.every((word) => word.cells.map((cell) => p.letters[cell]).join("") === word.text
        && word.cells.reduce<number[]>(trailDrag, []).length === word.cells.length);
  }));
});

describe("edge cases", () => {
  it("five: a repeated letter is only marked as often as the answer has it", () => {
    expect(fiveMarks("eerie", "there")).toEqual(["near", "miss", "near", "miss", "right"]);
    expect(fiveMarks("lolly", "hello")).toEqual(["miss", "near", "right", "right", "miss"]);
    expect(fiveMarks("aaaaa", "abbey")).toEqual(["right", "miss", "miss", "miss", "miss"]);
    expect(fiveBestMarks(["eerie", "there"], "there").e).toBe("right");
  });

  it("groups: one away", () => {
    expect(guessGroups([4, 5, 6, 7])).toBe(1);
    expect(guessGroups([4, 5, 6, 0])).toBe("near");
    expect(guessGroups([4, 5, 0, 1])).toBeNull();
  });

  it("loop: same arc, reused letter and take back", () => {
    const p = parseLoop("abc def ghi jkl | adg gjb | adg gjb")!;
    const start: LoopPlay = { words: [], draft: [0] };
    expect(loopTap(start, 1)).toBe("Pick a letter from another arc");
    expect(loopTap(start, 0)).toBe("That letter is already in this word");
    const one = loopSubmit({ words: [], draft: [0, 3, 6] }, p) as LoopPlay;
    expect(one).toEqual({ words: [[0, 3, 6]], draft: [6] });
    expect(loopDelete(one)).toEqual({ words: [], draft: [0, 3, 6] });
    expect(loopDelete({ words: [], draft: [] })).toEqual({ words: [], draft: [] });
  });

  it("trail: going back takes a step back", () => {
    expect(trailDrag([0, 1], 0)).toEqual([0]);
    expect(trailDrag([0], 2)).toEqual([0]);
    expect(trailDrag([5], 6)).toEqual([5]);
  });
});

describe("typing on the letter ring", () => {
  it("can type every solution, also when a letter is on the ring twice", () => {
    const failed = lines("loop").flatMap((line, number) => {
      const puzzle = parseLoop(line)!;
      let play: LoopPlay | string = { words: [], draft: [] };
      for (const [index, word] of puzzle.solution.entries()) {
        for (const letter of index ? word.slice(1) : word) if (typeof play !== "string") play = loopType(play, puzzle.letters, letter);
        if (typeof play !== "string") play = loopSubmit(play, puzzle);
      }
      return typeof play === "string" || loopUsed(play).size !== 12 ? [number] : [];
    });
    expect(failed).toEqual([]);
  });
});
