// Cover users: draws the Olive Flight scene (sky, hills, branches, trail, loose leaves) and the olive itself.
import type { Ref } from "react";
import { branchShape, FLIGHT, leafSide, lowerSeed, OLIVE, type Branch } from "./olive-flight";

type Pair = readonly [light: string, dark: string];
interface FlightColors {
  sky: string; halo: string; sun: string; cloud: string; hills: readonly [string, string, string];
  bark: Pair; leaf: Pair; leafAlt: Pair; ripe: Pair; green: Pair; trail: string; stars: boolean;
}

/** Day is the light theme, evening the dark theme. */
export const FLIGHT_COLORS: Record<"day" | "evening", FlightColors> = {
  // The hills are pale and bluish, like far away, so the deep green branches stand out.
  day: {
    sky: "#8fd3f0", halo: "#a9dff5", sun: "#ffd35c", cloud: "#d3effa", hills: ["#b9e2e4", "#a6d8d3", "#93ccc1"],
    bark: ["#8a5a35", "#5f3b1e"], leaf: ["#4c9a48", "#256a37"], leafAlt: ["#6fae4b", "#3b7f3a"],
    ripe: ["#6b4a82", "#472f5c"], green: ["#a3bf4a", "#748f2c"], trail: "#ffffff", stars: false,
  },
  evening: {
    sky: "#123f4d", halo: "#1b505e", sun: "#f4efce", cloud: "#1f5765", hills: ["#15495a", "#113e4e", "#0d3341"],
    bark: ["#a87a52", "#70492b"], leaf: ["#74c274", "#439457"], leafAlt: ["#9acb69", "#5ea04f"],
    ripe: ["#a483bd", "#745690"], green: ["#c5d876", "#92aa48"], trail: "#e4f3e6", stars: true,
  },
};

/** A leaf that has come loose. */
export interface LooseLeaf { x: number; y: number; vx: number; vy: number; turn: number; spin: number; size: number; life: number; gold: boolean }

export interface FlightView {
  width: number;
  /** Distance flown: moves the frame, and more slowly the hills. */
  distance: number;
  /** Seconds, for the leaf sway. Stands still when motion is reduced. */
  time: number;
  branches: Branch[];
  /** Points behind the olive, newest last, with the distance at which each was made. */
  trail: { at: number; y: number }[];
  trailAt: number;
  trailX: number;
  leaves: LooseLeaf[];
}

const TAU = Math.PI * 2;
const { height: HEIGHT } = FLIGHT;

/** A slim pointed two-tone leaf that starts at x, y and points along `turn`. */
function leaf(ctx: CanvasRenderingContext2D, x: number, y: number, turn: number, size: number, [light, dark]: Pair, bend = 0) {
  // The lit half is always the upper one.
  const up = Math.cos(turn) >= 0 ? -1 : 1;
  const cos = Math.cos(turn), sin = Math.sin(turn);
  const px = (a: number, b: number) => x + a * cos - b * sin;
  const py = (a: number, b: number) => y + a * sin + b * cos;
  for (const [s, color] of [[-up, dark], [up, light]] as const) {
    const [, one, two, tip] = leafSide(size, bend, s);
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.moveTo(x, y);
    ctx.bezierCurveTo(px(one.x, one.y), py(one.x, one.y), px(two.x, two.y), py(two.x, two.y), px(tip.x, tip.y), py(tip.x, tip.y));
    // The middle line lies a touch on the lit side, which keeps the two halves joined.
    const middle = size * (bend * 0.15 + up * 0.02);
    ctx.quadraticCurveTo(px(size * 0.5, middle), py(size * 0.5, middle), x, y);
    ctx.fill();
  }
}

/** An olive hanging from its stalk. */
function fruit(ctx: CanvasRenderingContext2D, x: number, y: number, stalkX: number, stalkY: number, [light, dark]: Pair, stalk: string) {
  ctx.strokeStyle = stalk;
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.moveTo(stalkX, stalkY);
  ctx.quadraticCurveTo(x, stalkY, x, y);
  ctx.stroke();
  for (const [dx, dy, share, color] of [[0, 0, 1, dark], [-0.9, -1.1, 0.78, light]] as const) {
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.ellipse(x + dx, y + dy, OLIVE.x * share, OLIVE.y * share, 0, 0, TAU);
    ctx.fill();
  }
}

/** One layer of rolling hills. The shape repeats, so it can scroll for ever. */
function hills(ctx: CanvasRenderingContext2D, width: number, shift: number, period: number, top: number, rise: number, color: string) {
  ctx.fillStyle = color;
  ctx.beginPath();
  let x = -(((shift % period) + period) % period);
  ctx.moveTo(x, HEIGHT + 2);
  ctx.lineTo(x, top);
  for (; x < width; x += period) {
    ctx.bezierCurveTo(x + period * 0.17, top - rise, x + period * 0.33, top - rise, x + period * 0.5, top);
    ctx.bezierCurveTo(x + period * 0.67, top + rise * 0.7, x + period * 0.83, top + rise * 0.7, x + period, top);
  }
  ctx.lineTo(x, HEIGHT + 2);
  ctx.fill();
}

