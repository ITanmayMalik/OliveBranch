import { expect, type Page } from "./coverageFixture";

export const password = "Test-password1!";

// Waits for fades and moves to end, so colours are the real ones. Loops and scroll-linked effects never end.
export async function settled(page: Page) {
  await page.waitForFunction(() => document.getAnimations().every((a) => a.playState !== "running"
    || a.timeline !== document.timeline || a.effect?.getTiming().iterations === Infinity));
}

export async function welcome(page: Page) {
  await page.goto("/account/sign-in");
  await expect(page.getByRole("heading", { name: "Welcome", exact: true })).toBeVisible();
}

export async function startAccount(page: Page) {
  await welcome(page);
  await page.getByRole("button", { name: "Create a new account" }).click();
  await expect(page.getByRole("heading", { name: /Create your user account/i })).toBeVisible();
}

export async function toPin(page: Page) {
  async function next(name: string) {
    await page.getByRole("button", { name: "Next", exact: true }).click();
    await expect(page.getByRole("heading", { name, exact: true })).toBeVisible();
  }
  await next("Location");
  await page.getByLabel("City", { exact: true }).fill("Edmonton");
  await next("Safe entry");
  await page.getByLabel("Trigger word or phrase", { exact: true }).fill("moon garden");
  await next("Invite code");
  await next("Safety plan questionnaire");
  await next("Protect your safe area");
}

export async function createProfile(page: Page, username: string) {
  await page.getByLabel("Username", { exact: true }).fill(username);
  await page.getByLabel("Password", { exact: true }).fill(password);
  await page.getByLabel("Confirm password", { exact: true }).fill(password);
  await page
    .getByRole("button", { name: "Create account", exact: true })
    .click();
  await expect(
    page.getByRole("heading", { name: "Personal details" }),
  ).toBeVisible();
  await expect(page.getByLabel("Language", { exact: true })).toHaveCount(0);
  await page.getByLabel("Full name", { exact: true }).fill("Test Person");
  await page.getByRole("button", { name: "Choose date of birth" }).click();
  const picker = page.getByRole("dialog", { name: "Choose date of birth" });
  await picker.getByRole("listbox", { name: "Month" }).press("1");
  await picker.getByRole("listbox", { name: "Day" }).press("2");
  await picker.getByRole("listbox", { name: "Year" }).pressSequentially("2000");
  await picker.getByRole("button", { name: "Done", exact: true }).click();
  await expect(page.locator('input[name="dob"]')).toHaveValue("2000-01-02");
}

export async function onboard(page: Page, pin = "123456", username = "website_tester") {
  await startAccount(page);
  await createProfile(page, username);
  await toPin(page);
  await page.getByLabel("Browser PIN", { exact: true }).fill(pin);
  await page.getByRole("button", { name: "Continue", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Repeat your PIN" })).toBeVisible();
  await page.getByLabel("Confirm PIN", { exact: true }).fill(pin);
  await page.getByRole("button", { name: "Finish", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Your Safe Space" })).toBeVisible();
  await page.getByRole("button", { name: "Open settings", exact: true }).click();
  const entry = page.getByRole("textbox", { name: "Personal entry link", exact: true });
  await expect(entry).toHaveValue(/\/entry#[A-Za-z0-9_-]{43}$/);
  return entry.inputValue();
}

export async function unlock(page: Page, link: string, pin = "123456") {
  await page.goto(link);
  const input = page.getByLabel("Browser PIN", { exact: true });
  await expect(input).toBeVisible();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByRole("button", { name: "Forgot your PIN?" })).toBeVisible();
  await input.fill(pin);
  await page.getByRole("button", { name: "Unlock", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Your Safe Space" })).toBeVisible();
}
