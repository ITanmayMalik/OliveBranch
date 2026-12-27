// Cover users: the orchard hawk that dives in from ahead and carries the olive past the camera.
export type Point3 = readonly [x: number, y: number, z: number];

export interface HawkCamera {
  project: (x: number, y: number, z?: number) => number[];
  /** Larger is closer to the camera. */
  nearness: (x: number, y: number, z: number) => number;
}

export interface HawkPose {
  /** Position of the hawk's body, relative to the olive's spot on the ground. */
  x: number;
  y: number;
  z: number;
  /** Wing angle, nose angle (positive looks down) and sideways roll, in radians. */
  flap: number;
  pitch: number;
  roll: number;
  /** Shadow on the ground, relative to the olive. */
  shadowX: number;
  shadowY: number;
  shadowScale: number;
  carrying: boolean;
}

export const HAWK_SECONDS = 1.3;
export const HAWK_REDUCED_SECONDS = 0.4;
export const HAWK_GRAB = 0.52;
/** How far the olive hangs under the hawk's body. */
export const HAWK_GRIP = 36;

const mix = (from: number, to: number, t: number) => from + (to - from) * t;

/** Gives the hawk's place and wing beat for a moment between 0 (far ahead) and 1 (past the camera). */
export function hawkPose(progress: number): HawkPose {
  const t = Math.max(0, Math.min(1, progress));
  if (t < HAWK_GRAB) {
    const u = t / HAWK_GRAB;
    const left = 1 - u;
    const glide = Math.max(0, Math.min(1, (u - 0.3) / 0.35));
    const flare = Math.max(0, (u - 0.72) / 0.28);
    return {
      x: 150 * left ** 1.6,
      y: -700 * left ** 1.1,
      z: HAWK_GRIP + 215 * left ** 1.3,
      flap: mix(Math.sin(u * 26) * 0.75, 0.3, glide) + flare * 0.55,
      pitch: mix(0.15, 0.5, glide) - flare * 0.95,
      roll: 0.35 * left * Math.min(1, u * 4),
      shadowX: 150 * left ** 1.6,
      shadowY: -560 * left ** 1.15,
      shadowScale: mix(0.55, 1, u),
      carrying: false,
    };
  }
  const v = (t - HAWK_GRAB) / (1 - HAWK_GRAB);
  const away = Math.max(0, (v - 0.12) / 0.88);
  return {
    x: 0,
    y: 860 * away ** 2.1,
    z: HAWK_GRIP + 90 * Math.min(1, away * 1.6) + 500 * away ** 2,
    flap: Math.cos(v * 15) * 0.85,
    pitch: mix(-0.45, -0.1, Math.min(1, v * 2)),
    roll: 0,
    shadowX: 0,
    shadowY: 860 * away ** 2.1,
    shadowScale: mix(1, 0.8, away),
    carrying: true,
  };
}

type Shade = readonly [top: string, side: string, under: string];
interface Part {
  min: Point3;
  max: Point3;
  shade: Shade;
  /** Wing parts swing around the shoulder, tips swing again around the wrist. */
  wing?: 0 | 1 | 2;
}

const BROWN: Shade = ["#8a5733", "#6d4226", "#54321d"];
const DARK: Shade = ["#5d3a22", "#472b19", "#382113"];
const WING: Shade = ["#79492a", "#5f3920", "#a8784f"];
const TIP: Shade = ["#4a2d1a", "#3a2314", "#6d4a30"];
const CREAM: Shade = ["#fff4dc", "#ecd9b4", "#cfb88f"];
const BEAK: Shade = ["#ffc93f", "#e5a21f", "#b87a12"];
const EYE: Shade = ["#23211e", "#23211e", "#23211e"];
const WHITE: Shade = ["#ffffff", "#ffffff", "#e8e8e2"];

// The hawk faces +y, which is towards the player and the camera.
const BODY: Part[] = [
  { min: [-13, -58, 6], max: [13, -46, 9], shade: CREAM },
  { min: [-11, -48, 5], max: [11, -20, 10], shade: DARK },
  { min: [-12, -24, 0], max: [12, 20, 20], shade: BROWN },
  { min: [-9, 18, 1], max: [9, 23, 15], shade: CREAM },
  { min: [-10, 17, 13], max: [10, 36, 31], shade: CREAM },
  { min: [-10.5, 16, 28], max: [10.5, 34, 33], shade: BROWN },
  { min: [-3.5, 36, 17], max: [3.5, 45, 23], shade: BEAK },
  { min: [-3, 41, 12], max: [3, 45, 17], shade: BEAK },
  { min: [-9, 36, 21], max: [-4, 37, 27], shade: WHITE },
  { min: [4, 36, 21], max: [9, 37, 27], shade: WHITE },
  { min: [-7, 37, 21], max: [-4, 38, 25], shade: EYE },
  { min: [4, 37, 21], max: [7, 38, 25], shade: EYE },
];
const TALONS: Part[] = [-8, 4].flatMap((x) => [
  { min: [x, 2, -9], max: [x + 4, 7, 1], shade: BEAK } as Part,
  { min: [x - 2, 0, -13], max: [x + 6, 13, -9], shade: BEAK } as Part,
]);
const WINGS: Part[] = [
  { min: [10, -15, 13], max: [44, 15, 18], shade: WING, wing: 1 },
  { min: [44, -14, 13], max: [70, 11, 17], shade: BROWN, wing: 2 },
  { min: [70, -13, 13], max: [92, -6, 16], shade: TIP, wing: 2 },
  { min: [70, -5, 13], max: [97, 2, 16], shade: TIP, wing: 2 },
  { min: [70, 3, 13], max: [89, 10, 16], shade: TIP, wing: 2 },
  { min: [12, -23, 13], max: [66, -14, 16], shade: TIP, wing: 1 },
];

