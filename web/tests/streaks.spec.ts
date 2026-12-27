// Checks the day streak of the Little Grove games in a real browser.
import { expect, test } from "./coverageFixture";

test("a streak starts with the first move and survives a refresh", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: "Sudoku", exact: true }).click();
  await expect(page.locator(".puzzle-stage")).toBeVisible();
  const flame = page.locator(".play-bar .streak");
  await page.getByRole("button", { name: "How to play" }).click();
  await expect(flame).toHaveCount(0);
  await page.locator(".puzzle-sheet-close").click();
  await page.locator(".puzzle-stage button").first().click();
  await expect(flame).toHaveAttribute("aria-label", "Streak: 1 day");
  await page.reload();
  await expect(flame).toHaveAttribute("aria-label", "Streak: 1 day");
});
