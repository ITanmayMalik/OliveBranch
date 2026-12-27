import { describe, expect, it, vi } from "vitest";

vi.mock("../../services/CoverStateStore", () => ({ readCover: vi.fn(), writeCover: vi.fn() }));
import { played, streakDays } from "./streaks";

describe("day streaks", () => {
  it("starts at one, counts a day once and grows on the next day", () => {
    const first = played(undefined, 100);
    expect(first).toEqual({ days: 1, last: 100 });
    expect(played(first, 100)).toBe(first);
    expect(played(played(first, 101), 102)).toEqual({ days: 3, last: 102 });
  });
  it("starts again after a missed day, and a clock set back changes nothing", () => {
    expect(played({ days: 6, last: 100 }, 102)).toEqual({ days: 1, last: 102 });
    expect(played({ days: 6, last: 100 }, 99)).toEqual({ days: 6, last: 100 });
  });
  it("still shows yesterday's streak, but not an older one", () => {
    const streak = { days: 4, last: 100 };
    expect([100, 101, 102].map((day) => streakDays(streak, day))).toEqual([4, 4, 0]);
    expect(streakDays(undefined, 100)).toBe(0);
  });
});
