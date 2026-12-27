// Plays every cover game with fingers only, the way a phone, a tablet and a touch laptop send them.
import { readFileSync } from "node:fs";
import type { Browser, Locator, Page } from "@playwright/test";
import { expect, test } from "./coverageFixture";
import { parseDots, parsePark, parseSudoku, parseTiles, solvePark, tilesTap, type TilesPlay } from "../src/public/covers/puzzles/grid-rules";
import { parseCross, parseGroups, parseLoop, parseTrail, parseWheel, wheelProblem } from "../src/public/covers/puzzles/word-rules";

type Point = { x: number; y: number };
const PHONE = { width: 390, height: 844 }, SMALL = { width: 320, height: 568 }, TABLET = { width: 768, height: 1024 }, LAPTOP = { width: 1280, height: 720 };
const NAMES = ["Nature Pairs", "Park Out", "Word Guess", "Four Groups", "Quick Cross", "Big Cross", "Word Trail", "Word Wheel", "Letter Loop", "Sudoku", "Tile Pairs", "Domino Dots", "Olive Flight", "Olive Crossing"];

/** Today's line of a puzzle file, picked the way the cover picks it. */
function today(file: string) {
  const lines = readFileSync(new URL(`../public/games/${file}.txt`, import.meta.url), "utf8")
    .split(/\r?\n/).filter((line) => line && !line.startsWith("#"));
  const now = new Date();
  return lines[Math.floor(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate()) / 86_400_000) % lines.length];
}

async function hand(browser: Browser, baseURL: string | undefined, name: string, viewport = PHONE) {
  const context = await browser.newContext({ baseURL, viewport, hasTouch: true, isMobile: viewport !== LAPTOP, reducedMotion: "reduce" });
  const page = await context.newPage();
  await page.clock.install();
  await page.goto("/game");
  await page.getByRole("button", { name, exact: true }).tap();
  await expect(page.locator(".puzzle-stage, .memory-grid, .flight-stage canvas, .crossing-stage svg").first()).toBeVisible();
  await page.evaluate(() => {
    const seen = ((window as unknown as { menus: number }).menus = 0);
    window.addEventListener("contextmenu", (event) => { if (!event.defaultPrevented) (window as unknown as { menus: number }).menus = seen + 1; });
  });
  const cdp = await context.newCDPSession(page);
  const send = (type: "touchStart" | "touchMove" | "touchEnd" | "touchCancel", points: Point[]) =>
    cdp.send("Input.dispatchTouchEvent", { type, touchPoints: points.map((point, id) => ({ ...point, id })) });
  const middle = async (item: Locator): Promise<Point> => {
    const box = (await item.boundingBox())!;
    return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
  };
  const tap = async (item: Locator) => { await send("touchStart", [await middle(item)]); await send("touchEnd", []); };
  const slide = async (points: Point[], steps = 2) => {
    await send("touchStart", [points[0]]);
    for (const [i, to] of points.slice(1).entries())
      for (let n = 1; n <= steps; n++) await send("touchMove", [{ x: points[i].x + ((to.x - points[i].x) * n) / steps, y: points[i].y + ((to.y - points[i].y) * n) / steps }]);
    await send("touchEnd", []);
  };
  /** Playing never scrolled, zoomed, selected text, opened a menu or asked for the keyboard. */
  const calm = async () => {
    expect(await page.evaluate(() => ({
      scroll: scrollX + scrollY + document.querySelector(".grove-site-body")!.scrollTop, zoom: visualViewport!.scale, text: getSelection()!.toString(),
      menus: (window as unknown as { menus: number }).menus, field: Boolean(document.activeElement?.matches("input, textarea, [contenteditable]")),
    }))).toEqual({ scroll: 0, zoom: 1, text: "", menus: 0, field: false });
    await context.close();
  };
  return { page, send, middle, tap, slide, calm };
}
const won = (page: Page) => expect(page.locator(".puzzle-result")).toHaveAttribute("data-won", "true");

