// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ReactElement } from "react";

// Whole games are played through the screen, which takes a while on a busy or instrumented run.
vi.setConfig({ testTimeout: 30_000 });

const storage = vi.hoisted(() => new Map<string, unknown>());
vi.mock("../../../services/CoverStateStore", () => ({
  readCover: async (key: string, fallback: unknown) => (storage.has(key) ? storage.get(key) : fallback),
  writeCover: async (key: string, value: unknown) => { storage.set(key, value); },
}));

import { BigCross, QuickCross } from "./CrossGame";
import DominoDots from "./DominoDots";
import FiveLetters from "./FiveLetters";
import FourGroups from "./FourGroups";
import LetterLoop from "./LetterLoop";
import ParkOut from "./ParkOut";
import SudokuGame from "./SudokuGame";
import TilePairs from "./TilePairs";
import WordTrail from "./WordTrail";
import WordWheel from "./WordWheel";
import { dotsOf, parseDots, parsePark, parseSudoku, parseTiles, solvePark, tilesTap, type TilesPlay } from "./grid-rules";
import { epochDay } from "./usePuzzle";
import { loopArc, parseCross, parseGroups, parseLoop, parseTrail, parseWheel, wheelPoints } from "./word-rules";

/** The same puzzle files the site serves, so the screens are played with real puzzles. */
const lines = (file: string) => readFileSync(resolve(__dirname, "../../../../public/games", `${file}.txt`), "utf8")
  .split(/\r?\n/).filter((line) => line && !line.startsWith("#"));
/** A first visit opens the puzzle of the day. */
const today = (file: string) => { const all = lines(file); return all[epochDay() % all.length]; };

beforeEach(() => {
  // happy-dom has no popover support; the level menu closes itself through it.
  HTMLElement.prototype.hidePopover ??= function () {};
  storage.clear();
  vi.stubGlobal("fetch", vi.fn(async (url: string) => ({
    ok: true, status: 200,
    text: async () => readFileSync(resolve(__dirname, "../../../../public", `.${url}`), "utf8"),
  })));
});
afterEach(() => { cleanup(); vi.useRealTimers(); vi.unstubAllGlobals(); });

const press = (element: Element) => fireEvent.click(element);
const key = (name: string) => fireEvent.keyDown(document.body, { key: name });
const type = (word: string) => { for (const letter of word) key(letter); };
const note = () => screen.getAllByRole("status")[0].textContent;
const scores = (container: HTMLElement) => [...container.querySelectorAll(".game-score strong")].map((item) => item.textContent);
const stars = () => screen.getByRole("img", { name: /of 3 stars/ }).getAttribute("aria-label");

async function show(game: ReactElement, ready: string) {
  const view = render(game);
  await waitFor(() => expect(view.container.querySelector(ready)).toBeTruthy());
  await act(async () => { await new Promise((done) => setTimeout(done, 0)); });
  return { ...view, all: (selector: string) => [...view.container.querySelectorAll<HTMLElement>(selector)] };
}

describe("shared puzzle frame", () => {
  it("shows the rules, keeps the board still behind them and offers a new puzzle", async () => {
    const { container, all } = await show(<SudokuGame />, ".sudoku-grid");
    const help = screen.getByRole("button", { name: "How to play" });
    press(help);
    const sheet = screen.getByRole("dialog", { name: "How to play Sudoku" });
    expect(within(sheet).getAllByRole("listitem").length).toBeGreaterThan(0);
    key("ArrowRight");
    expect(all('[data-at="true"]')).toHaveLength(0);
    fireEvent.keyDown(sheet, { key: "Escape" });
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(document.activeElement).toBe(help);

    expect(scores(container)[0]).toBe("Today");
    press(screen.getByRole("button", { name: "New puzzle" }));
    await waitFor(() => expect(scores(container)[0]).toBe("#2"));
  });

  it("says when a puzzle cannot load and tries again", async () => {
    // A file no other test has asked for yet, so the failure is not hidden by the cache.
    const working = fetch;
    vi.stubGlobal("fetch", vi.fn(async () => ({ ok: false, status: 503, text: async () => "" })));
    render(<BigCross />);
    await screen.findByText("This puzzle could not load.");
    vi.stubGlobal("fetch", working);
    press(screen.getByRole("button", { name: "Try again" }));
    await waitFor(() => expect(screen.queryByText("This puzzle could not load.")).toBeNull());
    await screen.findByRole("button", { name: "Next clue" });
  });
});

