// Checks the pretend account of the Little Grove cover in a real browser.
import { expect, test } from "./coverageFixture";

test("the pretend account signs up, signs out and in again, and sends nothing", async ({ page }) => {
  const sent: string[] = [];
  page.on("request", (request) => { if (request.method() !== "GET") sent.push(request.url()); });
  await page.goto("/");
  await page.getByRole("button", { name: "Account" }).click();
  const card = page.locator(".account-card");
  const submit = card.locator("form button");
  const fill = async (email: string, password: string) => {
    await card.getByLabel("Email").fill(email);
    await card.getByLabel("Password").fill(password);
    await submit.click();
  };
  // Neither field may ever be filled in or saved by the browser.
  await expect(card.locator('input[type="password"], input[type="email"]')).toHaveCount(0);
  await expect(card.getByLabel("Password")).toHaveCSS("-webkit-text-security", "disc");
  await fill("sam@example.com", "short");
  await expect(card.getByRole("alert")).toHaveText("Use a password with at least 8 characters.");
  await fill("sam@example.com", "long enough");
  await expect(card).toContainText("Your progress is saved");
  await page.reload();
  await expect(card).toContainText("sam@example.com");
  await card.getByRole("button", { name: "Sign out" }).click();
  await fill("other@example.com", "long enough");
  await expect(card.getByRole("alert")).toHaveText("That email and password do not match.");
  await fill("sam@example.com", "long enough");
  await expect(card).toContainText("Your progress is saved");
  expect(sent).toEqual([]);
});

test("Account opens over a game, and Back returns to that game", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: "Sudoku", exact: true }).click();
  await page.getByRole("button", { name: "Account" }).click();
  await expect(page.locator(".account-card")).toBeVisible();
  await page.getByRole("button", { name: "Back to the games" }).click();
  await expect(page.locator(".play-bar h1")).toHaveText("Sudoku");
});

test("Account tiles switch modes without motion or extra controls on a small screen", async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 });
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/");
  await page.getByRole("button", { name: "Account" }).click();
  const account = page.locator(".grove-account");
  const tiles = account.locator(".account-tiles");
  await expect(tiles.locator(".account-tile")).toHaveCount(6);
  // Only the last tile answers, and only to two taps.
  await expect(tiles.locator("button, [tabindex]")).toHaveCount(1);
  for (const tile of (await tiles.locator(".account-tile").all()).slice(0, 5)) await tile.dblclick();
  await account.locator(".account-logo").dblclick();
  await expect(account.getByRole("heading", { name: "Save your progress" })).toBeVisible();
  await account.getByRole("group", { name: "Account" }).getByRole("button", { name: "Sign in" }).click();
  await expect(account.getByRole("heading", { name: "Welcome back" })).toBeVisible();
  await expect(tiles.locator(".account-letter > span + span")).toHaveText(["I", "N"]);
  expect(await tiles.evaluate((row) => row.getAnimations({ subtree: true }).length)).toBe(0);
  expect(await account.locator("form input, form button").evaluateAll((items) => items.map((item) => item.getBoundingClientRect().height))).toEqual([48, 48, 48]);
  expect(await account.evaluate((el) => el.scrollHeight === el.clientHeight && el.scrollWidth === el.clientWidth)).toBe(true);
});

for (const [mode, letter] of [["Sign up", "P"], ["Sign in", "N"]]) {
  test(`two taps on the last tile open the way in from ${mode}`, async ({ page }) => {
    await page.goto("/");
    await page.getByRole("button", { name: "Account" }).click();
    await page.getByRole("group", { name: "Account" }).getByRole("button", { name: mode }).click();
    const tile = page.getByRole("button", { name: letter, exact: true });
    await tile.click();
    await expect(page.locator(".account-card")).toBeVisible();
    await page.waitForTimeout(1700);
    await tile.dblclick();
    await expect(page.locator(".grove-site")).toHaveCount(0);
    await expect(page.getByRole("button", { name: "Sign in to an existing account", exact: true })).toBeVisible();
  });
}
