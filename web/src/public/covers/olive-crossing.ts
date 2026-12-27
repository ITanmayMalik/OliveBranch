// Cover users: calculates lanes, traffic, obstacles, moving logs, coins, and collisions for Olive Crossing.
export const CROSSING = {
  columns: 18,
  rows: 30,
  rearRows: 12,
  cell: 50,
};

/**
 * Sizes of everything that can touch, in cells. The board draws with them and the rules measure with them,
 * so a hit is always what the player sees. Positions across a lane count from its far edge.
 */
export const SHAPE = {
  /** The olive is a little wider than deep. `hit` is its square hitbox, smaller than both, so turning never matters. */
  olive: { width: 0.44, depth: 0.38, hit: 0.36 },
  /** Bodywork without wheels and shadow. `inset` is left free at both ends of a vehicle. */
  vehicle: { inset: 0.06, from: 0.24, to: 0.84 },
  log: { from: 0.26, to: 0.74 },
  pad: { inset: 0.16, from: 0.22, to: 0.78 },
};

export type CrossingDirection = "up" | "down" | "left" | "right";
export type CrossingVehicleKind = "car" | "tractor" | "truck" | "semi" | "train";
export type CrossingDeathReason = "traffic" | "train" | "water" | "eagle";

export interface CrossingVehicle {
  id: number;
  x: number;
  width: number;
  kind: CrossingVehicleKind;
  speed: number;
  colorVariant?: number;
}

export interface CrossingLog {
  id: number;
  x: number;
  width: number;
}

export interface CrossingLane {
  id: number;
  type: "grass" | "road" | "rail" | "water";
  direction: 1 | -1;
  vehicles: CrossingVehicle[];
  pads: number[];
  waterStyle?: "lilypads" | "logs";
  logs?: CrossingLog[];
  logSpeed?: number;
  obstacles?: number[];
  coins?: number[];
  spawnIn: number;
  spawnCount: number;
}

export interface CrossingWorld {
  lanes: CrossingLane[];
  playerColumn: number;
  playerRow: number;
  position: number;
  score: number;
  nextLaneId: number;
  over: boolean;
  coinsCollected: number;
  coinJustCollected?: boolean;
  deathReason?: CrossingDeathReason;
  /** A hop in the air. The rules use where the olive really is, not only where it will land. */
  hop?: CrossingHop;
  /** The lane whose vehicle hit the olive. */
  hitRow?: number;
}

export interface CrossingHop {
  /** Way still to go at the start of the hop, in cells. */
  offsetX: number;
  offsetY: number;
  progress: number;
  seconds: number;
}

/** Share of a hop's way that is left. The drawing uses the same curve. */
export const hopRemain = (progress: number) => (1 - Math.max(0, Math.min(1, progress))) ** 2;

/** The middle of the olive on the ground, in cells. */
export function olivePlace(world: CrossingWorld) {
  const remain = world.hop ? hopRemain(world.hop.progress) : 0;
  return {
    x: world.playerColumn + 0.5 + (world.hop?.offsetX ?? 0) * remain,
    y: world.playerRow + 0.5 + (world.hop?.offsetY ?? 0) * remain,
  };
}

/** The ends of a vehicle's bodywork along its lane, in cells. */
export const vehicleSpan = (vehicle: { x: number; width: number }) =>
  [vehicle.x + SHAPE.vehicle.inset, vehicle.x + vehicle.width - SHAPE.vehicle.inset] as const;

const SAFE_CORRIDORS = new Set([
  Math.floor(CROSSING.columns / 3),
  Math.floor(CROSSING.columns / 2),
  Math.floor((CROSSING.columns * 2) / 3),
]);

// Keeps moving objects inside the board when they pass an edge.
const wrap = (value: number, length: number) =>
  ((value % length) + length) % length;

// Replaces an invalid random value so lane generation always stays within range.
const validRandom = (random: () => number) => {
  const value = random();
  return Number.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0.5;
};

// Trains on one track start 3 to 5 seconds apart, a new random time after each.
const nextTrainIn = (random: () => number) => 3 + validRandom(random) * 2;

const vehicleWidth = (kind: CrossingVehicleKind, random: () => number) => {
  if (kind === "train") return 3.4 + validRandom(random) * 1.6;
  if (kind === "semi") return 1.85;
  if (kind === "truck") return 1.25;
  if (kind === "car") return 0.95;
  return 0.9;
};

const pickRoadKind = (roll: number): CrossingVehicleKind => {
  if (roll < 0.34) return "car";
  if (roll < 0.62) return "tractor";
  if (roll < 0.85) return "truck";
  return "semi";
};

