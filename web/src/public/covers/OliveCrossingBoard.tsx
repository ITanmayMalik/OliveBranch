// Renders the crossing terrain and voxel models through an elevated, behind-the-player camera.
import { memo, useId, useMemo } from "react";
import {
  CROSSING, SHAPE, hopRemain, olivePlace, railBarrier, railSignal, vehicleSpan,
  type CrossingDirection, type CrossingLane, type CrossingVehicle, type CrossingWorld,
} from "./olive-crossing";
import { OLIVE_CHARACTERS, type OliveCharacter } from "./olive-crossing-characters";
import { EndingEffects, THROW, endingAct, type CrossingEnding, type OliveAct } from "./olive-crossing-endings";
import { HAWK_GRIP, Hawk, HawkShadow, hawkPose } from "./olive-crossing-hawk";

export interface CrossingHopAnimation {
  direction: CrossingDirection;
  progress: number;
  offsetX: number;
  offsetY: number;
  blocked?: boolean;
}

export interface CrossingPlayerPose {
  dx: number;
  dy: number;
  jumpZ: number;
  bobZ: number;
  stretchZ: number;
  squashXY: number;
  leanX: number;
  leanY: number;
  stride: number;
  shadowScale: number;
}

export const HOP_DURATION_SECONDS = 0.14;

export function computePlayerPose(
  anim: CrossingHopAnimation | null | undefined,
  hop: number,
  riding: boolean,
  clockSeconds = 0,
): CrossingPlayerPose {
  if (!anim) {
    return {
      dx: 0,
      dy: 0,
      jumpZ: 0,
      bobZ: riding ? Math.sin(clockSeconds * 4.5) * 1.1 : 0,
      stretchZ: 1,
      squashXY: 1,
      leanX: 0,
      leanY: 0,
      stride: 0,
      shadowScale: 1,
    };
  }
  const t = Math.max(0, Math.min(1, anim.progress));
  const remain = hopRemain(t);
  const arc = Math.sin(t * Math.PI);
  const peakHeight = anim.blocked ? 7 : 20;
  const jumpZ = arc * peakHeight;

  let stretchZ = 1;
  let squashXY = 1;
  if (t < 0.2) {
    const k = t / 0.2;
    stretchZ = 1 - 0.12 * Math.sin(k * Math.PI);
    squashXY = 1 + 0.08 * Math.sin(k * Math.PI);
  } else if (t < 0.82) {
    const k = (t - 0.2) / 0.62;
    const mid = Math.sin(k * Math.PI);
    stretchZ = 1 + 0.14 * mid;
    squashXY = 1 - 0.06 * mid;
  } else {
    const k = (t - 0.82) / 0.18;
    const land = Math.sin(k * Math.PI);
    stretchZ = 1 - 0.1 * land;
    squashXY = 1 + 0.08 * land;
  }

  const leanAmt = arc * (anim.blocked ? 2.5 : 4.2);
  const leanX =
    anim.direction === "left" ? -leanAmt : anim.direction === "right" ? leanAmt : 0;
  const leanY =
    anim.direction === "up" ? -leanAmt : anim.direction === "down" ? leanAmt : 0;
  const strideSign = hop % 2 === 0 ? 1 : -1;
  const stride = arc * strideSign * (anim.blocked ? 1.5 : 4.5);

  return {
    dx: anim.offsetX * CELL * remain || 0,
    dy: anim.offsetY * CELL * remain || 0,
    jumpZ,
    bobZ: 0,
    stretchZ,
    squashXY,
    leanX,
    leanY,
    stride,
    shadowScale: Math.max(0.55, 1 - (jumpZ / 20) * 0.35),
  };
}

const CELL = CROSSING.cell;
const WORLD_WIDTH = CROSSING.columns * CELL;
const FOCUS_Y = (CROSSING.rows - CROSSING.rearRows - 0.5) * CELL;

