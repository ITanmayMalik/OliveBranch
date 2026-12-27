// Cover users: short, harmless animations that show how a crossing ended before the card appears.
import type { CrossingDeathReason, CrossingWorld } from "./olive-crossing";
import { CROSSING } from "./olive-crossing";

/** "edge" is a log that carried the olive out of the grove. The hawk has its own flight. */
export type CrossingEndingKind = "traffic" | "train" | "water" | "edge";

export interface CrossingEnding {
  kind: CrossingEndingKind;
  progress: number;
  /** Where a vehicle met the olive, relative to its cell, when that was in the middle of a hop. */
  from?: { dx: number; dy: number; z: number };
  /** The middle of the lane it was hit in, relative to its cell. */
  laneY?: number;
}

export const ENDING_SECONDS: Record<CrossingEndingKind, number> = { traffic: 1, train: 1.05, water: 1.1, edge: 1.1 };
export const ENDING_REDUCED_SECONDS = 0.3;
/** One clear still picture for people who asked for less motion. */
export const ENDING_STILL: Record<CrossingEndingKind, number> = { traffic: 0.9, train: 1, water: 0.4, edge: 0.4 };

export function endingKind(world: CrossingWorld, reason?: CrossingDeathReason): CrossingEndingKind {
  if (reason === "train") return "train";
  if (reason !== "water") return "traffic";
  return world.playerColumn <= -0.45 || world.playerColumn >= CROSSING.columns - 0.55 ? "edge" : "water";
}

/** Where the olive is and how it is shaped, relative to its normal place on the ground. */
export interface OliveAct {
  dx: number;
  dy: number;
  z: number;
  wide: number;
  tall: number;
  /** Turn on the screen in degrees. */
  spin: number;
  /** True when the water hides everything under the surface. */
  sinking: boolean;
  shadow: boolean;
}

const clamp = (value: number) => Math.max(0, Math.min(1, value));
const span = (t: number, from: number, to: number) => clamp((t - from) / (to - from));
const smooth = (t: number) => t * t * (3 - 2 * t);
const mix = (from: number, to: number, t: number) => from + (to - from) * t;

/** How far a train throws the olive, unless the picture ends before that. */
export const THROW = 110;
const SLIP = 34;

/** `away` is the direction of the train: 1 to the right, -1 to the left. */
export function endingAct(kind: CrossingEndingKind, progress: number, away: 1 | -1 = 1, reach = THROW, met?: Pick<CrossingEnding, "from" | "laneY">): OliveAct {
  const act = pureAct(kind, clamp(progress), away, reach);
  if (!met?.from) return act;
  // A hit in the middle of a hop starts right there. The wheels then pull it into their lane.
  const pulled = smooth(span(clamp(progress), 0, 0.2));
  return {
    ...act,
    dx: act.dx + met.from.dx * (kind === "traffic" ? 1 : 1 - pulled),
    dy: act.dy + mix(met.from.dy, met.laneY ?? 0, pulled),
    z: act.z + met.from.z * (1 - pulled),
  };
}

function pureAct(kind: CrossingEndingKind, t: number, away: 1 | -1, reach: number): OliveAct {
  const act: OliveAct = { dx: 0, dy: 0, z: 0, wide: 1, tall: 1, spin: 0, sinking: false, shadow: true };
  if (kind === "traffic") {
    // A start, then flat as a pancake with a small wobble.
    const press = smooth(span(t, 0.07, 0.24));
    const wobble = Math.sin(span(t, 0.24, 0.75) * Math.PI * 4) * (1 - span(t, 0.24, 0.75)) * press;
    const start = Math.sin(span(t, 0, 0.12) * Math.PI);
    return {
      ...act,
      tall: mix(1 + start * 0.18, 0.13, press) + wobble * 0.05,
      wide: mix(1 - start * 0.1, 1.6, press) - wobble * 0.12,
      shadow: press < 0.5,
    };
  }
  if (kind === "train") {
    // One high bounce to the side, a small second one, then it sits there upside down.
    const fly = span(t, 0, 0.72);
    const skip = span(t, 0.72, 0.94);
    return {
      ...act,
      dx: away * reach * (0.88 * fly + 0.12 * skip),
      dy: 78 * fly + 8 * skip,
      z: 4 * 135 * fly * (1 - fly) + 4 * 16 * skip * (1 - skip),
      spin: away * (720 * fly + 180 * smooth(skip)),
      shadow: false,
    };
  }
  // Water: from a log's end it first tips over the side, then it bobs up once and goes down.
  const tip = kind === "edge" ? span(t, 0, 0.26) : 1;
  const wet = kind === "edge" ? span(t, 0.26, 1) : t;
  const depth = wet < 0.4
    ? mix(-4, -20, Math.sin(span(wet, 0, 0.4) * Math.PI) ** 0.8) - 6 * wet
    : mix(-6.4, -52, smooth(span(wet, 0.4, 0.85)));
  return {
    ...act,
    // It slips off the back end of the log, so it stays in the picture.
    dx: kind === "edge" ? -away * SLIP * tip : 0,
    dy: kind === "edge" ? 6 * tip : 0,
    z: tip < 1 ? 8 + 4 * 16 * tip * (1 - tip) - 12 * tip : depth,
    spin: kind === "edge" ? 24 * smooth(tip) * (1 - span(wet, 0, 0.3)) : Math.sin(wet * 16) * 5 * (1 - wet),
    sinking: tip >= 1,
    shadow: false,
  };
}