// Creates one grass, road, water, or rail lane with Crossy Road spacing, obstacles, logs, and coins.
export function createCrossingLane(
  id: number,
  random: () => number = Math.random,
  forceGrass = false,
  forcedType?: CrossingLane["type"],
): CrossingLane {
  const roll = validRandom(random);
  const type: CrossingLane["type"] = forceGrass
    ? "grass"
    : forcedType
      ? forcedType
      : roll < 6 / 15
        ? "road"
        : roll < 10 / 15
          ? "grass"
          : roll < 13 / 15
            ? "water"
            : "rail";
  const direction: 1 | -1 = validRandom(random) < 0.5 ? 1 : -1;

  if (type === "grass") {
    const obstacles: number[] = [];
    const coins: number[] = [];
    if (!forceGrass && id >= 3) {
      // Decorative Crossy Road edge treeline plus scattered grove boulders/trees outside safe corridors.
      for (let col = 0; col < CROSSING.columns; col++) {
        const isEdge = col === 0 || col === CROSSING.columns - 1;
        if (SAFE_CORRIDORS.has(col)) continue;
        if (isEdge && (id + col) % 2 === 0) {
          obstacles.push(col);
          continue;
        }
        const treeHash = ((id * 37 + col * 73) % 19) / 19;
        if (treeHash < 0.24) {
          obstacles.push(col);
        }
      }
      if (id % 3 === 1) {
        const coinCol = 3 + ((id * 5) % (CROSSING.columns - 6));
        if (!obstacles.includes(coinCol)) coins.push(coinCol);
      }
    }
    return {
      id,
      type,
      direction,
      vehicles: [],
      pads: [],
      obstacles,
      coins,
      spawnIn: Number.POSITIVE_INFINITY,
      spawnCount: 0,
    };
  }

  if (type === "water") {
    const padColumns = new Set([
      Math.floor(CROSSING.columns / 3),
      Math.floor((CROSSING.columns * 2) / 3),
    ]);
    let column = Math.floor(validRandom(random) * 2);
    while (column < CROSSING.columns) {
      padColumns.add(column);
      column += 2 + Math.floor(validRandom(random) * 2);
    }
    const pads = [...padColumns].sort((a, b) => a - b);

    // Odd river lanes >= 5 flow with drifting wooden Crossy Road logs while still preserving pad routes.
    const useLogs = id >= 5 && id % 2 === 1;
    const logs: CrossingLog[] = [];
    let logSpeed = 0;
    if (useLogs) {
      logSpeed = 0.85 + validRandom(random) * 1.05;
      const trackSpan = CROSSING.columns + 14;
      const logCount = Math.round(trackSpan / 5.3);
      const step = trackSpan / logCount;
      let cursor = -7 + validRandom(random) * 1.5;
      for (let idx = 0; idx < logCount; idx++) {
        const width = 2.1 + ((id + idx) % 3) * 0.45;
        logs.push({
          id: id * 100 + idx,
          x: wrap(cursor + 7, trackSpan) - 7,
          width,
        });
        cursor += step;
      }
    }

    const coins =
      !useLogs && id % 4 === 2 && pads.length > 0
        ? [pads[Math.floor(pads.length / 2)]]
        : [];

    return {
      id,
      type,
      direction,
      vehicles: [],
      pads,
      waterStyle: useLogs ? "logs" : "lilypads",
      logs,
      logSpeed,
      coins,
      spawnIn: Number.POSITIVE_INFINITY,
      spawnCount: 0,
    };
  }

  if (type === "rail") {
    return {
      id,
      type,
      direction,
      vehicles: [],
      pads: [],
      coins: [],
      spawnIn: nextTrainIn(random),
      spawnCount: 0,
    };
  }

  const targetCount = 3 + Math.floor(validRandom(random) * 3);
  let cursor = -4.5 + validRandom(random) * 2.5;
  const vehicles: CrossingVehicle[] = [];
  for (let index = 0; index < targetCount; index++) {
    const gap = 2.2 + validRandom(random) * 3.4;
    const kind = pickRoadKind(validRandom(random));
    const width = vehicleWidth(kind, () => 0.5);
    if (cursor + width > CROSSING.columns + 4.5) break;
    vehicles.push({
      id: id * 1000 + index,
      x: cursor,
      width,
      kind,
      speed: 0.7 + validRandom(random) * 1.35,
      colorVariant: (id + index) % 4,
    });
    cursor += width + gap;
  }

  const coins = id % 5 === 2 ? [Math.floor(CROSSING.columns / 2) + (id % 3) - 1] : [];

  return {
    id,
    type,
    direction,
    vehicles,
    pads: [],
    coins,
    spawnIn: 0.75 + validRandom(random) * 2.5,
    spawnCount: vehicles.length,
  };
}