for (const viewport of [SMALL, PHONE, TABLET, LAPTOP])
  test(`every game fits fingers at ${viewport.width} by ${viewport.height}`, async ({ browser, baseURL }) => {
    const { page } = await hand(browser, baseURL, "Nature Pairs", viewport);
    for (const name of NAMES) {
      if (viewport !== LAPTOP) await page.getByRole("button", { name: "All games" }).tap();
      await page.getByRole("button", { name, exact: true }).tap();
      await expect(page.locator(".puzzle-stage, .memory-grid, .flight-stage canvas, .crossing-stage svg").first()).toBeVisible();
      const found = await page.evaluate(() => {
        const play = document.querySelector<HTMLElement>(".grove-play")!;
        const boxes = [...play.querySelectorAll<HTMLElement>("button, [role=button]")].filter((item) => !item.closest(".crossing-keys, .cross-lists") && item.offsetParent !== null || item.matches(".park-piece"))
          .map((item) => ({ name: item.getAttribute("aria-label") ?? item.textContent, dense: Boolean(item.closest(".cross-grid, .letter-keys")), box: item.getBoundingClientRect() }));
        return {
          outside: boxes.filter(({ box }) => box.left < -1 || box.right > innerWidth + 1 || box.bottom > innerHeight + 1).map((item) => item.name),
          // The big crossword and the ten letters of a row cannot be larger on the narrowest phones.
          small: boxes.filter(({ box, dense }) => Math.min(box.width, box.height) < (dense ? (innerWidth < 380 ? 21 : 29) : 31)).map((item) => item.name),
          scrolls: play.parentElement!.scrollHeight > play.parentElement!.clientHeight + 1,
        };
      });
      expect(found, name).toEqual({ outside: [], small: [], scrolls: false });
    }
    await page.context().close();
  });

test("Nature Pairs turns cards by touch", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, calm } = await hand(browser, baseURL, "Nature Pairs");
  // The card turns while the finger is still down.
  await send("touchStart", [await middle(page.locator(".memory-card").nth(0))]);
  await expect(page.locator(".memory-card.turned")).toHaveCount(1);
  await send("touchEnd", []);
  await expect(page.locator(".memory-card.turned")).toHaveCount(1);
  const known = new Map<string, number[]>();
  const turnBack = async () => {
    await page.clock.runFor(1100);
    await expect(page.locator(".memory-card.turned:not(.matched)")).toHaveCount(0);
  };
  const pairOf = async (card: number) => (await page.locator(".memory-card").nth(card).getAttribute("aria-label"))!.match(/pair (\d+)/)![1];
  for (let card = 0; card < 25; card++) {
    if (card === 12) continue;
    if (card) await tap(page.locator(".memory-card").nth(card));
    const pair = await pairOf(card);
    known.set(pair, [...(known.get(pair) ?? []), card]);
    if ((card > 12 ? card - 1 : card) % 2) await turnBack();
  }
  for (const cards of known.values()) {
    if ((await page.locator(".memory-card").nth(cards[0]).getAttribute("class"))!.includes("matched")) continue;
    for (const card of cards) await tap(page.locator(".memory-card").nth(card));
    await turnBack();
  }
  await tap(page.getByRole("button", { name: "Play Nature Pairs again" }));
  await expect(page.locator(".memory-card.matched")).toHaveCount(0);
  await calm();
});

test("Park Out is solved with a finger, whatever a second one does", async ({ browser, baseURL }) => {
  const { page, send, middle, slide, calm } = await hand(browser, baseURL, "Park Out", SMALL);
  const { pieces, start } = parsePark(today("park"))!;
  const at = [...start];
  const moves = solvePark(pieces, at)!.slice(0, -1);
  const path = async ({ piece, to }: { piece: number; to: number }) => {
    const car = page.locator(".park-piece").nth(piece).locator(":scope > rect"), box = (await car.boundingBox())!, from = await middle(car);
    const { horizontal, length } = pieces[piece];
    const step = ((horizontal ? box.width : box.height) / length) * (to - at[piece]);
    return [from, { x: from.x + (horizontal ? step : 0), y: from.y + (horizontal ? 0 : step) }];
  };
  const other = await middle(page.locator(".park-piece").nth((moves[0].piece + 1) % pieces.length).locator(":scope > rect"));
  const [from, to] = await path(moves[0]);
  await send("touchStart", [from]);
  await send("touchMove", [to]);
  await send("touchCancel", []);
  await expect(page.locator(".game-score strong").nth(1)).toHaveText("0");
  await send("touchStart", [from]);
  await send("touchStart", [from, other]);
  await send("touchMove", [to, { x: other.x + 30, y: other.y + 30 }]);
  await send("touchEnd", []);
  at[moves[0].piece] = moves[0].to;
  await expect(page.locator(".game-score strong").nth(1)).toHaveText("1");
  for (const move of moves.slice(1)) {
    await slide(await path(move));
    at[move.piece] = move.to;
  }
  await won(page);
  await calm();
});

