// New accounts: the shape of the setup branch. It follows the phone app's OnboardingBranch.kt, so both draw the same branch.

export interface LeafShape { base: Point; tip: Point; d: string; vein: string }
export interface Twig { gap: number; stem: string; fork: string; leaf: LeafShape }
export interface BranchShape { olives: { x: number; y: number; side: number }[]; wood: string[]; lead: string; leadLeaf: LeafShape; twigs: Twig[]; tip: string; tipLeaves: LeafShape[]; stalks: string[] }

export const BRANCH_HEIGHT = 104;
const MIDDLE = BRANCH_HEIGHT / 2;
const OLIVE_DROP = 24;
const OLIVE_HALF_WIDTH = 19;
const LEAF_MIN_LENGTH = 13;
const SLOPES = [7, 4, 9, 5, 8, 6];
const MAX_TWIGS = 12;
const TWIG_TRIES = 60;

type Point = [number, number];
interface LeafSeed { angle: number; length: number; halfWidth: number; belly: number }
interface TwigSeed { along: number; front: LeafSeed; back: LeafSeed }
interface Placed { gap: number; side: number; joint: Point; fork: Point; base: Point; tip: Point; halfWidth: number; belly: number }

/** Kotlin's own seeded random numbers, so the leaves land exactly where the phone puts them. */
function kotlinRandom(seed: number) {
  let [x, y, z, w, v] = [seed | 0, seed >> 31, 0, 0, ~seed];
  let added = (seed << 10) ^ ((seed >> 31) >>> 4);
  const next = () => {
    let t = x;
    t ^= t >>> 2;
    x = y; y = z; z = w;
    const last = v;
    w = last;
    t = t ^ (t << 1) ^ last ^ (last << 4);
    v = t;
    added = (added + 362437) | 0;
    return (t + added) | 0;
  };
  for (let i = 0; i < 64; i += 1) next();
  return { coin: () => next() >>> 31, float: () => (next() >>> 8) / 2 ** 24 };
}

const n = (value: number) => Math.round(value * 100) / 100;
const at = ([x, y]: Point) => `${n(x)} ${n(y)}`;
const radians = (degrees: number) => (degrees * Math.PI) / 180;
const oliveSide = (index: number) => (index % 2 === 0 ? 1 : -1);
const arch = (fraction: number) => 3 - 7 * Math.sin(Math.PI * fraction);
const along = (t: number) => 0.9 * t * (1 - t) ** 2 + 2.1 * t * t * (1 - t) + t ** 3;
function bend(gap: number, t: number, spacing: number) {
  const stretch = Math.min(1.8, Math.max(0.9, spacing / 70));
  const from = SLOPES[gap % SLOPES.length] * stretch;
  const to = SLOPES[(gap + 1) % SLOPES.length] * stretch;
  return 3 * t * (1 - t) * (t * to - (1 - t) * from);
}

function leafShape(base: Point, tip: Point, halfWidth: number, belly: number): LeafShape {
  const dx = tip[0] - base[0];
  const dy = tip[1] - base[1];
  const length = Math.hypot(dx, dy);
  const point = (share: number, side: number): Point => [
    base[0] + dx * share - (dy / length) * halfWidth * side, base[1] + dy * share + (dx / length) * halfWidth * side];
  return {
    base, tip,
    d: `M${at(base)}C${at(point(belly - 0.2, 1))} ${at(point(belly + 0.22, 1))} ${at(tip)}C${at(point(belly + 0.22, -1))} ${at(point(belly - 0.2, -1))} ${at(base)}Z`,
    vein: `M${at(base)}L${at([base[0] + dx * 0.8, base[1] + dy * 0.8])}`,
  };
}

/** Points around a leaf's edge, used to keep the two leaves of one twig apart. */
function outline({ base, tip, halfWidth, belly }: Placed): Point[] {
  const dx = tip[0] - base[0];
  const dy = tip[1] - base[1];
  const length = Math.hypot(dx, dy);
  const edge = (t: number, side: number): Point => {
    const u = 1 - t;
    const forward = 3 * u * u * t * (belly - 0.2) + 3 * u * t * t * (belly + 0.22) + t ** 3;
    const out = ((3 * u * t * halfWidth) / length) * side;
    return [base[0] + dx * forward - dy * out, base[1] + dy * forward + dx * out];
  };
  return [...Array.from({ length: 11 }, (_, i) => edge(i / 10, 1)), ...Array.from({ length: 9 }, (_, i) => edge((9 - i) / 10, -1))];
}

function seeds(steps: number) {
  const random = kotlinRandom(steps * 31 + 7);
  const between = (from: number, to: number) => from + random.float() * (to - from);
  const leaf = (from: number, to: number): LeafSeed => ({
    angle: between(from, to), length: between(LEAF_MIN_LENGTH + 0.2, 19), halfWidth: between(3.2, 5.6), belly: between(0.38, 0.62) });
  const wanted = Array.from({ length: steps - 1 }, () => {
    const first = random.coin();
    return Array.from({ length: MAX_TWIGS }, (_, twig) => 1 + ((first + twig) % 2));
  });
  const twigs = Array.from({ length: steps - 1 }, () => Array.from({ length: MAX_TWIGS }, () =>
    Array.from({ length: TWIG_TRIES }, (): TwigSeed => ({ along: between(0, 1), front: leaf(42, 66), back: leaf(104, 132) }))));
  return { wanted, twigs };
}

