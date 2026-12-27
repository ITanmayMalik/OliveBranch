// Tests swipes, the camera and the hawk's flight for cover users.
import { describe, expect, it } from "vitest";
import { CROSSING, createCrossingLane, newCrossing, railBarrier } from "./olive-crossing";
import { LEAD_FREE, LEAD_MOST, glideCamera, type GlideState } from "./olive-crossing-camera";
import { endingAct, endingKind } from "./olive-crossing-endings";
import { HAWK_GRAB, HAWK_GRIP, hawkPose } from "./olive-crossing-hawk";
import { endSwipe, moveSwipe, startSwipe } from "./olive-crossing-swipe";
import { SIGNAL_HALF_WIDTH, SIGNAL_LAMP, SIGNAL_X, centerRange, crossingCamera, signalPlaces } from "./OliveCrossingBoard";

// Follows a finger through [x, y, ms] points and lists the hops, with the lift at the end.
function hops(points: [number, number, number][]) {
  let state = startSwipe(points[0][0], points[0][1]);
  const found: string[] = [];
  for (const [x, y, time] of points.slice(1)) {
    const step = moveSwipe(state, x, y, time);
    state = step.state;
    if (step.direction) found.push(step.direction);
  }
  const [x, y] = points[points.length - 1];
  const last = endSwipe(state, x, y);
  return last ? [...found, last] : found;
}

describe("crossing swipes", () => {
  it.each([
    ["up", 0, -26], ["down", 0, 26], ["left", -26, 9], ["right", 26, -9],
  ] as const)("hops %s during the move once the finger has gone 24 px", (direction, dx, dy) => {
    const start = startSwipe(100, 100);
    expect(moveSwipe(start, 100 + dx * 0.8, 100 + dy * 0.8, 10).direction).toBeNull();
    expect(moveSwipe(start, 100 + dx, 100 + dy, 20).direction).toBe(direction);
  });

  it("makes one hop for a quick flick, however long it is", () => {
    expect(hops([[100, 300, 0], [100, 270, 20], [100, 200, 60], [100, 120, 110]])).toEqual(["up"]);
    expect(hops([[100, 300, 0], [240, 300, 16]])).toEqual(["right"]);
  });

  it("hops again for a long slow swipe and for a turn without lifting", () => {
    expect(hops([[0, 0, 0], [30, 0, 50], [60, 0, 300], [80, 0, 400]])).toEqual(["right", "right"]);
    expect(hops([[0, 0, 0], [0, -30, 40], [44, -30, 90], [48, -30, 100]])).toEqual(["up", "right"]);
  });

  it("goes forward for a tap and its own way for a short flick", () => {
    expect(endSwipe(startSwipe(5, 500), 9, 503)).toBe("up");
    expect(endSwipe(startSwipe(50, 50), 32, 52)).toBe("left");
  });
});