describe("crossword screen", () => {
  it("marks wrong letters, erases them and finishes with stars", async () => {
    const puzzle = parseCross(today("quick"))!;
    const { container, all } = await show(<QuickCross />, ".cross-grid");
    const squares = () => all(".cross-grid button");
    const cells = [...puzzle.solution].flatMap((letter, i) => (letter === "#" ? [] : [i]));
    const square = (cell: number) => squares()[cells.indexOf(cell)];
    const first = puzzle.entries[0];
    const wrong = puzzle.solution[first.cells[0]] === "Z" ? "q" : "z";

    type(wrong);
    press(screen.getByRole("button", { name: "Check" }));
    expect(note()).toBe("Wrong letters are marked.");
    expect(square(first.cells[0]).getAttribute("aria-label")).toContain("wrong letter");
    press(square(first.cells[0]));
    key("Backspace");
    expect(square(first.cells[0]).getAttribute("aria-label")).toContain("empty");
    press(screen.getByRole("button", { name: "Check" }));
    expect(note()).toBe("No wrong letters so far.");

    // Moving around: clue buttons, clue list, arrow keys, space and Enter.
    const clue = () => container.querySelector(".cross-clue p")!.textContent!;
    const start = clue();
    press(screen.getByRole("button", { name: "Next clue" }));
    expect(clue()).not.toBe(start);
    press(screen.getByRole("button", { name: "Previous clue" }));
    expect(clue()).toBe(start);
    key("Enter");
    expect(clue()).not.toBe(start);
    press(all(".cross-lists li button")[0]);
    expect(clue()).toBe(start);
    key(" ");
    expect(clue()).toContain("Down");
    press(square(first.cells[0]));
    expect(clue()).toContain("Across");
    key("ArrowRight");
    expect(square(first.cells[1]).dataset.at).toBe("true");
    key("ArrowLeft");
    key("ArrowDown");
    expect(clue()).toContain("Down");
    const bar = container.querySelector(".cross-clue")!;
    const swiped = clue();
    fireEvent.pointerDown(bar, { pointerType: "touch", pointerId: 1, clientX: 200, clientY: 10 });
    fireEvent.pointerUp(bar, { pointerType: "touch", pointerId: 1, clientX: 20, clientY: 10 });
    expect(clue()).not.toBe(swiped);

    for (const cell of cells) { press(square(cell)); key(puzzle.solution[cell].toLowerCase()); }
    expect(stars()).toBe("2 of 3 stars");
    expect(screen.queryByRole("button", { name: "Check" })).toBeNull();
    press(screen.getByRole("button", { name: "See the puzzle" }));
    expect(screen.queryByRole("img", { name: /of 3 stars/ })).toBeNull();
    expect(scores(container)[2]).toBe("1");
  });
});

