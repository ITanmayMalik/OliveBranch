// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const storage = vi.hoisted(() => new Map<string, unknown>());
vi.mock("../../services/CoverStateStore", () => ({
  readCover: async (key: string, fallback: unknown) => (storage.has(key) ? storage.get(key) : fallback),
  writeCover: async (key: string, value: unknown) => { storage.set(key, value); },
}));

import OliveMines from "./OliveMines";
import { newMines, type MinesPlay } from "./olive-mines";

type Kept = { solved: number; level: string; best: Record<string, number>; plays: Record<string, MinesPlay> };
const kept = () => storage.get("puzzle-mines") as Kept;
/** An easy board in play, with beetles only on these squares. */
const playing = (...at: number[]): MinesPlay => ({ ...newMines("easy"), status: "on", mines: Array.from({ length: 81 }, (_, i) => at.includes(i)), ms: 61_000 });
const save = (play: MinesPlay) => storage.set("puzzle-mines", { solved: 2, level: "easy", best: { easy: 90_000 }, plays: { easy: play } });

async function show() {
  const { container } = render(<OliveMines />);
  await waitFor(() => expect(container.querySelector(".mine")).toBeTruthy());
  return {
    container,
    square: (i: number) => container.querySelector<HTMLElement>(`[data-i="${i}"]`)!,
    looks: (kind: string) => container.querySelectorAll(`[data-show="${kind}"]`).length,
    score: () => [...container.querySelectorAll(".game-score strong")].map((item) => item.textContent),
  };
}
const touch = { pointerType: "touch", isPrimary: true, clientX: 50, clientY: 50 };

beforeEach(() => storage.clear());
afterEach(() => { cleanup(); vi.useRealTimers(); });

