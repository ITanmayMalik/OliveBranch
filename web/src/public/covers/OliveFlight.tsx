// Cover users: Olive Flight. Rules live in olive-flight.ts, the picture in olive-flight-art.tsx; this file runs the round.
import { useCallback, useEffect, useRef, useState } from "react";
import { Award, Pause, Play, RotateCcw } from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { readCover, writeCover } from "../../services/CoverStateStore";
import { GameOverlay } from "./GameOverlay";
import { gameSfx } from "./game-audio";
import { drawFlight, FLIGHT_COLORS, FlightOlive, TRAIL, wingTransform, type FlightView, type LooseLeaf } from "./olive-flight-art";
import { advanceFlight, FLIGHT, flightSpeedMultiplier, newFlight, oliveAngle, type FlightWorld } from "./olive-flight";
// Loaded with the game, so the picture and the olive can never appear without their layout.
import "../../styles/v4/flight.css";

const START_Y = 230;
/** Seconds between the hit and the result card. */
const FALL = 0.85, SHORT_FALL = 0.3;
/** Where the olive comes to rest on the bottom branch. */
const GROUND = 444;
const prefersStill = () => typeof window.matchMedia === "function" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
const isEvening = () => document.documentElement.dataset.theme === "dark";

/** Everything that moves but is not part of the rules. */
const newMotion = () => ({
  time: 0, distance: 0, flown: 0, trail: [] as FlightView["trail"], leaves: [] as LooseLeaf[],
  sinceFlap: 9, wing: 0, tilt: 0,
  fall: null as null | { age: number; x: number; y: number; speed: number; still: boolean },
});

function medalForScore(score: number) {
  if (score >= 50) return { label: "Platinum Olive", color: "#dfe8ec", border: "#667e8c" };
  if (score >= 35) return { label: "Gold Olive", color: "#f6d354", border: "#9a6f0f" };
  if (score >= 20) return { label: "Silver Olive", color: "#dce2e6", border: "#6c7780" };
  if (score >= 10) return { label: "Bronze Olive", color: "#dfa167", border: "#844e1d" };
  return null;
}