describe("domino puzzle screen", () => {
  it("turns, places, lifts and hints dominoes until every rule holds", async () => {
    const puzzle = parseDots(today("dots"))!;
    const { container, all } = await show(<DominoDots />, ".dots-board");
    const tray = () => all(".dots-tray .domino");
    const cells = () => all(".dots-cell");

    press(cells()[0]);
    expect(note()).toBe("Tap a domino in the tray first.");
    press(tray()[0]);
    expect(note()).toContain("tap it again to turn it");
    const before = tray()[0].dataset.upright;
    press(screen.getByRole("button", { name: "Turn" }));
    expect(tray()[0].dataset.upright).not.toBe(before);
    press(tray()[0]);
    expect(tray()[0].dataset.upright).toBe(before);

    press(screen.getByRole("button", { name: "Hint" }));
    expect(note()).toBe("One domino is placed for you.");
    expect(tray()).toHaveLength(puzzle.pairs.length - 1);
    const filled = cells().findIndex((cell) => !cell.getAttribute("aria-label")!.endsWith("empty"));
    press(cells()[filled]);
    expect(tray()).toHaveLength(puzzle.pairs.length);

    for (let i = 0; i < puzzle.pairs.length; i++) press(screen.getByRole("button", { name: "Hint" }));
    await waitFor(() => expect(stars()).toBe("1 of 3 stars"));
    expect(scores(container)[1]).toBe(`${puzzle.pairs.length}/${puzzle.pairs.length}`);
    puzzle.answer.forEach((dots, i) => expect(cells()[i].getAttribute("aria-label")).toMatch(new RegExp(`${dots} dots$`)));
    expect(dotsOf(puzzle, 0)).toHaveLength(2);
  });

  it("drags a domino from the tray to the board and back", async () => {
    const puzzle = parseDots(today("dots"))!;
    const { container, all } = await show(<DominoDots />, ".dots-board");
    const board = container.querySelector<HTMLElement>(".dots-board")!;
    board.getBoundingClientRect = () => ({ x: 0, y: 0, width: puzzle.columns * 50, height: puzzle.rows * 50 }) as DOMRect;
    const [first, second] = puzzle.pairs.map(([a, b]) => [puzzle.cells[a], puzzle.cells[b]]).find(([a, b]) => a.row === b.row)!;
    const from = { pointerId: 4, pointerType: "mouse", button: 0, clientX: 900, clientY: 900 };
    const onto = { ...from, clientX: (first.col + second.col + 1) * 25, clientY: first.row * 50 + 25 };
    const drag = (element: Element, start: object, end: object) => {
      fireEvent.pointerDown(element, start);
      fireEvent.pointerMove(element, end);
      fireEvent.pointerUp(element, end);
    };

    drag(all(".dots-tray .domino")[0], from, onto);
    expect(all(".dots-tray .domino")).toHaveLength(puzzle.pairs.length - 1);
    expect(all(".dots-half")).toHaveLength(2);
    const half = all(".dots-half")[0].closest("button")!;
    drag(half, onto, from);
    expect(all(".dots-tray .domino")).toHaveLength(puzzle.pairs.length);

    drag(all(".dots-tray .domino")[0], from, { ...from, clientX: 880 });
    expect(all(".dots-half")).toHaveLength(0);
  });
});

describe("word guess screen", () => {
  it("refuses short and unknown words, scores guesses and reveals the win", async () => {
    const answer = today("five").trim();
    const { container, all } = await show(<FiveLetters />, ".five-grid");
    await act(async () => { await Promise.resolve(); });
    const letters = within(screen.getByRole("group", { name: "Letters" }));

    type("ab");
    key("Enter");
    expect(note()).toBe("Too short");
    key("Backspace");
    key("Backspace");
    await waitFor(() => expect(fetch).toHaveBeenCalledWith("/games/five_words.txt"));
    await act(async () => { await new Promise((done) => setTimeout(done, 20)); });
    type("qqqqq");
    key("Enter");
    expect(note()).toBe("Not in the word list");
    for (let i = 0; i < 5; i++) press(letters.getByRole("button", { name: "Delete" }));

    const other = lines("five").map((word) => word.trim()).find((word) => word !== answer)!;
    type(other);
    key("Enter");
    expect(scores(container)[1]).toBe("1/6");
    type(other);
    key("Enter");
    expect(note()).toBe("You tried that one");
    for (let i = 0; i < 5; i++) key("Backspace");

    for (const letter of answer) press(letters.getByRole("button", { name: new RegExp(`^${letter}(,|$)`) }));
    press(letters.getByRole("button", { name: "Enter" }));
    expect(stars()).toBe("3 of 3 stars");
    expect(screen.getByText(`The word was ${answer.toUpperCase()}.`)).toBeTruthy();
    expect(all('.five-row[data-won="true"] [data-mark="right"]')).toHaveLength(5);
  });

  it("remembers the chosen word length and ends after six misses", async () => {
    storage.set("word-guess-length", 6);
    const { all } = await show(<FiveLetters />, ".five-grid");
    await waitFor(() => expect(all(".five-row:first-child span")).toHaveLength(6));
    press(screen.getByRole("button", { name: "7 letters" }));
    await waitFor(() => expect(all(".five-row:first-child span")).toHaveLength(7));
    expect(storage.get("word-guess-length")).toBe(7);
    await waitFor(() => expect(fetch).toHaveBeenCalledWith("/games/letters7_words.txt"));
    await act(async () => { await new Promise((done) => setTimeout(done, 30)); });

    const answer = today("letters7").trim();
    const known = new Set(lines("letters7_words").join(" ").split(" "));
    const misses = lines("letters7").map((word) => word.trim()).filter((word) => word !== answer && known.has(word)).slice(0, 6);
    for (const word of misses) { type(word); key("Enter"); }
    expect(stars()).toBe("0 of 3 stars");
    expect(screen.getByText("Not this time")).toBeTruthy();
  });
});

