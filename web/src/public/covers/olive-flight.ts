// Cover users: calculates branch movement and collisions for the flight game.
export const FLIGHT = {
  width: 400,
  height: 480,
  oliveX: 96,
  radius: 15,
  radiusY: 19,
  branchStroke: 12,
  gap: 174,
  branchWidth: 54,
  speed: 116,
  gravity: 740,
  lift: -270,
};
export interface Branch {
  id?: number;
  x: number;
  gapY: number;
  gap: number;
  passed: boolean;
  seed?: number;
}
export interface FlightWorld {
  y: number;
  velocity: number;
  score: number;
  branches: Branch[];
  over: boolean;
}
// Protects the game speed from an invalid or negative score.
const validScore = (score: number) =>
  Number.isFinite(score) ? Math.max(0, Math.floor(score)) : 0;
// Replaces an invalid random value so branches stay inside the game area.
const validRandom = (random: () => number) => {
  const value = random();
  return Number.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0.5;
};
// Raises the flight speed a little after every two points.
export function flightSpeedMultiplier(score: number) {
  return Math.min(7.5, 1 + Math.floor(validScore(score) / 2) / 10);
}
// Narrows the branch opening as the player's score grows.
export function flightGap(score: number) {
  // The rounded branch tips extend half a stroke into each end of the gap.
  // Keep the visible opening at least two complete olive bodies tall.
  const minimumGap = FLIGHT.radiusY * 4 + FLIGHT.branchStroke;
  return Math.max(minimumGap, FLIGHT.gap - Math.floor(validScore(score) / 10) * 8);
}
// Starts a new flight with an olive and the first branch pair.
export function newFlight(
  width: number = FLIGHT.width,
  random: () => number = () => 0.5,
): FlightWorld {
  const safeWidth = Number.isFinite(width) ? Math.max(0, width) : FLIGHT.width;
  return {
    y: 230,
    velocity: 0,
    score: 0,
    branches: Array.from(
      { length: Math.max(2, Math.ceil(safeWidth / 250)) },
      (_, index) => ({
        id: index,
        x: 350 + index * 250,
        gapY: index % 2 ? 195 : 238,
        gap: flightGap(0),
        passed: false,
        seed: validRandom(random),
      }),
    ),
    over: false,
  };
}
type Point = { x: number; y: number };
/** Half the size of an olive on a branch. */
export const OLIVE = { x: 6, y: 7.6 };
export interface BranchLeaf { x: number; y: number; angle: number; size: number; bend: number }
export interface BranchOlive { x: number; y: number; stalkX: number; stalkY: number; ripe: boolean }
/**
 * One branch. `y` counts from the pointed tip at the gap to the edge of the picture, `x` from the left of the branch.
 * The drawing and the hit test both use it, so what is seen is what counts.
 */
export interface BranchShape { stem: (Point & { half: number })[]; leaves: BranchLeaf[]; olives: BranchOlive[] }
const shapes = new Map<string, BranchShape>();

/** The lower branch of a pair grows differently from the upper one. */
export const lowerSeed = (seed = 0.5) => seed + 0.37;

