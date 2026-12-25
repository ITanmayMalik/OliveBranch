// @vitest-environment happy-dom
import { act, cleanup, fireEvent, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks, renderWithSession } from "../../test-utils/domTestHarness";

const handle = vi.hoisted(() => ({ zoomIn: vi.fn(), zoomOut: vi.fn(), centerOn: vi.fn() }));
vi.mock("../../session/SessionProvider", async () => {
  const { useSession } = await import("../../session/SessionContext");
  return { useSession };
});
vi.mock("../../services/AccountService", () => ({ cloudMode: false, accounts: {}, firebase: vi.fn() }));
vi.mock("../../services/MediaService", () => ({}));
vi.mock("../../services/MessagingService", () => ({}));
vi.mock("./safe_app/SafeMediaViewer", () => ({ SafeMediaViewer: () => null }));
vi.mock("../../components/BlurredDocumentPreview", () => ({ BlurredDocumentPreview: () => null }));
vi.mock("./FadedMap", () => ({
  FadedMap: (props: { handle?: { current: unknown }; selected?: { label: string } }) => {
    if (props.handle) props.handle.current = handle;
    return <div data-testid="map">{props.selected?.label}</div>;
  },
}));

import { distanceAway } from "../../services/PlaceSearchService";
import { EmergencyActionContext, nearestSnap } from "./MapFrame";
import { LocationPage } from "./safe_app/SupportAndLocationPages";

type Answer = { ok: boolean; json: () => Promise<unknown> };
const pending: Array<{ url: string; signal: AbortSignal; answer: (value: Answer) => void }> = [];
const places = (label: string): Answer => ({
  ok: true,
  json: async () => ({ locations: [{ label, latitude: 53.55, longitude: -113.49 }, { label: "broken" }] }),
});
const type = async (value: string) => {
  fireEvent.change(screen.getByLabelText("Search for a place"), { target: { value } });
  await act(async () => { await vi.advanceTimersByTimeAsync(200); });
};
const sheet = () => document.querySelector(".map-sheet") as HTMLElement;