// Starts a new crossing board with the olive in the safe area.
export function newCrossing(random: () => number = Math.random): CrossingWorld {
  const lanes = Array.from({ length: CROSSING.rows }, (_, row) => {
    const id = CROSSING.rows - 1 - row;
    return createCrossingLane(id, random, id <= CROSSING.rearRows);
  });
  return {
    lanes,
    playerColumn: Math.floor(CROSSING.columns / 2),
    playerRow: CROSSING.rows - CROSSING.rearRows,
    position: 0,
    score: 0,
    nextLaneId: CROSSING.rows,
    over: false,
    coinsCollected: 0,
    coinJustCollected: false,
  };
}

// Finds the lane whose vehicle overlaps the olive's body, or -1.
function hitLane(world: CrossingWorld): number {
  const { x, y } = olivePlace(world);
  const half = SHAPE.olive.hit / 2;
  for (let row = Math.floor(y - half); row <= Math.floor(y + half); row++) {
    const lane = world.lanes[row];
    if (!lane?.vehicles.length) continue;
    if (y + half <= row + SHAPE.vehicle.from || y - half >= row + SHAPE.vehicle.to) continue;
    const hit = lane.vehicles.some((vehicle) => {
      const [from, to] = vehicleSpan(vehicle);
      return x + half > from && x - half < to;
    });
    if (hit) return row;
  }
  return -1;
}

// Tells whether the olive stands in the water: nothing to stand on under its middle.
function inWater(world: CrossingWorld): boolean {
  const lane = world.lanes[world.playerRow];
  // Over the water in the air is fine. Only the landing counts.
  if (lane?.type !== "water" || world.hop) return false;
  const middle = world.playerColumn + 0.5;
  if (lane.waterStyle === "logs" && lane.logs && lane.logs.length > 0) {
    if (world.playerColumn < -0.45 || world.playerColumn > CROSSING.columns - 0.55) return true;
    return !lane.logs.some((log) => middle >= log.x && middle <= log.x + log.width);
  }
  return !lane.pads.some((column) => (
    middle >= column + SHAPE.pad.inset && middle <= column + 1 - SHAPE.pad.inset
  ));
}

// Reports whether the olive currently touches traffic, water, or a train.
export function crossingCollision(world: CrossingWorld) {
  return hitLane(world) >= 0 || inWater(world);
}

// Adds the end of the run to a world when the olive was hit or fell in.
function judged(world: CrossingWorld): CrossingWorld {
  const hitRow = hitLane(world);
  if (hitRow >= 0) {
    return { ...world, over: true, hitRow, deathReason: world.lanes[hitRow].type === "rail" ? "train" : "traffic" };
  }
  if (inWater(world)) return { ...world, over: true, deathReason: "water" };
  return { ...world, over: false, deathReason: undefined };
}

// Changes the rail light as a train gets closer to the crossing.
export function railSignal(lane: CrossingLane): "green" | "yellow" | "red" {
  if (lane.type !== "rail") return "green";
  if (lane.vehicles.length || lane.spawnIn <= 0.85) return "red";
  if (lane.spawnIn <= 1.8) return "yellow";
  return "green";
}

// Tells how far the crossing barrier is down: 0 is up, 1 is down. It lifts once the train has passed the middle.
export function railBarrier(lane: CrossingLane): number {
  if (lane.type !== "rail") return 0;
  const clamp = (value: number) => Math.max(0, Math.min(1, value));
  const middle = CROSSING.columns / 2;
  const trains = lane.vehicles.map((train) => {
    const past = lane.direction === 1 ? train.x - middle : middle - (train.x + train.width);
    return clamp(1 - (past - 1) / 9);
  });
  return Math.max(clamp((1.8 - lane.spawnIn) / 0.8), ...trains);
}

