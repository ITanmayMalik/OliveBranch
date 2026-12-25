// Web developers: photographs every website screen with made-up local data and no live services.
// Usage, from web/:  node tests/gallery/capture.mjs [output folder] [--only <regex>] [--skins <folder of .css>] [--dark]
// --skins photographs each chosen screen once per style sheet, to compare looks on the real pages.
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "@playwright/test";
import react from "@vitejs/plugin-react";
import { createServer, normalizePath } from "vite";

const here = path.dirname(fileURLToPath(import.meta.url));
const web = path.resolve(here, "../..");
const args = process.argv.slice(2);
const onlyAt = args.indexOf("--only");
const only = onlyAt >= 0 ? new RegExp(args[onlyAt + 1], "i") : null;
if (onlyAt >= 0) args.splice(onlyAt, 2);
const darkAt = args.indexOf("--dark");
const colorScheme = darkAt >= 0 ? "dark" : "light";
if (darkAt >= 0) args.splice(darkAt, 1);
const skinsAt = args.indexOf("--skins");
const skins = [];
if (skinsAt >= 0) {
  const [, folder] = args.splice(skinsAt, 2);
  for (const file of (await fs.readdir(folder)).filter((name) => name.endsWith(".css")).sort())
    skins.push({ name: file.slice(0, -4), css: await fs.readFile(path.join(folder, file), "utf8") });
}
const output = path.resolve(args[0] ?? path.join(os.homedir(), "Documents/Codex/2026-12-23/new-chat/outputs/web-screens-v4"));
const origin = "http://127.0.0.1:5195";
const PARALLEL = 2;

// ---------------------------------------------------------------- local server

for (const key of Object.keys(process.env)) if (key.startsWith("VITE_")) delete process.env[key];
for (const name of ["API_KEY", "AUTH_DOMAIN", "PROJECT_ID", "STORAGE_BUCKET", "APP_ID", "MESSAGING_SENDER_ID", "APPCHECK_SITE_KEY"])
  process.env[`VITE_FIREBASE_${name}`] = "";
process.env.VITE_USE_FIREBASE_EMULATORS = "false";
// The map is a drawn stand-in; this only makes the screens treat a map as configured.
process.env.VITE_MAPBOX_ACCESS_TOKEN = "pk.gallery-stand-in";

const mocks = normalizePath(path.join(here, "mocks"));
const replaced = new Map([
  ...["AccountService", "BrowserAccountKeysetRecovery", "EmergencyResponseService", "FriendInviteService", "MediaService",
    "MessagingService", "PrivateEntryLinks", "SafetyPlanService", "SharedPrivateEntryService", "StaffShiftService",
  ].map((name) => [`src/services/${name}.ts`, `${name}.ts`]),
  ["src/session/SessionProvider.tsx", "SessionProvider.tsx"],
  ["src/users/admin/AdminAccountApi.ts", "AdminAccountApi.ts"],
].map(([real, mock]) => [normalizePath(path.join(web, real)).toLowerCase(), `${mocks}/${mock}`]));

const useMocks = {
  name: "gallery-mocks",
  enforce: "pre",
  async resolveId(source, importer, options) {
    if (source === "mapbox-gl") return `${mocks}/mapbox-gl.ts`;
    if (!importer || normalizePath(importer).startsWith(mocks)) return null;
    const found = await this.resolve(source, importer, { ...options, skipSelf: true });
    return (found && replaced.get(found.id.split("?")[0].toLowerCase())) || null;
  },
};

const scratch = await fs.mkdtemp(path.join(os.tmpdir(), "olive-gallery-"));
const server = await createServer({
  root: web,
  configFile: false,
  envDir: scratch, // No .env file is ever read.
  cacheDir: path.join(scratch, "vite"),
  plugins: [react(), useMocks],
  // Watching is off so edits made during a run cannot reload a page mid-photograph.
  server: { host: "127.0.0.1", port: 5195, strictPort: true, hmr: false, watch: null },
  optimizeDeps: { exclude: ["mapbox-gl"] },
  appType: "spa",
  logLevel: "error",
});

// ---------------------------------------------------------------- screens

const press = (name, scope) => async (page) => {
  const root = scope ? scope(page) : page;
  await root.getByRole("button", { name }).filter({ visible: true }).first().click();
};
const tab = (name) => async (page) => page.getByRole("tab", { name }).filter({ visible: true }).first().click();
const testId = (id) => async (page) => page.getByTestId(id).click();
const workspace = (name) => press(name, (page) => page.getByRole("navigation", { name: /workspace/i }));
const main = (page) => page.getByRole("main");
const dialog = (page) => page.getByRole("dialog").last();
const fillPin = async (page) => {
  await page.getByLabel(/browser pin/i).fill("1234");
  await press(/^unlock/i)(page);
};