describe("user map", () => {
  const watchPosition = vi.fn();
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    vi.useFakeTimers();
    pending.length = 0;
    vi.stubGlobal("fetch", vi.fn((url: string, init: { signal: AbortSignal }) =>
      new Promise((answer) => pending.push({ url, signal: init.signal, answer })),
    ));
    Object.defineProperty(navigator, "geolocation", {
      configurable: true,
      value: {
        watchPosition,
        getCurrentPosition: vi.fn((ok: (value: unknown) => void) =>
          ok({ coords: { latitude: 53.5461, longitude: -113.4938, accuracy: 12 } })),
      },
    });
  });
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("drops answers for older text, then shows the chosen place", async () => {
    renderWithSession(<LocationPage />);
    await type("ed");
    await type("edmonton lib");
    expect(pending.map(({ url }) => url)).toEqual([
      "/api/locations?q=ed",
      "/api/locations?q=edmonton%20lib",
    ]);
    expect(pending[0].signal.aborted).toBe(true);
    await act(async () => { pending[1].answer(places("Edmonton Library")); });
    await act(async () => { pending[0].answer(places("Old answer")); });
    expect(screen.queryByText("Old answer")).toBeNull();
    expect(screen.queryByText("broken")).toBeNull();
    expect(screen.getByText("1 found")).toBeTruthy();
    expect(sheet().dataset.snap).toBe("full");

    fireEvent.click(screen.getByText("Edmonton Library").closest("button")!);
    await act(async () => { await vi.advanceTimersByTimeAsync(400); });
    expect(screen.getByTestId("map").textContent).toBe("Edmonton Library");
    expect(sheet().dataset.snap).toBe("half");
    expect(pending).toHaveLength(2);
    fireEvent.click(screen.getByRole("button", { name: "Clear search" }));
    expect(screen.getByTestId("map").textContent).toBe("");
  });

  it("says when search fails and never starts watching the position", async () => {
    renderWithSession(<LocationPage />);
    await type("calgary");
    await act(async () => { pending[0].answer({ ok: false, json: async () => ({}) }); });
    expect(screen.getByText("Search unavailable")).toBeTruthy();
    expect(screen.getByText("This website is not sharing your live location.")).toBeTruthy();
    expect(watchPosition).not.toHaveBeenCalled();
  });

  it("keeps Quick Exit inside full screen and leaves Escape alone", () => {
    const quickExit = vi.fn();
    const escape = vi.fn();
    window.addEventListener("keydown", escape);
    renderWithSession(<LocationPage />, { quickExit });
    expect(screen.queryByRole("button", { name: "Quick Exit" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Full screen" }));
    const exit = screen.getByRole("button", { name: "Quick Exit" });
    expect(exit.closest(".map-view.is-full")).toBeTruthy();
    fireEvent.keyDown(screen.getByLabelText("Search for a place"), { key: "Escape" });
    expect(escape).toHaveBeenCalledTimes(1);
    expect((escape.mock.calls[0][0] as KeyboardEvent).defaultPrevented).toBe(false);
    window.removeEventListener("keydown", escape);
    fireEvent.click(exit);
    expect(quickExit).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole("button", { name: "Exit full screen" }));
    expect(document.querySelector(".is-full")).toBeNull();
  });

  it("offers the header's Emergency action in full screen, then leaves full screen so its result shows", () => {
    const openEmergency = vi.fn();
    renderWithSession(
      <EmergencyActionContext.Provider value={openEmergency}><LocationPage /></EmergencyActionContext.Provider>,
    );
    expect(screen.queryByRole("button", { name: "Emergency" })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Full screen" }));
    const emergency = screen.getByRole("button", { name: "Emergency" });
    expect(emergency.parentElement).toBe(screen.getByRole("button", { name: "Quick Exit" }).parentElement);
    fireEvent.click(emergency);
    expect(openEmergency).toHaveBeenCalledTimes(1);
    expect(document.querySelector(".is-full")).toBeNull();
  });

  it("moves the sheet with buttons, a tap and a drag", () => {
    renderWithSession(<LocationPage />);
    const press = (name: string) => fireEvent.click(screen.getByRole("button", { name }));
    expect(sheet().dataset.snap).toBe("peek");
    press("Show more");
    expect(sheet().dataset.snap).toBe("half");
    press("Show more");
    press("Show more");
    expect(sheet().dataset.snap).toBe("full");
    press("Show less");
    expect(sheet().dataset.snap).toBe("half");

    const grab = document.querySelector(".map-sheet-grab")!;
    fireEvent.pointerDown(grab, { button: 0, clientY: 500 });
    fireEvent.pointerUp(grab, { clientY: 500 });
    expect(sheet().dataset.snap).toBe("peek");

    Object.defineProperty(document.querySelector(".map-view")!, "clientHeight", { configurable: true, value: 680 });
    Object.defineProperty(sheet(), "offsetHeight", { configurable: true, value: 76 });
    fireEvent.pointerDown(grab, { button: 0, clientY: 600 });
    fireEvent.pointerMove(grab, { clientY: 100 });
    expect(sheet().style.height).toBe("576px");
    fireEvent.pointerUp(grab, { clientY: 100 });
    expect(sheet().dataset.snap).toBe("full");
    expect(sheet().style.height).toBe("");
  });

  it("words distances and resting places", () => {
    const from = { latitude: 53.5461, longitude: -113.4938 };
    expect(distanceAway(from, from)).toBe("0 m away");
    expect(distanceAway(from, { latitude: 51.0447, longitude: -114.0719 })).toBe("281 km away");
    expect([nearestSnap(76, 600), nearestSnap(300, 600), nearestSnap(560, 600), nearestSnap(10, 0)])
      .toEqual(["peek", "half", "full", "peek"]);
  });
});