describe("four groups screen", () => {
  it("counts near misses, refuses a repeat and finishes all four groups", async () => {
    const puzzle = parseGroups(today("groups"))!;
    const { all } = await show(<FourGroups />, ".groups-board button");
    const word = (index: number) => screen.getByRole("button", { name: puzzle.words[index] });
    const submit = () => press(screen.getByRole("button", { name: "Submit" }));
    const pick = (...indexes: number[]) => indexes.forEach((i) => press(word(i)));

    press(screen.getByRole("button", { name: "Shuffle" }));
    pick(0, 1, 2, 4);
    press(word(5));
    expect(all('.groups-board [aria-pressed="true"]')).toHaveLength(4);
    submit();
    expect(note()).toBe("One away");
    submit();
    expect(note()).toBe("You tried those four.");
    pick(0, 1, 2, 4);
    pick(0, 1, 4, 5);
    submit();
    expect(note()).toBe("Not a group");
    pick(0, 1, 4, 5);

    for (const group of [0, 1, 2, 3]) {
      pick(group * 4, group * 4 + 1, group * 4 + 2, group * 4 + 3);
      submit();
      expect(screen.getByText(puzzle.groups[group].name)).toBeTruthy();
    }
    expect(stars()).toBe("1 of 3 stars");
  });

  it("shows every group after four mistakes", async () => {
    const puzzle = parseGroups(today("groups"))!;
    const { all } = await show(<FourGroups />, ".groups-board button");
    for (const picks of [[0, 4, 8, 12], [1, 5, 9, 13], [2, 6, 10, 14], [3, 7, 11, 15]]) {
      for (const i of picks) press(screen.getByRole("button", { name: puzzle.words[i] }));
      press(screen.getByRole("button", { name: "Submit" }));
      // Deselect the refused words before the next try.
      for (const button of all('.groups-board [aria-pressed="true"]')) press(button);
    }
    expect(stars()).toBe("0 of 3 stars");
    expect(all(".groups-band")).toHaveLength(4);
  });
});

