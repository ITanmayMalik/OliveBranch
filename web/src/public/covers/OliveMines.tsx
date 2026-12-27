// Cover users: Minesweeper in the garden. Clear the grass without waking a beetle.
import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties, type KeyboardEvent, type MouseEvent, type PointerEvent } from "react";
import { CircleHelp, RefreshCw, Star, X } from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { readCover, writeCover } from "../../services/CoverStateStore";
import { gameSfx, playTone } from "./game-audio";
import { GROVE_GAMES } from "./grove-games";
import { countNear, flagMine, flagsLeft, minesAround, minesFit, minesLayout, minesStars, minesTime, MINES_LEVELS, newMines, openMine, type MinesLevel, type MinesPlay } from "./olive-mines";
import { ChoiceMenu } from "./puzzles/Pickers";
import { useMessage, useTyping } from "./puzzles/PuzzleFrame";

interface Saved { solved: number; level: MinesLevel; best: Partial<Record<MinesLevel, number>>; plays: Partial<Record<MinesLevel, MinesPlay>> }
const KEY = "puzzle-mines";
const FRESH: Saved = { solved: 0, level: "easy", best: {}, plays: {} };
const HOLD = 320;
const FRAME = 8;

const FlagArt = () => <svg className="mine-flag" viewBox="0 0 40 40" aria-hidden="true"><rect x="11" y="6" width="4" height="28" rx="2" className="pole" /><path d="M15 7h15.5c1.4 0 2 1.5 1.1 2.5L27 14.500l4.6 5c.9 1 .3 2.5-1.1 2.500H15Z" className="cloth" /></svg>;
const BeetleArt = () => (
  <svg className="mine-beetle" viewBox="0 0 40 40" aria-hidden="true">
    <path d="M10 14 4 10M9 22H3M11 29l-6 5M30 14l6-4M31 22h6M29 29l6 5M16 9l-3-5M24 9l3-5" className="legs" />
    <circle cx="20" cy="11" r="6" className="head" /><ellipse cx="20" cy="23" rx="12" ry="13" className="shell" />
    <path d="M20 11v25" className="seam" /><g className="head"><circle cx="14" cy="20" r="2.5" /><circle cx="26" cy="20" r="2.5" /><circle cx="15" cy="28" r="2.2" /><circle cx="25" cy="28" r="2.2" /></g>
  </svg>
);
const FlowerArt = () => <svg className="mine-flower" viewBox="0 0 40 40" aria-hidden="true"><g className="petals">{[0, 72, 144, 216, 288].map((a) => <circle key={a} cx="20" cy="11" r="7.5" transform={`rotate(${a} 20 20)`} />)}</g><circle cx="20" cy="20" r="5.5" className="heart" /></svg>;

type Show = "covered" | "flag" | "wrong" | "bloom" | "beetle" | "hit" | "open";
interface CellProps { i: number; row: number; column: number; show: Show; near: number; delay: number; tint: number; active: boolean }

const Cell = memo(function Cell({ i, row, column, show, near, delay, tint, active }: CellProps) {
  const said = { covered: "covered", flag: "flag", wrong: "flag, no beetle here", bloom: "beetle found", beetle: "beetle", hit: "beetle, woken", open: near ? `${near} near` : "empty" }[show];
  return (
    <button type="button" className="mine" data-i={i} data-show={show} data-odd={(row + column) % 2 === 1 || undefined} data-tint={tint}
      tabIndex={active ? 0 : -1} style={{ "--d": `${delay}ms` } as CSSProperties} aria-label={`Row ${row + 1}, column ${column + 1}, ${said}`}>
      {show === "open" && near > 0 && <b data-n={near}>{near}</b>}
      {(show === "flag" || show === "wrong") && <FlagArt />}
      {(show === "beetle" || show === "hit") && <BeetleArt />}
      {show === "bloom" && <FlowerArt />}
    </button>
  );
});

const matches = (query: string) => typeof window.matchMedia === "function" && window.matchMedia(query).matches;