// Account groups may start open or closed.
const expandAccounts = async (page) => {
  const all = main(page).getByRole("button", { name: /expand all/i });
  if (await all.count()) await all.first().click();
};

const shots = [];
// mobile: also photograph at 390x844. open: the last step leaves a dialog, so photograph the window only.
function add(name, url, steps = [], { mobile = false, open = false, mobileOnly = false } = {}) {
  if (!mobileOnly) shots.push({ name, url, steps, open, size: "desktop" });
  if (mobile || mobileOnly) shots.push({ name, url, steps, open, size: "mobile" });
}
const phone = { mobile: true };
const sheet = { open: true };
const phoneSheet = { mobile: true, open: true };

// Public cover, games, download.
add("public-cover", "/?as=public", [], phone);
add("public-cover-account", "/?as=public", [tab(/^account$/i)], phone);
for (let index = 0; index < 8; index++)
  add(`public-game-${index + 1}`, "/?as=public", [async (page) => {
    const games = page.locator(".grove-games button[aria-pressed]");
    await games.first().waitFor();
    if (index >= (await games.count())) return "skip";
    await games.nth(index).click();
  }]);
add("download", "/get?as=download", [], phone);
add("download-invite", "/get/?as=download&invite=48201937", [async (page) => {
  if (!(await page.getByRole("dialog").count())) await press(/invite/i)(page);
}], sheet);

// Sign-in, account setup, private entry.
add("signin", "/?as=signin", [], phone);
add("signin-organization", "/admin?as=org-signin", [], phone);
add("signup", "/?as=create", [], phone);
add("setup-1-profile", "/?as=setup", [], phone);
add("setup-1-profile-birthday", "/?as=setup", [press(/date of birth/i)], phoneSheet);
add("setup-1-profile-safe-contact", "/?as=setup&kind=contact", [], phone);
add("setup-2-private-entry", "/?as=setup&step2=1", [], phone);
add("setup-3-personal-link", "/?as=link", [], phone);
add("pin", "/?as=pin", [], phone);
add("pin-keypad", "/?as=pin", [async (page) => page.getByText(/on-screen keypad/i).click()], phone);
add("pin-wrong", "/?as=pin", [fillPin], phone);

// Personal account and safe contact.
const userPages = ["Home", "SafetyPlan", "Notes", "Documents", "Messages", "Contacts", "Location", "StaffHelp", "Hotlines", "Profile", "Activity", "Walkthrough", "Settings"];
for (const name of userPages) add(`user-${name}`, `/?as=user&page=${name}`, [], phone);
for (const name of userPages.filter((item) => !["Contacts", "StaffHelp", "Hotlines"].includes(item)))
  add(`contact-${name}`, `/?as=contact&page=${name}`);
add("user-menu", "/?as=user&page=Home", [press(/^navigation$/i)], { mobileOnly: true, open: true });
add("user-emergency", "/?as=user&page=Home", [press(/^emergency$/i)], phoneSheet);
add("user-idle-warning", "/?as=user&page=Home&idle=1", [], phoneSheet);
add("user-walkthrough-step", "/?as=user&page=Walkthrough", [testId("walkthrough-start-tour")], phoneSheet);
add("user-SafetyPlan-backup", "/?as=user&page=SafetyPlan", [tab(/backup/i)], phone);
add("user-Notes-new", "/?as=user&page=Notes", [press(/^(new note|new entry|add (a )?note)$/i, main)], phoneSheet);
add("user-Notes-new-incident", "/?as=user&page=Notes", [async (page) => {
  const direct = main(page).getByRole("button", { name: /^(new|add) (an )?incident$/i });
  if (await direct.count()) await direct.first().click();
  else {
    await press(/^new entry$/i, main)(page);
    await tab(/incident/i)(page);
  }
}], phoneSheet);
add("user-Notes-edit", "/?as=user&page=Notes", [press(/things to pack/i, main)], phoneSheet);
add("user-Notes-history", "/?as=user&page=Notes", [press(/history/i, main)], phoneSheet);
add("user-Notes-trash", "/?as=user&page=Notes", [press(/^trash/i)], phone);
add("user-Documents-preview", "/?as=user&page=Documents", [press(/front door/i, main)], phoneSheet);
add("user-Messages-chat", "/?as=user&page=Messages", [press(/sam_okafor/i, main)], phone);
add("user-Messages-invite", "/?as=user&page=Messages", [press(/^(add|invite)( a friend| someone)?$/i, main)], phoneSheet);
add("user-Messages-tickets", "/?as=user&page=Messages", [tab(/ticket/i)], phone);
add("user-Messages-ticket-chat", "/?as=user&page=Messages", [tab(/ticket/i), press(/501/, main)], phone);
add("user-Messages-staff-clocked-out", "/?as=user&page=Messages&handover=1", [], phoneSheet);
add("user-Contacts-add", "/?as=user&page=Contacts", [press(/add( a)? (contact|person)/i)], phoneSheet);
add("user-Contacts-edit", "/?as=user&page=Contacts", [press(/^edit/i, main)], phoneSheet);
add("user-Profile-birthday", "/?as=user&page=Profile", [press(/date of birth|april/i, main)], phoneSheet);
add("user-Activity-triggers", "/?as=user&page=Activity", [press(/trigger/i, main)], phone);
add("user-Settings-replace-link", "/?as=user&page=Settings", [press(/replacement link|replace.*link|new link/i)], phoneSheet);
add("contact-Messages-chat", "/?as=contact&page=Messages", [press(/maya_rivers/i, main)]);