describe("letter ring screen", () => {
  it("explains refused letters and words, then finishes with the solution", async () => {
    const puzzle = parseLoop(today("loop"))!;
    const { container, all } = await show(<LetterLoop />, ".loop-ring");
    const enter = () => press(screen.getByRole("button", { name: "Enter" }));
    const spots = () => all(".loop-ring [data-spot]");

    press(spots()[0]);
    press(spots()[1]);
    expect(note()).toBe("Pick a letter from another arc");
    press(spots()[0]);
    expect(note()).toBe("That letter is already in this word");
    enter();
    expect(note()).toBe("Too short");
    const missing = [..."abcdefghijklmnopqrstuvwxyz"].find((letter) => !puzzle.letters.includes(letter))!;
    key(missing);
    expect(note()).toBe("That letter is not on the ring");
    press(screen.getByRole("button", { name: "Delete" }));
    expect(container.querySelector(".word-box p")!.getAttribute("aria-label")).toBe("No letters yet");

    puzzle.solution.forEach((word, index) => {
      // The second word starts with the letter the first one ended on, which is already there.
      type(index ? word.slice(1) : word);
      key("Enter");
    });
    expect(scores(container)).toContain("12/12");
    expect(stars()).toBe("3 of 3 stars");
    expect(screen.getByText(new RegExp(puzzle.solution.join(", ").toUpperCase()))).toBeTruthy();
  });

  it("sends a word when the finger lifts and takes a cancelled slide back", async () => {
    const puzzle = parseLoop(today("loop"))!;
    const { container, all } = await show(<LetterLoop />, ".loop-ring");
    const spots = () => all(".loop-ring [data-spot]");
    spots().forEach((spot, i) => { spot.getBoundingClientRect = () => ({ x: i * 100, y: 0, width: 40, height: 40 }) as DOMRect; });
    const word = puzzle.solution[0];
    // A letter can sit on the ring twice; only a spot on another arc can follow the last one.
    const path = [...word].reduce<number[]>((done, letter) => [...done, [...puzzle.letters].findIndex((each, i) =>
      each === letter && !done.includes(i) && (!done.length || loopArc(i) !== loopArc(done.at(-1)!)))], []);
    expect(path).not.toContain(-1);
    const typed = () => container.querySelector(".word-box p")!.getAttribute("aria-label");
    const at = (spot: number, lift = 0) => ({ pointerId: 2, button: 0, clientX: spot * 100 + 20, clientY: 20 + lift });
    // Each step leaves the row of letters first, so only the letter aimed at is passed.
    const slide = (end: "pointerUp" | "pointerCancel") => {
      fireEvent.pointerDown(spots()[path[0]], at(path[0]));
      path.slice(1).forEach((spot, i) => {
        fireEvent.pointerMove(spots()[0], at(path[i], 200));
        fireEvent.pointerMove(spots()[0], at(spot, 200));
        fireEvent.pointerMove(spots()[0], at(spot));
      });
      fireEvent[end](spots()[0], at(path.at(-1)!));
    };

    slide("pointerCancel");
    expect(typed()).toBe("No letters yet");
    slide("pointerUp");
    expect(all(".loop-side li").map((item) => item.textContent)).toEqual([word]);
    expect(typed()).toBe(word.at(-1));
  });
});