const DISTANCE = 1290;
const FOCAL_LENGTH = 1300;
const PITCH = 0.7;
const TILT = Math.sqrt(1 - PITCH ** 2);
const groundY = (away: number) => FOCAL_LENGTH * away * PITCH / (DISTANCE - TILT * away);
/** The picture goes from eight and a half lanes ahead of the olive to four and a half lanes behind it. */
const VIEW_TOP = groundY(-8.5 * CELL);
const VIEW_HEIGHT = groundY(4.5 * CELL) - VIEW_TOP;
/** A narrow board steps back until this much fits, and then shows more lanes too. */
const MIN_VIEW_WIDTH = 295;
/** A very flat board moves closer instead of showing empty land. */
const MAX_VIEW_WIDTH = 1200;
/** Space kept between the olive and the side of the picture. */
const EDGE_ROOM = 36;
/** The same at the first and last column, where land and trees beside the grove come into view. */
const LAND_ROOM = 90;
/** The crossing lights stand here: the middle of the track, between two columns. */
export const SIGNAL_X = WORLD_WIDTH / 2;
export const SIGNAL_LAMP = { apart: 8.2, z: 39, radius: 6.4 };
export const SIGNAL_HALF_WIDTH = 17;
/** On a narrow board two more lights stand this far to the left and right of the middle. */
const SIGNAL_APART = 5 * CELL;

function crossingView(aspectRatio: number) {
  const width = Math.max(MIN_VIEW_WIDTH, Math.min(MAX_VIEW_WIDTH, VIEW_HEIGHT * aspectRatio));
  const height = width / aspectRatio;
  return { width, height, top: VIEW_TOP * height / VIEW_HEIGHT };
}

/** How far the middle of the picture may move away from the middle of the grove. */
const mostAside = (width: number) => Math.max(0, (CROSSING.columns - 1) * CELL / 2 - width / 2 + LAND_ROOM);

/** The places of the railway lights. They never move. One is enough when the board always shows the middle. */
export function signalPlaces(aspectRatio: number) {
  const { width } = crossingView(aspectRatio);
  const middleInView = mostAside(width) + SIGNAL_HALF_WIDTH * 1.2 <= width / 2;
  return middleInView ? [SIGNAL_X] : [SIGNAL_X - SIGNAL_APART, SIGNAL_X, SIGNAL_X + SIGNAL_APART];
}

/** The picture centers that keep the olive `room` away from the sides, without showing much land outside. */
export function centerRange(playerColumn: number, aspectRatio: number, room = EDGE_ROOM) {
  const { width } = crossingView(aspectRatio);
  const most = mostAside(width);
  const x = (Math.max(0, Math.min(CROSSING.columns - 1, playerColumn)) + 0.5) * CELL;
  const inside = (value: number) => Math.max(SIGNAL_X - most, Math.min(SIGNAL_X + most, value));
  return [inside(x - width / 2 + room), inside(x + width / 2 - room)] as const;
}

/**
 * `lead` is how many lanes the olive is ahead of its resting place. Sideways the picture stays at `wanted`
 * unless the olive would come too close to a side.
 */
export function crossingCamera(playerColumn: number, aspectRatio: number, lead = 0, wanted = WORLD_WIDTH / 2) {
  const { width, height, top } = crossingView(aspectRatio);
  const [low, high] = centerRange(playerColumn, aspectRatio);
  const center = Math.max(low, Math.min(high, wanted));
  const focus = FOCUS_Y + lead * CELL;
  const depthAt = (y: number, z = 0) => Math.max(70, DISTANCE - TILT * (y - focus) - PITCH * z);
  const project = (x: number, y: number, z = 0) => {
    const scale = FOCAL_LENGTH / depthAt(y, z);
    return [(x - center) * scale, ((y - focus) * PITCH - z * TILT) * scale];
  };
  const unproject = (x: number, y: number) => {
    const offset = y * DISTANCE / (FOCAL_LENGTH * PITCH + y * TILT);
    return { x: center + x * (DISTANCE - TILT * offset) / FOCAL_LENGTH, y: focus + offset };
  };
  return {
    project,
    unproject,
    nearness: (_x: number, y: number, z: number) => -depthAt(y, z),
    top,
    width,
    height,
    /** First and last world position across the lanes that the picture shows. */
    far: unproject(0, top).y,
    near: unproject(0, top + height).y,
    /** Part of a lane that is in the picture, with room for tall things beside it. */
    across: (y: number) => {
      const reach = width / 2 * depthAt(y) / FOCAL_LENGTH + CELL;
      return [center - reach, center + reach] as const;
    },
  };
}

type Camera = ReturnType<typeof crossingCamera>;
type Project = Camera["project"];
type FaceColors = readonly [top: string, front: string, side: string];

function Ground({ project, x, y, width, depth, fill, z = 0 }: {
  project: Project; x: number; y: number; width: number; depth: number; fill: string; z?: number;
}) {
  return <polygon fill={fill} points={[
    project(x, y, z), project(x + width, y, z),
    project(x + width, y + depth, z), project(x, y + depth, z),
  ].join(" ")} />;
}

