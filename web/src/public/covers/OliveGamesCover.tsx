// Cover users: shows the Little Grove cover with its fifteen games and touch-ready controls.
import { Component, Suspense, lazy, useEffect, useRef, useState, type ComponentType, type CSSProperties, type ReactNode } from "react";
import { LayoutGrid, RotateCcw, Sprout, Volume2, VolumeX } from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { readCover, writeCover } from "../../services/CoverStateStore";
import { GameOverlay } from "./GameOverlay";
import { gameSfx, isGameMuted, setGameMuted } from "./game-audio";
import { createMemoryBoard } from "./olive-memory-board";
import { GameArt } from "./GroveArt";
import { CardBack, MEMORY_PICTURES } from "./MemoryArt";
import { ChoiceRow } from "./puzzles/Pickers";
import { quickPress } from "./puzzles/touch";
import { StillPicture } from "./StillPicture";
import { StreakFlame, useStreaks } from "./streaks";
import { GROVE_GAMES, GROVE_GAME_IDS, type GroveGameId } from "./grove-games";

type LazyGame = Exclude<GroveGameId, "pairs">;
const crossGames = () => import("./puzzles/CrossGame");
const loaders: Record<LazyGame, () => Promise<{ default: ComponentType }>> = {
  flight: () => import("./OliveFlight"),
  crossing: () => import("./OliveCrossing"),
  park: () => import("./puzzles/ParkOut"),
  mines: () => import("./OliveMines"),
  five: () => import("./puzzles/FiveLetters"),
  groups: () => import("./puzzles/FourGroups"),
  quick: () => crossGames().then((module) => ({ default: module.QuickCross })),
  cross: () => crossGames().then((module) => ({ default: module.BigCross })),
  trail: () => import("./puzzles/WordTrail"),
  wheel: () => import("./puzzles/WordWheel"),
  loop: () => import("./puzzles/LetterLoop"),
  sudoku: () => import("./puzzles/SudokuGame"),
  tiles: () => import("./puzzles/TilePairs"),
  dots: () => import("./puzzles/DominoDots"),
};
const screens = Object.fromEntries(
  Object.entries(loaders).map(([id, load]) => [id, lazy(load)]),
) as unknown as Record<LazyGame, ComponentType>;

function preloadGame(id: GroveGameId) {
  if (id !== "pairs") void loaders[id]().catch(() => {});
}

/** Keeps the cover in place when one game cannot load or stops working. */
class GameBoundary extends Component<{ label: string; onRetry: () => void; children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    if (!this.state.failed) return this.props.children;
    return (
      <section className="grove-game puzzle-game" aria-label={`${this.props.label} game`}>
        <div className="puzzle-arena">
          <div className="puzzle-empty" role="alert">
            <p>This game could not load.</p>
            <Button onClick={this.props.onRetry}>Try again</Button>
          </div>
        </div>
      </section>
    );
  }
}

function GameCoverPlaceholder({
  id,
  label,
}: {
  id: GroveGameId;
  label: string;
}) {
  const kind = id === "crossing" || id === "flight" ? id : "canvas";
  const arenaClass = `${kind}-arena`;
  const stageClass = `${kind}-stage`;

  return (
    <section
      className="grove-game grove-cover-placeholder"
      aria-label={`${label} loading`}
      aria-busy="true"
    >
      <div className="game-score" aria-hidden="true">
        <span>
          SCORE <strong>—</strong>
        </span>
        <span>
          ROUND <strong>—</strong>
        </span>
        <span>
          YOUR BEST <strong>—</strong>
        </span>
      </div>
      <div className={arenaClass}>
        <div className={`${stageClass} grove-placeholder-stage`}>
          <div className="grove-placeholder-card">
            <Sprout size={24} aria-hidden="true" />
            <strong>{label}</strong>
            <span>Preparing stage…</span>
          </div>
        </div>
      </div>
      <div className="game-bottom">
        <p role="status">Loading {label}…</p>
      </div>
    </section>
  );
}

const BOARDS = ".memory-arena, .puzzle-stage, .flight-arena, .crossing-arena";

/** The open game lives in the browser history, so Back returns to all games and a refresh stays in the game. */
const openGame = (): GroveGameId | null => {
  const id = (window.history.state as { grove?: string } | null)?.grove;
  return id && id in GROVE_GAMES ? (id as GroveGameId) : null;
};