describe("word wheel screen", () => {
  it("refuses bad words, scores good ones and finishes", async () => {
    const puzzle = parseWheel(today("wheel"))!;
    const letters = puzzle.centre + puzzle.outer.join("");
    const { container, all } = await show(<WordWheel />, ".wheel-ring .centre");
    const enter = () => press(screen.getByRole("button", { name: "Enter" }));
    const typed = () => container.querySelector(".word-box p")!.getAttribute("aria-label");

    press(screen.getByRole("button", { name: `${puzzle.centre}, centre letter` }));
    press(screen.getByRole("button", { name: puzzle.outer[0] }));
    enter();
    expect(note()).toBe("Too short");
    key("Backspace");
    key("Backspace");
    key([..."abcdefghijklmnopqrstuvwxyz"].find((letter) => !letters.includes(letter))!);
    expect(note()).toBe("Use only these letters");
    type(puzzle.outer[0].repeat(4));
    enter();
    expect(note()).toContain("Use the centre letter");
    await waitFor(() => expect(typed()).toBe("No letters yet"), { timeout: 2000 });
    press(screen.getByRole("button", { name: "Shuffle letters" }));
    expect(all(".wheel-ring button")).toHaveLength(7);

    const words = [...puzzle.common].sort((a, b) => wheelPoints(a, letters) - wheelPoints(b, letters));
    type(words[0]);
    key("Enter");
    expect(note()).toBe(`+${wheelPoints(words[0], letters)} point${wheelPoints(words[0], letters) === 1 ? "" : "s"}`);
    type(words[0]);
    key("Enter");
    expect(note()).toBe("Already found");
    await waitFor(() => expect(typed()).toBe("No letters yet"), { timeout: 2000 });
    for (const word of words.slice(1).reverse()) {
      if (screen.queryByRole("img", { name: /of 3 stars/ })) break;
      type(word);
      key("Enter");
    }
    expect(stars()).toBe("3 of 3 stars");
  });

  it("can be finished early after the first star, and a slide spells a word", async () => {
    const puzzle = parseWheel(today("wheel"))!;
    const letters = puzzle.centre + puzzle.outer.join("");
    const { all } = await show(<WordWheel />, ".wheel-ring .centre");
    const spots = all(".wheel-ring [data-spot]").sort((a, b) => Number(a.dataset.spot) - Number(b.dataset.spot));
    spots.forEach((spot, i) => { spot.getBoundingClientRect = () => ({ x: i * 100, y: 0, width: 40, height: 40 }) as DOMRect; });
    const ordered = [...puzzle.common].sort((a, b) => wheelPoints(b, letters) - wheelPoints(a, letters));
    // A word without a doubled letter can be traced on the ring.
    const slid = [...ordered].reverse().find((word) => !/(.)\1/.test(word))!;
    const path = [...slid].map((letter) => letters.indexOf(letter));
    const at = (spot: number, lift = 0) => ({ pointerId: 3, button: 0, clientX: spot * 100 + 20, clientY: 20 + lift });
    fireEvent.pointerDown(spots[path[0]], at(path[0]));
    path.slice(1).forEach((spot, i) => {
      fireEvent.pointerMove(spots[0], at(path[i], 200));
      fireEvent.pointerMove(spots[0], at(spot, 200));
      fireEvent.pointerMove(spots[0], at(spot));
    });
    fireEvent.pointerUp(spots[0], at(path.at(-1)!));
    expect(all(".wheel-found li").map((item) => item.textContent)).toEqual([slid]);

    for (const word of ordered) {
      if (screen.queryByRole("button", { name: "Finish" })) break;
      if (word === slid) continue;
      type(word);
      key("Enter");
    }
    press(screen.getByRole("button", { name: "Finish" }));
    expect(screen.getByRole("img", { name: /of 3 stars/ })).toBeTruthy();
  });
});

describe("word trail screen", () => {
  it("finds words by tapping, earns a hint from bonus words and finishes", async () => {
    const puzzle = parseTrail(today("trail"))!;
    const { container, all } = await show(<WordTrail />, ".trail-grid");
    const letter = (cell: number) => all("[data-cell]")[cell];
    const spell = (cells: number[]) => { cells.forEach((cell) => press(letter(cell))); press(letter(cells.at(-1)!)); };
    const word = puzzle.words[1];

    press(screen.getByRole("button", { name: /^Hint/ }));
    expect(note()).toBe("Three bonus words earn a hint.");
    spell(word.cells.slice(0, 2));
    expect(note()).toBe("Too short");
    const unknown = word.cells.slice(0, 4);
    if (!puzzle.others.has(unknown.map((cell) => puzzle.letters[cell]).join(""))) {
      spell(unknown);
      expect(note()).toBe("Not in the word list");
    }
    spell(word.cells);
    expect(note()).toBe(word.key ? "That is the key word!" : "Found it!");
    spell(word.cells);
    expect(note()).toBe("Already found");
    expect(scores(container)[1]).toBe(`1/${puzzle.words.length}`);

    puzzle.words.forEach((each, i) => { if (i !== 1) spell(each.cells); });
    expect(stars()).toBe("3 of 3 stars");
    expect(all('.trail-side li[data-found="true"]')).toHaveLength(puzzle.words.length);
  });

  it("outlines a hinted word and traces words with a finger", async () => {
    const puzzle = parseTrail(today("trail"))!;
    // A saved board that already has three bonus words, so one hint is ready.
    const first = await show(<WordTrail />, ".trail-grid");
    press(first.all("[data-cell]")[0]);
    storage.set("puzzle-trail", {
      day: epochDay(), index: epochDay() % lines("trail").length, seed: 0, number: 0, done: false, seen: [], solved: 0, level: "",
      print: (await import("./usePuzzle")).fingerprint(today("trail")),
      state: { found: [], bonus: ["one", "two", "three"], hints: 0, hinted: -1, level: 0 },
    });
    cleanup();
    const { container, all } = await show(<WordTrail />, ".trail-grid");
    press(screen.getByRole("button", { name: "Hint (1)" }));
    expect(note()).toBe("Look for the outlined word.");
    expect(all('[data-hint="true"]').length).toBeGreaterThan(0);

    const cells = all("[data-cell]");
    cells.forEach((cell, i) => { cell.getBoundingClientRect = () => ({ x: (i % 6) * 50, y: Math.floor(i / 6) * 50, width: 40, height: 40 }) as DOMRect; });
    const under = vi.fn((x: number, y: number) => cells[Math.floor(y / 50) * 6 + Math.floor(x / 50)]);
    document.elementFromPoint = under;
    const grid = container.querySelector(".trail-grid")!;
    const at = (cell: number) => ({ pointerId: 5, button: 0, buttons: 1, clientX: (cell % 6) * 50 + 20, clientY: Math.floor(cell / 6) * 50 + 20 });
    const word = puzzle.words[0];

    fireEvent.pointerDown(cells[word.cells[0]], at(word.cells[0]));
    fireEvent.pointerMove(grid, at(word.cells[1]));
    fireEvent.pointerCancel(grid, at(word.cells[1]));
    expect(all('[data-path="true"]')).toHaveLength(0);

    fireEvent.pointerDown(cells[word.cells[0]], at(word.cells[0]));
    for (const cell of word.cells.slice(1)) fireEvent.pointerMove(grid, at(cell));
    fireEvent.pointerUp(grid, at(word.cells.at(-1)!));
    expect(all('.trail-side li[data-found="true"]')).toHaveLength(1);
  });
});

