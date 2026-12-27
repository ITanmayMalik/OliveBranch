// Cover users: Crossy Road-style Olive Crossing with selectable voxel Olive characters, coins, logs, and swipe controls.
import { useCallback, useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from "react";
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  Coins,
  Footprints,
  Lock,
  Pause,
  Play,
  RotateCcw,
} from "lucide-react";
import { Button } from "../../components/SharedComponents";
import CrossingBoard, {
  HOP_DURATION_SECONDS,
  SIGNAL_X,
  centerRange,
  type CrossingHopAnimation,
} from "./OliveCrossingBoard";
import { HAWK_GRAB, HAWK_REDUCED_SECONDS, HAWK_SECONDS } from "./olive-crossing-hawk";
import { LEAD_MOST, glideCamera, type GlideState } from "./olive-crossing-camera";
import {
  ENDING_REDUCED_SECONDS,
  ENDING_SECONDS,
  ENDING_STILL,
  endingKind,
  type CrossingEnding,
} from "./olive-crossing-endings";
import { endSwipe, moveSwipe, startSwipe, type SwipeState } from "./olive-crossing-swipe";
import { GameOverlay } from "./GameOverlay";
import { gameSfx } from "./game-audio";
import {
  OLIVE_CHARACTERS,
  VoxelOlive,
  getOliveCharacter,
  type OliveCharacterId,
} from "./olive-crossing-characters";
import { readCover, writeCover } from "../../services/CoverStateStore";
import {
  CROSSING,
  advanceCrossing,
  moveCrossing,
  olivePlace,
  newCrossing,
  type CrossingDeathReason,
  type CrossingDirection,
  type CrossingWorld,
} from "./olive-crossing";

type CrossingPhase = "ready" | "running" | "paused" | "over";

const DEFAULT_UNLOCKED: OliveCharacterId[] = ["classic", "sproutling"];
/** The run ends here. The hawk starts its dive just before. */
const HAWK_LIMIT_SECONDS = 12;

/** The camera starts with the middle of the grove in the middle of the picture. */
const CAMERA_START: GlideState = { lead: 0, leadSpeed: 0, center: SIGNAL_X, centerSpeed: 0 };
/** The camera lets the olive come this close to a side before it follows. */
const SIDE_ROOM = 100;

/** Seen only by keyboard and screen reader users, when focused. */
const MOVE_KEYS = [
  { direction: "up", Icon: ArrowUp },
  { direction: "left", Icon: ArrowLeft },
  { direction: "down", Icon: ArrowDown },
  { direction: "right", Icon: ArrowRight },
] as const;

const wantsLessMotion = () =>
  typeof window !== "undefined" &&
  Boolean(window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches);

function deathHeadline(reason?: CrossingDeathReason) {
  if (reason === "water") return "Splash! Watch the current";
  if (reason === "train") return "Mind the express train";
  if (reason === "eagle") return "Swooped by the orchard hawk";
  return "Mind the crossing";
}

function deathDetail(score: number, reason?: CrossingDeathReason) {
  if (reason === "water") {
    return `You hopped ${score} lanes before taking a dip. Aim for lily pads and drifting logs!`;
  }
  if (reason === "train") {
    return `You cleared ${score} lanes! Watch the crossing light turn red before rails rumble.`;
  }
  if (reason === "eagle") {
    return `Keep hopping forward after ${score} lanes — lingering draws the orchard hawk!`;
  }
  return `You crossed ${score} lanes. Pick an Olive or hop right back in!`;
}