// Moves the olive one space when the destination is open inside the board.
// With `seconds` it hops there over that time and advanceCrossing judges it on the way.
export function moveCrossing(
  world: CrossingWorld,
  direction: CrossingDirection,
  random: () => number = Math.random,
  seconds = 0,
  progress = 0,
): CrossingWorld {
  if (world.over) return world;
  // A new move cuts a hop short, and that landing still counts: open water ends the run.
  if (world.hop) {
    const landed = { ...world, hop: undefined };
    if (inWater(landed)) return judged(landed);
  }
  if (!["up", "down", "left", "right"].includes(direction)) return world;

  let playerColumn = world.playerColumn;
  let playerRow = world.playerRow;
  let position = world.position;
  let lanes = world.lanes;
  let nextLaneId = world.nextLaneId;

  const currentLane = lanes[playerRow];

  if (direction === "left") {
    const candidateCol = Math.max(0, playerColumn - 1);
    const checkCol = Math.round(candidateCol);
    if (
      currentLane?.type === "grass" &&
      currentLane.obstacles?.includes(checkCol)
    ) {
      return world;
    }
    playerColumn = candidateCol;
  }

  if (direction === "right") {
    const candidateCol = Math.min(CROSSING.columns - 1, playerColumn + 1);
    const checkCol = Math.round(candidateCol);
    if (
      currentLane?.type === "grass" &&
      currentLane.obstacles?.includes(checkCol)
    ) {
      return world;
    }
    playerColumn = candidateCol;
  }

  if (direction === "up") {
    const targetRow = Math.max(0, playerRow - 1);
    const snappedCol = Math.max(
      0,
      Math.min(CROSSING.columns - 1, Math.round(playerColumn)),
    );
    const targetLane = lanes[targetRow];
    if (
      targetLane?.type === "grass" &&
      targetLane.obstacles?.includes(snappedCol)
    ) {
      return world;
    }

    const destinationUsesLogs =
      targetLane?.type === "water" && targetLane.waterStyle === "logs";
    if (!destinationUsesLogs) {
      playerColumn = snappedCol;
    }

    playerRow = targetRow;
    position += 1;
    if (playerRow < CROSSING.rows - CROSSING.rearRows - 1) {
      lanes = [createCrossingLane(nextLaneId, random), ...lanes.slice(0, -1)];
      nextLaneId += 1;
      playerRow += 1;
    }
  }

  if (direction === "down") {
    if (playerRow >= CROSSING.rows - CROSSING.rearRows) return world;
    const targetRow = playerRow + 1;
    const snappedCol = Math.max(
      0,
      Math.min(CROSSING.columns - 1, Math.round(playerColumn)),
    );
    const targetLane = lanes[targetRow];
    if (
      targetLane?.type === "grass" &&
      targetLane.obstacles?.includes(snappedCol)
    ) {
      return world;
    }

    const destinationUsesLogs =
      targetLane?.type === "water" && targetLane.waterStyle === "logs";
    if (!destinationUsesLogs) {
      playerColumn = snappedCol;
    }

    playerRow = targetRow;
    position = Math.max(0, position - 1);
  }

  // Collect golden coin if standing cleanly on one in the target cell.
  let coinsCollected = world.coinsCollected ?? 0;
  let coinJustCollected = false;
  const landedCol = Math.round(playerColumn);
  const landedLane = lanes[playerRow];
  if (landedLane?.coins?.includes(landedCol)) {
    coinsCollected += 1;
    coinJustCollected = true;
    lanes = lanes.map((lane, row) =>
      row === playerRow
        ? { ...lane, coins: (lane.coins ?? []).filter((c) => c !== landedCol) }
        : lane,
    );
  }

  const next: CrossingWorld = {
    ...world,
    lanes,
    playerColumn,
    playerRow,
    position,
    score: Math.max(world.score, position),
    nextLaneId,
    coinsCollected,
    coinJustCollected,
    hop: undefined,
  };
  if (seconds <= 0) return judged(next);
  return {
    ...next,
    hop: {
      offsetX: world.playerColumn - playerColumn,
      offsetY: direction === "up" ? 1 : direction === "down" ? -1 : 0,
      progress,
      seconds,
    },
  };
}

// Shows the world part of the way through a frame, for the lanes around the olive.
function between(before: CrossingWorld, after: CrossingWorld, share: number): CrossingWorld {
  const lanes = after.lanes.map((lane, row) => {
    if (Math.abs(row - after.playerRow) > 1 || !lane.vehicles.length) return lane;
    const earlier = new Map(before.lanes[row].vehicles.map((vehicle) => [vehicle.id, vehicle.x]));
    return {
      ...lane,
      vehicles: lane.vehicles.map((vehicle) => {
        const from = earlier.get(vehicle.id) ?? vehicle.x;
        return { ...vehicle, x: from + (vehicle.x - from) * share };
      }),
    };
  });
  const start = before.hop;
  return {
    ...after,
    lanes,
    playerColumn: before.playerColumn + (after.playerColumn - before.playerColumn) * share,
    hop: start && { ...start, progress: Math.min(1, start.progress + ((after.hop?.progress ?? 1) - start.progress) * share) },
  };
}

const CHECKS_PER_FRAME = 8;

