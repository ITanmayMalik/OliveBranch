// Plays every cover puzzle to the end in a real browser, then starts another one.
import { readFileSync } from "node:fs";
import type { Page } from "@playwright/test";
import { expect, test } from "./coverageFixture";
import { parseDots, parsePark, parseSudoku, parseTiles, solvePark, tilesTap, type TilesPlay } from "../src/public/covers/puzzles/grid-rules";
import { parseCross, parseGroups, parseLoop, parseTrail, parseWheel, wheelProblem } from "../src/public/covers/puzzles/word-rules";

/** Today's line of a puzzle file, picked the way the cover picks it. */
function today(file: string) {
  const lines = readFileSync(new URL(`../public/games/${file}.txt`, import.meta.url), "utf8")
    .split(/\r?\n/).filter((line) => line && !line.startsWith("#"));
  const now = new Date();
  return lines[Math.floor(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate()) / 86_400_000) % lines.length];
}

async function open(page: Page, name: string) {
  await page.goto("/");
  await page.getByRole("button", { name, exact: true }).click();
  await expect(page.locator(".puzzle-stage")).toBeVisible();
  await expect(page.locator(".game-score")).toContainText("Today");
}

/** The result shows, and another puzzle starts both from the button and after a refresh. */
async function another(page: Page, won = true) {
  await expect(page.locator(".puzzle-result")).toHaveAttribute("data-won", String(won));
  await page.getByRole("button", { name: "Play another" }).click();
  await expect(page.locator(".puzzle-result")).toHaveCount(0);
  await expect(page.locator(".game-score")).toContainText("#2");
  await page.getByRole("button", { name: "New puzzle" }).click();
  await expect(page.locator(".game-score")).toContainText("#3");
  await page.reload();
  await expect(page.locator(".game-score")).toContainText("#3");
}

test("Word Guess is solved, lost, and played again after a refresh", async ({ page }) => {
  await open(page, "Word Guess");
  await page.keyboard.type("zzzzz");
  await page.keyboard.press("Enter");
  await expect(page.getByRole("status")).toHaveText("Not in the word list");
  for (let i = 0; i < 5; i++) await page.keyboard.press("Backspace");
  await page.keyboard.type(today("five"));
  await page.keyboard.press("Enter");
  await expect(page.locator(".puzzle-result")).toBeVisible();
  // A finished puzzle is replaced when the page opens again.
  await page.reload();
  await expect(page.locator(".game-score")).toContainText("#2");
  const words = ["crane", "sloth", "bumpy", "fudge", "vixen", "wreck"];
  for (const word of words) {
    await page.keyboard.type(word);
    await page.keyboard.press("Enter");
    await expect(page.locator(".five-row [data-mark]").nth(words.indexOf(word) * 5)).toBeVisible();
  }
  await expect(page.locator(".puzzle-result")).toHaveAttribute("data-won", "false");
  await page.getByRole("button", { name: "Play another" }).click();
  await expect(page.locator(".game-score")).toContainText("#3");
});

test("Word Guess offers five to eight letters and remembers the choice", async ({ page }) => {
  await open(page, "Word Guess");
  for (const length of [6, 7, 8]) {
    await page.getByRole("button", { name: `${length} letters`, exact: true }).click();
    await expect(page.locator(".five-row").first().locator("span")).toHaveCount(length);
    await page.keyboard.type(today(`letters${length}`));
    await page.keyboard.press("Enter");
    await expect(page.locator(".puzzle-result")).toHaveAttribute("data-won", "true");
  }
  await page.reload();
  await expect(page.locator(".five-row").first().locator("span")).toHaveCount(8);
});

test("typing never resizes a crossword", async ({ page }) => {
  await open(page, "Quick Cross");
  const sizes = () => page.locator(".cross-grid button").evaluateAll((cells) => cells.map((cell) => [cell.clientWidth, cell.clientHeight].join()).join(" "));
  const before = await sizes();
  await page.keyboard.type("abcdefgh");
  expect(await sizes()).toBe(before);
});

test("Four Groups is solved", async ({ page }) => {
  await open(page, "Four Groups");
  for (const { words } of parseGroups(today("groups"))!.groups) {
    for (const word of words) await page.locator(".groups-board").getByRole("button", { name: word, exact: true }).click();
    await page.getByRole("button", { name: "Submit" }).click();
  }
  await another(page);
});

for (const [id, name] of [["quick", "Quick Cross"], ["cross", "Big Cross"]] as const)
  test(`${name} is solved`, async ({ page }) => {
    await open(page, name);
    const { solution, size } = parseCross(today(id))!;
    for (const [i, letter] of [...solution].entries()) {
      if (letter === "#") continue;
      await page.getByRole("button", { name: new RegExp(`^Row ${Math.floor(i / size) + 1}, column ${(i % size) + 1},`) }).click();
      await page.keyboard.press(letter.toLowerCase());
    }
    await another(page);
  });

