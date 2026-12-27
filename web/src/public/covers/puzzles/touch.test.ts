// Tests the finger rules that the cover games share.
import { describe, expect, it, vi } from "vitest";
import { endSwipe, moveSwipe, startSwipe } from "../olive-crossing-swipe";
import { clueSwipe, quickPress, spotsBetween } from "./touch";
import { loopSlide } from "./word-rules";

describe("sliding over letters", () => {
  const spots = [0, 1, 2].map((i) => ({ x: 50 + i * 100, y: 50, reach: 20 }));
  it("finds every letter on the way, even in one fast move", () => {
    expect(spotsBetween(spots, { x: 50, y: 50 }, { x: 250, y: 50 })).toEqual([0, 1, 2]);
    expect(spotsBetween(spots, { x: 250, y: 50 }, { x: 60, y: 50 })).toEqual([2, 1, 0]);
  });
  it("passes a letter whose middle it does not reach", () => {
    expect(spotsBetween(spots, { x: 50, y: 80 }, { x: 250, y: 80 })).toEqual([]);
  });
  it("steps back over the letter before, and skips letters that cannot follow", () => {
    const play = { words: [], draft: [0, 4, 8] };
    expect(loopSlide(play, 4).draft).toEqual([0, 4]);
    expect(loopSlide(play, 7)).toBe(play);
    expect(loopSlide(play, 0)).toBe(play);
    expect(loopSlide(play, 10).draft).toEqual([0, 4, 8, 10]);
  });
});

describe("swiping between clues", () => {
  it("goes on to the left and back to the right", () => {
    expect(clueSwipe(-60, 5)).toBe(1);
    expect(clueSwipe(60, -5)).toBe(-1);
  });
  it("ignores taps, short moves and moves up or down", () => {
    expect(clueSwipe(0, 0)).toBe(0);
    expect(clueSwipe(-31, 0)).toBe(0);
    expect(clueSwipe(50, 60)).toBe(0);
  });
});

describe("crossing swipes", () => {
  it("hops once for a flick, in the direction with the most movement", () => {
    const step = moveSwipe(startSwipe(100, 100), 70, 90, 10);
    expect(step.direction).toBe("left");
    expect(moveSwipe(step.state, 20, 90, 60).direction).toBeNull();
    expect(endSwipe(step.state, 20, 90)).toBeNull();
  });
  it("turns without lifting the finger", () => {
    const step = moveSwipe(startSwipe(100, 100), 100, 70, 10);
    expect(step.direction).toBe("up");
    expect(moveSwipe(step.state, 150, 70, 300).direction).toBe("right");
  });
  it("takes a wobbly tap as a hop forward", () => expect(endSwipe(startSwipe(100, 100), 106, 108)).toBe("up"));
});

describe("quick presses", () => {
  const button = {};
  const down = (pointerType: string) => ({ pointerType, currentTarget: button }) as never;
  const click = (detail: number) => ({ detail, currentTarget: button }) as never;
  it("acts once, when the finger lands", () => {
    const act = vi.fn();
    const press = quickPress(act);
    press.onPointerDown(down("touch"));
    expect(act).toHaveBeenCalledTimes(1);
    press.onClick(click(1));
    expect(act).toHaveBeenCalledTimes(1);
  });
  it("acts on the click of a mouse, a key or a screen reader", () => {
    const act = vi.fn();
    const press = quickPress(act);
    press.onPointerDown(down("mouse"));
    expect(act).not.toHaveBeenCalled();
    press.onClick(click(1));
    press.onPointerDown(down("touch"));
    press.onClick(click(0));
    expect(act).toHaveBeenCalledTimes(3);
  });
});
