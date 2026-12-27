import { describe, expect, it } from "vitest";
import { countNear, flagMine, layMines, minesAround, minesFit, minesLayout, minesSolvable, minesStars, minesTime, MINES_LEVELS, newMines, openMine, type MinesLevel, type MinesPlay } from "./olive-mines";

/** The same dice every time. */
function dice(seed: number) {
  return () => { seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0; return seed / 2 ** 32; };
}
/** An easy board with beetles only where the test wants them. */
const easy = (...at: number[]): MinesPlay => ({ ...newMines("easy"), status: "on", mines: Array.from({ length: 81 }, (_, i) => at.includes(i)) });

describe("minesweeper rules", () => {
  it.each(["easy", "medium", "hard"] as MinesLevel[])("%s: the first square opens an area and the board needs no guessing", (level) => {
    const { cols, rows, mines: count } = MINES_LEVELS[level];
    const around = minesAround(cols, rows);
    for (const first of [0, cols - 1, Math.floor(cols * rows / 2) + 3, cols * rows - 1]) {
      const { mines, fair } = layMines(level, first, dice(first + 1), 20_000);
      expect(fair).toBe(true);
      expect(mines.filter(Boolean)).toHaveLength(count);
      expect([first, ...around[first]].some((i) => mines[i])).toBe(false);
      const play = openMine({ ...newMines(level), status: "on", mines }, first);
      expect(play.open.filter(Boolean).length).toBeGreaterThanOrEqual(around[first].length + 1);
      expect(play.open.some((open, i) => open && mines[i])).toBe(false);
    }
  });

  it("tells a fair board from one that ends in a coin flip", () => {
    const around = minesAround(4, 2);
    const board = (...at: number[]) => Array.from({ length: 8 }, (_, i) => at.includes(i));
    // The last column holds one beetle, above or below. Nothing says which.
    expect(minesSolvable(board(3), around, 0)).toBe(false);
    expect(minesSolvable(board(3, 7), around, 0)).toBe(true);
    // 1, 2, 1 along a wall: only comparing the numbers solves it.
    const wall = minesAround(5, 3);
    const mines = Array.from({ length: 15 }, (_, i) => i === 1 || i === 3);
    expect(countNear(mines, wall).slice(5, 10)).toEqual([1, 1, 2, 1, 1]);
    expect(minesSolvable(mines, wall, 12)).toBe(true);
  });

  it("starts the first game safely wherever it is opened", () => {
    for (let at = 0; at < 81; at += 7) {
      const play = openMine(newMines("easy"), at, dice(at + 5));
      expect(play.status).not.toBe("lost");
      expect(play.open.filter(Boolean).length).toBeGreaterThan(3);
    }
  });

  it("spreads over empty squares, stops at numbers and leaves flags alone", () => {
    // A wall of beetles down column 4.
    const wall = easy(...Array.from({ length: 9 }, (_, y) => y * 9 + 4));
    const flagged = flagMine(wall, 0);
    const play = openMine(flagged, 20);
    expect(play.open.filter(Boolean)).toHaveLength(4 * 9 - 1);
    expect(play.open[0]).toBe(false);
    expect(play.open[5]).toBe(false);
    expect(openMine(play, 0)).toBe(play);
  });

  it("opens the neighbours of a number once it has its flags, and only then", () => {
    let play = openMine(easy(0, 80), 10);
    expect(play.open.filter(Boolean)).toHaveLength(1);
    expect(openMine(play, 10)).toBe(play);
    play = openMine(flagMine(play, 0), 10);
    expect(play.status).toBe("won");
    // A wrong flag costs the game.
    const wrong = openMine(flagMine(openMine(easy(0, 80), 10), 1), 10);
    expect(wrong.status).toBe("lost");
    expect(wrong.from).toBe(0);
  });

  it("wins with every safe square open, flags the rest and then stays still", () => {
    const won = openMine(easy(0), 80);
    expect(won.status).toBe("won");
    expect(won.flags).toEqual(won.mines);
    expect(openMine(won, 0)).toBe(won);
    expect(flagMine(won, 5)).toBe(won);
    expect(openMine(easy(0), 0).status).toBe("lost");
  });

  it("only resumes boards that still fit", () => {
    expect(minesFit(newMines("hard"), "hard")).toBe(true);
    expect(minesFit(newMines("hard"), "easy")).toBe(false);
    expect(minesFit(undefined, "easy")).toBe(false);
    expect(minesFit(openMine(easy(0), 0), "easy")).toBe(false);
    expect(minesFit({ ...newMines("easy"), open: [] }, "easy")).toBe(false);
  });

  it("turns the board for tall windows and lets fingers slide small squares", () => {
    expect(minesLayout("hard", 830, 330, false)).toEqual({ tall: false, least: 20, size: 20, slides: false });
    expect(minesLayout("hard", 360, 640, true)).toEqual({ tall: true, least: 21, size: 32, slides: true });
    // Pinching stops at the whole board and at squares of 56.
    expect(minesLayout("hard", 360, 640, true, 12)).toMatchObject({ size: 21, slides: false });
    expect(minesLayout("hard", 360, 640, true, 44).size).toBe(44);
    expect(minesLayout("hard", 360, 640, true, 90).size).toBe(56);
    expect(minesLayout("easy", 300, 320, true)).toEqual({ tall: false, least: 33, size: 33, slides: false });
  });

  it("counts time and stars", () => {
    expect(minesTime(65_900)).toBe("1:05");
    expect([30, 100, 200].map((s) => minesStars("easy", s * 1000))).toEqual([3, 2, 1]);
  });
});