function Box({ project, x, y, z = 0, width, depth, height, colors }: {
  project: Project; x: number; y: number; z?: number;
  width: number; depth: number; height: number; colors: FaceColors;
}) {
  const a = project(x, y, z + height);
  const b = project(x + width, y, z + height);
  const c = project(x + width, y + depth, z + height);
  const d = project(x, y + depth, z + height);
  const [frontLeft, frontRight] = [project(x, y + depth, z), project(x + width, y + depth, z)];
  const side = (a[0] + b[0]) / 2 < 0
    ? [b, c, frontRight, project(x + width, y, z)]
    : [a, d, frontLeft, project(x, y, z)];
  return (
    <g>
      <polygon fill={colors[2]} points={side.join(" ")} />
      <polygon fill={colors[1]} points={[d, c, frontRight, frontLeft].join(" ")} />
      <polygon fill={colors[0]} points={[a, b, c, d].join(" ")} />
    </g>
  );
}

const BARK = ["#ac7f56", "#805431", "#5f3d25"] as const;
const LEAVES = ["#9ac667", "#6c9b46", "#537937"] as const;
const STONE = ["#b5b9a8", "#878d7e", "#696d63"] as const;
const WINDOW = ["#cde8ea", "#91c2cf", "#6b9ba9"] as const;
const TIRE = ["#454647", "#282a2b", "#181b1c"] as const;
const GOLD = ["#ffe47b", "#dda522", "#b07814"] as const;
const CAR: FaceColors[] = [
  ["#f57963", "#d24c41", "#a23a30"], ["#66b9e1", "#398bbb", "#246386"],
  ["#ffe282", "#d3a338", "#b38323"], ["#faf5da", "#c6c7b8", "#a5ab9d"],
];

const Tree = memo(function Tree({ project, x, y, rock }: { project: Project; x: number; y: number; rock: boolean }) {
  return rock ? (
    <Box project={project} x={x - 12} y={y - 10} width={24} depth={21} height={11} colors={STONE} />
  ) : (
    <>
      <Ground project={project} x={x - 15} y={y - 8} width={31} depth={27} fill="#829f48" />
      <Box project={project} x={x - 5} y={y - 5} width={10} depth={10} height={21} colors={BARK} />
      <Box project={project} x={x - 17} y={y - 15} z={15} width={34} depth={31} height={23} colors={LEAVES} />
      <Box project={project} x={x - 12} y={y - 11} z={38} width={24} depth={22} height={11} colors={LEAVES} />
    </>
  );
});

/** Ground of one lane. It is only redrawn when the camera moves. */
const LaneGround = memo(function LaneGround({ camera, row, id, type }: {
  camera: Camera; row: number; id: number; type: CrossingLane["type"];
}) {
  const { project } = camera;
  const y = row * CELL;
  const [left, right] = camera.across(y);
  const [grass, water, rail] = [type === "grass", type === "water", type === "rail"];
  const fill = grass ? (id % 2 ? "#a9cd69" : "#b7d778") : water ? "#52a4cf" : rail ? "#8e7861" : "#525962";
  // Repeats a mark over the visible width, always at the same places in the world.
  const marks = (step: number) => Array.from(
    { length: Math.ceil((right - left) / step) + 1 },
    (_, index) => (Math.floor(left / step) + index) * step,
  );
  return (
    <g className="crossing-lane">
      <Ground project={project} x={left} y={y} width={right - left} depth={CELL + 0.4} fill={fill} />
      {grass && marks(CELL).map((x) => (x / CELL + id) % 2 === 0 && (
        <Ground key={x} project={project} x={x} y={y} width={CELL} depth={CELL} fill="rgba(255,255,230,.08)" />
      ))}
      {row > 0 && <Ground project={project} x={left} y={y} width={right - left} depth={3}
        fill={grass ? "#829f49" : water ? "#398ab7" : rail ? "#77634e" : "#414951"} />}
      {type === "road" && marks(40).map((x) => (
        <Ground key={x} project={project} x={x} y={y + 24} width={19} depth={2.3} fill="#dedac9" />
      ))}
      {rail && marks(24).map((x) => <Ground key={x} project={project} x={x} y={y + 5} width={5} depth={40} fill="#65513c" />)}
      {rail && [12, 36].map((offset) => (
        <Ground key={offset} project={project} x={left} y={y + offset} width={right - left} depth={3} fill="#d0d2c7" />
      ))}
      {!water && [0, WORLD_WIDTH].map((x) => <Ground key={x} project={project} x={x - 1.5} y={y} width={3} depth={CELL} fill="#253b2533" />)}
    </g>
  );
});