export default function Game() {
  // Phones show all games first and then one game. Larger windows show both, so a game is always ready there.
  const [opened, setGame] = useState<GroveGameId | null>(openGame);
  const game = opened ?? "pairs";
  const [muted, setMuted] = useState(() => isGameMuted());
  const [size, setSize] = useState(5);
  const pairCount = Math.floor((size * size) / 2);
  const [cards, setCards] = useState(() => createMemoryBoard(5));
  const [flipped, setFlipped] = useState<number[]>([]);
  const [matched, setMatched] = useState<number[]>([]);
  const [moves, setMoves] = useState(0);
  // A new round deals the cards again.
  const [round, setRound] = useState(0);
  const back = round % 2 ? "leaves" : "quarters";
  const [best, setBest] = useState<number | null>(null);
  const [previousBest, setPreviousBest] = useState<number | null>(null);
  const [storageReady, setStorageReady] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const goingBack = useRef(false);
  const { streaks, play } = useStreaks();

  // Only a move on the board counts as playing, not opening a game or pressing the buttons around it. Boards may keep
  // these events to themselves, so they are read on the way in.
  useEffect(() => {
    const onBoard = (target: EventTarget | null) => !!(target as HTMLElement | null)?.closest?.(BOARDS);
    const tap = (event: PointerEvent) => { if (onBoard(event.target)) play(game); };
    const key = (event: KeyboardEvent) => {
      const { target } = event;
      if (event.ctrlKey || event.metaKey || event.altKey || !/^([a-z0-9 ]|Enter|Arrow\w+)$/i.test(event.key)) return;
      // Most games listen to the whole page, so a key also counts when nothing is focused.
      if (onBoard(target) || (game !== "pairs" && target === document.body)) play(game);
    };
    window.addEventListener("pointerdown", tap, true);
    window.addEventListener("keydown", key, true);
    return () => { window.removeEventListener("pointerdown", tap, true); window.removeEventListener("keydown", key, true); };
  }, [game, play]);

  useEffect(() => {
    let live = true;
    setStorageReady(false);
    setBest(null);
    void readCover<number | null>(`grove-best-${size}`, null)
      .then((v) => {
        if (!live) return;
        setBest(v);
        setPreviousBest(v);
        setStorageReady(true);
      })
      .catch(() => {
        if (live) setStorageReady(true);
      });
    return () => {
      live = false;
    };
  }, [size]);

  useEffect(() => {
    if (flipped.length !== 2) return;
    const [a, b] = flipped;
    const isMatch = cards[a] === cards[b];
    const timer = setTimeout(
      () => {
        if (isMatch) {
          setMatched((old) => {
            const next = [...old, a, b];
            if (next.length === pairCount * 2) gameSfx.win();
            else gameSfx.match();
            return next;
          });
        }
        setFlipped([]);
      },
      isMatch ? 520 : 1050,
    );
    return () => clearTimeout(timer);
  }, [flipped, cards, pairCount]);

  useEffect(() => {
    if (
      matched.length === pairCount * 2 &&
      storageReady &&
      (best === null || moves < best)
    ) {
      setBest(moves);
      void writeCover(`grove-best-${size}`, moves).catch(() => {});
    }
  }, [matched, moves, best, storageReady, pairCount, size]);

  useEffect(() => {
    const move = () => { goingBack.current = false; setGame(openGame()); };
    window.addEventListener("popstate", move);
    return () => window.removeEventListener("popstate", move);
  }, []);

  function pick(id: GroveGameId) {
    // One step back always leads to all games, however many games were opened.
    if (openGame()) window.history.replaceState({ grove: id }, "");
    else window.history.pushState({ grove: id }, "");
    setGame(id);
    gameSfx.tap();
  }

  function showAll() {
    // This takes the same way as the Back button, so no empty steps pile up behind the page.
    if (openGame() && !goingBack.current) {
      goingBack.current = true;
      window.history.back();
    }
    setGame(null);
    gameSfx.tap();
  }

  function turn(index: number) {
    if (
      flipped.length >= 2 ||
      flipped.includes(index) ||
      matched.includes(index)
    )
      return;
    gameSfx.tap();
    setFlipped((old) => [...old, index]);
    if (flipped.length === 1) setMoves((n) => n + 1);
  }

  function restart(nextSize = size) {
    setPreviousBest(best);
    setSize(nextSize);
    setCards(createMemoryBoard(nextSize));
    setFlipped([]);
    setMatched([]);
    setMoves(0);
    setRound((n) => n + 1);
    gameSfx.tap();
  }

  function retry() {
    if (game === "pairs") return;
    // Some browsers remember a failed download until the page loads again.
    if (attempt > 0 && navigator.onLine) { window.location.reload(); return; }
    screens[game] = lazy(loaders[game]);
    setAttempt((n) => n + 1);
  }

  const toggleAudio = () => {
    const next = !muted;
    setGameMuted(next);
    setMuted(next);
    if (!next) gameSfx.tap();
  };

  const completed = matched.length === pairCount * 2;

  const Screen = game === "pairs" ? null : screens[game];
  const { label } = GROVE_GAMES[game];
  return (
    <div className="grove-site-body" data-open={opened !== null}>
      <div className="grove-home">
        <h1 className="sr-only">All games</h1>
        <div className="grove-games" role="group" aria-label="Choose a game">
          {GROVE_GAME_IDS.map((id) => (
            <button
              key={id}
              type="button"
              data-game={id}
              aria-pressed={game === id}
              onMouseEnter={() => preloadGame(id)}
              onFocus={() => preloadGame(id)}
              onClick={(event) => {
                // After a tap or click the keyboard belongs to the game, so Space starts it.
                if (event.detail > 0) event.currentTarget.blur();
                pick(id);
              }}
            >
              <GameArt id={id} />
              <span className="grove-game-name">{GROVE_GAMES[id].label}</span>
              <StreakFlame streak={streaks[id]} small />
            </button>
          ))}
        </div>
      </div>
      <div className="grove-play" data-game={game}>
        <div className="play-bar">
          <button type="button" className="play-icon play-back" aria-label="All games" title="All games" onClick={showAll}>
            <LayoutGrid size={21} aria-hidden="true" />
          </button>
          <h1>{label}</h1>
          <StreakFlame streak={streaks[game]} />
          <button type="button" className="play-icon" aria-pressed={!muted} aria-label={muted ? "Unmute game sounds" : "Mute game sounds"} onClick={toggleAudio}>
            {muted ? <VolumeX size={20} aria-hidden="true" /> : <Volume2 size={20} aria-hidden="true" />}
          </button>
        </div>
        {Screen ? (
          <GameBoundary key={`${game}-${attempt}`} label={label} onRetry={retry}>
            <Suspense fallback={<GameCoverPlaceholder id={game} label={label} />}>
              <Screen />
            </Suspense>
          </GameBoundary>
        ) : (
          <section className="grove-game" aria-label="Nature pairs memory game">
            <div className="game-score">
              <span>
                PAIRS{" "}
                <strong>
                  {matched.length / 2}
                  <small> / {pairCount}</small>
                </strong>
              </span>
              <span>
                MOVES <strong aria-live="polite">{moves}</strong>
              </span>
              <span>
                YOUR BEST <strong>{best ?? "—"}</strong>
              </span>
            </div>
            <div className="memory-arena" onContextMenu={(event) => event.preventDefault()}>
              <div
                key={round}
                className="memory-grid"
                style={{ "--board-size": size } as CSSProperties}
              >
                {cards.map((symbol, index) => {
                  if (symbol === -1)
                    return (
                      <div
                        key={index}
                        style={{ "--i": index } as CSSProperties}
                        className="memory-card memory-free"
                        aria-label="Free center space"
                      >
                        <Sprout aria-hidden="true" />
                        <span>FREE</span>
                      </div>
                    );
                  const picture = MEMORY_PICTURES[symbol % MEMORY_PICTURES.length];
                  const visible =
                    flipped.includes(index) || matched.includes(index);
                  return (
                    <button
                      key={index}
                      style={{ "--i": index, "--tint": picture.tint } as CSSProperties}
                      className={`memory-card ${visible ? "turned" : ""} ${matched.includes(index) ? "matched" : ""} ${flipped.length === 2 && flipped.includes(index) && cards[flipped[0]] !== cards[flipped[1]] ? "wrong" : ""}`}
                      {...quickPress(() => turn(index))}
                      aria-label={
                        visible
                          ? `Card ${index + 1}: pair ${symbol + 1}, ${picture.name}${matched.includes(index) ? ", matched" : ""}`
                          : `Turn card ${index + 1}`
                      }
                      aria-disabled={matched.includes(index)}
                    >
                      <span className="memory-flip" aria-hidden="true">
                        <span className="memory-face memory-face-down"><StillPicture key={back} id={`back-${back}`}><CardBack kind={back} /></StillPicture></span>
                        <span className="memory-face memory-face-up"><StillPicture id={`card-${picture.name}`}><svg viewBox="0 0 100 100">{picture.art}</svg></StillPicture></span>
                      </span>
                    </button>
                  );
                })}
              </div>
              {completed && (
                <GameOverlay
                  tone="won"
                  title="A lovely little finish"
                  subtitle={`All ${pairCount} pairs matched in ${moves} moves.`}
                  score={moves}
                  scoreLabel="Moves"
                  best={best}
                  bestLabel="Best"
                  isNewBest={previousBest === null || moves < previousBest}
                  actionLabel="Play again"
                  actionAriaLabel="Play Nature Pairs again"
                  onAction={() => restart()}
                />
              )}
            </div>
            <div className="game-bottom">
              <div className="game-note">
              <p role="status">
                {completed
                  ? "A lovely little finish. Play another round?"
                  : "Take your time. There is no clock."}
              </p>
              <ChoiceRow label="Board size" title="Board" value={size} onPick={(next) => restart(next)}
                choices={[5, 6, 7, 8].map((n) => ({ value: n, label: `${n}×${n}`, name: `${n} by ${n}` }))} />
              </div>
              <div className="game-buttons">
              <Button variant="quiet" onClick={() => restart()}>
                <RotateCcw size={16} /> New round
              </Button>
              </div>
            </div>
          </section>
        )}
      </div>
    </div>
  );
}
