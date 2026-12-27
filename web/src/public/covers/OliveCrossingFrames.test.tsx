// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks } from "../../test-utils/domTestHarness";
import OliveCrossing from "./OliveCrossing";
import { advanceCrossing, moveCrossing } from "./olive-crossing";

vi.mock("../../services/CoverStateStore", () => ({
  readCover: vi.fn(async (_key, fallback) => fallback),
  writeCover: vi.fn(async () => {}),
}));

vi.mock("./olive-crossing", async (importOriginal) => {
  const engine = await importOriginal<typeof import("./olive-crossing")>();
  return {
    ...engine,
    advanceCrossing: vi.fn(engine.advanceCrossing),
    moveCrossing: vi.fn(engine.moveCrossing),
  };
});

describe("Olive Crossing animation and game-over feedback", () => {
  const frames = new Map<number, FrameRequestCallback>();
  let frameSequence = 0;

  function frame(time: number) {
    const callbacks = [...frames.values()];
    frames.clear();
    callbacks.forEach((callback) => callback(time));
  }

  function start() {
    render(<OliveCrossing />);
    fireEvent.click(screen.getByRole("button", { name: "Start Olive Crossing" }));
    act(() => frame(100));
  }

  beforeEach(() => {
    installDomMocks();
    vi.stubGlobal("requestAnimationFrame", (callback: FrameRequestCallback) => {
      const id = ++frameSequence;
      frames.set(id, callback);
      return id;
    });
    vi.stubGlobal("cancelAnimationFrame", (id: number) => frames.delete(id));
  });

  afterEach(() => {
    cleanup();
    frames.clear();
    vi.resetAllMocks();
    vi.unstubAllGlobals();
  });

  // Runs `count` frames of 50 ms after the given time.
  const run = (from: number, count: number) => act(() => {
    for (let index = 1; index <= count; index++) frame(from + index * 50);
  });

  it.each([
    { name: "water", reason: "water", column: 5, headline: "Splash! Watch the current", detail: /lily pads and drifting logs/ },
    { name: "a log at the edge", reason: "water", column: 11.6, headline: "Splash! Watch the current", detail: /lily pads and drifting logs/ },
    { name: "train", reason: "train", column: 5, headline: "Mind the express train", detail: /rails rumble/ },
    { name: "traffic", reason: "traffic", column: 5, headline: "Mind the crossing", detail: /hop right back in/ },
  ] as const)("shows how $name ended the run before the card, then stops scheduling frames", ({ reason, column, headline, detail }) => {
    vi.mocked(advanceCrossing)
      .mockImplementationOnce((world) => world)
      .mockImplementationOnce((world) => ({ ...world, playerColumn: column, over: true, deathReason: reason }))
      .mockImplementation((world) => world);
    start();
    run(100, 1);
    for (let index = 0; index < 15; index++) {
      expect(screen.queryByText(headline)).toBeNull();
      run(150 + index * 50, 1);
    }
    // Nothing moves the olive while it shows the end.
    const calls = vi.mocked(moveCrossing).mock.calls.length;
    fireEvent.click(screen.getByRole("button", { name: "Move up" }));
    swipe([[200, 300], [200, 240]]);
    expect(vi.mocked(moveCrossing).mock.calls.length).toBe(calls);
    expect(screen.queryByText(headline)).toBeNull();

    run(900, 8);
    expect(screen.getByText(headline)).toBeTruthy();
    expect(screen.getByText(detail)).toBeTruthy();
    expect(frames.size).toBe(0);
  });

  it("shows the card soon after the end for people who asked for less motion", () => {
    vi.stubGlobal("matchMedia", (query: string) => ({ matches: query.includes("reduce"), addEventListener() {}, removeEventListener() {} }));
    vi.mocked(advanceCrossing).mockImplementationOnce((world) => world)
      .mockImplementationOnce((world) => ({ ...world, over: true, deathReason: "traffic" }))
      .mockImplementation((world) => world);
    start();
    run(100, 2);
    expect(screen.queryByText("Mind the crossing")).toBeNull();
    run(200, 7);
    expect(screen.getByText("Mind the crossing")).toBeTruthy();
  });

  it("ends a run after lingering and lets the player restart", () => {
    vi.mocked(advanceCrossing).mockImplementation((world) => world);
    vi.mocked(moveCrossing).mockImplementationOnce((world) => ({
      ...world, playerRow: world.playerRow - 1, score: 1,
    }));
    start();
    fireEvent.click(screen.getByRole("button", { name: "Move up" }));
    act(() => {
      for (let index = 1; index <= 235; index++) frame(100 + index * 50);
    });
    // The hawk is on its way with the olive. The card waits for it.
    expect(document.querySelector(".crossing-hawk")).toBeTruthy();
    expect(screen.queryByText("Swooped by the orchard hawk")).toBeNull();
    act(() => {
      for (let index = 236; index <= 242; index++) frame(100 + index * 50);
    });
    expect(screen.getByText("Swooped by the orchard hawk")).toBeTruthy();
    expect(screen.getByText(/lingering draws the orchard hawk/)).toBeTruthy();
    expect(frames.size).toBe(0);

    fireEvent.click(screen.getByRole("button", { name: "Play Olive Crossing again" }));
    expect(screen.queryByText("Swooped by the orchard hawk")).toBeNull();
    expect(frames.size).toBeGreaterThan(0);
  });

  // Sends one pointer over the board: down at the first point, then through the others, then up.
  function swipe(points: [number, number][], stepMs = 16) {
    const board = screen.getByRole("group", { name: /Olive Crossing board/ });
    const at = (index: number) => ({ clientX: points[index][0], clientY: points[index][1], pointerId: 1, button: 0 });
    const send = (type: string, index: number) => {
      const event = new PointerEvent(type, { bubbles: true, cancelable: true, ...at(index) });
      Object.defineProperty(event, "timeStamp", { value: 1000 + index * stepMs });
      fireEvent(board, event);
    };
    send("pointerdown", 0);
    for (let index = 1; index < points.length; index++) send("pointermove", index);
    send("pointerup", points.length - 1);
  }
  const directions = () => vi.mocked(moveCrossing).mock.calls.map((call) => call[1]);

  it("hops forward for a tap anywhere on the board, never sideways or back", () => {
    vi.mocked(moveCrossing).mockImplementation((world) => world);
    vi.mocked(advanceCrossing).mockImplementation((world) => world);
    start();
    for (const [index, spot] of ([[5, 300], [390, 300], [200, 590]] as [number, number][]).entries()) {
      swipe([spot, [spot[0] + 3, spot[1] - 2]]);
      act(() => { for (let step = 1; step < 6; step++) frame(100 + index * 300 + step * 50); });
    }
    expect(directions()).toEqual(["up", "up", "up"]);
  });

  it("keeps a second swipe made while the olive is in the air", () => {
    vi.mocked(moveCrossing).mockImplementation((world) => ({ ...world }));
    vi.mocked(advanceCrossing).mockImplementation((world) => world);
    start();
    swipe([[200, 300], [230, 300]]);
    swipe([[200, 300], [200, 340]]);
    expect(directions()).toEqual(["right"]);
    act(() => { for (let step = 1; step < 5; step++) frame(100 + step * 50); });
    expect(directions()).toEqual(["right", "down"]);
  });
});