export default function OliveCrossing() {
  const [world, setWorld] = useState<CrossingWorld>(() => newCrossing());
  const worldRef = useRef<CrossingWorld>(world);
  worldRef.current = world;

  const [phase, setPhase] = useState<CrossingPhase>("ready");
  const [best, setBest] = useState(0);
  const [previousBest, setPreviousBest] = useState(0);
  const [coins, setCoins] = useState(0);
  const [characterId, setCharacterId] = useState<OliveCharacterId>("classic");
  const [unlockedChars, setUnlockedChars] =
    useState<OliveCharacterId[]>(DEFAULT_UNLOCKED);
  const [storageReady, setStorageReady] = useState(false);

  const [hop, setHop] = useState(0);
  const [facing, setFacing] = useState<CrossingDirection>("up");
  const [hopAnim, setHopAnim] = useState<CrossingHopAnimation | null>(null);
  const hopAnimRef = useRef<CrossingHopAnimation | null>(null);
  const clockRef = useRef(0);
  const [clockSeconds, setClockSeconds] = useState(0);
  const [hawk, setHawk] = useState<number | null>(null);
  const hawkRef = useRef(false);
  const [ending, setEnding] = useState<CrossingEnding | null>(null);
  const endingRef = useRef<{ start: CrossingEnding; reason?: CrossingDeathReason; time: number } | null>(null);
  const cameraRef = useRef<GlideState>(CAMERA_START);
  const [view, setView] = useState<GlideState>(CAMERA_START);
  const queuedRef = useRef<CrossingDirection | null>(null);
  const [calm] = useState(wantsLessMotion);
  const stallRef = useRef(0);

  const [aspectRatio, setAspectRatio] = useState(7 / 8);
  const aspectRef = useRef(aspectRatio);
  aspectRef.current = aspectRatio;

  const phaseRef = useRef(phase);
  phaseRef.current = phase;
  const frameRef = useRef<number | null>(null);
  const lastFrame = useRef(0);
  const boardRef = useRef<HTMLDivElement>(null);
  const swipesRef = useRef(new Map<number, SwipeState>());
  const overAt = useRef(0);

  useEffect(() => {
    const board = boardRef.current;
    if (!board) return;
    const observer = new ResizeObserver(([entry]) => {
      const { width, height } = entry.contentRect;
      if (width && height) setAspectRatio(width / height);
    });
    observer.observe(board);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    let live = true;
    Promise.all([
      readCover<number>("olive-crossing-best", 0),
      readCover<number>("olive-crossing-coins", 0),
      readCover<OliveCharacterId>("olive-crossing-character", "classic"),
      readCover<OliveCharacterId[]>("olive-crossing-unlocked", DEFAULT_UNLOCKED),
    ])
      .then(([savedBest, savedCoins, savedChar, savedUnlocked]) => {
        if (!live) return;
        setBest(Number.isFinite(savedBest) ? savedBest : 0);
        setPreviousBest(Number.isFinite(savedBest) ? savedBest : 0);
        setCoins(Number.isFinite(savedCoins) ? savedCoins : 0);
        setCharacterId(getOliveCharacter(savedChar).id);
        setUnlockedChars(
          Array.isArray(savedUnlocked) && savedUnlocked.length > 0
            ? savedUnlocked
            : DEFAULT_UNLOCKED,
        );
        setStorageReady(true);
      })
      .catch(() => {
        if (live) setStorageReady(true);
      });
    return () => {
      live = false;
    };
  }, []);

  useEffect(() => {
    if (!storageReady || world.score <= best) return;
    setBest(world.score);
    void writeCover("olive-crossing-best", world.score).catch(() => {});
  }, [best, storageReady, world.score]);

  const awardCoin = useCallback(() => {
    setCoins((prev) => {
      const updated = prev + 1;
      void writeCover("olive-crossing-coins", updated).catch(() => {});
      return updated;
    });
  }, []);

  const playLossSound = useCallback((reason?: CrossingDeathReason) => {
    if (reason === "water") gameSfx.splash();
    else gameSfx.miss();
  }, []);

  const endRun = useCallback((ended: CrossingWorld) => {
    worldRef.current = ended;
    hopAnimRef.current = null;
    queuedRef.current = null;
    hawkRef.current = false;
    phaseRef.current = "over";
    overAt.current = performance.now();
    setWorld(ended);
    setHopAnim(null);
    setHawk(null);
    setPhase("over");
  }, []);

  // The run is lost, but the card waits until the olive has shown what happened.
  const startEnding = useCallback((lost: CrossingWorld) => {
    queuedRef.current = null;
    hawkRef.current = false;
    setHawk(null);
    const kind = endingKind(lost, lost.deathReason);
    // The end starts exactly where the olive was hit, also in the middle of a hop.
    const place = olivePlace(lost);
    const start: CrossingEnding = {
      kind,
      progress: wantsLessMotion() ? ENDING_STILL[kind] : 0,
      from: {
        dx: (place.x - lost.playerColumn - 0.5) * CROSSING.cell,
        dy: (place.y - lost.playerRow - 0.5) * CROSSING.cell,
        z: lost.hop ? 20 * Math.sin(lost.hop.progress * Math.PI) : 0,
      },
      laneY: ((lost.hitRow ?? lost.playerRow) - lost.playerRow) * CROSSING.cell,
    };
    endingRef.current = { start, reason: lost.deathReason, time: 0 };
    hopAnimRef.current = null;
    setHopAnim(null);
    const held = { ...lost, over: false, deathReason: undefined, hop: undefined };
    worldRef.current = held;
    setWorld(held);
    setEnding(start);
  }, []);

  // Makes one hop right away. A hop that follows another starts with the time left over from it.
  const hopNow = useCallback(
    (direction: CrossingDirection, progress = 0) => {
      setFacing(direction);
      setHop((value) => value + 1);

      const current = worldRef.current;
      const less = wantsLessMotion();
      const next = moveCrossing(current, direction, Math.random, less ? 0 : HOP_DURATION_SECONDS, progress);
      const moved = next !== current;
      if (next.coinJustCollected) {
        awardCoin();
        gameSfx.coin();
      }
      const lanesAdded = next.nextLaneId - current.nextLaneId;
      if (lanesAdded) {
        // The world does not move: the olive is one lane further up in the picture.
        cameraRef.current = { ...cameraRef.current, lead: Math.min(LEAD_MOST, cameraRef.current.lead + lanesAdded) };
        setView(cameraRef.current);
      }
      const anim: CrossingHopAnimation | null = less ? null : {
        direction,
        progress,
        offsetX: moved ? current.playerColumn - next.playerColumn : 0,
        offsetY: !moved ? 0 : direction === "up" ? 1 : direction === "down" ? -1 : 0,
        blocked: !moved,
      };
      hopAnimRef.current = anim;
      setHopAnim(anim);
      if (next.over && !current.over) {
        startEnding(next);
        return;
      }
      worldRef.current = next;
      setWorld(next);
      if (next.score > current.score) {
        stallRef.current = 0;
        if (!next.coinJustCollected) gameSfx.score();
      } else if (moved && !next.coinJustCollected) {
        gameSfx.hop();
      }
    },
    [awardCoin, startEnding],
  );

  // One input waits while a hop is still in the air. A second one finishes the hop at once, so none is lost.
  const move = useCallback(
    (direction: CrossingDirection) => {
      if (phaseRef.current !== "running" || hawkRef.current || endingRef.current) return;
      if (!hopAnimRef.current) {
        hopNow(direction);
        return;
      }
      const waiting = queuedRef.current;
      if (waiting) hopNow(waiting);
      queuedRef.current = endingRef.current ? null : direction;
    },
    [hopNow],
  );

  const tick = useCallback(
    (time: number) => {
      if (phaseRef.current !== "running") return;
      const elapsed = lastFrame.current ? (time - lastFrame.current) / 1000 : 0;
      lastFrame.current = time;
      const delta = Math.min(Math.max(elapsed, 0), 0.05);

      const current = worldRef.current;
      const lost = endingRef.current;
      const less = wantsLessMotion();
      const dive = less ? HAWK_REDUCED_SECONDS : HAWK_SECONDS;
      if (current.score > 0 && !lost) stallRef.current += delta;
      if (stallRef.current >= HAWK_LIMIT_SECONDS) {
        endRun({ ...current, over: true, deathReason: "eagle" });
        return;
      }
      const before = hawkRef.current ? (stallRef.current - delta - (HAWK_LIMIT_SECONDS - dive)) / dive : 0;
      const diving = lost ? 0 : (stallRef.current - (HAWK_LIMIT_SECONDS - dive)) / dive;
      hawkRef.current = diving > 0;
      if (hawkRef.current) queuedRef.current = null;
      if (before < HAWK_GRAB && diving >= HAWK_GRAB) playLossSound("eagle");
      // With less motion the hawk is simply there with the olive, without the flight.
      setHawk(diving <= 0 ? null : less ? HAWK_GRAB : diving);

      let next = advanceCrossing(current, elapsed, Math.random, !hawkRef.current && !lost);
      if (hawkRef.current || lost) {
        // The end is already decided, so traffic goes on without touching the olive again.
        const drifted = Math.max(-0.4, Math.min(CROSSING.columns - 0.6, next.playerColumn));
        next = {
          ...next,
          playerColumn: lost || diving >= HAWK_GRAB ? current.playerColumn : drifted,
          over: false,
          deathReason: undefined,
          hitRow: current.hitRow,
        };
      }
      if (lost?.start.kind === "traffic") {
        // The vehicle clears the flat olive before the card comes.
        next = {
          ...next,
          lanes: next.lanes.map((lane, row) => row !== (next.hitRow ?? next.playerRow) ? lane : {
            ...lane,
            vehicles: lane.vehicles.map((vehicle) => ({
              ...vehicle, x: vehicle.x + lane.direction * Math.max(0, 2.6 - vehicle.speed) * delta,
            })),
          }),
        };
      }
      clockRef.current += delta;
      setClockSeconds(clockRef.current);
      worldRef.current = next;
      setWorld(next);

      const [low, high] = centerRange(next.playerColumn, aspectRef.current, SIDE_ROOM);
      cameraRef.current = glideCamera(cameraRef.current, low, high, delta);
      setView(cameraRef.current);

      const anim = hopAnimRef.current;
      if (anim && delta > 0) {
        const progress = anim.progress + delta / HOP_DURATION_SECONDS;
        hopAnimRef.current = progress >= 1 ? null : { ...anim, progress };
        setHopAnim(hopAnimRef.current);
        const waiting = queuedRef.current;
        if (progress >= 1 && waiting && !next.over) {
          queuedRef.current = null;
          hopNow(waiting, Math.min(0.5, progress - 1));
        }
      }

      if (lost) {
        const { kind } = lost.start;
        if (lost.time === 0) playLossSound(lost.reason);
        lost.time += delta;
        const seconds = less ? ENDING_REDUCED_SECONDS : ENDING_SECONDS[kind];
        setEnding({ ...lost.start, progress: less ? ENDING_STILL[kind] : Math.min(1, lost.time / seconds) });
        if (lost.time >= seconds) {
          endingRef.current = null;
          endRun({ ...next, over: true, deathReason: lost.reason });
          return;
        }
      } else if (next.over) {
        startEnding(next);
      }

      if (phaseRef.current === "running") {
        frameRef.current = requestAnimationFrame(tick);
      }
    },
    [endRun, hopNow, playLossSound, startEnding],
  );

  useEffect(() => {
    if (phase !== "running") return;
    lastFrame.current = 0;
    frameRef.current = requestAnimationFrame(tick);
    return () => {
      if (frameRef.current !== null) cancelAnimationFrame(frameRef.current);
    };
  }, [phase, tick]);

  useEffect(() => {
    const handleVisibility = () => {
      if (document.hidden && phaseRef.current === "running") {
        phaseRef.current = "paused";
        setPhase("paused");
      }
    };
    document.addEventListener("visibilitychange", handleVisibility);
    return () =>
      document.removeEventListener("visibilitychange", handleVisibility);
  }, []);

  const begin = useCallback(() => {
    setPreviousBest(best);
    stallRef.current = 0;
    clockRef.current = 0;
    setClockSeconds(0);
    hopAnimRef.current = null;
    setHopAnim(null);
    queuedRef.current = null;
    hawkRef.current = false;
    setHawk(null);
    endingRef.current = null;
    setEnding(null);
    cameraRef.current = CAMERA_START;
    setView(CAMERA_START);
    swipesRef.current.clear();
    setFacing("up");
    const fresh = newCrossing();
    worldRef.current = fresh;
    phaseRef.current = "running";
    setWorld(fresh);
    setHop((value) => value + 1);
    setPhase("running");
    gameSfx.tap();
    requestAnimationFrame(() => boardRef.current?.focus());
  }, [best]);

  const resume = () => {
    phaseRef.current = "running";
    setPhase("running");
    requestAnimationFrame(() => boardRef.current?.focus());
  };

  const handleSelectCharacter = (id: OliveCharacterId) => {
    const target = getOliveCharacter(id);
    if (unlockedChars.includes(id)) {
      setCharacterId(id);
      void writeCover("olive-crossing-character", id).catch(() => {});
      gameSfx.tap();
      return;
    }
    if (coins >= target.cost) {
      const nextCoins = coins - target.cost;
      const nextUnlocked = [...unlockedChars, id];
      setCoins(nextCoins);
      setUnlockedChars(nextUnlocked);
      setCharacterId(id);
      void writeCover("olive-crossing-coins", nextCoins).catch(() => {});
      void writeCover("olive-crossing-unlocked", nextUnlocked).catch(() => {});
      void writeCover("olive-crossing-character", id).catch(() => {});
      gameSfx.coin();
    }
  };

  const handleKey = useCallback(
    (key: string, repeat = false) => {
      const directions: Record<string, CrossingDirection> = {
        ArrowUp: "up",
        ArrowDown: "down",
        ArrowLeft: "left",
        ArrowRight: "right",
        w: "up",
        s: "down",
        a: "left",
        d: "right",
      };
      const direction = directions[key.toLowerCase()] ?? directions[key];
      if (direction) {
        // A held key hops on, one hop after the other, and stops when it is let go.
        if (!repeat || !hopAnimRef.current) move(direction);
        return true;
      }
      return false;
    },
    [move],
  );

  useEffect(() => {
    if (phase !== "running") return;
    const onWindowKeyDown = (event: KeyboardEvent) => {
      if (event.defaultPrevented) return;
      const target = event.target as HTMLElement | null;
      if (
        target &&
        (target.tagName === "INPUT" ||
          target.tagName === "TEXTAREA" ||
          target.tagName === "SELECT" ||
          target.isContentEditable)
      ) {
        return;
      }
      if (handleKey(event.key, event.repeat)) event.preventDefault();
    };
    window.addEventListener("keydown", onWindowKeyDown);
    return () => window.removeEventListener("keydown", onWindowKeyDown);
  }, [phase, handleKey]);

  // Swipes must never scroll, refresh or go back in the browser. The cards keep their own touch.
  useEffect(() => {
    const board = boardRef.current;
    if (!board) return;
    const hold = (event: TouchEvent) => {
      if (phaseRef.current === "running" && event.cancelable) event.preventDefault();
    };
    board.addEventListener("touchstart", hold, { passive: false });
    board.addEventListener("touchmove", hold, { passive: false });
    return () => {
      board.removeEventListener("touchstart", hold);
      board.removeEventListener("touchmove", hold);
    };
  }, []);

  useEffect(() => {
    if (phase !== "running") swipesRef.current.clear();
  }, [phase]);

  const onSwipeStart = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (phaseRef.current !== "running" || event.button > 0) return;
    swipesRef.current.set(event.pointerId, startSwipe(event.clientX, event.clientY));
    try {
      event.currentTarget.setPointerCapture?.(event.pointerId);
    } catch {
      // The pointer is already gone. The swipe still works inside the board.
    }
  };
  const onSwipeMove = (event: ReactPointerEvent<HTMLDivElement>) => {
    const swipe = swipesRef.current.get(event.pointerId);
    if (!swipe) return;
    const step = moveSwipe(swipe, event.clientX, event.clientY, event.timeStamp);
    swipesRef.current.set(event.pointerId, step.state);
    if (step.direction) move(step.direction);
  };
  const onSwipeEnd = (event: ReactPointerEvent<HTMLDivElement>) => {
    const swipe = swipesRef.current.get(event.pointerId);
    swipesRef.current.delete(event.pointerId);
    const direction = swipe && endSwipe(swipe, event.clientX, event.clientY);
    if (direction) move(direction);
  };

  const activeCharacter = getOliveCharacter(characterId);
  const isNewRecord =
    phase === "over" && world.score > 0 && world.score > previousBest;

  const status =
    phase === "ready"
      ? `Ready to cross with ${activeCharacter.name}.`
      : phase === "paused"
        ? "Paused. Take your time."
        : phase === "over"
          ? `The olive needs another route. You crossed ${world.score} lanes.`
          : `Crossing the grove. ${world.score} lanes cleared.`;

  const renderCharacterPicker = () => (
    <div
      className="crossing-char-picker"
      role="group"
      aria-label="Choose Olive character"
    >
      <div className="crossing-char-header">
        <span>{activeCharacter.name}</span>
        <span className="crossing-coin-bank">
          <Coins size={13} aria-hidden="true" /> {coins}
        </span>
      </div>
      <div className="crossing-char-grid">
        {OLIVE_CHARACTERS.map((char) => {
          const isUnlocked = unlockedChars.includes(char.id);
          const isSelected = characterId === char.id;
          const canUnlock = !isUnlocked && coins >= char.cost;
          return (
            <button
              key={char.id}
              type="button"
              className={`crossing-char-btn${isSelected ? " is-selected" : ""}`}
              disabled={!isUnlocked && !canUnlock}
              aria-pressed={isSelected}
              aria-label={
                isUnlocked
                  ? `Select ${char.name}`
                  : `Unlock ${char.name} for ${char.cost} coins`
              }
              onClick={() => handleSelectCharacter(char.id)}
            >
              <svg viewBox="-20 -34 40 48" width="28" height="32" aria-hidden="true">
                <VoxelOlive character={char} facing="down" />
              </svg>
              {!isUnlocked && (
                <span className="crossing-char-cost">
                  <Lock size={9} aria-hidden="true" /> {char.cost}
                </span>
              )}
            </button>
          );
        })}
      </div>
    </div>
  );

  return (
    <section
      className="grove-game crossing-game"
      aria-label="Olive Crossing game"
    >
      <div className="game-score">
        <span>
          LANES <strong aria-live="polite">{world.score}</strong>
        </span>
        <span>
          COINS <strong>{coins}</strong>
        </span>
        <span>
          YOUR BEST <strong>{best || "—"}</strong>
        </span>
      </div>
      <div className="crossing-arena">
        <div
          ref={boardRef}
          className="crossing-stage"
          role="group"
          aria-label="Olive Crossing board. Swipe to move, tap to hop forward, or use the arrow keys."
          tabIndex={0}
          onPointerDown={onSwipeStart}
          onPointerMove={onSwipeMove}
          onPointerUp={onSwipeEnd}
          onPointerCancel={(event) => swipesRef.current.delete(event.pointerId)}
          onContextMenu={(event) => event.preventDefault()}
          onClick={(event) => {
            // While a card is open, a tap anywhere starts, goes on or plays again. The buttons on it keep their own job.
            if (event.detail === 0 || phaseRef.current === "running" || (event.target as Element).closest("button, .crossing-char-picker")) return;
            if (phaseRef.current === "paused") resume();
            else if (phaseRef.current === "ready" || performance.now() - overAt.current > 500) begin();
          }}
          onKeyDown={(event) => {
            if (handleKey(event.key, event.repeat)) event.preventDefault();
            // Space and Enter on a button inside a card belong to that button.
            if (event.target !== event.currentTarget) return;
            if (event.key === " " || event.key === "Enter") {
              event.preventDefault();
              if (endingRef.current) return;
              if (phaseRef.current === "running") {
                phaseRef.current = "paused";
                setPhase("paused");
              } else if (phaseRef.current === "paused") {
                phaseRef.current = "running";
                setPhase("running");
              } else {
                begin();
              }
            }
          }}
        >
          <CrossingBoard
            aspectRatio={aspectRatio}
            hop={hop}
            hopAnim={hopAnim}
            clockSeconds={clockSeconds}
            world={world}
            character={activeCharacter}
            facing={facing}
            hawk={hawk}
            ending={ending}
            lead={view.lead}
            center={view.center}
            calm={calm}
          />
          {(phase === "ready" || phase === "paused" || phase === "over") && (
            <GameOverlay
              tone={
                phase === "over"
                  ? "over"
                  : phase === "paused"
                    ? "paused"
                    : "ready"
              }
              icon={phase === "ready" ? <Footprints size={22} /> : undefined}
              title={
                phase === "over"
                  ? deathHeadline(world.deathReason)
                  : phase === "paused"
                    ? "Paused"
                    : "Olive Crossing"
              }
              subtitle={
                phase === "over"
                  ? deathDetail(world.score, world.deathReason)
                  : phase === "paused"
                    ? "Take a breath. The road waits for you."
                    : "Hop across busy roads, tracks, lily pads, and drifting logs."
              }
              score={phase === "ready" ? undefined : world.score}
              scoreLabel="Lanes"
              best={best || null}
              isNewBest={isNewRecord}
              controlsHint="Swipe to move, tap to hop. Or use the arrow keys."
              actionLabel={
                phase === "over"
                  ? "Play again"
                  : phase === "paused"
                    ? "Resume"
                    : "Start game"
              }
              actionAriaLabel={
                phase === "over"
                  ? "Play Olive Crossing again"
                  : phase === "paused"
                    ? "Resume Olive Crossing"
                    : "Start Olive Crossing"
              }
              onAction={() => {
                if (phase === "paused") resume();
                else begin();
              }}
              secondaryLabel={phase === "paused" ? "New crossing" : undefined}
              onSecondary={phase === "paused" ? begin : undefined}
            >
              {phase !== "paused" ? renderCharacterPicker() : null}
            </GameOverlay>
          )}
        </div>
        <div className="crossing-keys" role="group" aria-label="Move the olive">
          {MOVE_KEYS.map(({ direction, Icon }) => (
            <button key={direction} type="button" aria-label={`Move ${direction}`} onClick={() => move(direction)}>
              <Icon aria-hidden="true" />
            </button>
          ))}
        </div>
      </div>
      <div className="game-bottom crossing-bottom">
        <p role="status">{status}</p>
        <div className="crossing-actions">
          <div className="crossing-round-actions">
            <Button
              variant="quiet"
              disabled={phase === "ready" || phase === "over" || ending !== null}
              onClick={() =>
                setPhase(phase === "running" ? "paused" : "running")
              }
            >
              {phase === "paused" ? <Play size={16} /> : <Pause size={16} />}
              {phase === "paused" ? "Resume" : "Pause"}
            </Button>
            <Button variant="quiet" onClick={begin}>
              <RotateCcw size={16} /> New crossing
            </Button>
          </div>
        </div>
      </div>
      <p className="flight-instructions">
        Swipe to move. Tap to hop forward and to start. On a keyboard, use the arrow keys.
      </p>
    </section>
  );
}