export default function OliveMines() {
  const [saved, setSaved] = useState<Saved | null>(null);
  const store = useRef<Saved>(FRESH);
  const [round, setRound] = useState(0);
  const [flagging, setFlagging] = useState(false);
  const [zoom, setZoom] = useState(0);
  const [help, setHelp] = useState(false);
  const [card, setCard] = useState<"wait" | "shown" | "closed">("wait");
  const [newBest, setNewBest] = useState(false);
  const [waves, setWaves] = useState<number[]>([]);
  const [at, setAt] = useState(0);
  const [box, setBox] = useState({ width: 0, height: 0, touch: false });
  const [message, say] = useMessage("");
  const [, tick] = useState(0);
  const clock = useRef(0);
  const stage = useRef<HTMLDivElement>(null);
  const view = useRef<HTMLDivElement>(null);
  const frame = useRef<HTMLElement>(null);
  const press = useRef({ held: false, timer: 0, x: 0, y: 0, touch: false, keys: false, square: null as HTMLElement | null });

  const level = saved?.level ?? "easy";
  const play = saved?.plays[level] ?? null;
  const { cols, rows } = MINES_LEVELS[level];
  const status = play?.status ?? "new";
  const over = status === "won" || status === "lost";
  const layout = minesLayout(level, box.width - FRAME, box.height - FRAME, box.touch, zoom);
  // How the board is shown. On a tall screen it is turned, so rows become columns.
  const wide = layout.tall ? rows : cols;
  const high = layout.tall ? cols : rows;
  const squareAt = useCallback((row: number, column: number) => (layout.tall ? column * cols + row : row * cols + column), [layout.tall, cols]);
  const placeOf = (i: number) => (layout.tall ? [i % cols, Math.floor(i / cols)] : [Math.floor(i / cols), i % cols]);

  const keep = useCallback((next: Saved) => {
    store.current = next;
    setSaved(next);
    void writeCover(KEY, next).catch(() => {});
  }, []);

  const saveTime = useCallback(() => {
    const now = store.current, open = now.plays[now.level];
    if (open?.status !== "on" || open.ms === clock.current) return;
    store.current = { ...now, plays: { ...now.plays, [now.level]: { ...open, ms: clock.current } } };
    void writeCover(KEY, store.current).catch(() => {});
  }, []);

  /** Shows a level: the unfinished board when there is one, otherwise a new board. */
  const show = useCallback((from: Saved, to: MinesLevel, fresh = false) => {
    const old = from.plays[to];
    const next = !fresh && minesFit(old, to) ? old : newMines(to);
    clock.current = next.ms;
    keep({ ...from, level: to, plays: { ...from.plays, [to]: next } });
    setRound((n) => n + 1);
    setWaves([]);
    setCard("wait");
    setNewBest(false);
    setHelp(false);
    setAt(Math.floor(MINES_LEVELS[to].rows / 2) * MINES_LEVELS[to].cols + Math.floor(MINES_LEVELS[to].cols / 2));
    say("");
  }, [keep]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    let live = true;
    void readCover<Partial<Saved>>(KEY, FRESH).catch(() => FRESH).then((found) => {
      if (!live) return;
      const first = { ...FRESH, ...found };
      show(first, first.level in MINES_LEVELS ? first.level : "easy");
    });
    return () => { live = false; };
  }, [show]);

  useLayoutEffect(() => {
    if (!saved || !stage.current || typeof ResizeObserver === "undefined") return;
    const watch = new ResizeObserver(([{ contentRect }]) => setBox({ width: contentRect.width, height: contentRect.height, touch: matches("(pointer: coarse)") }));
    watch.observe(stage.current);
    return () => watch.disconnect();
  }, [saved !== null]); // eslint-disable-line react-hooks/exhaustive-deps

  // A board larger than its window starts in the middle.
  useLayoutEffect(() => {
    const el = view.current;
    if (el) { el.scrollLeft = (el.scrollWidth - el.clientWidth) / 2; el.scrollTop = (el.scrollHeight - el.clientHeight) / 2; }
  }, [round, box.width > 0, layout.tall]); // eslint-disable-line react-hooks/exhaustive-deps

  // Two fingers change the size of the squares, and the spot between them stays in place.
  const { least } = layout;
  useEffect(() => {
    const el = view.current, grid = el?.firstElementChild as HTMLElement | null;
    if (!el || !grid) return;
    let pinch: { gap: number; from: number; size: number; x: number; y: number } | null = null;
    const read = ({ touches: [a, b] }: TouchEvent) => {
      const frameBox = el.getBoundingClientRect();
      return { gap: Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY)), x: (a.clientX + b.clientX) / 2 - frameBox.left, y: (a.clientY + b.clientY) / 2 - frameBox.top };
    };
    const begin = (event: TouchEvent) => {
      if (event.touches.length !== 2) return;
      if (event.cancelable) event.preventDefault();
      const { gap, x, y } = read(event), size = parseFloat(grid.style.getPropertyValue("--s"));
      pinch = { gap, from: size, size, x: (el.scrollLeft + x) / size, y: (el.scrollTop + y) / size };
    };
    const change = (event: TouchEvent) => {
      if (!pinch || event.touches.length !== 2) return;
      if (event.cancelable) event.preventDefault();
      const { gap, x, y } = read(event);
      pinch.size = Math.max(least, Math.min(56, pinch.from * gap / pinch.gap));
      el.dataset.slides = "true";
      grid.style.setProperty("--s", `${pinch.size}px`);
      el.scrollLeft = pinch.x * pinch.size - x;
      el.scrollTop = pinch.y * pinch.size - y;
    };
    const end = () => {
      if (!pinch) return;
      const size = Math.round(pinch.size);
      pinch = null;
      grid.style.setProperty("--s", `${size}px`);
      el.dataset.slides = String(size > least);
      setZoom(size);
    };
    el.addEventListener("touchstart", begin, { passive: false });
    el.addEventListener("touchmove", change, { passive: false });
    el.addEventListener("touchend", end);
    el.addEventListener("touchcancel", end);
    return () => { el.removeEventListener("touchstart", begin); el.removeEventListener("touchmove", change); el.removeEventListener("touchend", end); el.removeEventListener("touchcancel", end); };
  }, [round, least]);

  // The clock runs from the first square and rests while the page is hidden or the instructions are open.
  const running = status === "on" && !help;
  useEffect(() => {
    if (!running) return;
    let last = performance.now(), beats = 0;
    const add = () => { const now = performance.now(); if (!document.hidden) clock.current += now - last; last = now; };
    const timer = window.setInterval(() => { add(); tick((n) => n + 1); if (++beats % 20 === 0) saveTime(); }, 250);
    const hide = () => { const now = performance.now(); if (document.hidden) { clock.current += now - last; saveTime(); } last = now; };
    document.addEventListener("visibilitychange", hide);
    window.addEventListener("pagehide", saveTime);
    return () => {
      add();
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", hide);
      window.removeEventListener("pagehide", saveTime);
      saveTime();
    };
  }, [running, round, saveTime]);

  /** When each square moves: outwards from the last one, and beetles one after another. */
  function wave(before: MinesPlay, after: MinesPlay) {
    const x = after.from % cols, y = Math.floor(after.from / cols);
    const far = (i: number) => Math.hypot((i % cols) - x, Math.floor(i / cols) - y);
    const next = after.open.map((open, i) => (open && !before.open[i] ? Math.round(far(i) * 24) : waves[i] ?? 0));
    const longest = Math.max(0, ...after.open.map((open, i) => (open && !before.open[i] ? next[i] : 0)));
    if (after.status !== "won" && after.status !== "lost") return { next, total: longest };
    const start = after.status === "won" ? Math.min(longest, 400) : 260;
    const beetles = after.mines.flatMap((mine, i) => (mine && i !== after.from && !(after.status === "lost" && after.flags[i]) ? [i] : [])).sort((a, b) => far(a) - far(b));
    const step = Math.min(80, 1200 / Math.max(1, beetles.length));
    beetles.forEach((i, n) => { next[i] = Math.round(start + n * step); });
    return { next, total: start + beetles.length * step };
  }

  const ending = useRef(0);
  useEffect(() => () => window.clearTimeout(ending.current), []);

  function apply(next: MinesPlay) {
    if (!play || next === play) return false;
    const now = { ...next, ms: clock.current };
    const { next: delays, total } = wave(play, now);
    setWaves(delays);
    say("");
    const { best, solved, plays } = store.current;
    const won = now.status === "won", old = best[level];
    const record = won && (old === undefined || now.ms < old);
    keep({ ...store.current, plays: { ...plays, [level]: now }, solved: solved + (won ? 1 : 0), best: record ? { ...best, [level]: now.ms } : best });
    if (won || now.status === "lost") {
      setNewBest(record);
      setFlagging(false);
      setCard("wait");
      window.clearTimeout(ending.current);
      ending.current = window.setTimeout(() => setCard("shown"), matches("(prefers-reduced-motion: reduce)") ? 300 : total + 550);
      if (won) gameSfx.win(); else gameSfx.miss();
    }
    return true;
  }

  function flag(i: number) {
    if (!play || over || !apply(flagMine(play, i))) return;
    playTone(play.flags[i] ? 360 : 560, 0.07, "triangle", 0.05, play.flags[i] ? 280 : 700);
  }

  function dig(i: number) {
    if (!play) return;
    if (over) {
      // A tap while the board still moves goes straight to the result.
      if (card === "wait") { window.clearTimeout(ending.current); setCard("shown"); }
      return;
    }
    if (flagging && !play.open[i]) { flag(i); return; }
    if (play.flags[i]) { say("Flagged. Lift the flag before you open it."); return; }
    const next = openMine(play, i);
    if (apply(next)) { if (next.status === "on") gameSfx.tap(); return; }
    const around = minesAround(cols, rows)[i], need = around.filter((j) => play.mines[j]).length;
    if (need && around.some((j) => !play.open[j] && !play.flags[j])) say(`This ${need} needs ${need} ${need === 1 ? "flag" : "flags"} around it first.`);
  }

  function start(to = level, fresh = true) {
    window.clearTimeout(ending.current);
    saveTime();
    gameSfx.tap();
    const refocus = press.current.keys;
    if (to !== level) setZoom(0);
    show(store.current, to, fresh);
    if (refocus) requestAnimationFrame(() => view.current?.querySelector<HTMLElement>('[tabindex="0"]')?.focus());
  }

  /** Arrows, Enter and F. Answers whether the key meant something here. */
  function key(name: string, onSquare: boolean) {
    press.current.keys = true;
    if (name === "f" || name === "F") { flag(at); return true; }
    if ((name === "Enter" || name === " ") && !onSquare && card !== "shown") { dig(at); return true; }
    const move = ({ ArrowLeft: [0, -1], ArrowRight: [0, 1], ArrowUp: [-1, 0], ArrowDown: [1, 0], Home: [0, -99], End: [0, 99] } as Record<string, number[]>)[name];
    if (!move || card === "shown") return false;
    const [row, column] = placeOf(at);
    const to = squareAt(Math.min(high - 1, Math.max(0, row + move[0])), Math.min(wide - 1, Math.max(0, column + move[1])));
    setAt(to);
    view.current?.querySelector<HTMLElement>(`[data-i="${to}"]`)?.focus();
    return true;
  }
  useTyping((name) => key(name, false));

  const squareOf = (event: { target: EventTarget }) => {
    const i = (event.target as HTMLElement).closest<HTMLElement>("[data-i]")?.dataset.i;
    return i === undefined ? -1 : Number(i);
  };
  const letGo = () => {
    window.clearTimeout(press.current.timer);
    press.current.square?.removeAttribute("data-hold");
    press.current.square = null;
  };
  useEffect(() => letGo, []);
  // The held square is flagged with the newest board, not the one from when the finger came down.
  const latestFlag = useRef(flag);
  latestFlag.current = flag;
  const board = {
    onPointerDown: (event: PointerEvent) => {
      const i = squareOf(event), now = press.current;
      letGo();
      now.held = false;
      now.keys = false;
      now.touch = event.pointerType !== "mouse";
      now.x = event.clientX;
      now.y = event.clientY;
      // A second finger means zooming, so neither finger opens or flags anything.
      if (!event.isPrimary) { now.held = true; return; }
      if (i < 0 || !now.touch) return;
      if (play && !play.open[i] && !over) {
        now.square = (event.target as HTMLElement).closest<HTMLElement>("[data-i]");
        now.square?.setAttribute("data-hold", "");
      }
      now.timer = window.setTimeout(() => {
        now.held = true;
        letGo();
        setAt(i);
        latestFlag.current(i);
        if (play && !play.open[i] && !over) navigator.vibrate?.(12);
      }, HOLD);
    },
    onPointerMove: (event: PointerEvent) => {
      const now = press.current;
      if (!now.touch || now.held || Math.hypot(event.clientX - now.x, event.clientY - now.y) <= 10) return;
      // A finger that slides away changes nothing on the board.
      now.held = true;
      letGo();
    },
    onPointerUp: letGo,
    onPointerCancel: letGo,
    onClick: (event: MouseEvent) => {
      const i = squareOf(event);
      if (i < 0 || press.current.held) { press.current.held = false; return; }
      setAt(i);
      dig(i);
    },
    onContextMenu: (event: MouseEvent) => {
      event.preventDefault();
      const i = squareOf(event);
      if (i < 0 || press.current.touch) return;
      setAt(i);
      flag(i);
    },
    onKeyDown: (event: KeyboardEvent) => {
      if (event.ctrlKey || event.metaKey || event.altKey) return;
      if (event.key === "Enter" || event.key === " ") { press.current.keys = true; return; }
      if (key(event.key, true)) event.preventDefault();
    },
  };

  const near = useMemo(() => (play?.mines.length ? countNear(play.mines, minesAround(cols, rows)) : []), [play?.mines, cols, rows]);
  const cells = useMemo(() => {
    if (!play) return null;
    const look = (i: number): Show => {
      const mine = play.mines[i];
      if (play.status === "won" && mine) return "bloom";
      if (play.status === "lost") {
        if (i === play.from) return "hit";
        if (play.flags[i]) return mine ? "flag" : "wrong";
        if (mine) return "beetle";
      }
      return play.open[i] ? "open" : play.flags[i] ? "flag" : "covered";
    };
    return Array.from({ length: wide * high }, (_, spot) => {
      const row = Math.floor(spot / wide), column = spot % wide, i = squareAt(row, column), shown = look(i);
      return <Cell key={i} i={i} row={row} column={column} show={shown} near={shown === "open" ? near[i] : 0} delay={waves[i] ?? 0} tint={shown === "bloom" ? i % 4 : 0} active={i === at} />;
    });
  }, [play, near, waves, at, wide, high, squareAt]);

  const left = play ? flagsLeft(play) : MINES_LEVELS[level].mines;
  const best = saved?.best[level];
  const time = over ? play!.ms : clock.current;
  const won = status === "won";
  const stars = won ? minesStars(level, time) : 0;
  const cleared = play ? play.open.filter((open, i) => open && !play.mines[i]).length : 0;
  const note = message || (won ? "Every beetle is still asleep." : status === "lost" ? "A beetle woke up." : flagging ? "Pick a square to flag it."
    : box.touch ? (status === "new" ? "Tap to start. Press and hold to flag." : layout.slides ? "Drag to look around, pinch to zoom." : "Press and hold a square to flag it.")
      : status === "new" ? "Click anywhere to start." : "Right click or F sets a flag.");

  function closeHelp() {
    setHelp(false);
    frame.current?.querySelector<HTMLElement>(".game-buttons [aria-label='How to play']")?.focus();
  }

  return (
    <section ref={frame} className="grove-game puzzle-game" data-game="mines" aria-label="Minesweeper game">
      <div className="game-score">
        <span>BEETLES <strong>{left}</strong></span>
        <span>TIME <strong>{minesTime(time)}</strong></span>
        <span>BEST <strong>{best === undefined ? "—" : minesTime(best)}</strong></span>
      </div>
      <div className="puzzle-arena">
        {/* Only for keyboards and screen readers: it shows while it has the focus. */}
        <button type="button" className="mines-switch" aria-pressed={flagging} disabled={!play || over} onClick={() => setFlagging(!flagging)}>Flag squares</button>
        {!play ? <div className="puzzle-empty"><p>Setting up the board…</p></div> : (
          <div className="puzzle-stage" ref={stage}>
            <div className="mines-view" ref={view} data-slides={layout.slides} key={round}>
              <div className="mines-board" role="group" aria-label={`Board, ${high} rows by ${wide} columns`} data-status={status} data-settled={over && card !== "wait"}
                style={{ "--s": `${layout.size}px`, "--cols": wide } as CSSProperties} {...board}>
                {cells}
              </div>
            </div>
          </div>
        )}
        {help && (
          <div className="puzzle-sheet" role="dialog" aria-label="How to play Minesweeper" onKeyDown={(event) => { if (event.key === "Escape") closeHelp(); }}>
            <button type="button" className="puzzle-sheet-close" aria-label="Close" autoFocus onClick={closeHelp}><X size={22} aria-hidden="true" /></button>
            <h2>How to play</h2>
            <ol>{GROVE_GAMES.mines.steps.map((step) => <li key={step}>{step}</li>)}</ol>
          </div>
        )}
        {over && card === "shown" && !help && (
          <div className="puzzle-result-wrap">
            <div className="puzzle-result" data-won={won}>
              {won ? (
                <>
                  <span className="puzzle-confetti" aria-hidden="true">{Array.from({ length: 22 }, (_, i) => <i key={i} />)}</span>
                  <div className="puzzle-stars" role="img" aria-label={`${stars} of 3 stars`}>
                    {[1, 2, 3].map((n) => <Star key={n} size={n === 2 ? 58 : 44} data-on={n <= stars} aria-hidden="true" />)}
                  </div>
                </>
              ) : <BeetleArt />}
              <h2>{won ? "Garden cleared!" : "Not this time"}</h2>
              <p>{won ? (newBest ? `${minesTime(time)}, your best time.` : `${minesTime(time)}. Your best is ${minesTime(best ?? time)}.`) : `${cleared} of ${cols * rows - MINES_LEVELS[level].mines} squares cleared.`}</p>
              <Button autoFocus={press.current.keys} onClick={() => start()}>{won ? "Play again" : "Try again"}</Button>
              <button type="button" className="puzzle-look" onClick={() => setCard("closed")}>See the board</button>
            </div>
          </div>
        )}
      </div>
      <div className="game-bottom">
        <div className="game-note">
          <p role="status">{note}</p>
          <ChoiceMenu label="Level" value={level} onPick={(next) => start(next, false)}
            choices={(Object.keys(MINES_LEVELS) as MinesLevel[]).map((value) => ({ value, label: value[0].toUpperCase() + value.slice(1) }))} />
        </div>
        <div className="game-buttons">
          <Button variant="quiet" aria-label="How to play" onClick={() => setHelp((open) => !open)}><CircleHelp size={18} aria-hidden="true" /></Button>
          <Button variant="quiet" onClick={() => start()} disabled={!play}><RefreshCw size={16} aria-hidden="true" /> New game</Button>
        </div>
      </div>
    </section>
  );
}
