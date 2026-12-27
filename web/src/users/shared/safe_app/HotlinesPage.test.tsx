// @vitest-environment happy-dom
import { cleanup, fireEvent, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

import HotlinesPage from "./HotlinesPage";

beforeEach(() => {
  installDomMocks();
});

afterEach(() => {
  cleanup();
});

it("keeps texts, controls, kind icons, Call button and 24/7 vs regular hours styling hooks", () => {
  renderWithSession(<HotlinesPage />);

  expect(screen.getByRole("heading", { name: "Support hotlines and shelters" })).toBeTruthy();
  expect(screen.getByRole("link", { name: /Emergency services \(911\)/ })).toBeTruthy();
  expect(screen.getByRole("link", { name: /211 Canada/ })).toBeTruthy();

  // Filter to a known 24/7 hotline and a known non-24/7 hotline in Edmonton.
  const search = screen.getByLabelText("Search resources");
  fireEvent.change(search, { target: { value: "True North" } });
  const alwaysOpenTile = screen.getByRole("heading", { name: "True North" }).closest("article")!;
  expect(alwaysOpenTile.querySelector(".hotline-kind-icon")).not.toBeNull();
  expect(alwaysOpenTile.querySelector(".hotline-time.is-24-7")?.textContent).toContain("Hours: 24/7");
  expect(alwaysOpenTile.querySelector(".button.hotline-call")).not.toBeNull();
  expect(within(alwaysOpenTile).getByText("Hotline")).toBeTruthy();

  fireEvent.change(search, { target: { value: "Wings of Providence" } });
  const regularHoursTile = screen.getByRole("heading", { name: "Wings of Providence" }).closest("article")!;
  expect(regularHoursTile.querySelector(".hotline-kind-icon")).not.toBeNull();
  const hoursChip = regularHoursTile.querySelector(".hotline-time");
  expect(hoursChip?.textContent).toContain("Hours:");
  expect(hoursChip?.classList.contains("is-24-7")).toBe(false);
  expect(within(regularHoursTile).getByText("Shelter")).toBeTruthy();

  fireEvent.click(screen.getByRole("button", { name: /Clear filters/ }));
  expect((search as HTMLInputElement).value).toBe("");
});