const CONCRETE = ["#c9ccc4", "#a4a89f", "#83877f"] as const;
const STEEL = ["#5b646a", "#3d454b", "#2b3237"] as const;
const BOARD = ["#33393d", "#15191c", "#0e1113"] as const;
const EDGE = ["#ffffff", "#eef0ec", "#c3c7c1"] as const;

/** A flat strip that stands upright, facing the player, at any angle around its start. */
function Strip({ project, x, y, z, angle, from, to, thick, fill }: {
  project: Project; x: number; y: number; z: number; angle: number;
  from: number; to: number; thick: number; fill: string;
}) {
  const [cos, sin] = [Math.cos(angle), Math.sin(angle)];
  const at = (along: number, across: number) => project(x + along * cos - across * sin, y, z + along * sin + across * cos);
  return <polygon fill={fill} points={[
    at(from, thick / 2), at(to, thick / 2), at(to, -thick / 2), at(from, -thick / 2),
  ].join(" ")} />;
}

const ARM_LENGTH = 62;
const ARM_BANDS = 6;

/**
 * Level-crossing signal in the middle of the track: mast, backboard with two hooded lamps, crossbuck and barrier.
 * It stands still in the world and its lamps take turns before a train.
 */
function RailSignal({ project, x, y, on, barrier, blink }: {
  project: Project; x: number; y: number; on: boolean; barrier: number; blink: 0 | 1 | null;
}) {
  const { apart, z, radius } = SIGNAL_LAMP;
  const half = SIGNAL_HALF_WIDTH;
  const face = y + 4.2;
  const disc = (cx: number, r: number, depth = face) => Array.from({ length: 20 }, (_, index) => {
    const turn = index / 20 * Math.PI * 2;
    return project(cx + Math.cos(turn) * r, depth, z + Math.sin(turn) * r);
  }).join(" ");
  // The hood is a short half tube over the lamp.
  const arc = (cx: number, depth: number) => Array.from({ length: 11 }, (_, index) => {
    const turn = (0.02 + index / 10 * 0.96) * Math.PI;
    return project(cx + Math.cos(turn) * (radius + 0.9), depth, z + Math.sin(turn) * (radius + 0.9));
  });
  const angle = (1 - barrier) * 1.42;
  return (
    <g className="crossing-signal" data-signal={on ? "on" : "off"}>
      <Box project={project} x={x - 7} y={y - 5} width={14} depth={11} height={4} colors={CONCRETE} />
      <Box project={project} x={x - 1.7} y={y - 1.7} z={4} width={3.4} depth={3.4} height={60} colors={STEEL} />
      <Box project={project} x={x - 4} y={y - 3} z={4} width={8} depth={6} height={10} colors={STEEL} />
      <Strip project={project} x={x} y={y + 3.2} z={11} angle={angle} from={-11} to={-4} thick={5} fill="#2b3237" />
      {Array.from({ length: ARM_BANDS }, (_, index) => (
        <Strip key={index} project={project} x={x} y={y + 3.2} z={11} angle={angle}
          from={index * ARM_LENGTH / ARM_BANDS} to={(index + 1) * ARM_LENGTH / ARM_BANDS} thick={2.8}
          fill={index % 2 ? "#f4f4ef" : "#c9271f"} />
      ))}
      <Box project={project} x={x - half} y={y + 1.8} z={z - 9.4} width={half * 2} depth={1.2} height={18.8} colors={EDGE} />
      <Box project={project} x={x - half + 1} y={y + 3} z={z - 8.4} width={half * 2 - 2} depth={1.2} height={16.8} colors={BOARD} />
      {([-1, 1] as const).map((side, index) => {
        const cx = x + side * apart;
        const lit = on && (blink === null || blink === index);
        return (
          <g key={side} data-lamp={lit ? "on" : "off"}>
            <polygon points={disc(cx, radius)} fill={lit ? "#ff2a1f" : "#4d1512"} />
            {lit && <polygon points={disc(cx, radius * 0.72)} fill="#ff7466" />}
            {lit && <polygon points={disc(cx, radius * 0.52)} fill="#ff2a1f" />}
            <polygon points={[...arc(cx, face), ...arc(cx, face + 3.2).reverse()].join(" ")} fill="#3a4247" />
          </g>
        );
      })}
      {([-1, 1] as const).map((side) => (
        <g key={side}>
          <Strip project={project} x={x} y={y + 2.4} z={60.8} angle={side * 0.72} from={-15} to={15} thick={4.6} fill="#a9ada6" />
          <Strip project={project} x={x} y={y + 2.4} z={62} angle={side * 0.72} from={-15} to={15} thick={4.6} fill="#c9271f" />
          <Strip project={project} x={x} y={y + 2.5} z={62} angle={side * 0.72} from={-10.5} to={10.5} thick={4.6} fill="#f7f7f2" />
        </g>
      ))}
    </g>
  );
}