describe("crossing camera", () => {
  const sizes = [[296, 200], [320, 480], [371, 433], [371, 640], [768, 700], [944, 560], [1322, 489], [1500, 900], [1200, 300]];
  const columns = Array.from({ length: CROSSING.columns }, (_, column) => column);

  // Lets the camera come to rest for an olive that stands still.
  function settled(column: number, aspect: number, from: number, lead: number) {
    let state: GlideState = { lead, leadSpeed: 0, center: from, centerSpeed: 0 };
    for (let frame = 0; frame < 240; frame++) {
      const [low, high] = centerRange(column, aspect, 100);
      state = glideCamera(state, low, high, 1 / 60);
    }
    return state;
  }

  it.each(sizes)("keeps the railway lights and the olive inside a %i x %i board from every column", (boardWidth, boardHeight) => {
    const aspect = boardWidth / boardHeight;
    for (const column of columns) for (const from of [0, SIGNAL_X, 900]) for (const lead of [0, LEAD_FREE]) {
      const state = settled(column, aspect, from, lead);
      const camera = crossingCamera(column, aspect, state.lead, state.center);
      expect(camera.width / camera.height).toBeCloseTo(aspect, 5);
      const playerRow = CROSSING.rows - CROSSING.rearRows - 1;
      // On every lane from the olive to the top, one whole backboard is in the picture.
      for (let row = Math.floor(camera.far / CROSSING.cell); row <= playerRow; row++)
        expect(signalPlaces(aspect).some((place) => [-1, 1].every((side) =>
          Math.abs(camera.project(place + side * SIGNAL_HALF_WIDTH, row * CROSSING.cell + 5, SIGNAL_LAMP.z)[0]) <= camera.width / 2))).toBe(true);
      const [x, y] = camera.project((column + 0.5) * CROSSING.cell, (playerRow + 0.5) * CROSSING.cell);
      expect(Math.abs(x) + 14).toBeLessThanOrEqual(camera.width / 2);
      expect(y).toBeGreaterThan(camera.top + 40);
      expect(y).toBeLessThan(camera.top + camera.height - 40);
    }
  });

  it.each(sizes)("has lanes for every corner of a %i x %i board, also in a fast run", (boardWidth, boardHeight) => {
    for (const lead of [0, LEAD_MOST]) {
      const camera = crossingCamera(9, boardWidth / boardHeight, lead);
      expect(camera.far).toBeGreaterThanOrEqual(0);
      expect(camera.near).toBeLessThanOrEqual(CROSSING.rows * CROSSING.cell);
      for (const x of [-camera.width / 2, camera.width / 2]) for (const y of [camera.top, camera.top + camera.height]) {
        const spot = camera.unproject(x, y);
        const [from, to] = camera.across(spot.y);
        expect(spot.x).toBeGreaterThan(from);
        expect(spot.x).toBeLessThan(to);
      }
    }
  });

  it("looks from straight behind, with far things smaller", () => {
    const { project } = crossingCamera(9, 1);
    expect(project(SIGNAL_X, 0)[0]).toBeCloseTo(0, 8);
    expect(project(SIGNAL_X, 800)[0]).toBeCloseTo(0, 8);
    const size = (y: number) => project(500, y)[0] - project(450, y)[0];
    expect(size(200)).toBeLessThan(size(800));
    // A lane is level in the picture.
    expect(project(100, 400)[1]).toBeCloseTo(project(800, 400)[1], 8);
  });

  it("shows eight and a half lanes ahead of the olive and four and a half from its lane down", () => {
    const camera = crossingCamera(9, 1.4);
    const olive = (CROSSING.rows - CROSSING.rearRows - 0.5) * CROSSING.cell;
    expect(olive - camera.far).toBeCloseTo(425, 5);
    expect(camera.near - olive).toBeCloseTo(225, 5);
  });

  it("puts the lights in the middle of the track, with one more at each side on a phone", () => {
    expect(SIGNAL_X).toBe(CROSSING.columns * CROSSING.cell / 2);
    expect(signalPlaces(1.9)).toEqual([SIGNAL_X]);
    expect(signalPlaces(0.74)).toEqual([SIGNAL_X - 250, SIGNAL_X, SIGNAL_X + 250]);
  });

  it("leaves the world still in the picture when a forward hop adds a lane", () => {
    const before = crossingCamera(9, 1);
    const after = crossingCamera(9, 1, 1);
    after.project(100, 350).forEach((value, index) => expect(value).toBeCloseTo(before.project(100, 300)[index], 8));
  });

  // Hops forward at a steady pace and records the camera's lead for every frame.
  function runForward(hopCount: number, everySeconds: number, frameSeconds: number) {
    let state: GlideState = { lead: 0, leadSpeed: 0, center: SIGNAL_X, centerSpeed: 0 };
    const seen: number[] = [];
    let made = 0;
    for (let frame = 0; frame * frameSeconds < hopCount * everySeconds + 3; frame++) {
      if (made < hopCount && frame * frameSeconds >= made * everySeconds - 1e-9) {
        state = { ...state, lead: state.lead + 1 };
        made++;
      }
      state = glideCamera(state, 0, 1000, frameSeconds);
      seen.push(state.lead);
    }
    return { seen, end: state };
  }

  it("does not move for one hop and never overshoots after ten quick ones", () => {
    expect(runForward(1, 1, 1 / 60).seen.every((lead) => lead === 1)).toBe(true);
    const { seen, end } = runForward(10, 0.16, 1 / 60);
    expect(Math.min(...seen.slice(30))).toBeGreaterThanOrEqual(LEAD_FREE);
    expect(end.lead).toBeCloseTo(LEAD_FREE, 2);
    // At least six lanes stay in view ahead of the olive.
    expect(CROSSING.rows - CROSSING.rearRows - 1 - Math.max(...seen)).toBeGreaterThan(6);
    expect(Math.max(...seen)).toBeLessThan(4);
  });

  it("glides the same way at 30 and 120 frames a second", () => {
    const slow = runForward(10, 0.2, 1 / 30).seen;
    const fast = runForward(10, 0.2, 1 / 120).seen;
    expect(Math.max(...slow)).toBeCloseTo(Math.max(...fast), 0);
    expect(slow[89]).toBeCloseTo(fast[359], 1);
  });

  it("stays still for side hops near the middle", () => {
    const start: GlideState = { lead: 0, leadSpeed: 0, center: SIGNAL_X, centerSpeed: 0 };
    for (const column of [8, 9]) {
      const [low, high] = centerRange(column, 0.86, 100);
      expect(glideCamera(start, low, high, 0.016).center).toBe(SIGNAL_X);
    }
  });
});