function grow(gap: number, twig: number, count: number, side: number, leaves: number, seed: TwigSeed, xs: number[]): Placed[] {
  const spacing = xs[gap + 1] - xs[gap];
  const t = (twig + 0.1 + 0.8 * seed.along) / count;
  const joint: Point = [xs[gap] + spacing * along(t), bend(gap, t, spacing)];
  const chosen = leaves === 2 ? [seed.front, seed.back] : [seed.along > 0.75 ? seed.back : seed.front];
  const stem = radians(leaves === 2 ? 80 : chosen[0].angle);
  const fork: Point = [joint[0] + Math.cos(stem) * 2.5, joint[1] + Math.sin(stem) * 2.5 * side];
  return chosen.map(({ angle, length, halfWidth, belly }) => {
    const dx = Math.cos(radians(angle));
    const dy = Math.sin(radians(angle)) * side;
    const base: Point = [fork[0] + dx * 2.5, fork[1] + dy * 2.5];
    return { gap, side, joint, fork, base, tip: [base[0] + dx * length, base[1] + dy * length], halfWidth, belly };
  });
}

const left = (leaf: Placed) => Math.min(leaf.joint[0], leaf.base[0] - leaf.halfWidth, leaf.tip[0] - leaf.halfWidth);
const right = (leaf: Placed) => Math.max(leaf.joint[0], leaf.base[0] + leaf.halfWidth, leaf.tip[0] + leaf.halfWidth);

function hasRoom(fresh: Placed[], placed: Placed[], xs: number[]) {
  const clear = fresh.every((leaf) => left(leaf) > xs[0] - 6 && right(leaf) < xs[xs.length - 1] &&
    !xs.some((x, index) => oliveSide(index) === leaf.side && right(leaf) > x - OLIVE_HALF_WIDTH && left(leaf) < x + OLIVE_HALF_WIDTH) &&
    !placed.some((other) => other.side === leaf.side && right(leaf) + 2 > left(other) && left(leaf) - 2 < right(other)));
  if (!clear || fresh.length < 2) return clear;
  const other = outline(fresh[1]);
  return Math.min(...outline(fresh[0]).flatMap(([x, y]) => other.map(([a, b]) => Math.hypot(a - x, b - y)))) >= 1.2;
}

/** The whole branch for a number of steps and a width in pixels. */
export function branchShape(steps: number, width: number): BranchShape {
  const natural = steps === 2 ? [0, 90] : steps === 3 ? [0, 92, 178] : steps === 4 ? [0, 78, 154, 232] : Array.from({ length: steps }, (_, i) => i * 78);
  const span = Math.max(0, width - 72);
  const offsets = natural.map((offset) => (offset / (natural[steps - 1] || 1)) * span);
  // The branch meets each olive's stalk at the middle of its 48 pixel slot.
  const xs = offsets.map((offset) => offset + 24);
  const rise = (x: number) => MIDDLE + arch(x / width);
  const { wanted, twigs } = seeds(steps);

  const placed: Placed[] = [];
  twigs.forEach((tries, gap) => {
    const count = Math.min(MAX_TWIGS, Math.max(2, Math.round((xs[gap + 1] - xs[gap]) / 36)));
    for (let twig = 0; twig < count; twig += 1) {
      const first = -oliveSide(gap);
      const side = twig === count - 1 ? -oliveSide(gap + 1) : twig % 2 === 0 ? first : -first;
      const fitted = (leaves: number) => {
        for (const seed of tries[twig]) {
          const fresh = grow(gap, twig, count, side, leaves, seed, xs);
          if (hasRoom(fresh, placed, xs)) return fresh;
        }
        return null;
      };
      placed.push(...((wanted[gap][twig] === 2 ? fitted(2) : null) ?? fitted(1) ?? []));
    }
  });

  const last = xs[steps - 1];
  const end = rise(last);
  return {
    olives: xs.map((x, index) => ({ x, y: rise(x) + oliveSide(index) * OLIVE_DROP, side: oliveSide(index) })),
    lead: `M4 ${n(rise(4) + 4)}Q${at([xs[0] - 9, rise(xs[0]) + 3])} ${at([xs[0], rise(xs[0])])}`,
    leadLeaf: leafShape([xs[0] - 9, rise(xs[0])], [xs[0] - 22, rise(xs[0]) - 15], 4.5, 0.5),
    wood: xs.slice(1).map((next, gap) => `M${Array.from({ length: 25 }, (_, part) => {
      const t = part / 24;
      const x = xs[gap] + (next - xs[gap]) * along(t);
      return at([x, rise(x) + bend(gap, t, next - xs[gap])]);
    }).join("L")}`),
    twigs: placed.map(({ gap, joint, fork, base, tip, halfWidth, belly }) => {
      const move = ([x, y]: Point): Point => [x, y + rise(joint[0])];
      return { gap, stem: `M${at(move(joint))}L${at(move(fork))}`, fork: `M${at(move(fork))}L${at(move(base))}`, leaf: leafShape(move(base), move(tip), halfWidth, belly) };
    }),
    tip: `M${at([last, end])}C${at([last + 9, end - 2])} ${at([width - 14, end - 4])} ${at([width - 3, MIDDLE - 11])}`,
    tipLeaves: [leafShape([width - 6, MIDDLE - 9], [width - 2, MIDDLE - 26], 3.6, 0.4), leafShape([width - 13, MIDDLE - 5], [width - 1, MIDDLE + 5], 5, 0.62)],
    stalks: xs.map((x, index) => {
      const side = oliveSide(index);
      return `M${at([x, rise(x)])}C${at([x - 1, rise(x) + side * 6])} ${at([x - 6, rise(x) + side * 10])} ${at([x - 6, rise(x) + side * 16])}`;
    }),
  };
}