test("Word Guess types on the way down, also with two thumbs", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, calm } = await hand(browser, baseURL, "Word Guess", SMALL);
  const key = (letter: string) => page.locator(".letter-keys").getByRole("button", { name: letter, exact: true });
  const q = await middle(key("q")), p = await middle(key("p"));
  await send("touchStart", [q]);
  await send("touchStart", [q, p]);
  await send("touchEnd", []);
  await expect(page.locator('.five-row [data-typed="true"]')).toHaveText(["q", "p"]);
  for (let i = 0; i < 2; i++) await tap(key("Delete"));
  for (const letter of today("five")) await tap(key(letter));
  await tap(key("Enter"));
  await won(page);
  await calm();
});

test("Four Groups is solved by touch", async ({ browser, baseURL }) => {
  const { page, tap, calm } = await hand(browser, baseURL, "Four Groups");
  for (const { words } of parseGroups(today("groups"))!.groups) {
    for (const word of words) await tap(page.locator(".groups-board").getByRole("button", { name: word, exact: true }));
    await tap(page.getByRole("button", { name: "Submit" }));
  }
  await won(page);
  await calm();
});

for (const [id, name, viewport] of [["quick", "Quick Cross", LAPTOP], ["cross", "Big Cross", PHONE]] as const)
  test(`${name} is solved by touch, and a swipe changes the clue`, async ({ browser, baseURL }) => {
    const { page, middle, tap, slide, calm } = await hand(browser, baseURL, name, viewport);
    const clue = page.locator(".cross-clue p"), first = await clue.textContent(), { x, y } = await middle(clue);
    await slide([{ x: x + 50, y }, { x: x - 50, y: y + 4 }]);
    await expect(clue).not.toHaveText(first!);
    await slide([{ x: x - 50, y }, { x: x + 50, y: y + 4 }]);
    await expect(clue).toHaveText(first!);
    const { solution, size } = parseCross(today(id))!;
    for (const [i, letter] of [...solution].entries()) {
      if (letter === "#") continue;
      await tap(page.getByRole("button", { name: new RegExp(`^Row ${Math.floor(i / size) + 1}, column ${(i % size) + 1},`) }));
      await tap(page.locator(".letter-keys").getByRole("button", { name: letter.toLowerCase(), exact: true }));
    }
    await won(page);
    await calm();
  });

test("Word Trail follows a finger that leaves the board and comes back", async ({ browser, baseURL }) => {
  const { page, send, middle, slide, calm } = await hand(browser, baseURL, "Word Trail");
  const { words } = parseTrail(today("trail"))!;
  const at = (cell: number) => middle(page.locator(`[data-cell="${cell}"]`));
  const [a, b] = [await at(words[0].cells[0]), await at(words[0].cells[1])];
  await send("touchStart", [a]);
  await send("touchMove", [b]);
  await expect(page.locator('[data-path="true"]')).toHaveCount(2);
  await send("touchMove", [{ x: 2, y: b.y }]);
  await expect(page.locator('[data-path="true"]')).toHaveCount(2);
  await send("touchCancel", []);
  await expect(page.locator('[data-path="true"]')).toHaveCount(0);
  for (const [n, { cells }] of words.entries()) {
    const points = [];
    for (const cell of cells) points.push(await at(cell));
    await slide(points, 3);
    await expect(page.locator(".game-score")).toContainText(`${n + 1}/${words.length}`);
  }
  await won(page);
  await calm();
});

test("Word Wheel takes slides and taps", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, calm } = await hand(browser, baseURL, "Word Wheel");
  const puzzle = parseWheel(today("wheel"))!;
  const spot = (letter: string) => page.locator(`.wheel-ring [data-spot="${letter === puzzle.centre ? 0 : puzzle.outer.indexOf(letter) + 1}"]`);
  const words = [...puzzle.common].filter((word) => !wheelProblem(word, puzzle, []));
  const twice = (word: string) => [...word].some((letter, i) => letter === word[i + 1]);
  // Every second letter is the centre or a neighbour, so a straight slide passes no other letter.
  const place = (letter: string) => puzzle.outer.indexOf(letter);
  const beside = (a: string, b: string) => a === puzzle.centre || b === puzzle.centre || [1, 5].includes((place(a) - place(b) + 6) % 6);
  const slid = words.find((word) => !twice(word) && [...word].every((letter, i) => !i || beside(word[i - 1], letter)));
  const ring = page.locator(".wheel-ring");
  const outer = await middle(ring.locator("[data-spot='1']")), centre = await middle(ring.locator("[data-spot='0']"));
  // A cancelled slide takes its letters back.
  await send("touchStart", [outer]);
  await send("touchMove", [centre]);
  await expect(page.locator(".word-box p > span")).toHaveCount(2);
  await send("touchCancel", []);
  await expect(page.locator(".word-box p > span")).toHaveCount(0);
  if (slid) {
    const points = [];
    for (const letter of slid) points.push(await middle(spot(letter)));
    await send("touchStart", [points[0]]);
    for (const point of points.slice(1)) await send("touchMove", [point]);
    await send("touchEnd", []);
    await expect(page.locator(".wheel-found li")).toHaveText([slid]);
  }
  for (const word of words.filter((item) => item !== slid).sort((a, b) => b.length - a.length)) {
    if (await page.getByRole("button", { name: "Finish" }).isVisible()) break;
    for (const letter of word) await tap(spot(letter));
    await tap(page.locator(".word-box").getByRole("button", { name: "Enter" }));
  }
  await tap(page.getByRole("button", { name: "Finish" }));
  await won(page);
  await calm();
});