const SHOULDER = 10;
const WRIST = 44;
const HINGE_Z = 15;

function swing(x: number, z: number, hingeX: number, hingeZ: number, angle: number) {
  const [dx, dz] = [x - hingeX, z - hingeZ];
  return [
    hingeX + dx * Math.cos(angle) - dz * Math.sin(angle),
    hingeZ + dx * Math.sin(angle) + dz * Math.cos(angle),
  ];
}

const FACES = [
  { at: [4, 5, 6, 7], tone: 0 }, { at: [3, 2, 1, 0], tone: 2 },
  { at: [7, 6, 2, 3], tone: 1 }, { at: [5, 4, 0, 1], tone: 2 },
  { at: [6, 5, 1, 2], tone: 1 }, { at: [4, 7, 3, 0], tone: 1 },
] as const;

function area(points: number[][]) {
  return points.reduce((sum, [x, y], index) => {
    const [nx, ny] = points[(index + 1) % points.length];
    return sum + x * ny - nx * y;
  }, 0);
}

/** Draws the hawk as one sorted set of flat faces, so the wings overlap the body correctly. */
export function Hawk({ camera, x, y, pose }: { camera: HawkCamera; x: number; y: number; pose: HawkPose }) {
  const [sinP, cosP, sinR, cosR] = [
    Math.sin(pose.pitch), Math.cos(pose.pitch), Math.sin(pose.roll), Math.cos(pose.roll),
  ];
  const place = (px: number, py: number, pz: number): Point3 => {
    const [rx, rz] = [px * cosR - pz * sinR, px * sinR + pz * cosR];
    return [
      x + pose.x + rx,
      y + pose.y + py * cosP + rz * sinP,
      pose.z + rz * cosP - py * sinP,
    ];
  };
  const faces: { near: number; fill: string; points: number[][] }[] = [];
  const add = (part: Part, side: 1 | -1) => {
    const [a, b] = [part.min, part.max];
    const corners = ([
      [a[0], a[1], a[2]], [b[0], a[1], a[2]], [b[0], b[1], a[2]], [a[0], b[1], a[2]],
      [a[0], a[1], b[2]], [b[0], a[1], b[2]], [b[0], b[1], b[2]], [a[0], b[1], b[2]],
    ] as Point3[]).map(([cx, cy, cz]) => {
      let [wx, wz] = [cx, cz];
      if (part.wing === 2) [wx, wz] = swing(wx, wz, WRIST, HINGE_Z, pose.flap * 0.55);
      if (part.wing) [wx, wz] = swing(wx, wz, SHOULDER, HINGE_Z, pose.flap);
      return place(wx * side, cy, wz);
    });
    const flat = corners.map((corner) => camera.project(...corner));
    for (const face of FACES) {
      const points = face.at.map((index) => flat[index]);
      // Only faces turned towards the camera are drawn. A mirrored wing turns the other way.
      if (area(points) * side <= 0) continue;
      const near = face.at.reduce<number>((sum, index) => sum + camera.nearness(...corners[index]), 0) / 4;
      faces.push({ near, fill: part.shade[face.tone], points });
    }
  };
  [...BODY, ...TALONS].forEach((part) => add(part, 1));
  WINGS.forEach((part) => { add(part, 1); add(part, -1); });
  faces.sort((first, second) => first.near - second.near);
  return (
    <g className="crossing-hawk">
      {faces.map((face, index) => (
        <polygon key={index} fill={face.fill} stroke={face.fill} strokeWidth="0.6" strokeLinejoin="round" points={face.points.join(" ")} />
      ))}
    </g>
  );
}

const SHADOW: readonly (readonly [number, number])[] = [
  [-10, 34], [10, 34], [13, 14], [48, 14], [94, 4], [92, -12], [46, -18], [12, -20], [13, -56],
  [-13, -56], [-12, -20], [-46, -18], [-92, -12], [-94, 4], [-48, 14], [-13, 14],
];

/** The hawk's shadow runs over the ground towards the olive. */
export function HawkShadow({ camera, x, y, pose }: { camera: HawkCamera; x: number; y: number; pose: HawkPose }) {
  const spread = Math.cos(pose.flap);
  return (
    <polygon className="crossing-hawk-shadow" fill="rgba(20,32,16,.34)" points={SHADOW.map(([sx, sy]) => (
      camera.project(x + pose.shadowX + sx * spread * pose.shadowScale, y + pose.shadowY + sy * pose.shadowScale, 0.4)
    )).join(" ")} />
  );
}
