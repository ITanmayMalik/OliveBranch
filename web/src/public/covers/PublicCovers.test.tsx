// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks } from "../../test-utils/domTestHarness";

const coverStorage = new Map<string, unknown>();

vi.mock("../../services/CoverStateStore", () => ({
  readCover: vi.fn(async (id: string, fallback: unknown) =>
    coverStorage.has(id) ? coverStorage.get(id) : fallback,
  ),
  writeCover: vi.fn(async (id: string, value: unknown) => {
    coverStorage.set(id, value);
  }),
}));

import { computePlayerPose, crossingCamera } from "./OliveCrossingBoard";
import OliveCrossing from "./OliveCrossing";
import OliveFlight from "./OliveFlight";
import Game from "./OliveGamesCover";
import { GROVE_GAMES, GROVE_GAME_IDS } from "./grove-games";
import { GameOverlay } from "./GameOverlay";
import PublicCoverPage from "../PublicCoverPage";
import DownloadPage from "../AppDownloadInstructions";
import { DownloadInvite } from "../DownloadInvite";
import { OLIVE_CHARACTERS, VoxelOlive, getOliveCharacter } from "./olive-crossing-characters";

describe("Public cover games, overlays, and download pages", () => {
  beforeEach(() => {
    installDomMocks();
    coverStorage.clear();
    vi.clearAllMocks();
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    window.history.replaceState({}, "", "/");
  });

  it("renders OliveGamesCover, toggles audio, flips cards, and switches through all subgames", async () => {
    const { container } = render(<Game />);
    expect(container.querySelector(".play-bar h1")?.textContent).toBe("Nature Pairs");

    // Flip two cards to trigger turn + timer, toggle audio mute, change board size.
    const card1 = screen.getByLabelText("Turn card 1");
    const card2 = screen.getByLabelText("Turn card 2");
    fireEvent.click(card1);
    fireEvent.click(card2);

    fireEvent.click(screen.getByLabelText(/game sounds/i));
    fireEvent.click(screen.getByLabelText(/game sounds/i));

    fireEvent.click(screen.getByRole("button", { name: "6 by 6" }));
    fireEvent.click(screen.getByText("New round"));

    // Hover/switch to lazy-loaded games.
    for (const { label } of Object.values(GROVE_GAMES).slice(1)) {
      const btn = screen.getByRole("button", { name: label });
      fireEvent.mouseEnter(btn);
      fireEvent.click(btn);
      await waitFor(() => expect(container.querySelector(".play-bar h1")?.textContent).toBe(label));
    }
  });

  it("shows one distinct picture per game and marks only the chosen one", () => {
    const { container } = render(<Game />);
    const picker = screen.getByRole("group", { name: "Choose a game" });
    const buttons = Array.from(picker.querySelectorAll("button"));
    expect(buttons.map((button) => button.dataset.game)).toEqual([
      "pairs", "park", "mines", "five", "groups", "quick", "cross", "trail",
      "wheel", "loop", "sudoku", "tiles", "dots", "flight", "crossing",
    ]);
    const pictures = buttons.map((button) => button.querySelector(".grove-art")?.innerHTML);
    expect(new Set(pictures).size).toBe(GROVE_GAME_IDS.length);
    expect(buttons.filter((button) => button.getAttribute("aria-pressed") === "true"))
      .toEqual([buttons[0]]);
    expect(container.textContent).not.toMatch(/safe|private|abuse|emergency|quick exit/i);
  });

  it("does not count a key held down on the last tile as two presses", () => {
    render(<PublicCoverPage onPrivateEntry={vi.fn()} />);
    fireEvent.click(screen.getByRole("button", { name: "Account" }));
    const tile = screen.getByRole("button", { name: "P" });
    // The browser turns an Enter it is allowed to handle into a click.
    expect(fireEvent.keyDown(tile, { key: "Enter" })).toBe(true);
    expect(fireEvent.keyDown(tile, { key: "Enter", repeat: true })).toBe(false);
  });

  it("opens the hidden entry only for two quick taps and never hints at it", () => {
    vi.useFakeTimers();
    const onEntry = vi.fn();
    const { container } = render(<PublicCoverPage onPrivateEntry={onEntry} />);
    expect(screen.queryByRole("tab")).toBeNull();
    expect(container.textContent).not.toMatch(/safe|private|abuse|emergency|quick exit/i);
    // The way in lives on the last letter tile of the Account page.
    expect(screen.queryByRole("button", { name: "P" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Account" }));
    expect(container.textContent).not.toMatch(/safe|private|abuse|emergency|quick exit/i);
    const leaf = screen.getByRole("button", { name: "P" });
    fireEvent.click(leaf);
    act(() => {
      vi.advanceTimersByTime(500);
    });
    fireEvent.click(leaf);
    expect(onEntry).not.toHaveBeenCalled();
    fireEvent.click(leaf);
    expect(onEntry).toHaveBeenCalledTimes(1);
  });

  it("drives OliveCrossing characters, hop animation poses, keyboard, and D-pad controls", async () => {
    vi.useFakeTimers();
    coverStorage.set("olive-crossing-coins", 500);
    coverStorage.set("olive-crossing-character", "chef");

    const poseIdle = computePlayerPose(null, 0, true, 1.2);
    expect(poseIdle.jumpZ).toBe(0);
    const poseJump = computePlayerPose({ direction: "up", progress: 0.5, offsetX: 0, offsetY: 1 }, 1, false);
    expect(poseJump.jumpZ).toBeGreaterThan(0);
    const cam = crossingCamera(3, 1);
    expect(cam.unproject(0, 0).x).toBeGreaterThan(0);

    // Render all character variants directly.
    const { container } = render(
      <svg>
        {OLIVE_CHARACTERS.map((char) => (
          <VoxelOlive key={char.id} character={getOliveCharacter(char.id)} facing="down" />
        ))}
      </svg>,
    );
    expect(container.querySelectorAll("svg").length).toBeGreaterThan(0);

    render(<OliveCrossing />);
    await act(async () => {
      await vi.runOnlyPendingTimersAsync();
    });

    // Unlock/buy locked character, swipe gestures, hawk timeout game-over, and restart.
    fireEvent.click(screen.getAllByLabelText(/Unlock|Select/i, { selector: "button:not([disabled])" })[0]);
    const lockedBtn = screen.getAllByLabelText(/Unlock/i).at(-1);
    if (lockedBtn) fireEvent.click(lockedBtn);
    fireEvent.click(screen.getByLabelText("Start Olive Crossing"));

    const board = screen.getByRole("group", { name: /Olive Crossing board/i });
    fireEvent.keyDown(board, { key: " " }); // pause immediately while alive
    expect(screen.getByText("Paused")).toBeTruthy();
    fireEvent.keyDown(board, { key: " " }); // resume via space
    fireEvent.keyDown(board, { key: " " }); // pause again
    fireEvent.click(screen.getByRole("button", { name: "Resume Olive Crossing" }));

    fireEvent.click(screen.getByLabelText("Move up"));
    fireEvent.click(screen.getByLabelText("Move left"));
    fireEvent.click(screen.getByLabelText("Move right"));
    fireEvent.click(screen.getByLabelText("Move down"));
    fireEvent.pointerDown(board, { clientX: 50, clientY: 120 });
    fireEvent.pointerUp(board, { clientX: 50, clientY: 20 });
    if (typeof DOMMatrix !== "undefined" && typeof DOMPoint !== "undefined") {
      const svgEl = board.querySelector("svg") as unknown as { getScreenCTM?: () => DOMMatrix } | null;
      if (svgEl) {
        svgEl.getScreenCTM = () => new DOMMatrix();
        fireEvent.pointerDown(board, { clientX: 50, clientY: 50 });
        fireEvent.pointerUp(board, { clientX: 51, clientY: 51 });
        fireEvent.pointerDown(board, { clientX: 50, clientY: 50 });
        fireEvent.pointerUp(board, { clientX: 250, clientY: 51 });
        fireEvent.pointerDown(board, { clientX: 50, clientY: 50 });
        fireEvent.pointerUp(board, { clientX: 50, clientY: 250 });
      }
    }
    fireEvent.pointerDown(board, { clientX: 50, clientY: 50 });
    fireEvent.pointerCancel(board);
    fireEvent.keyDown(board, { key: "w" });
    act(() => {
      window.dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowUp" }));
    });
    // Advance past HAWK_LIMIT_SECONDS after moving forward so eagle timeout & game-over overlay trigger.
    fireEvent.click(screen.getByLabelText("Move up"));
    for (const stepMs of [60, 120, 8_500, 4_000]) {
      await act(async () => {
        vi.advanceTimersByTime(stepMs);
      });
    }
    const playAgain = screen.queryByRole("button", { name: "Play Olive Crossing again" });
    if (playAgain) fireEvent.click(playAgain);
    Object.defineProperty(document, "hidden", { configurable: true, value: true });
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    Object.defineProperty(document, "hidden", { configurable: true, value: false });
    fireEvent.click(screen.getAllByRole("button", { name: "New crossing" })[0]);
  }, 20_000);

  it("drives OliveFlight interactions cleanly", async () => {
    vi.useFakeTimers();

    // OliveFlight: non-zero canvas/stage sizing, visibility pause, flap bursts, game-over, restart.
    const widthDesc = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "clientWidth");
    const heightDesc = Object.getOwnPropertyDescriptor(HTMLElement.prototype, "clientHeight");
    Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, value: 360 });
    Object.defineProperty(HTMLElement.prototype, "clientHeight", { configurable: true, value: 520 });
    try {
      render(<OliveFlight />);
      await act(async () => {
        await vi.runOnlyPendingTimersAsync();
      });
      fireEvent.pointerDown(screen.getByLabelText("Start Olive Flight"), { button: 0 });
      act(() => {
        window.dispatchEvent(new KeyboardEvent("keydown", { key: " " }));
      });
      await act(async () => {
        vi.advanceTimersByTime(3_600);
      });
      const pauseBtn = screen.queryAllByRole("button", { name: /Pause/i })[0];
      if (pauseBtn && !(pauseBtn as HTMLButtonElement).disabled) {
        fireEvent.click(pauseBtn);
        const resumeFlight = screen.queryByRole("button", { name: "Resume Olive Flight" });
        if (resumeFlight) fireEvent.click(resumeFlight);
      }
      Object.defineProperty(document, "hidden", { configurable: true, value: true });
      act(() => {
        document.dispatchEvent(new Event("visibilitychange"));
      });
      Object.defineProperty(document, "hidden", { configurable: true, value: false });
      fireEvent.click(screen.getAllByRole("button", { name: /New round/i })[0]);
      cleanup();
    } finally {
      if (widthDesc) Object.defineProperty(HTMLElement.prototype, "clientWidth", widthDesc);
      if (heightDesc) Object.defineProperty(HTMLElement.prototype, "clientHeight", heightDesc);
    }
  });

  it("renders PublicCoverPage, hidden entry gesture, DownloadPage, DownloadInvite, and GameOverlay", async () => {
    const onEntry = vi.fn();
    render(<PublicCoverPage onPrivateEntry={onEntry} />);
    expect(screen.queryByRole("tab")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Account" }));
    const leafBtn = screen.getByRole("button", { name: "P" });
    fireEvent.click(leafBtn);
    fireEvent.click(leafBtn);
    expect(onEntry).toHaveBeenCalledTimes(1);
    cleanup();

    window.history.replaceState({}, "", "/get?invite=ABCDEF1234");
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn(async () => {}) },
    });
    render(
      <>
        <DownloadPage />
        <DownloadInvite />
      </>,
    );
    expect(screen.getAllByText(/You have an invite/i).length).toBeGreaterThan(0);
    fireEvent.click(screen.getAllByRole("button", { name: "Copy code" })[0]);
    await waitFor(() => expect(screen.getAllByText("Code copied.").length).toBeGreaterThan(0));

    const onAction = vi.fn();
    const onSecondary = vi.fn();
    render(
      <GameOverlay
        tone="over"
        title="Done"
        subtitle="Sub"
        score={10}
        best={12}
        isNewBest
        actionLabel="Retry"
        onAction={onAction}
        secondaryLabel="Reset"
        onSecondary={onSecondary}
        controlsHint="Hint"
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    fireEvent.click(screen.getByRole("button", { name: "Reset" }));
    expect(onAction).toHaveBeenCalled();
    expect(onSecondary).toHaveBeenCalled();
  });
});