test("Letter Loop is solved by sliding", async ({ browser, baseURL }) => {
  const { page, middle, send, calm } = await hand(browser, baseURL, "Letter Loop", SMALL);
  const { letters, solution } = parseLoop(today("loop"))!;
  const arc = (i: number) => Math.floor(i / 3);
  const spell = (word: string, path: number[] = []): number[][] => path.length === word.length ? [path]
    : [...letters].flatMap((letter, i) => letter === word[path.length] && !path.includes(i) && (!path.length || arc(path.at(-1)!) !== arc(i)) ? spell(word, [...path, i]) : []);
  const paths = spell(solution[0]).flatMap((one) => spell(solution[1]).map((two) => [one, two]))
    .find(([one, two]) => one.at(-1) === two[0] && new Set([...one, ...two]).size === 12)!;
  const centre = await middle(page.locator(".loop-ring"));
  for (const path of paths) {
    // Through the open middle of the ring from letter to letter. The second word starts on the last letter of the first.
    for (const [n, i] of path.entries()) {
      const point = await middle(page.locator(`.loop-ring [data-spot="${i}"]`));
      if (n) { await send("touchMove", [centre]); await send("touchMove", [point]); } else await send("touchStart", [point]);
    }
    await send("touchEnd", []);
    await expect(page.locator(".loop-side li").nth(paths.indexOf(path))).toBeVisible();
  }
  await won(page);
  await calm();
});

test("Sudoku is solved by touch", async ({ browser, baseURL }) => {
  const { page, tap, calm } = await hand(browser, baseURL, "Sudoku", SMALL);
  const { clues, solution } = parseSudoku(today("sudoku"))!;
  for (let i = 0; i < 81; i++) {
    if (clues[i]) continue;
    await tap(page.locator(".sudoku-grid button").nth(i));
    await tap(page.locator(".sudoku-pad button").nth(solution[i] - 1));
  }
  await won(page);
  await calm();
});

test("Tile Pairs is cleared by touch", async ({ browser, baseURL }) => {
  const { page, tap, calm } = await hand(browser, baseURL, "Tile Pairs", TABLET);
  const puzzle = parseTiles(today("tiles"))!;
  let play: TilesPlay = { gone: puzzle.tiles.map(() => [false, false, false]), selected: -1, run: 0, best: 0 };
  for (let turn = 0; turn < 200 && !play.gone.every((layers) => layers.every(Boolean)); turn++) {
    const open = puzzle.tiles.map((_, i) => i).filter((i) => i !== play.selected && !play.gone[i].every(Boolean));
    const index = play.selected < 0 ? open[0] : open.find((i) => tilesTap(puzzle, play, i).cleared) ?? open[0];
    await tap(page.locator(".tiles-grid button").nth(index));
    play = tilesTap(puzzle, play, index).play;
  }
  await won(page);
  await calm();
});

test("Domino Dots is solved by dragging with a finger", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, slide, calm } = await hand(browser, baseURL, "Domino Dots");
  const puzzle = parseDots(today("dots"))!;
  const cell = ({ row, col }: { row: number; col: number }) => page.getByRole("button", { name: new RegExp(`^Row ${row + 1}, column ${col + 1},`) });
  for (const [n, [first, second]] of puzzle.pairs.entries()) {
    const a = puzzle.cells[first], b = puzzle.cells[second];
    const flat = page.getByRole("button", { name: new RegExp(`^Domino with ${puzzle.answer[first]} and ${puzzle.answer[second]} dots, flat`) }).first();
    const id = page.locator(".domino").nth(await flat.evaluate((item) => [...item.parentElement!.children].indexOf(item)));
    // The first tap picks a domino, the second one turns it.
    if (a.col === b.col) for (let i = 0; i < 2; i++) await tap(id);
    const from = await middle(id), one = await middle(cell(a)), two = await middle(cell(b));
    // The domino floats above the finger, so the finger ends a little lower.
    const lift = (await cell(a).boundingBox())!.width * 0.9;
    const to = { x: (one.x + two.x) / 2, y: (one.y + two.y) / 2 + lift };
    if (n === 0) {
      await send("touchStart", [from]);
      await send("touchMove", [to]);
      await expect(page.locator(".domino-ghost")).toHaveCount(1);
      await send("touchCancel", []);
      await expect(page.locator(".domino-ghost")).toHaveCount(0);
    }
    await slide([from, to]);
    await expect(page.locator(".game-score")).toContainText(`${n + 1}/${puzzle.pairs.length}`);
  }
  await won(page);
  await calm();
});