describe("sudoku screen", () => {
  it("takes notes, counts mistakes, hints and finishes", async () => {
    const puzzle = parseSudoku(today("sudoku"))!;
    const { container, all } = await show(<SudokuGame />, ".sudoku-grid");
    const squares = () => all(".sudoku-grid button");
    const digit = (n: number) => container.querySelector(`.sudoku-pad [aria-label^="${n}, "]`)!;
    const open = puzzle.clues.flatMap((value, i) => (value ? [] : [i]));
    const answer = puzzle.solution[open[0]];
    const wrong = (answer % 9) + 1;

    press(digit(1));
    expect(note()).toBe("Pick a square first.");
    press(squares()[open[0]]);
    press(screen.getByRole("button", { name: "Notes" }));
    press(digit(wrong));
    expect(squares()[open[0]].querySelector("small")!.textContent).toBe(String(wrong));
    press(digit(wrong));
    expect(squares()[open[0]].querySelector("small")).toBeNull();
    key("n");
    key(String(wrong));
    expect(note()).toBe("That number is not the answer.");
    expect(squares()[open[0]].getAttribute("aria-label")).toContain("not the answer");
    expect(scores(container).at(-1)).toBe("1");
    press(screen.getByRole("button", { name: "Erase" }));
    expect(squares()[open[0]].getAttribute("aria-label")).toContain("empty");

    key("ArrowRight");
    expect(squares()[open[0]].dataset.at).toBe("false");
    key("ArrowLeft");
    expect(squares()[open[0]].dataset.at).toBe("true");
    press(screen.getByRole("button", { name: "Hint" }));
    expect(squares()[open[0]].getAttribute("aria-label")).toContain(String(answer));
    expect(scores(container).at(-1)).toBe("2");

    for (const cell of open.slice(1)) { press(squares()[cell]); key(String(puzzle.solution[cell])); }
    expect(stars()).toBe("2 of 3 stars");
  });
});