function Vehicle({ project, vehicle, direction, row }: {
  project: Project; vehicle: CrossingVehicle; direction: number; row: number;
}) {
  const [from, to] = vehicleSpan(vehicle);
  const x = from * CELL;
  const width = (to - from) * CELL;
  const y = row * CELL + SHAPE.vehicle.from * CELL;
  const depth = (SHAPE.vehicle.to - SHAPE.vehicle.from) * CELL;
  const train = vehicle.kind === "train";
  const tractor = vehicle.kind === "tractor";
  const truck = vehicle.kind === "truck" || vehicle.kind === "semi";
  const cars = train ? Math.max(2, Math.floor(vehicle.width)) : 1;
  const colors = train ? BARK : CAR[(vehicle.colorVariant ?? 0) % CAR.length];
  const cab = Math.min(width * 0.38, 24);
  const facingX = direction === 1 ? x + width - cab - 4 : x + 4;
  return (
    <g>
      {Array.from({ length: cars }, (_, i) => {
        const length = width / cars;
        const carX = x + length * i;
        return (
          <g key={i}>
            <Box project={project} x={carX + 4} y={y + 2} width={length - 10} depth={depth - 4} height={7} colors={TIRE} />
            <Box project={project} x={carX} y={y} z={5} width={length - (i < cars - 1 ? 3 : 0)} depth={depth} height={train ? 25 : 12} colors={colors} />
            {train && <Box project={project} x={carX + 4} y={y + depth - 1} z={18} width={length - 12} depth={2} height={7} colors={WINDOW} />}
          </g>
        );
      })}
      {!train && [0, 1].map((part) => part === 0 ? (
        truck && <Box key="load" project={project} x={direction === 1 ? x + 2 : x + cab + 6} y={y + 1} z={15} width={width - cab - 8} depth={depth - 2} height={17} colors={BARK} />
      ) : (
        <g key="cab">
          <Box project={project} x={facingX} y={y + 4} z={17} width={cab} depth={depth - 8} height={tractor ? 19 : 11} colors={WINDOW} />
          <Box project={project} x={facingX - 1} y={y + 3} z={tractor ? 36 : 28} width={cab + 2} depth={depth - 6} height={3} colors={colors} />
        </g>
      ))}
    </g>
  );
}

const EYE_WHITE: FaceColors = ["#ffffff", "#f2f5f0", "#dfe5dd"] as const;