test("Word Trail is solved by dragging and by tapping", async ({ page }) => {
  await open(page, "Word Trail");
  const { words } = parseTrail(today("trail"))!;
  for (const [n, { cells }] of words.entries()) {
    const at = async (cell: number) => {
      const box = (await page.locator(`[data-cell="${cell}"]`).boundingBox())!;
      return [box.x + box.width / 2, box.y + box.height / 2] as const;
    };
    if (n % 2) {
      for (const cell of [...cells, cells.at(-1)!]) await page.locator(`[data-cell="${cell}"]`).click();
    } else {
      await page.mouse.move(...(await at(cells[0])));
      await page.mouse.down();
      for (const cell of cells.slice(1)) await page.mouse.move(...(await at(cell)), { steps: 3 });
      await page.mouse.up();
    }
    await expect(page.locator(".game-score")).toContainText(`${n + 1}/${words.length}`);
  }
  await another(page);
});

test("Word Wheel ends with three stars", async ({ page }) => {
  test.setTimeout(120_000);
  await open(page, "Word Wheel");
  const puzzle = parseWheel(today("wheel"))!;
  const words = [...puzzle.common].filter((word) => !wheelProblem(word, puzzle, [])).sort((a, b) => b.length - a.length);
  for (const word of words) {
    if (await page.locator(".puzzle-result").count()) break;
    await page.keyboard.type(word);
    await page.keyboard.press("Enter");
  }
  await expect(page.getByRole("img", { name: "3 of 3 stars" })).toBeVisible();
  await another(page);
});

test("Letter Loop is solved", async ({ page }) => {
  await open(page, "Letter Loop");
  const { letters, solution } = parseLoop(today("loop"))!;
  // A letter can be on the ring twice, so look for the places that use all twelve.
  const spell = (word: string, path: number[] = []): number[][] => path.length === word.length ? [path]
    : [...letters].flatMap((letter, i) => letter === word[path.length] && !path.includes(i) && (!path.length || Math.floor(path.at(-1)! / 3) !== Math.floor(i / 3)) ? spell(word, [...path, i]) : []);
  const paths = spell(solution[0]).flatMap((one) => spell(solution[1]).map((two) => [one, two]))
    .find(([one, two]) => one.at(-1) === two[0] && new Set([...one, ...two]).size === 12)!;
  // The second word already starts with the last letter of the first.
  for (const n of solution.keys()) {
    for (const spot of paths[n].slice(n ? 1 : 0)) await page.locator(".loop-ring button").nth(spot).click();
    await page.getByRole("button", { name: "Enter" }).click();
  }
  await another(page);
});

test("Sudoku is solved, and the level can be chosen", async ({ page }) => {
  await open(page, "Sudoku");
  const { clues, solution } = parseSudoku(today("sudoku"))!;
  for (let i = 0; i < 81; i++) {
    if (clues[i]) continue;
    await page.locator(".sudoku-grid button").nth(i).click();
    await page.keyboard.press(String(solution[i]));
  }
  await another(page);
  await page.getByRole("button", { name: "Level: Any" }).click();
  await page.getByRole("menuitemradio", { name: "Easy" }).click();
  await expect(page.locator(".game-score")).toContainText("easy");
});

test("Tile Pairs is cleared", async ({ page }) => {
  await open(page, "Tile Pairs");
  const puzzle = parseTiles(today("tiles"))!;
  let play: TilesPlay = { gone: puzzle.tiles.map(() => [false, false, false]), selected: -1, run: 0, best: 0 };
  const all = puzzle.tiles.map((_, i) => i);
  for (let turn = 0; turn < 200 && !play.gone.every((layers) => layers.every(Boolean)); turn++) {
    const open = all.filter((i) => i !== play.selected && !play.gone[i].every(Boolean));
    const index = play.selected < 0 ? open[0] : open.find((i) => tilesTap(puzzle, play, i).cleared) ?? open[0];
    await page.locator(".tiles-grid button").nth(index).click();
    play = tilesTap(puzzle, play, index).play;
  }
  await another(page);
});

test("Domino Dots takes dragged, tapped and turned dominoes", async ({ page }) => {
  await open(page, "Domino Dots");
  const puzzle = parseDots(today("dots"))!;
  const cell = ({ row, col }: { row: number; col: number }) => page.getByRole("button", { name: new RegExp(`^Row ${row + 1}, column ${col + 1},`) });
  for (const [n, [first, second]] of puzzle.pairs.entries()) {
    const a = puzzle.cells[first], b = puzzle.cells[second];
    const upright = a.col === b.col;
    const domino = page.getByRole("button", { name: new RegExp(`^Domino with ${puzzle.answer[first]} and ${puzzle.answer[second]} dots, flat`) }).first();
    if (upright || n % 2) {
      await domino.click();
      if (upright) await page.getByRole("button", { name: "Turn" }).click();
      await cell(a).click();
    } else {
      const from = (await domino.boundingBox())!, to = (await cell(a).boundingBox())!, end = (await cell(b).boundingBox())!;
      await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
      await page.mouse.down();
      await page.mouse.move((to.x + end.x + end.width) / 2, to.y + to.height / 2, { steps: 5 });
      await page.mouse.up();
    }
    await expect(page.locator(".game-score")).toContainText(`${n + 1}/${puzzle.pairs.length}`);
  }
  await another(page);
});