/** One obstacle branch. It narrows to a point at the gap. Its shape is the one that the hit test checks. */
function obstacle(ctx: CanvasRenderingContext2D, x: number, end: number, down: boolean, seed: number, time: number, colors: FlightColors) {
  const length = down ? end : HEIGHT - end;
  const dir = down ? -1 : 1;
  const { stem, leaves, olives } = branchShape(length, down, seed);
  // The whole stem in the shaded colour, then its lit side.
  for (const [from, to, color] of [[-1, 1, colors.bark[1]], [-1, 0.25, colors.bark[0]]] as const) {
    ctx.fillStyle = color;
    ctx.beginPath();
    stem.forEach((p, i) => ctx[i ? "lineTo" : "moveTo"](x + p.x + p.half * from, end + dir * p.y));
    for (let i = stem.length - 1; i >= 0; i--) ctx.lineTo(x + stem[i].x + stem[i].half * to, end + dir * stem[i].y);
    ctx.fill();
  }
  leaves.forEach((l, i) => {
    const turn = Math.atan2(-dir * Math.cos(l.angle), Math.sin(l.angle));
    leaf(ctx, x + l.x, end + dir * l.y, turn + Math.sin(time * 1.7 + i * 1.3 + seed * 19) * 0.045, l.size, i % 3 === 1 ? colors.leafAlt : colors.leaf, l.bend * dir);
  });
  for (const o of olives) fruit(ctx, x + o.x, end + dir * o.y, x + o.stalkX, end + dir * o.stalkY, o.ripe ? colors.ripe : colors.green, colors.bark[1]);
}

const FRAME = 480;
/** The long branches along the top and bottom edge. */
function frame(ctx: CanvasRenderingContext2D, width: number, distance: number, time: number, colors: FlightColors) {
  const start = -(distance % FRAME) - FRAME;
  for (const [edge, dir] of [[0, 1], [HEIGHT, -1]] as const) {
    const offset = dir < 0 ? FRAME * 0.4 : 0;
    // Place, direction and length of each leaf along one stretch of the branch.
    const spots = dir > 0
      ? [[34, 0.5, 34], [92, 2.45, 28], [150, 0.75, 38], [236, 2.7, 31], [292, 0.4, 30], [368, 2.35, 37], [436, 0.65, 27]] as const
      : [[20, 2.6, 30], [88, 0.55, 37], [170, 2.35, 28], [222, 0.7, 32], [310, 2.7, 36], [384, 0.45, 29], [450, 2.45, 33]] as const;
    for (const [low, color] of [[14, colors.bark[1]], [8, colors.bark[0]]] as const) {
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.moveTo(start + offset, edge - dir * 4);
      ctx.lineTo(start + offset, edge + dir * low);
      let x = start + offset;
      for (; x < width; x += FRAME) {
        ctx.bezierCurveTo(x + 80, edge + dir * (low + 6), x + 160, edge + dir * (low + 6), x + 240, edge + dir * low);
        ctx.bezierCurveTo(x + 320, edge + dir * (low - 6), x + 400, edge + dir * (low - 6), x + 480, edge + dir * low);
      }
      ctx.lineTo(x, edge - dir * 4);
      ctx.fill();
    }
    for (let x = start + offset; x < width + 60; x += FRAME) {
      if (dir > 0) for (const [dx, drop, ripe] of [[118, 29, true], [334, 25, false], [348, 32, true]] as const) fruit(ctx, x + dx, drop, x + dx - 5, 9, ripe ? colors.ripe : colors.green, colors.bark[1]);
      spots.forEach(([dx, angle, long], i) => {
        if (x + dx > -60 && x + dx < width + 60) leaf(ctx, x + dx, edge + dir * 8, angle * dir + Math.sin(time * 1.5 + dx) * 0.05, long, i % 3 === 1 ? colors.leafAlt : colors.leaf, (i % 2 ? 0.1 : -0.1) * dir);
      });
    }
  }
}

function cloud(ctx: CanvasRenderingContext2D, x: number, y: number, s: number) {
  for (const [from, to, level, thick] of [[10, 110, 10, 20], [42, 74, 0, 30]] as const) {
    ctx.lineWidth = thick * s;
    ctx.beginPath();
    ctx.moveTo(x + from * s, y + level * s);
    ctx.lineTo(x + to * s, y + level * s);
    ctx.stroke();
  }
}