function Player({ project, x, y, character, facing, hop, hopAnim, clockSeconds, riding, act }: {
  project: Project; x: number; y: number; character: OliveCharacter;
  facing: CrossingDirection; hop: number; hopAnim?: CrossingHopAnimation | null;
  clockSeconds: number; riding: boolean;
  /** Replaces the normal pose while the hawk has it or a run ends. */
  act?: OliveAct | null;
}) {
  const clipId = useId();
  const feet: FaceColors = [character.footFill, character.footFill, character.stroke];
  const body: FaceColors = [character.bodyTop, character.bodyFront, character.bodySide];
  const crest: FaceColors = [character.crestFill, character.crestFill, character.crestDark];
  const pose = computePlayerPose(act ? null : hopAnim, hop, riding && !act, clockSeconds);
  const { wide, tall } = act ?? { wide: 1, tall: 1 };
  const rx = x + pose.dx + (act?.dx ?? 0);
  const ry = y + pose.dy + (act?.dy ?? 0);
  const baseZ = act ? act.z : riding ? 8 : 0;
  const z = baseZ + pose.jumpZ + pose.bobZ;

  const sideways = facing === "left" || facing === "right";
  const bodyW = (sideways ? SHAPE.olive.depth : SHAPE.olive.width) * CELL * pose.squashXY * wide;
  const bodyD = (sideways ? SHAPE.olive.width : SHAPE.olive.depth) * CELL * pose.squashXY * wide;
  const bodyH = 23 * pose.stretchZ * tall;
  const bodyZ = z + 5 * tall;
  const footH = 6 * tall;
  const crestH = (character.id === "chef" ? 12 : 6) * pose.stretchZ * tall;
  const crestShiftX = facing === "left" ? -2.2 : facing === "right" ? 2.2 : 0;
  const crestShiftY = facing === "up" ? -2.2 : facing === "down" ? 2.2 : 0;
  const bx = rx + pose.leanX * 0.45;
  const by = ry + pose.leanY * 0.45;
  const cx = rx + pose.leanX + crestShiftX;
  const cy = ry + pose.leanY + crestShiftY;
  const eyeZ = bodyZ + bodyH * 0.46;
  const shadowW = 24 * pose.shadowScale;
  const shadowD = 20 * pose.shadowScale;
  const footOffsetX = facing === "left" ? -9 : facing === "right" ? -6 : 0;
  const footOffsetY = facing === "up" ? -8 : -5;

  // Turns around the middle of the body, and is cut off where the water starts.
  const [turnX, turnY] = project(rx, ry, z + 16);
  const [, waterline] = project(rx, ry + 9, 0);
  const flat = tall < 0.5;
  return (
    <g
      className={`crossing-player${riding ? " crossing-player-riding" : ""}`}
      data-world-x={x}
      data-world-y={y}
      data-facing={facing}
      clipPath={act?.sinking ? `url(#${clipId})` : undefined}
    >
      {act?.sinking && <clipPath id={clipId}><rect x={turnX - 200} y={waterline - 400} width={400} height={400} /></clipPath>}
      <g transform={act?.spin ? `rotate(${act.spin} ${turnX} ${turnY})` : undefined}>
      {(!act || act.shadow) && (
        <Ground
          project={project}
          x={rx - shadowW / 2}
          y={ry - shadowD / 2 + 2}
          z={baseZ + 0.15}
          width={shadowW}
          depth={shadowD}
          fill={`rgba(26,39,21,${(0.24 * pose.shadowScale).toFixed(2)})`}
        />
      )}
      {sideways ? (
        <>
          <Box
            project={project}
            x={rx + footOffsetX + pose.stride}
            y={ry - 9}
            z={z}
            width={15}
            depth={7}
            height={footH}
            colors={feet}
          />
          <Box
            project={project}
            x={rx + footOffsetX - pose.stride}
            y={ry + 2}
            z={z}
            width={15}
            depth={7}
            height={footH}
            colors={feet}
          />
        </>
      ) : (
        <>
          <Box
            project={project}
            x={rx - 10}
            y={ry + footOffsetY + pose.stride}
            z={z}
            width={8}
            depth={15}
            height={footH}
            colors={feet}
          />
          <Box
            project={project}
            x={rx + 2}
            y={ry + footOffsetY - pose.stride}
            z={z}
            width={8}
            depth={15}
            height={footH}
            colors={feet}
          />
        </>
      )}
      <Box
        project={project}
        x={bx - bodyW / 2}
        y={by - bodyD / 2}
        z={bodyZ}
        width={bodyW}
        depth={bodyD}
        height={bodyH}
        colors={body}
      />
      <Box
        project={project}
        x={cx - 5}
        y={cy - 4.5}
        z={bodyZ + bodyH}
        width={10}
        depth={9}
        height={crestH}
        colors={crest}
      />
      {flat && [-9, 3].map((offset) => (
        <g key={offset}>
          <Box project={project} x={rx + offset} y={ry + 5} z={bodyZ + bodyH} width={6.5} depth={7} height={0.8} colors={EYE_WHITE} />
          <Box project={project} x={rx + offset + 2} y={ry + 8} z={bodyZ + bodyH + 0.8} width={3} depth={3} height={0.4} colors={TIRE} />
        </g>
      ))}
      {!flat && facing === "down" && [-6.8, 2.2].map((offset) => (
        <g key={offset}>
          <Box project={project} x={bx + offset} y={by + bodyD / 2 - 0.4} z={eyeZ} width={4.6} depth={1.6} height={5.2} colors={EYE_WHITE} />
          <Box project={project} x={bx + offset + 1.1} y={by + bodyD / 2 + 0.7} z={eyeZ + 0.9} width={2.4} depth={1.1} height={3.2} colors={TIRE} />
        </g>
      ))}
      {!flat && facing === "left" && (
        <g>
          <Box project={project} x={bx - bodyW / 2 - 1.5} y={by - 3.5} z={eyeZ} width={1.8} depth={5} height={5} colors={EYE_WHITE} />
          <Box project={project} x={bx - bodyW / 2 - 2.2} y={by - 2.3} z={eyeZ + 0.9} width={1.1} depth={2.6} height={3} colors={TIRE} />
          <Box project={project} x={bx - bodyW / 2 + 1.2} y={by + bodyD / 2 - 0.5} z={eyeZ} width={4.4} depth={1.5} height={4.8} colors={EYE_WHITE} />
          <Box project={project} x={bx - bodyW / 2 + 1.4} y={by + bodyD / 2 + 0.6} z={eyeZ + 0.9} width={2.2} depth={1.1} height={3} colors={TIRE} />
        </g>
      )}
      {!flat && facing === "right" && (
        <g>
          <Box project={project} x={bx + bodyW / 2 - 0.3} y={by - 3.5} z={eyeZ} width={1.8} depth={5} height={5} colors={EYE_WHITE} />
          <Box project={project} x={bx + bodyW / 2 + 1.1} y={by - 2.3} z={eyeZ + 0.9} width={1.1} depth={2.6} height={3} colors={TIRE} />
          <Box project={project} x={bx + bodyW / 2 - 5.6} y={by + bodyD / 2 - 0.5} z={eyeZ} width={4.4} depth={1.5} height={4.8} colors={EYE_WHITE} />
          <Box project={project} x={bx + bodyW / 2 - 3.6} y={by + bodyD / 2 + 0.6} z={eyeZ + 0.9} width={2.2} depth={1.1} height={3} colors={TIRE} />
        </g>
      )}
      </g>
    </g>
  );
}