// Staff.
add("staff-home", "/admin?as=staff");
add("staff-home-start-shift", "/admin?as=staff&shift=off");
add("staff-home-clock-out", "/admin?as=staff&shift=soon", [press(/clock out/i, main)], sheet);
add("staff-plans", "/admin?as=staff", [workspace(/consultations/i)]);
add("staff-plans-open", "/admin?as=staff", [workspace(/consultations/i), press(/maya rivers|500/i, main)]);
add("staff-messages", "/admin?as=staff", [workspace(/support chats/i)]);
add("staff-messages-ticket", "/admin?as=staff", [workspace(/support chats/i), press(/501/, main)]);
add("staff-map", "/admin?as=staff", [workspace(/live map/i)]);
add("staff-settings", "/admin?as=staff", [workspace(/settings/i)]);

// Administrator. The new-emergency popup is photographed once and dismissed everywhere else.
const calm = async (page) => {
  const alert = page.getByRole("dialog", { name: /emergency response alert/i });
  if (await alert.waitFor({ timeout: 3000 }).then(() => true, () => false))
    await alert.getByRole("button", { name: /^dismiss$/i }).click();
};
const admin = (name, steps = [], options) => add(name, "/admin?as=admin", [calm, ...steps], options);
add("admin-emergency-alert", "/admin?as=admin", [], sheet);
admin("admin-home");
admin("admin-emergencies", [workspace(/^emergencies/i)]);
admin("admin-emergencies-resolved", [workspace(/^emergencies/i), tab(/resolved/i)]);
admin("admin-accounts", [workspace(/^accounts/i)]);
admin("admin-accounts-toggled", [workspace(/^accounts/i), press(/^(expand|collapse) all$/i, main)]);
admin("admin-accounts-create", [workspace(/^accounts/i), press(/^(create|add|new)( an)?( managed)? account/i, main)], sheet);
admin("admin-accounts-delete", [workspace(/^accounts/i), expandAccounts, async (page) => {
  await main(page).getByRole("button", { name: /delete|remove/i }).and(page.locator(":enabled")).first().click();
}], sheet);
admin("admin-staff", [workspace(/staff management/i)]);
admin("admin-plans", [workspace(/consultations/i)]);
admin("admin-plans-open", [workspace(/consultations/i), press(/maya rivers|500/i, main)]);
admin("admin-messages", [workspace(/chats/i)]);
admin("admin-messages-ticket", [workspace(/chats/i), press(/498/, main)]);
admin("admin-map", [workspace(/live map/i)]);
admin("admin-settings", [workspace(/settings/i)]);

// ---------------------------------------------------------------- capture

const sizes = { desktop: { width: 1440, height: 900 }, mobile: { width: 390, height: 844 } };
const failures = [];
const consoleErrors = new Map();
const blocked = new Set();
const skipped = Symbol("skipped");
let taken = 0;