type Project = (x: number, y: number, z?: number) => number[];
const SPOTS = Array.from({ length: 7 }, (_, index) => index / 7 * Math.PI * 2 + 0.4);

function Dot({ project, x, y, z, size, fill, opacity = 1 }: {
  project: Project; x: number; y: number; z: number; size: number; fill: string; opacity?: number;
}) {
  const [cx, cy] = project(x, y, z);
  const half = size * (project(x + 1, y, z)[0] - cx) / 2;
  return <rect x={cx - half} y={cy - half} width={half * 2} height={half * 2} fill={fill} opacity={opacity} />;
}

/** Dust, splash rings, drops and bubbles, all as flat shapes. */
export function EndingEffects({ project, x, y, ending, away, reach }: {
  project: Project; x: number; y: number; ending: CrossingEnding; away: 1 | -1; reach: number;
}) {
  const { kind, progress: t } = ending;
  if (kind === "traffic" || kind === "train") {
    const puffs = kind === "traffic" ? [{ at: 0.16, dx: 0, dy: 0 }] : [{ at: 0, dx: 0, dy: 0 }, { at: 0.72, dx: away * reach * 0.88, dy: 78 }];
    return (
      <g className="crossing-puff">
        {puffs.map((puff) => {
          const life = span(t, puff.at, puff.at + 0.38);
          if (life <= 0 || life >= 1) return null;
          const spread = 16 + 24 * (1 - (1 - life) ** 2);
          return SPOTS.map((turn) => (
            <Dot key={`${puff.at}-${turn}`} project={project} x={x + puff.dx + Math.cos(turn) * spread} y={y + puff.dy + 4 + Math.sin(turn) * spread * 0.7}
              z={3 + 9 * life} size={11 * (1 - life) + 1} fill="#f1ede0" />
          ));
        })}
      </g>
    );
  }
  const wet = kind === "edge" ? span(t, 0.26, 1) : t;
  const cx = x - (kind === "edge" ? away * SLIP : 0);
  const cy = y + (kind === "edge" ? 6 : 0);
  if (kind === "edge" && t < 0.26) return null;
  return (
    <g className="crossing-splash">
      {[0, 0.16, 0.34].map((delay) => {
        const life = span(wet, delay, delay + 0.6);
        if (life <= 0 || life >= 1) return null;
        const radius = 13 + 27 * (1 - (1 - life) ** 2);
        return <polygon key={delay} fill="none" stroke="#e9f7fd" strokeWidth={2.6 * (1 - life) + 0.4} points={
          Array.from({ length: 24 }, (_, index) => {
            const turn = index / 24 * Math.PI * 2;
            return project(cx + Math.cos(turn) * radius, cy + Math.sin(turn) * radius * 0.72, 0.5);
          }).join(" ")} />;
      })}
      {SPOTS.map((turn, index) => {
        const life = span(wet, 0, 0.36 + (index % 3) * 0.05);
        if (life >= 1) return null;
        const spread = 9 + (17 + index % 3 * 5) * life;
        return <Dot key={turn} project={project} x={cx + Math.cos(turn) * spread} y={cy + Math.sin(turn) * spread * 0.6}
          z={4 * (26 + index % 3 * 9) * life * (1 - life)} size={5.5 - index % 3} fill={index % 2 ? "#ffffff" : "#bfe6f6"} />;
      })}
      {[-6, 5, 0, 7].map((offset, index) => {
        const life = span(wet, 0.6 + index * 0.07, 0.82 + index * 0.06);
        if (life <= 0 || life >= 1) return null;
        const [bx, by] = project(cx + offset, cy - 2 + index % 2 * 5, 3 + 9 * life);
        return <circle key={index} cx={bx} cy={by} r={2 + 1.6 * life} fill="#dff4fc" stroke="#ffffff" strokeWidth="0.8" />;
      })}
    </g>
  );
}