// Moves everything for one animation frame and stops at the exact moment of a hit.
// Once the end of a run is decided, `judge` is false and traffic simply goes on.
export function advanceCrossing(
  world: CrossingWorld,
  seconds: number,
  random: () => number = Math.random,
  judge = true,
): CrossingWorld {
  if (world.over || !Number.isFinite(seconds) || seconds <= 0) return world;
  const next = stepCrossing(world, Math.min(seconds, 0.05), random);
  if (!judge) return next;
  let clear = 0;
  for (let check = 1; check <= CHECKS_PER_FRAME; check++) {
    let share = check / CHECKS_PER_FRAME;
    if (hitLane(between(world, next, share)) < 0) {
      clear = share;
      continue;
    }
    for (let halving = 0; halving < 6; halving++) {
      const middle = (clear + share) / 2;
      if (hitLane(between(world, next, middle)) < 0) clear = middle;
      else share = middle;
    }
    return judged(between(world, next, share));
  }
  return judged(next);
}

function stepCrossing(world: CrossingWorld, delta: number, random: () => number): CrossingWorld {

  let playerColumn = world.playerColumn;
  const standingLane = world.lanes[world.playerRow];
  if (
    standingLane?.type === "water" &&
    standingLane.waterStyle === "logs" &&
    standingLane.logSpeed
  ) {
    playerColumn += standingLane.direction * standingLane.logSpeed * delta;
  }

  const lanes = world.lanes.map((lane) => {
    if (lane.type === "grass") return lane;
    if (lane.type === "water") {
      if (lane.waterStyle !== "logs" || !lane.logs || !lane.logSpeed) {
        return lane;
      }
      const trackSpan = CROSSING.columns + 14;
      const logs = lane.logs.map((log) => ({
        ...log,
        x:
          wrap(log.x + 7 + lane.direction * lane.logSpeed! * delta, trackSpan) -
          7,
      }));
      return { ...lane, logs };
    }

    const moved = lane.vehicles.map((vehicle) => ({
      ...vehicle,
      x: vehicle.x + lane.direction * vehicle.speed * delta,
    }));

    // Prevent overtaking/overlapping vehicles in the same road lane by maintaining a clean bumper gap.
    const minBumperGap = 0.5;
    if (lane.type === "road" && moved.length > 1) {
      moved.sort((a, b) => (lane.direction === 1 ? b.x - a.x : a.x - b.x));
      for (let i = 1; i < moved.length; i++) {
        const front = moved[i - 1];
        const curr = moved[i];
        if (lane.direction === 1) {
          const maxLeft = front.x - minBumperGap - curr.width;
          if (curr.x > maxLeft) {
            curr.x = maxLeft;
            curr.speed = Math.min(curr.speed, front.speed);
          }
        } else {
          const minLeft = front.x + front.width + minBumperGap;
          if (curr.x < minLeft) {
            curr.x = minLeft;
            curr.speed = Math.min(curr.speed, front.speed);
          }
        }
      }
    }

    let vehicles = moved.filter((vehicle) =>
      lane.direction === 1
        ? vehicle.x < CROSSING.columns + 9.5
        : vehicle.x + vehicle.width > -9.5,
    );

    let spawnIn = lane.spawnIn - delta;
    let spawnCount = lane.spawnCount;

    if (spawnIn <= 0) {
      const kind: CrossingVehicleKind =
        lane.type === "rail" ? "train" : pickRoadKind(random());
      const width = vehicleWidth(kind, random);
      const spawnX =
        lane.direction === 1 ? -width - 8 : CROSSING.columns + 8;
      const entryClear = vehicles.every((vehicle) =>
        lane.direction === 1
          ? vehicle.x > spawnX + width + 1.8
          : vehicle.x + vehicle.width < spawnX - 1.8,
      );
      if (entryClear) {
        vehicles = [
          ...vehicles,
          {
            id: lane.id * 1000 + spawnCount,
            x: spawnX,
            width,
            kind,
            speed:
              kind === "train" ? 36 + random() * 24 : 0.7 + random() * 1.35,
            colorVariant: (lane.id + spawnCount) % 4,
          },
        ];
        spawnCount += 1;
        spawnIn =
          lane.type === "rail" ? nextTrainIn(random) : 0.9 + random() * 2.6;
      } else {
        spawnIn = 0.2 + random() * 0.25;
      }
    }

    return { ...lane, vehicles, spawnIn, spawnCount };
  });

  const next: CrossingWorld = {
    ...world,
    lanes,
    playerColumn,
    coinJustCollected: false,
  };
  if (world.hop) {
    const progress = world.hop.progress + delta / world.hop.seconds;
    next.hop = progress >= 1 ? undefined : { ...world.hop, progress };
  }
  return next;
}