/** Paints one whole picture. All shapes are plain solid fills. */
export function drawFlight(ctx: CanvasRenderingContext2D, view: FlightView, colors: FlightColors) {
  const { width, distance, time } = view;
  ctx.fillStyle = colors.sky;
  ctx.fillRect(0, 0, width, HEIGHT);
  const sunX = width * 0.7, sunY = 128, sunR = 40;
  for (const [r, color] of [[sunR + 15, colors.halo], [sunR, colors.sun]] as const) {
    ctx.fillStyle = color;
    ctx.beginPath();
    ctx.arc(sunX, sunY, r, 0, TAU);
    ctx.fill();
  }
  if (colors.stars) {
    // A few craters turn the evening sun into a moon.
    ctx.fillStyle = "#dcd6ae";
    for (const [dx, dy, r] of [[-13, -9, 8], [12, 7, 10], [-7, 17, 5]] as const) {
      ctx.beginPath();
      ctx.arc(sunX + dx, sunY + dy, r, 0, TAU);
      ctx.fill();
    }
  }
  if (colors.stars) {
    ctx.fillStyle = colors.trail;
    ctx.beginPath();
    for (let i = 0; i < 26; i++) {
      const x = ((i * 211) % 1000) * (Math.max(width, 500) / 1000), y = 40 + ((i * 97) % 210);
      if (Math.hypot(x - sunX, y - sunY) < sunR + 24) continue;
      ctx.moveTo(x + 2, y);
      ctx.arc(x, y, i % 4 ? 1.5 : 2.4, 0, TAU);
    }
    ctx.fill();
  }
  ctx.strokeStyle = colors.cloud;
  ctx.lineCap = "round";
  const loop = width + 260;
  for (const [x, y, s] of [[0.12, 92, 1], [0.52, 142, 0.75], [0.86, 78, 1.15]] as const) {
    cloud(ctx, ((((x * loop - distance * 0.06) % loop) + loop) % loop) - 150, y, s);
  }
  hills(ctx, width, distance * 0.1 + 90, 760, 352, 60, colors.hills[0]);
  hills(ctx, width, distance * 0.2 + 420, 620, 396, 52, colors.hills[1]);
  hills(ctx, width, distance * 0.38, 520, 440, 38, colors.hills[2]);

  // The curve behind the olive, thinner towards its end.
  ctx.strokeStyle = colors.trail;
  for (let i = 1; i < view.trail.length; i++) {
    const a = view.trail[i - 1], b = view.trail[i];
    const back = view.trailAt - a.at;
    ctx.lineWidth = Math.max(0.8, 5.5 * (1 - back / TRAIL));
    ctx.beginPath();
    ctx.moveTo(view.trailX - back, a.y);
    ctx.lineTo(view.trailX - (view.trailAt - b.at), b.y);
    ctx.stroke();
  }
  view.branches.forEach((b) => {
    if (b.x > width + 20) return;
    obstacle(ctx, b.x, b.gapY - b.gap / 2, true, b.seed ?? 0.5, time, colors);
    obstacle(ctx, b.x, b.gapY + b.gap / 2, false, lowerSeed(b.seed), time, colors);
  });
  frame(ctx, width, distance, time, colors);
  for (const p of view.leaves) {
    // Shrinks at the end of its life instead of fading, which keeps the flat look.
    leaf(ctx, p.x, p.y, p.turn, p.size * Math.min(1, p.life * 4), p.gold ? ["#fbd467", "#d99a26"] : colors.leaf);
  }
}

/** Length of the white curve behind the olive. */
export const TRAIL = 104;

/** Wing direction while gliding. The game turns the wing around its root at 6, 2. */
export const WING_REST = -128;
export const wingTransform = (swing: number) => `translate(6 2) rotate(${(WING_REST + swing).toFixed(1)}) scale(1.35 1.25)`;

/** The olive from the game picture, centred on 0, 0. */
export function FlightOlive({ wing }: { wing?: Ref<SVGGElement> }) {
  return (
    <g transform="scale(.68)">
      <path d="M-34-4Q-46-8-52-18" fill="none" stroke="#68421f" strokeWidth="5" strokeLinecap="round" />
      <g transform="translate(-46 -11) rotate(176) scale(.6)">
        <path d="M0 0C12-15 36-15 54 0 36 15 12 15 0 0Z" fill="#37793f" />
        <path d="M0 0C12 15 36 15 54 0Z" fill="#5da552" />
      </g>
      <ellipse rx="40" ry="31" fill="#4d6f27" />
      <path d="M-40-2C-39-20-22-31 0-31S40-18 40-2 22 19-2 19-40 14-40-2Z" fill="#84ab41" />
      <ellipse cx="33" cy="-4" rx="6" ry="11" fill="#e45242" transform="rotate(-8 33 -4)" />
      <path d="M8-21Q19-19 25-10" fill="none" stroke="#c0da84" strokeWidth="5" strokeLinecap="round" />
      <g ref={wing} transform={wingTransform(0)}>
        <path d="M0 0C12-15 36-15 54 0 36 15 12 15 0 0Z" fill="#fff" />
        <path d="M0 0C12-15 36-15 54 0Z" fill="#dbe7c2" />
      </g>
    </g>
  );
}