describe("crossing endings", () => {
  it("tells a fall from a log's end from a plain splash", () => {
    const world = newCrossing(() => 0);
    expect(endingKind(world, "traffic")).toBe("traffic");
    expect(endingKind(world, "train")).toBe("train");
    expect(endingKind(world, "water")).toBe("water");
    expect(endingKind({ ...world, playerColumn: -0.5 }, "water")).toBe("edge");
  });

  it("flattens, knocks away or sinks the olive", () => {
    expect(endingAct("traffic", 0).tall).toBe(1);
    expect(endingAct("traffic", 1).tall).toBeLessThan(0.2);
    expect(endingAct("train", 0.4, -1).dx).toBeLessThan(-50);
    expect(endingAct("train", 0.4).z).toBeGreaterThan(80);
    expect(endingAct("water", 1).z).toBeLessThan(-45);
    expect(endingAct("edge", 1)).toMatchObject({ sinking: true });
  });
});

describe("crossing barrier", () => {
  it("is up without a train, comes down before it and lifts after it has passed", () => {
    const rail = { ...createCrossingLane(75, () => 0.2, false, "rail"), direction: 1 as const, spawnIn: 5 };
    const train = (x: number) => ({ ...rail, vehicles: [{ id: 1, x, width: 4, speed: 15, kind: "train" as const }] });
    expect(railBarrier(rail)).toBe(0);
    expect(railBarrier({ ...rail, spawnIn: 1.4 })).toBeCloseTo(0.5);
    expect(railBarrier({ ...rail, spawnIn: 0.5 })).toBe(1);
    expect(railBarrier(train(8))).toBe(1);
    expect(railBarrier(train(20))).toBeLessThan(1);
    expect(railBarrier(train(26))).toBe(0);
  });
});

describe("crossing hawk", () => {
  it("starts out of view ahead, takes the olive and leaves past the camera", () => {
    const camera = crossingCamera(9, 0.86);
    const playerY = (CROSSING.rows - CROSSING.rearRows - 0.5) * CROSSING.cell;
    const at = (t: number) => {
      const pose = hawkPose(t);
      return { pose, y: camera.project(0, playerY + pose.y, pose.z)[1], size: camera.nearness(0, playerY + pose.y, pose.z) };
    };
    expect(at(0).y).toBeLessThan(camera.top);
    expect(at(HAWK_GRAB).pose).toMatchObject({ x: 0, y: 0, z: HAWK_GRIP, carrying: true });
    expect(at(1).y).toBeGreaterThan(camera.top + camera.height);
    // It keeps coming closer, so it keeps growing.
    for (let step = 1; step <= 20; step++) expect(at(step / 20).size).toBeGreaterThanOrEqual(at((step - 1) / 20).size);
  });
});