test("Park Out is solved by sliding cars, and the level can be chosen", async ({ page }) => {
  await open(page, "Park Out");
  const { pieces, start } = parsePark(today("park"))!;
  const positions = [...start];
  // The last move is the red car leaving, which it does by itself.
  for (const { piece, to } of solvePark(pieces, positions)!.slice(0, -1)) {
    const car = page.locator(".park-piece").nth(piece);
    const { horizontal, length } = pieces[piece];
    await page.waitForTimeout(280);
    const box = (await car.locator(":scope > rect").boundingBox())!;
    const step = (horizontal ? box.width : box.height) / length * (to - positions[piece]);
    const x = box.x + box.width / 2, y = box.y + box.height / 2;
    await page.mouse.move(x, y);
    await page.mouse.down();
    await page.mouse.move(x + (horizontal ? step : 0), y + (horizontal ? 0 : step), { steps: 4 });
    await page.mouse.up();
    positions[piece] = to;
  }
  await expect(page.getByRole("img", { name: "3 of 3 stars" })).toBeVisible();
  await another(page);
  await page.getByRole("button", { name: "Level: Any" }).click();
  await page.getByRole("menuitemradio", { name: "Expert" }).click();
  await expect.poll(async () => Number(await page.locator(".game-score strong").nth(2).textContent())).toBeGreaterThan(20);
});

test("a puzzle that cannot load says so and can be tried again", async ({ page }) => {
  await page.route("**/games/groups.txt", (route) => route.abort());
  await page.goto("/");
  await page.getByRole("button", { name: "Four Groups", exact: true }).click();
  await expect(page.getByText("This puzzle could not load.")).toBeVisible();
  await page.unroute("**/games/groups.txt");
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.locator(".groups-board button")).toHaveCount(16);
});

test("the cover stays when a game cannot load, and the game can be tried again", async ({ page }) => {
  await page.goto("/");
  let blocked = true;
  await page.route(/SudokuGame/, (route) => (blocked ? route.abort() : route.continue()));
  await page.getByRole("button", { name: "Sudoku", exact: true }).click();
  await expect(page.getByRole("alert")).toContainText("This game could not load.");
  await expect(page.getByRole("button", { name: "Four Groups", exact: true })).toBeVisible();
  blocked = false;
  const again = page.getByRole("button", { name: "Try again" });
  await again.click();
  // Chrome may remember the failed file, and then the second try loads the page again.
  await expect(again.or(page.locator(".puzzle-stage")).first()).toBeVisible();
  if (await again.isVisible()) await again.click();
  await expect(page.locator(".puzzle-stage")).toBeVisible();
});

test("a new puzzle starts without the picks from the last one", async ({ page }) => {
  await open(page, "Four Groups");
  for (const i of [0, 1, 2, 3]) await page.locator(".groups-board button").nth(i).click();
  await expect(page.locator('.groups-board [aria-pressed="true"]')).toHaveCount(4);
  await page.getByRole("button", { name: "New puzzle" }).click();
  await expect(page.locator(".game-score")).toContainText("#2");
  await expect(page.locator('.groups-board [aria-pressed="true"]')).toHaveCount(0);
});

test("a dragged domino that does not fit stays where it was", async ({ page }) => {
  await open(page, "Domino Dots");
  await page.getByRole("button", { name: "Hint" }).click();
  const half = page.locator(".dots-cell:has(.dots-half)");
  await expect(half).toHaveCount(2);
  const from = (await half.first().boundingBox())!;
  const board = (await page.locator(".dots-board").boundingBox())!;
  await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
  await page.mouse.down();
  // The far corner is just outside the squares, but still on the board.
  await page.mouse.move(board.x + board.width + from.width * 0.3, board.y + board.height + from.height * 0.3, { steps: 5 });
  await page.mouse.up();
  await expect(page.getByRole("status")).toHaveText("That domino does not fit there.");
  await expect(half).toHaveCount(2);
});

test("the open instructions keep the keyboard to themselves", async ({ page }) => {
  await open(page, "Word Guess");
  await page.getByRole("button", { name: "How to play" }).click();
  await expect(page.getByRole("button", { name: "Close" })).toBeFocused();
  await page.keyboard.type("crane");
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.locator(".puzzle-stage")).not.toContainText(/crane/i);
  await expect(page.getByRole("button", { name: "How to play" })).toBeFocused();
});

test("going back to all games leaves no empty steps behind", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 750 });
  await page.goto("/get");
  await page.goto("/");
  for (const name of ["Sudoku", "Tile Pairs", "Park Out"]) {
    await page.getByRole("button", { name, exact: true }).click();
    await page.getByRole("button", { name: "All games" }).click();
    await expect(page.getByRole("button", { name, exact: true })).toBeVisible();
    await expect.poll(() => page.evaluate(() => history.state?.grove ?? null)).toBeNull();
  }
  await page.goBack();
  await expect(page).toHaveURL(/\/get$/);
});