test("Olive Flight starts, goes on and ends by touching the sky", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, calm } = await hand(browser, baseURL, "Olive Flight", LAPTOP);
  await expect(page.locator(".game-bottom button")).toHaveText([/Pause/, /New round/]);
  const sky = page.locator(".flight-stage"), box = (await sky.boundingBox())!;
  const corner = { x: box.x + 30, y: box.y + box.height - 30 };
  await send("touchStart", [corner]);
  await expect(page.getByRole("button", { name: "Pause", exact: true })).toBeEnabled();
  // A second finger and a cancelled touch leave the flight alone.
  await send("touchStart", [corner, await middle(sky)]);
  await send("touchCancel", []);
  await tap(page.getByRole("button", { name: "Pause", exact: true }));
  await expect(page.getByRole("status")).toContainText("Paused");
  await send("touchStart", [corner]);
  await send("touchEnd", []);
  await expect(page.getByRole("status")).toContainText("Round over");
  await page.clock.runFor(400);
  await tap(sky);
  await expect(page.getByRole("status")).toContainText("0 branches passed.");
  await calm();
});

test("Olive Crossing starts, moves, pauses and goes on without any button", async ({ browser, baseURL }) => {
  const { page, send, middle, tap, slide, calm } = await hand(browser, baseURL, "Olive Crossing", TABLET);
  // The arrow buttons are there for keyboards and screen readers only.
  expect((await page.locator(".crossing-keys").boundingBox())!.width).toBeLessThan(2);
  const stage = page.locator(".crossing-stage"), box = (await stage.boundingBox())!, corner = { x: box.x + 20, y: box.y + 20 }, centre = await middle(stage);
  await send("touchStart", [corner]);
  await send("touchEnd", []);
  await expect(page.getByRole("status")).toContainText("0 lanes cleared");
  await slide([centre, { x: centre.x + 60, y: centre.y }]);
  await expect(page.locator(".crossing-player")).toHaveAttribute("data-facing", "right");
  // A cancelled touch is no hop.
  await send("touchStart", [centre]);
  await send("touchCancel", []);
  await expect(page.getByRole("status")).toContainText("0 lanes cleared");
  // This swipe ends outside the board.
  await slide([{ x: box.x + 40, y: centre.y }, { x: 1, y: centre.y }]);
  await expect(page.locator(".crossing-player")).toHaveAttribute("data-facing", "left");
  await slide([centre, { x: centre.x, y: centre.y - 60 }]);
  await expect(page.getByRole("status")).toContainText("1 lanes cleared");
  await tap(page.getByRole("button", { name: "Pause", exact: true }));
  await expect(page.getByRole("status")).toContainText("Paused");
  await send("touchStart", [corner]);
  await send("touchEnd", []);
  await expect(page.getByRole("status")).toContainText("1 lanes cleared");
  // Standing still ends the round, and a tap starts the next one.
  for (let seconds = 0; seconds < 14; seconds++) await page.clock.runFor(1000);
  await expect(page.getByRole("button", { name: "Play Olive Crossing again" })).toBeVisible();
  await page.clock.runFor(600);
  await send("touchStart", [corner]);
  await send("touchEnd", []);
  await expect(page.getByRole("status")).toContainText("0 lanes cleared");
  await calm();
});

test("the arrow buttons of Olive Crossing appear for the keyboard", async ({ page }) => {
  await page.goto("/game");
  await page.getByRole("button", { name: "Olive Crossing", exact: true }).click();
  await page.getByRole("button", { name: "Start Olive Crossing" }).click();
  await page.keyboard.press("Tab");
  const up = page.getByRole("button", { name: "Move up" });
  await expect(up).toBeFocused();
  expect((await page.locator(".crossing-keys").boundingBox())!.width).toBeGreaterThan(170);
  await page.keyboard.press("Enter");
  await expect(page.getByRole("status")).toContainText("1 lanes cleared");
});