describe("Minesweeper screen", () => {
  it("opens an area on the first click, saves it and brings it back", async () => {
    const first = await show();
    expect(first.looks("covered")).toBe(81);
    expect(first.score()).toEqual(["10", "0:00", "—"]);
    fireEvent.click(first.square(40));
    const open = first.looks("open");
    expect(open).toBeGreaterThanOrEqual(9);
    expect(first.square(40).getAttribute("aria-label")).toBe("Row 5, column 5, empty");
    cleanup();
    const again = await show();
    expect(again.looks("open")).toBe(open);
  });

  it("flags with a right click, and a flagged square stays closed", async () => {
    save(playing(0, 80));
    const { square, looks, score } = await show();
    fireEvent.contextMenu(square(0));
    expect(square(0).dataset.show).toBe("flag");
    expect(score()[0]).toBe("9");
    fireEvent.click(square(0));
    expect(looks("open")).toBe(0);
    expect(screen.getByRole("status").textContent).toMatch(/lift the flag/i);
    fireEvent.contextMenu(square(0));
    expect(square(0).dataset.show).toBe("covered");
  });

  it("flags by press and hold without ever opening, and a sliding finger does nothing", async () => {
    save(playing(0, 80));
    const { square, looks } = await show();
    vi.useFakeTimers();
    fireEvent.pointerDown(square(0), touch);
    expect(square(0).hasAttribute("data-hold")).toBe(true);
    act(() => { vi.advanceTimersByTime(400); });
    expect(square(0).dataset.show).toBe("flag");
    expect(square(0).hasAttribute("data-hold")).toBe(false);
    fireEvent.pointerUp(square(0), touch);
    fireEvent.contextMenu(square(0));
    fireEvent.click(square(0));
    expect(square(0).dataset.show).toBe("flag");
    expect(looks("open")).toBe(0);

    fireEvent.pointerDown(square(12), touch);
    fireEvent.pointerMove(square(12), { ...touch, clientX: 70 });
    act(() => { vi.advanceTimersByTime(400); });
    fireEvent.pointerUp(square(12), touch);
    fireEvent.click(square(12));
    expect(square(12).dataset.show).toBe("covered");

    // Two fingers are for zooming.
    fireEvent.pointerDown(square(12), touch);
    fireEvent.pointerDown(square(13), { ...touch, isPrimary: false });
    act(() => { vi.advanceTimersByTime(400); });
    fireEvent.click(square(12));
    expect(square(12).dataset.show).toBe("covered");

    // The next quick tap works again.
    fireEvent.pointerDown(square(10), touch);
    fireEvent.pointerUp(square(10), touch);
    fireEvent.click(square(10));
    expect(square(10).dataset.show).toBe("open");
  });

  it("opens the neighbours of a number only when its flags are set, then celebrates", async () => {
    save(playing(0, 80));
    const { square, looks, score, container } = await show();
    fireEvent.click(square(10));
    fireEvent.click(square(10));
    expect(looks("open")).toBe(1);
    expect(screen.getByRole("status").textContent).toBe("This 1 needs 1 flag around it first.");
    fireEvent.contextMenu(square(0));
    fireEvent.click(square(10));
    expect(looks("bloom")).toBe(2);
    expect(score()[0]).toBe("8");
    expect(kept()).toMatchObject({ solved: 3 });
    expect(kept().best.easy).toBeLessThan(90_000);
    // A tap during the ending skips to the card.
    fireEvent.click(square(40));
    expect(container.querySelector(".puzzle-result")?.getAttribute("data-won")).toBe("true");
    expect(screen.getByRole("img", { name: "2 of 3 stars" })).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Play again" }));
    expect(looks("covered")).toBe(81);
    expect(container.querySelector(".puzzle-result")).toBeNull();
  });

  it("shows every beetle and a calm card after a loss, and starts fresh next time", async () => {
    save(playing(0, 1, 80));
    const { square, looks, container } = await show();
    fireEvent.contextMenu(square(1));
    fireEvent.contextMenu(square(30));
    vi.useFakeTimers();
    fireEvent.click(square(0));
    expect([looks("hit"), looks("beetle"), looks("flag"), looks("wrong")]).toEqual([1, 1, 1, 1]);
    expect(container.querySelector(".puzzle-result")).toBeNull();
    act(() => { vi.advanceTimersByTime(3000); });
    expect(container.querySelector(".puzzle-result")?.textContent).toContain("Not this time");
    expect(kept().solved).toBe(2);
    vi.useRealTimers();
    cleanup();
    expect((await show()).looks("covered")).toBe(81);
  });

  it("plays with arrows, Enter and F", async () => {
    save(playing(0, 80));
    const { square } = await show();
    fireEvent.keyDown(document.body, { key: "ArrowLeft" });
    expect(document.activeElement).toBe(square(39));
    fireEvent.keyDown(square(39), { key: "Home" });
    fireEvent.keyDown(square(36), { key: "ArrowUp" });
    expect(document.activeElement).toBe(square(27));
    expect(square(27).tabIndex).toBe(0);
    fireEvent.keyDown(square(27), { key: "f" });
    expect(square(27).dataset.show).toBe("flag");
    fireEvent.keyDown(square(27), { key: "f" });
    (document.activeElement as HTMLElement).blur();
    fireEvent.keyDown(document.body, { key: "Enter" });
    expect(square(27).dataset.show).toBe("open");
  });

  it("offers a flag switch to keyboards and screen readers", async () => {
    save(playing(0, 80));
    const { square } = await show();
    const flags = screen.getByRole("button", { name: "Flag squares" });
    fireEvent.click(flags);
    expect(flags.getAttribute("aria-pressed")).toBe("true");
    fireEvent.click(square(5));
    expect(square(5).dataset.show).toBe("flag");
  });

  it("keeps an unfinished board while another level is played, and explains itself", async () => {
    save(playing(0, 80));
    const { container, square, looks } = await show();
    fireEvent.click(square(10));
    const pick = (name: string) => {
      const item = [...container.querySelectorAll<HTMLElement>("[role=menuitemradio]")].find((entry) => entry.textContent === name)!;
      item.parentElement!.hidePopover ??= () => {};
      fireEvent.click(item);
    };
    pick("Hard");
    expect(container.querySelectorAll(".mine")).toHaveLength(480);
    pick("Easy");
    expect(looks("open")).toBe(1);
    fireEvent.click(screen.getByRole("button", { name: "How to play" }));
    const help = screen.getByRole("dialog", { name: "How to play Minesweeper" });
    expect(help.textContent).toMatch(/press and hold/i);
    fireEvent.keyDown(help, { key: "Escape" });
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(container.textContent).not.toMatch(/safe|private|abuse|emergency/i);
  });
});