describe("parking puzzle screen", () => {
  it("moves cars by key and finger, undoes, and lets hints drive the red car out", async () => {
    const all = lines("park");
    const puzzle = parsePark(today("park"))!;
    const { container } = await show(<ParkOut />, ".park-board");
    const cars = () => [...container.querySelectorAll<SVGGElement>(".park-piece")];
    const board = container.querySelector<SVGSVGElement>(".park-board")!;
    board.getBoundingClientRect = () => ({ x: 0, y: 0, width: 660, height: 630 }) as DOMRect;
    const move = solvePark(puzzle.pieces, puzzle.start)![0];
    const piece = puzzle.pieces[move.piece];
    const by = move.to - puzzle.start[move.piece];
    const arrow = piece.horizontal ? (by > 0 ? "ArrowRight" : "ArrowLeft") : by > 0 ? "ArrowDown" : "ArrowUp";
    const undo = () => screen.getByRole("button", { name: "Undo" }) as HTMLButtonElement;

    expect(all.length).toBeGreaterThan(0);
    expect(undo().disabled).toBe(true);
    fireEvent.keyDown(cars()[move.piece], { key: arrow });
    expect(scores(container)[1]).toBe("1");
    press(undo());
    expect(scores(container)[1]).toBe("0");

    const at = (shift: number) => ({ pointerId: 6, button: 0, clientX: 100 + (piece.horizontal ? shift * 100 : 0), clientY: 100 + (piece.horizontal ? 0 : shift * 100) });
    fireEvent.pointerDown(cars()[move.piece], at(0));
    fireEvent.pointerMove(cars()[move.piece], at(by));
    fireEvent.pointerUp(cars()[move.piece], at(by));
    expect(scores(container)[1]).toBe("1");
    press(screen.getByRole("button", { name: "Start again" }));
    expect(scores(container)[1]).toBe("0");

    for (let i = 0; i < 80 && screen.queryByRole("button", { name: "Hint" }); i++) press(screen.getByRole("button", { name: "Hint" }));
    expect(screen.getByRole("img", { name: /of 3 stars/ })).toBeTruthy();
    expect(screen.getByText(new RegExp(`The fewest is ${puzzle.goal}\\.`))).toBeTruthy();
    expect(cars()[0].dataset.out).toBe("true");
  });

  it("keeps the chosen level", async () => {
    const { container } = await show(<ParkOut />, ".park-board");
    press(screen.getByRole("menuitemradio", { name: "Hard", hidden: true }));
    await waitFor(() => expect((storage.get("puzzle-park") as { level: string }).level).toBe("hard"));
    const best = Number(scores(container)[2]);
    expect(best).toBeGreaterThan(13);
    expect(best).toBeLessThanOrEqual(20);
  });
});

describe("tile pairs screen", () => {
  it("builds a run, reports a miss, restarts and clears the board", async () => {
    const puzzle = parseTiles(today("tiles"))!;
    const fresh: TilesPlay = { gone: puzzle.tiles.map(() => [false, false, false]), selected: -1, run: 0, best: 0 };
    const { container, all } = await show(<TilePairs />, ".tiles-grid");
    const tiles = () => all(".tiles-grid button");
    const shares = (a: number, b: number) => puzzle.tiles[a].some((x) => puzzle.tiles[b].some((y) => x.shape === y.shape && x.hue === y.hue));

    const stranger = puzzle.tiles.findIndex((_, i) => i > 0 && !shares(0, i));
    press(tiles()[0]);
    press(tiles()[stranger]);
    expect(note()).toBe("Nothing in common. A new run starts here.");
    press(screen.getByRole("button", { name: "Start again" }));
    expect(scores(container)[1]).toBe("0");

    // Follow the game's own rules: always take a tile that clears something, if one does.
    let play = fresh;
    for (let step = 0; step < 300 && !play.gone.every((layers) => layers.every(Boolean)); step++) {
      const left = play.gone.map((layers, i) => ({ layers, i })).filter(({ layers }) => !layers.every(Boolean)).map(({ i }) => i);
      const next = play.selected < 0 ? left[0] : left.find((i) => tilesTap(puzzle, play, i).cleared > 0) ?? left.find((i) => i !== play.selected)!;
      play = tilesTap(puzzle, play, next).play;
      press(tiles()[next]);
    }
    expect(tiles().every((tile) => (tile as HTMLButtonElement).disabled)).toBe(true);
    expect(screen.getByText(`Longest run: ${play.best}.`)).toBeTruthy();
  });
});
