import { test, expect, type Page } from "./coverageFixture";
import AxeBuilder from "@axe-core/playwright";
import { onboard, settled, unlock } from "./accountFlow";

async function openPopulatedPanel(page: Page, role: string, panel: string) {
  await page.route("**/__test_safety_plan?*", async route => {
    const response = await route.fetch({url:new URL("/",route.request().url()).href});
    await route.fulfill({response,body:(await response.text()).replace("/src/main.tsx","/tests/safetyPlanFixture.tsx")});
  });
  await page.route(/\/src\/services\/(AccountService|SafetyPlanService|MessagingService|MediaService|SharedPrivateEntryService|OrganizationSupportService)\.ts(?:\?|$)/, route =>
    route.fulfill({status:307,headers:{location:"/tests/safetyPlanBindings.ts"}}));
  await page.route(/\/src\/session\/SessionProvider\.tsx(?:\?|$)/, route => route.fulfill({status:307,headers:{location:"/tests/safetyPlanBindings.ts"}}));
  await page.route(/\/src\/users\/admin\/AdminAccountApi\.ts(?:\?|$)/, route => route.fulfill({status:307,headers:{location:"/tests/adminAccountsBackend.ts"}}));
  await page.route(/\/src\/services\/FriendInviteService\.ts(?:\?|$)/, route => route.fulfill({status:307,headers:{location:"/tests/socialBackend.ts"}}));
  await page.goto("/__test_safety_plan?"+new URLSearchParams({role,panel}));
}

for (const mode of ["LIGHT", "DARK"] as const) {
  test(`${mode} real public and private pages have no text contrast violations`, async ({page}, info) => {
    test.setTimeout(180000);
    await page.addInitScript(value => localStorage.setItem("olive-appearance", value), mode);
    const failures: unknown[] = [];
    const audit = async (name: string) => {
      // Text that is still fading in has no real colour yet.
      await settled(page);
      const result = await new AxeBuilder({page}).withRules(["color-contrast"]).analyze();
      for (const violation of result.violations) for (const node of violation.nodes) failures.push({page:name, target:node.target, summary:node.failureSummary});
    };
    for (const width of [390, 1280]) {
      await page.setViewportSize({width,height:844});
      for (const path of ["/", "/account", "/account/create", "/account/sign-in", "/admin", "/get", "/cover/daily-digest", "/cover/fitness"]) {
        await page.goto(path);
        await expect(page.locator("h1,h2").first()).toBeVisible();
        await audit(`${path}/${width}px`);
      }
    }
    const link = await onboard(page, "123456", `contrast_${mode.toLowerCase()}`);
    await unlock(page, link);
    const skip = page.getByTestId("walkthrough-tour-skip");
    if (await skip.isVisible()) await skip.click();
    const navigation = page.getByRole("navigation", {name:"Safe Space navigation"});
    await navigation.getByRole("button", {name:"Settings", exact:true}).click();
    await page.getByLabel("Idle lock delay").fill("7");
    for (const section of ["Home", "Notes & incidents", "Friends & messages", "Safety plan", "Trusted contacts", "Documents", "Location", "Staff help", "Hotlines", "My profile", "Settings", "Account activity", "Walkthrough"]) {
      await navigation.getByRole("button", {name:section, exact:true}).click();
      await page.waitForTimeout(200);
      await audit(section);
      const action = page.locator('.button:not(:disabled), .btn:not(:disabled)').first();
      if (await action.isVisible()) { await action.hover(); await audit(`${section}/hover`); }
      const input = page.locator('input:not(:disabled):not([type="hidden"])').first();
      if (await input.isVisible()) { await input.focus(); await audit(`${section}/focus`); }
      if (section === "Settings") {
        const replace = page.getByRole("button", {name:"Create a replacement link", exact:true});
        if (await replace.isVisible()) {
          await replace.click();
          await audit("Settings/replacement-dialog");
          await page.getByRole("button", {name:"Keep current link",exact:true}).click();
        }
      }
    }
    for (const [role, panel] of [["owner","safety"],["owner","notes"],["owner","messages"],["owner","documents"],["owner","location"],["admin","admin"],["staff","staff-office"],["staff","staff"],["staff","inbox"]]) {
      await openPopulatedPanel(page,role,panel);
      await page.locator("#root > *").first().waitFor();
      await audit(`${role}/${panel}`);
      if (panel === "messages") {
        await page.getByRole("button", {name:"Add",exact:true}).click();
        const invite = page.getByRole("dialog", {name:"Add someone"});
        await expect(invite).toBeVisible();
        await expect(invite.getByText("ExampleCode1", {exact:true})).toBeVisible();
        await audit(`${role}/messages/invite-dialog`);
        await invite.getByRole("button", {name:"Show QR code",exact:true}).click();
        await expect(invite.getByRole("img", {name:"QR code for your invite link"})).toBeVisible();
        await invite.getByLabel("Have an invite code? (optional)", {exact:true}).fill("ExpiredCode");
        await invite.getByRole("button", {name:"Add connection",exact:true}).click();
        await expect(invite.getByRole("alert")).toBeVisible();
        await audit(`${role}/messages/error`);
        await invite.getByRole("button", {name:"Close dialog",exact:true}).click();
        await expect(invite).toHaveCount(0);
        await page.getByRole("button", {name:"Messages options",exact:true}).click();
        await expect(page.getByRole("button", {name:/^Archived chats \(\d+\)$/})).toBeVisible();
        await audit(`${role}/messages/options`);
      }
      if (panel === "admin") {
        await page.getByRole("navigation", {name:"Administrator workspace"}).getByRole("button", {name:"Accounts",exact:true}).click();
        await audit("admin/accounts");
        await page.getByRole("button", {name:"Create account",exact:true}).click();
        await expect(page.getByRole("dialog", {name:"Create a managed account"})).toBeVisible();
        await audit("admin/create-account-dialog");
      }
    }
    await info.attach("contrast-findings", {body:JSON.stringify(failures,null,2),contentType:"application/json"});
    expect(failures).toEqual([]);
  });
}