async function capture(browser, shot) {
  const label = `${shot.name}--${shot.size}`;
  const context = await browser.newContext({
    viewport: sizes[shot.size], colorScheme, reducedMotion: "reduce", serviceWorkers: "block",
    hasTouch: shot.size === "mobile", geolocation: { latitude: 53.5461, longitude: -113.4938 }, permissions: ["geolocation"],
  });
  try {
    await context.addInitScript(() => {
      for (const uid of ["u-maya", "u-sam"]) localStorage.setItem(`olive-walkthrough-seen:${uid}`, "1");
    });
    await context.route("**/*", (route) => {
      const url = new URL(route.request().url());
      if (url.protocol === "data:" || url.protocol === "blob:") return route.continue();
      if (skins.length && /^https:\/\/fonts\.(googleapis|gstatic)\.com$/.test(url.origin)) return route.continue();
      if (url.origin !== origin) {
        blocked.add(url.origin);
        return route.abort();
      }
      if (url.pathname.startsWith("/api/")) return route.fulfill({ json: { results: [] } });
      return route.continue();
    });
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    const note = (text) => {
      const key = text.replace(/\s+/g, " ").slice(0, 300);
      consoleErrors.set(key, [...(consoleErrors.get(key) ?? []), label]);
    };
    page.on("console", (message) => { if (message.type() === "error") note(message.text()); });
    page.on("pageerror", (error) => note(`Uncaught: ${error.message}`));
    await page.goto(origin + shot.url, { waitUntil: "load", timeout: 90000 });
    await page.locator("#main").first().waitFor({ state: "attached", timeout: 60000 });
    const settle = async () => {
      await page.waitForLoadState("networkidle", { timeout: 8000 }).catch(() => {});
      await page.waitForFunction(() => !document.querySelector(".app-loading")
        && ![...document.querySelectorAll('[role="status"]')].some((node) => /^(Opening|Loading)\b/.test(node.textContent.trim())),
      null, { timeout: 8000 }).catch(() => {});
      await page.waitForTimeout(350);
    };
    await settle();
    for (const step of shot.steps) {
      if ((await step(page)) === "skip") return skipped;
      await settle();
    }
    if (await page.getByRole("heading", { name: "A little pause." }).count()) throw new Error("The page showed its error screen.");
    if (shot.open && !/menu|walkthrough/.test(shot.name)) await dialog(page).waitFor();
    for (const { name, css } of skins) {
      const tag = await page.addStyleTag({ content: css });
      await page.waitForLoadState("networkidle").catch(() => {});
      await page.evaluate(() => document.fonts.ready);
      await page.waitForTimeout(300);
      await page.screenshot({ path: path.join(output, `${name}--${label}.png`), animations: "disabled", caret: "hide" });
      await tag.evaluate((node) => node.remove());
      taken++;
    }
    if (skins.length) return;
    await page.screenshot({ path: path.join(output, `${label}.png`), fullPage: !shot.open, animations: "disabled", caret: "hide" });
    taken++;
  } finally {
    await context.close();
  }
}

let browser;
try {
  await fs.mkdir(output, { recursive: true });
  await server.listen();
  browser = await chromium.launch({ channel: "chrome", headless: true });
  const queue = shots.filter((shot) => !only || only.test(`${shot.name}--${shot.size}`));
  console.log(`Photographing ${queue.length} screens into ${output}`);
  // One quiet visit per shell lets Vite prepare its packages before the real run.
  for (const url of ["/?as=user&page=Messages", "/admin?as=admin", "/?as=public"]) {
    const page = await browser.newPage();
    await page.route("**/*", (route) => (route.request().url().startsWith(origin) ? route.continue() : route.abort()));
    await page.goto(origin + url, { timeout: 90000 }).catch(() => {});
    await page.waitForLoadState("networkidle", { timeout: 60000 }).catch(() => {});
    await page.close();
  }
  await Promise.all(Array.from({ length: PARALLEL }, async () => {
    for (let shot = queue.shift(); shot; shot = queue.shift()) {
      try {
        await capture(browser, shot);
      } catch (error) {
        const reason = String(error.message ?? error).split("\n").slice(0, 3).join(" | ");
        failures.push(`${shot.name}--${shot.size}: ${reason}`);
        console.log(`FAILED ${shot.name}--${shot.size}: ${reason}`);
      }
    }
  }));
} finally {
  await browser?.close();
  await server.close();
  await fs.rm(scratch, { recursive: true, force: true });
}

console.log(`\n${taken} pictures saved, ${failures.length} failed.`);
if (blocked.size) console.log(`Blocked outside requests (never sent): ${[...blocked].join(", ")}`);
if (consoleErrors.size) {
  console.log(`\nConsole errors (${consoleErrors.size} different):`);
  for (const [text, where] of consoleErrors)
    console.log(`- ${text}\n  in ${where.length}: ${where.slice(0, 4).join(", ")}${where.length > 4 ? ", ..." : ""}`);
}
if (failures.length) process.exitCode = 1;