export default function OliveFlight() {
  const initial = useRef<FlightWorld | null>(null);
  if (!initial.current) initial.current = newFlight(FLIGHT.width, Math.random);

  const worldRef = useRef<FlightWorld>(initial.current);
  const [phase, setPhase] = useState<"ready" | "playing" | "paused">("ready");
  const [score, setScore] = useState(0);
  // The olive tumbles down first, then the round is over and the card appears.
  const [falling, setFalling] = useState(false);
  const [over, setOver] = useState(false);
  const [best, setBest] = useState<number | null>(null);
  const [previousBest, setPreviousBest] = useState<number | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [viewWidth, setViewWidth] = useState<number>(FLIGHT.width);

  const stage = useRef<HTMLButtonElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const context = useRef<CanvasRenderingContext2D | null>(null);
  const oliveRef = useRef<SVGGElement>(null);
  const wingRef = useRef<SVGGElement>(null);
  const motion = useRef(newMotion());
  const widthRef = useRef<number>(FLIGHT.width);
  const phaseRef = useRef(phase);
  const lastFlap = useRef(-1000);
  const overAt = useRef(0);

  /** Paints the current moment. Reads only refs, so it can run on every frame without React. */
  const paint = useCallback(() => {
    const m = motion.current, world = worldRef.current;
    const x = m.fall?.x ?? FLIGHT.oliveX, y = m.fall?.y ?? world.y;
    oliveRef.current?.setAttribute("transform", `translate(${x.toFixed(2)},${y.toFixed(2)}) rotate(${m.tilt.toFixed(2)})`);
    wingRef.current?.setAttribute("transform", wingTransform(m.wing));
    const ctx = context.current;
    if (!ctx) return;
    const { canvas } = ctx;
    ctx.setTransform(canvas.width / widthRef.current, 0, 0, canvas.height / FLIGHT.height, 0, 0);
    drawFlight(ctx, {
      width: widthRef.current, distance: m.distance, time: m.time, branches: world.branches,
      trail: m.trail, trailAt: m.flown, trailX: FLIGHT.oliveX - 20, leaves: m.leaves,
    }, FLIGHT_COLORS[isEvening() ? "evening" : "day"]);
  }, []);

  /** Lets some leaves loose around a point. */
  const shed = (x: number, y: number, count: number, spread: number, push: number, golden = 0) => {
    for (let i = 0; i < count; i++) {
      motion.current.leaves.push({
        x: x + (Math.random() - 0.5) * 24, y: y + (Math.random() - 0.5) * spread, vx: push + (Math.random() - 0.5) * 170, vy: -70 - Math.random() * 110,
        turn: Math.random() * 6.28, spin: (Math.random() - 0.5) * 9, size: 15 + Math.random() * 11, life: 0.8 + Math.random() * 0.7, gold: i < golden,
      });
    }
  };

  // The picture keeps 480 units of height and takes as much width as the window gives, so nothing is stretched.
  useEffect(() => {
    const element = stage.current, canvas = canvasRef.current;
    if (!element || !canvas) return;
    context.current = canvas.getContext("2d");
    const fit = () => {
      const { clientWidth, clientHeight } = element;
      if (!clientHeight || !clientWidth) return;
      const dpr = Math.min(2, window.devicePixelRatio || 1);
      const w = Math.round(clientWidth * dpr), h = Math.round(clientHeight * dpr);
      if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
      widthRef.current = (clientWidth / clientHeight) * FLIGHT.height;
      setViewWidth(widthRef.current);
      if (phaseRef.current === "ready") worldRef.current = newFlight(widthRef.current, Math.random);
      paint();
    };
    fit();
    const size = new ResizeObserver(fit);
    size.observe(element);
    const theme = new MutationObserver(paint);
    theme.observe(document.documentElement, { attributes: true, attributeFilter: ["data-theme"] });
    return () => { size.disconnect(); theme.disconnect(); };
  }, [paint]);

  useEffect(() => {
    let live = true;
    void readCover<number | null>("olive-flight-best", null)
      .then((value) => {
        if (live) {
          setBest(value);
          setPreviousBest(value);
          setLoaded(true);
        }
      })
      .catch(() => {
        if (live) setLoaded(true);
      });
    return () => {
      live = false;
    };
  }, []);

  // One loop for the waiting olive, the flight, the fall and the last loose leaves.
  useEffect(() => {
    if (phase === "paused") return;
    const still = prefersStill();
    let frame = 0, previous = 0;

    function tick(now: number) {
      const dt = previous ? Math.min(0.032, Math.max(0, (now - previous) / 1000)) : 0;
      previous = now;
      const m = motion.current, waiting = phaseRef.current === "ready";
      if (!still) m.time += dt;
      m.sinceFlap += dt;
      let aim = 0;

      if (m.fall) {
        const f = m.fall;
        f.age += dt;
        f.speed += 1500 * dt;
        f.y += f.speed * dt;
        if (f.y < GROUND || f.speed < 0) { f.x -= 26 * dt; if (!f.still) m.tilt += 430 * dt; }
        else { f.y = GROUND; f.speed = f.speed > 160 && !f.still ? f.speed * -0.28 : 0; }
        // It ends up lying on its belly, whichever way it was turning.
        if (f.y >= GROUND) m.tilt += (Math.round(m.tilt / 360) * 360 + 8 - m.tilt) * Math.min(1, dt * 12);
        if (f.age >= (f.still ? SHORT_FALL : FALL)) { overAt.current ||= now; setOver(true); }
      } else if (waiting) {
        const step = still ? 0 : 60 * dt;
        m.distance += step * 0.6; m.flown += step;
        if (!still) {
          worldRef.current.y = START_Y + Math.sin(m.time * 2.6) * 9;
          if (m.sinceFlap > 1.2) m.sinceFlap = 0;
          aim = Math.cos(m.time * 2.6) * 7;
        }
      } else if (dt > 0) {
        const before = worldRef.current;
        const world = advanceFlight(before, dt, Math.random, widthRef.current);
        worldRef.current = world;
        const step = FLIGHT.speed * flightSpeedMultiplier(before.score) * dt;
        m.distance += step; m.flown += step;
        aim = oliveAngle(world.velocity);
        if (world.score > before.score) {
          setScore(world.score);
          gameSfx.score();
          if (!still) shed(FLIGHT.oliveX - 26, world.y, 7, 70, -90, 2);
        }
        if (world.over) {
          m.fall = { age: 0, x: FLIGHT.oliveX, y: world.y, speed: still ? 0 : -230, still };
          if (!still) shed(FLIGHT.oliveX + 12, world.y, 11, 40, -20);
          gameSfx.miss();
          setFalling(true);
        }
      }

      if (!m.fall) {
        m.tilt += (aim - m.tilt) * Math.min(1, dt * 13);
        // Only a real change of place adds to the curve behind the olive.
        const last = m.trail[m.trail.length - 1];
        if (!last || m.flown - last.at > 2.5) m.trail.push({ at: m.flown, y: worldRef.current.y + 3 });
      } else m.flown += 260 * dt;
      while (m.trail.length && m.flown - m.trail[0].at > TRAIL) m.trail.shift();

      // The wing beats down once per flap, and lifts a little when the olive drops.
      const beat = m.sinceFlap / 0.3;
      const swing = still ? 0 : beat < 1 ? -84 * Math.sin(Math.PI * beat ** 0.8) : Math.max(0, Math.min(16, m.tilt / 3));
      m.wing += (swing - m.wing) * Math.min(1, dt * 34);

      for (const p of m.leaves) {
        p.vy += 330 * dt; p.vx *= 1 - 1.6 * dt;
        if (p.vy > 95) p.vy = 95;
        p.x += (p.vx + Math.sin(p.life * 7) * 26) * dt; p.y += p.vy * dt;
        p.turn += p.spin * dt; p.life -= dt;
      }
      if (m.leaves.some((p) => p.life <= 0)) m.leaves = m.leaves.filter((p) => p.life > 0);

      paint();
      if (over && !m.leaves.length && m.fall?.speed === 0) return;
      frame = requestAnimationFrame(tick);
    }

    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [phase, over, paint]);

  useEffect(() => {
    function hide() {
      // A fall that has begun always ends by itself.
      if (document.hidden && phaseRef.current === "playing" && !motion.current.fall) {
        phaseRef.current = "paused";
        setPhase("paused");
      }
    }
    document.addEventListener("visibilitychange", hide);
    return () => document.removeEventListener("visibilitychange", hide);
  }, []);

  useEffect(() => {
    if (loaded && falling && score > (best ?? 0)) {
      setBest(score);
      void writeCover("olive-flight-best", score).catch(() => {});
    }
  }, [falling, score, best, loaded]);

  /** Puts the olive back at the start and gives the round a fresh set of branches. */
  const setUp = (next: "ready" | "playing") => {
    motion.current = { ...newMotion(), time: motion.current.time, distance: motion.current.distance };
    worldRef.current = newFlight(widthRef.current, Math.random);
    phaseRef.current = next;
    setScore(0);
    setFalling(false);
    setOver(false);
    overAt.current = 0;
    setPhase(next);
  };

  function flap() {
    // Two events for one tap must not lift the olive twice.
    const now = performance.now();
    if (now - lastFlap.current < 50 || (falling && !over)) return;
    lastFlap.current = now;
    // A tap meant for the last flight must not wipe the result right away.
    if (over && now - overAt.current < 350) return;
    if (over || phaseRef.current === "ready") {
      setPreviousBest(best);
      setUp("playing");
    } else if (phaseRef.current === "paused") {
      phaseRef.current = "playing";
      setPhase("playing");
    }
    worldRef.current = { ...worldRef.current, velocity: FLIGHT.lift };
    motion.current.sinceFlap = 0;
    gameSfx.flap();
  }
  const flapNow = useRef(flap);
  flapNow.current = flap;

  // Space also works when nothing on the page has the focus.
  useEffect(() => {
    const key = (event: KeyboardEvent) => {
      if (event.key !== " " || event.target !== document.body) return;
      event.preventDefault();
      if (!event.repeat) flapNow.current();
    };
    document.addEventListener("keydown", key);
    return () => document.removeEventListener("keydown", key);
  }, []);

  const resetRound = () => {
    setUp("ready");
    paint();
    stage.current?.focus({ preventScroll: true });
  };

  const medal = over ? medalForScore(score) : null;
  const isNewRecord = over && score > 0 && score > (previousBest ?? 0);

  const message = over
    ? `Round over. You passed ${score} ${score === 1 ? "branch" : "branches"}. Try again?`
    : phase === "paused"
      ? "Paused. Take your time."
      : phase === "ready"
        ? "Ready when you are. Tap to take flight."
        : `${score} ${score === 1 ? "branch" : "branches"} passed.`;

  return (
    <section className="grove-game flight-game" aria-label="Olive Flight game">
      <div className="game-score">
        <span>
          BRANCHES <strong>{score}</strong>
        </span>
        <span>
          YOUR BEST <strong>{best ?? "—"}</strong>
        </span>
        <span>
          SPEED <strong>{flightSpeedMultiplier(score).toFixed(1)}×</strong>
        </span>
      </div>
      <div className="flight-arena">
        <button
          ref={stage}
          aria-describedby="flight-help"
          className="flight-stage"
          onPointerDown={(event) => {
            if (event.button === 0) {
              event.preventDefault();
              stage.current?.focus({ preventScroll: true });
              flap();
            }
          }}
          onContextMenu={(event) => event.preventDefault()}
          onKeyDown={(event) => {
            // Lift on the way down, not when the key comes back up.
            if (event.key !== " " && event.key !== "Enter") return;
            event.preventDefault();
            if (!event.repeat) flap();
          }}
          onKeyUp={(event) => {
            if (event.key === " ") event.preventDefault();
          }}
          onClick={(event) => {
            if (event.detail === 0) flap();
          }}
          aria-label={
            over
              ? "Play Olive Flight again"
              : phase === "ready"
                ? "Start Olive Flight"
                : phase === "paused"
                  ? "Resume Olive Flight"
                  : "Flap olive: press Space or Enter"
          }
        >
          <canvas ref={canvasRef} className="flight-scene" aria-hidden="true" />
          <svg viewBox={`0 0 ${viewWidth} 480`} preserveAspectRatio="xMinYMid slice" aria-hidden="true">
            {phase === "playing" && !over && (
              <text key={score} className="flight-count" x={viewWidth / 2} y="84">{score}</text>
            )}
            <g ref={oliveRef} transform={`translate(${FLIGHT.oliveX},${START_Y}) rotate(0)`}>
              <FlightOlive wing={wingRef} />
            </g>
          </svg>
          {(phase !== "playing" || over) && (
            <GameOverlay
              asButtonSurface
              tone={over ? "over" : phase === "paused" ? "paused" : "ready"}
              icon={over ? undefined : <svg viewBox="-44 -46 78 78"><FlightOlive /></svg>}
              title={
                over
                  ? "A lovely little flight"
                  : phase === "paused"
                    ? "Catch your breath"
                    : "Olive Flight"
              }
              subtitle={
                over
                  ? "Tap the sky to try again."
                  : phase === "paused"
                    ? "Tap the sky when you are ready."
                    : "Glide through the gaps between the branches."
              }
              score={over || phase === "paused" ? score : undefined}
              scoreLabel="Branches"
              best={best}
              isNewBest={isNewRecord}
              controlsHint={over ? undefined : "Tap anywhere to flap. Or press Space."}
            >
              {medal ? (
                <div
                  className="flight-medal-pill"
                  style={{
                    background: medal.color,
                    borderColor: medal.border,
                  }}
                >
                  <Award size={14} aria-hidden="true" /> {medal.label}
                </div>
              ) : null}
            </GameOverlay>
          )}
        </button>
      </div>
      <p className="flight-instructions" id="flight-help">
        Tap anywhere in the sky to flap. On a keyboard, press Space.
      </p>
      <div className="game-bottom">
        <p role="status" aria-live="polite">
          {message}
        </p>
        <div className="flight-controls game-buttons">
          <Button
            variant="quiet"
            disabled={phase === "ready" || falling || over}
            onClick={() => {
              const next = phase === "paused" ? "playing" : "paused";
              phaseRef.current = next;
              setPhase(next);
              if (next === "playing") stage.current?.focus();
            }}
          >
            {phase === "paused" ? <Play size={16} /> : <Pause size={16} />}{" "}
            {phase === "paused" ? "Resume" : "Pause"}
          </Button>
          <Button variant="quiet" onClick={resetRound}>
            <RotateCcw size={16} /> New round
          </Button>
        </div>
      </div>
    </section>
  );
}