/** Grows a branch from its seed. Every seed gives other bends, leaves and olives. */
export function branchShape(length: number, down: boolean, seed: number): BranchShape {
  const key = `${length}|${down}|${seed}`;
  const known = shapes.get(key);
  if (known) return known;
  let state = (Math.floor(Math.abs(seed) * 1e6) + 7) >>> 0;
  const random = () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = Math.imul(state ^ (state >>> 15), state | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  const between = (low: number, high: number) => low + random() * (high - low);
  const swing = between(6, 13) * (random() < 0.5 ? -1 : 1);
  const control = { x: 27 + swing, y: length * between(0.35, 0.55) }, root = { x: 27 - swing * between(0.1, 0.7), y: length };
  const thick = Math.min(7.5, 3.5 + length / 40);
  const stem = quadratic({ x: 27, y: 0 }, control, root, 16).map((p) => ({ ...p, half: 0.7 + thick * Math.min(1, p.y / Math.max(1, length)) ** 0.75 }));
  const centre = (y: number) => {
    const i = Math.max(1, stem.findIndex((p) => p.y >= y));
    const from = stem[i - 1], to = stem[i];
    return from.x + (to.x - from.x) * Math.max(0, Math.min(1, (y - from.y) / Math.max(0.01, to.y - from.y)));
  };
  const leaves: BranchLeaf[] = [], olives: BranchOlive[] = [];
  let side = random() < 0.5 ? -1 : 1, sinceOlive = between(0, 50);
  // Leaves take turns left and right and lean towards the tip. Each keeps enough room to be seen whole.
  for (let y = between(24, 30); y < length - 8; ) {
    const angle = between(0.62, 1.0), size = Math.min(between(27, 37), (y - 1) / Math.cos(angle));
    leaves.push({ x: centre(y), y, angle: side * angle, size, bend: between(-0.02, 0.16) * -side });
    if (sinceOlive > 62 && y > 40 && y < length - 24) {
      const x = centre(y) - side * between(10, 13);
      olives.push({ x, y: y + (down ? -1 : 1) * between(9, 13), stalkX: centre(y), stalkY: y, ripe: random() < 0.6 });
      sinceOlive = 0;
      y += 6;
    }
    const step = between(17, 25);
    y += step; sinceOlive += step;
    side = -side;
  }
  const shape = { stem, leaves, olives };
  if (shapes.size > 120) shapes.clear();
  shapes.set(key, shape);
  return shape;
}

/** The two sides of a slim leaf as curves: start, two handles and the tip, along and across the leaf. */
export const leafSide = (size: number, bend: number, s: number): Point[] => {
  const w = size * 0.19 * s;
  return [{ x: 0, y: 0 }, { x: size * 0.24, y: w }, { x: size * 0.7, y: w + size * bend * 0.4 }, { x: size, y: size * bend }];
};
/** The outline of a leaf, slightly inside the drawing. */
function leafOutline({ x, y, angle, size, bend }: BranchLeaf): Point[] {
  const sin = Math.sin(angle), cos = Math.cos(angle);
  const edge = (s: number) => {
    const [a, b, c, d] = leafSide(size * 0.95, bend, s * 0.9);
    return [0, 0.2, 0.4, 0.6, 0.8, 1].map((t) => {
      const u = 1 - t, mix = (k: "x" | "y") => u ** 3 * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t ** 3 * d[k];
      const along = mix("x"), across = mix("y");
      return { x: x + along * sin + across * cos, y: y - along * cos + across * sin };
    });
  };
  return [...edge(1), ...edge(-1).reverse()];
}
// Half the width and height of the olive body that counts as a hit, a little inside the drawing.
const HIT = { x: 19, y: 17 };
// Tilts the olive up or down to match its movement.
export function oliveAngle(velocity: number) {
  return Math.max(-25, Math.min(55, velocity / 9));
}
// Splits a curved branch into points that collision checks can follow.
function quadratic(a: Point, control: Point, b: Point, count = 12): Point[] {
  return Array.from({ length: count + 1 }, (_, index) => {
    const t = index / count,
      s = 1 - t;
    return {
      x: s * s * a.x + 2 * s * t * control.x + t * t * b.x,
      y: s * s * a.y + 2 * s * t * control.y + t * t * b.y,
    };
  });
}
// Test the rotated olive body, inset for forgiving edge contact.
// Its decorative wing and sprig do not count as hits.
function bodyHitsPolygon(points: Point[], oliveY: number, velocity: number) {
  const angle = (oliveAngle(velocity) * Math.PI) / 180;
  const cos = Math.cos(angle),
    sin = Math.sin(angle);
  const local = points.map((p) => {
    const x = p.x - FLIGHT.oliveX,
      y = p.y - oliveY;
    return { x: (x * cos + y * sin) / HIT.x, y: (-x * sin + y * cos) / HIT.y };
  });
  let inside = false;
  // Compare every edge of the leaf with the olive body.
  for (let i = 0, j = local.length - 1; i < local.length; j = i++) {
    const a = local[j],
      b = local[i];
    if (a.y > 0 !== b.y > 0 && 0 < a.x + ((b.x - a.x) * -a.y) / (b.y - a.y))
      inside = !inside;
    const dx = b.x - a.x,
      dy = b.y - a.y;
    const length = dx * dx + dy * dy;
    const t = length
      ? Math.max(0, Math.min(1, -(a.x * dx + a.y * dy) / length))
      : 0;
    if ((a.x + t * dx) ** 2 + (a.y + t * dy) ** 2 <= 1) return true;
  }
  return inside;
}
// Checks whether the olive's small hitbox touches the stem, a leaf or an olive of a branch.
export function hitsLeafyBranch(
  x: number,
  end: number,
  down: boolean,
  oliveY: number,
  velocity: number,
  seed = 0.5,
) {
  if (x > FLIGHT.oliveX + 32 || x + 54 < FLIGHT.oliveX - 32) return false;
  const height = down ? end : FLIGHT.height - end;
  const direction = down ? -1 : 1;
  // Stop as soon as any branch part touches the olive.
  const hit = (points: Point[]) =>
    bodyHitsPolygon(
      points.map((p) => ({ x: x + p.x, y: end + direction * p.y })),
      oliveY,
      velocity,
    );
  const { stem, leaves, olives } = branchShape(height, down, seed);
  if (hit([...stem.map((p) => ({ x: p.x + p.half, y: p.y })), ...stem.map((p) => ({ x: p.x - p.half, y: p.y })).reverse()])) return true;
  if (leaves.some((leaf) => hit(leafOutline(leaf)))) return true;
  return olives.some((o) => hit(Array.from({ length: 10 }, (_, n) => ({
    x: o.x + OLIVE.x * 0.9 * Math.cos((n * Math.PI) / 5),
    y: o.y + OLIVE.y * 0.9 * Math.sin((n * Math.PI) / 5),
  }))));
}
// Applies gravity and moves every branch for one animation frame.
export function advanceFlight(
  world: FlightWorld,
  seconds: number,
  random: () => number = Math.random,
  width: number = FLIGHT.width,
): FlightWorld {
  if (world.over) return world;
  const dt = Number.isFinite(seconds) ? Math.max(0, Math.min(seconds, 0.032)) : 0;
  const safeWidth = Number.isFinite(width) ? Math.max(0, width) : FLIGHT.width;
  const velocity = world.velocity + FLIGHT.gravity * dt;
  const y = world.y + velocity * dt;
  let score = world.score;
  const speed = FLIGHT.speed * flightSpeedMultiplier(world.score);
  const branches = world.branches
    .map((branch) => {
      const x = branch.x - speed * dt;
      const passed =
        branch.passed || x + FLIGHT.branchWidth < FLIGHT.oliveX - FLIGHT.radius;
      if (passed && !branch.passed) score++;
      return { ...branch, x, passed };
    })
    .filter((branch) => branch.x + FLIGHT.branchWidth > -10);
  let nextBranchId =
    world.branches.reduce((max, b, idx) => Math.max(max, b.id ?? idx), -1) + 1;
  while (branches.length < Math.max(2, Math.ceil(safeWidth / 250)))
    branches.push({
      id: nextBranchId++,
      x: branches.length ? branches[branches.length - 1].x + 250 : safeWidth + 40,
      gapY: 155 + validRandom(random) * 165,
      gap: flightGap(score),
      passed: false,
      seed: validRandom(random),
    });
  const angle = (oliveAngle(velocity) * Math.PI) / 180;
  const verticalRadius = Math.hypot(HIT.x * Math.sin(angle), HIT.y * Math.cos(angle));
  const over =
    y - verticalRadius <= 0 ||
    y + verticalRadius >= FLIGHT.height ||
    branches.some(
      (b) =>
        hitsLeafyBranch(b.x, b.gapY - b.gap / 2, true, y, velocity, b.seed) ||
        hitsLeafyBranch(b.x, b.gapY + b.gap / 2, false, y, velocity, lowerSeed(b.seed)),
    );
  return { y, velocity, score, branches, over };
}