const COLUMNS = CROSSING.columns;
/** Trees just outside the playable columns show where the grove ends. */
function borderTrees(id: number, left: number, right: number) {
  const columns: number[] = [];
  for (let away = 1; away <= 14; away++) {
    for (const col of [-away, COLUMNS - 1 + away]) {
      const x = (col + 0.5) * CELL;
      if (x < left || x > right) continue;
      const planted = away <= 2 ? (id + away) % 2 === 0 : (id * 37 + (col + 40) * 73) % 19 < 7;
      if (planted) columns.push(col);
    }
  }
  return columns;
}

export default function CrossingBoard({
  aspectRatio, hop, hopAnim = null, clockSeconds = 0, world, character = OLIVE_CHARACTERS[0], facing = "up",
  hawk = null, ending = null, calm = false, lead = 0, center,
}: {
  aspectRatio: number; hop: number; hopAnim?: CrossingHopAnimation | null; clockSeconds?: number;
  world: CrossingWorld; character?: OliveCharacter; facing?: CrossingDirection;
  /** Progress of the hawk's dive from 0 to 1, or null when it is away. */
  hawk?: number | null;
  /** How the run is ending, or how it ended. */
  ending?: CrossingEnding | null;
  /** Where the camera is, see olive-crossing-camera. */
  lead?: number;
  center?: number;
  /** True for people who asked for less motion. */
  calm?: boolean;
}) {
  const camera = useMemo(
    () => crossingCamera(world.playerColumn, aspectRatio, lead, center),
    [world.playerColumn, aspectRatio, lead, center],
  );
  const { project, top, width, height } = camera;
  const playerX = (world.playerColumn + 0.5) * CELL;
  const playerY = (world.playerRow + 0.5) * CELL;
  const lanes = world.lanes;
  const taken = world.over && world.deathReason === "eagle";
  const pose = hawk === null || taken ? null : hawkPose(hawk);
  const riding = (lane: CrossingLane) => lane.type === "water" && lane.waterStyle === "logs";
  const blink = calm ? null : ((Math.floor(clockSeconds / 0.32) % 2) as 0 | 1);
  const standing = lanes[world.playerRow];
  const landed = ending && !hopAnim ? ending : null;
  // A thrown olive must land inside the picture.
  const [thrown] = project(playerX, playerY + 86);
  const thrownScale = project(playerX + 1, playerY + 86)[0] - thrown;
  const reach = Math.max(15, Math.min(THROW, (width / 2 - 34 - thrown * standing.direction) / thrownScale));
  const act: OliveAct | null = pose?.carrying
    ? { ...endingAct("traffic", 0), dx: pose.x, dy: pose.y, z: Math.max(0.1, pose.z - HAWK_GRIP), shadow: false }
    : landed && endingAct(landed.kind, landed.progress, standing.direction, reach, landed);
  // In the air it is drawn over everything. A flat olive lies under the vehicle that ran over it.
  const flying = Boolean(pose?.carrying) || landed?.kind === "train";
  const flattened = landed?.kind === "traffic";
  // It belongs to the lane it is really over, also in the middle of a hop.
  const place = olivePlace({ ...world, hop: hopAnim ? { ...hopAnim, seconds: 1 } : undefined });
  const playerRow = flattened ? world.playerRow + Math.round((landed.laneY ?? 0) / CELL) : Math.floor(place.y);
  const player = (
    <Player key="player" project={project} x={playerX} y={playerY} character={character} act={act}
      facing={facing} hop={hop} hopAnim={hopAnim} clockSeconds={clockSeconds} riding={riding(standing)} />
  );
  const fromMiddle = (column: number) => Math.abs(project(column * CELL, playerY)[0]);
  // Lanes outside the picture are not drawn. Tall things just below it still reach in.
  const hidden = (row: number) => (row + 1) * CELL < camera.far || row * CELL > camera.near + CELL * 1.5;
  return (
    <svg viewBox={`${-width / 2} ${top} ${width} ${height}`} aria-hidden="true">
      <rect x={-width / 2} y={top} width={width} height={height} fill="#a8c66f" />
      <g className="crossing-ground">
        {lanes.map((lane, row) => !hidden(row) && <LaneGround key={lane.id} camera={camera} row={row} id={lane.id} type={lane.type} />)}
      </g>
      {pose && <HawkShadow camera={camera} x={playerX} y={playerY} pose={pose} />}
      {lanes.map((lane, row) => {
        if (hidden(row)) return null;
        const y = row * CELL;
        const mine = row === playerRow && !taken && !flying;
        const [left, right] = camera.across(y + CELL / 2);
        const obstacles = lane.type === "grass" ? [...borderTrees(lane.id, left, right), ...(lane.obstacles ?? [])].sort((first, second) => fromMiddle(second + 0.5) - fromMiddle(first + 0.5)) : [];
        return (
          <g key={lane.id}>
            {obstacles.map((col) => <Tree key={col} project={project} x={(col + 0.5) * CELL} y={y + 25}
              rock={col >= 0 && col < COLUMNS && (col * 3 + lane.id) % 5 === 0} />)}
            {lane.type === "water" && (riding(lane) ? lane.logs?.map((log) =>
              <Box key={log.id} project={project} x={log.x * CELL} y={y + SHAPE.log.from * CELL} width={log.width * CELL} depth={(SHAPE.log.to - SHAPE.log.from) * CELL} height={8} colors={BARK} />
            ) : lane.pads.map((col) =>
              <Box key={col} project={project} x={(col + SHAPE.pad.inset) * CELL} y={y + SHAPE.pad.from * CELL} width={(1 - SHAPE.pad.inset * 2) * CELL} depth={(SHAPE.pad.to - SHAPE.pad.from) * CELL} height={4} colors={LEAVES} />
            ))}
            {(lane.coins ?? []).map((col) =>
              <Box key={col} project={project} x={col * CELL + 18} y={y + 19} width={14} depth={13} height={8} colors={GOLD} />
            )}
            {lane.type === "rail" && signalPlaces(aspectRatio).map((x) => (
              <RailSignal key={x} project={project} x={x} y={y + 5} on={railSignal(lane) !== "green"} barrier={railBarrier(lane)} blink={blink} />
            ))}
            {mine && flattened && player}
            {/* From the sides to the middle, which is closest to the camera. */}
            {[
              ...lane.vehicles.map((vehicle) => ({
                x: vehicle.x + vehicle.width / 2,
                item: <Vehicle key={vehicle.id} project={project} vehicle={vehicle} row={row} direction={lane.direction} />,
              })),
              ...(mine && !flattened ? [{ x: place.x, item: player }] : []),
            ].sort((first, second) => fromMiddle(second.x) - fromMiddle(first.x)).map(({ item }) => item)}
            {row === playerRow && landed && (
              <EndingEffects project={project} x={playerX + (landed.from?.dx ?? 0)} y={playerY + (landed.laneY ?? 0)} ending={landed} away={standing.direction} reach={reach} />
            )}
          </g>
        );
      })}
      {flying && !taken && player}
      {pose && <Hawk camera={camera} x={playerX} y={playerY} pose={pose} />}
    </svg>
  );
}
