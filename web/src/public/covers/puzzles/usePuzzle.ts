// Cover users: gives each puzzle game today's puzzle first, then a new one as often as the player likes.
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { readCover, writeCover } from "../../../services/CoverStateStore";

export interface Round<S> { day: number; index: number; seed: number; number: number; done: boolean; seen: number[]; state: S | null; solved: number; level: string; print?: string }

/** Marks which puzzle a saved board belongs to, so a changed puzzle file never meets an old board. */
export function fingerprint(line: string) {
  let sum = 5381;
  for (let i = 0; i < line.length; i++) sum = (Math.imul(sum, 33) ^ line.charCodeAt(i)) >>> 0;
  return `${line.length}-${sum.toString(36)}`;
}

const files = new Map<string, Promise<string[]>>();

export function loadLines(file: string): Promise<string[]> {
  let lines = files.get(file);
  if (!lines) {
    lines = fetch(`/games/${file}.txt`).then(async (response) => {
      if (!response.ok) throw new Error(`Puzzle file ${file} returned ${response.status}`);
      return (await response.text()).split(/\r?\n/).filter((line) => line && !line.startsWith("#"));
    });
    // A failed download is forgotten, so trying again asks the server again.
    lines.catch(() => files.delete(file));
    files.set(file, lines);
  }
  return lines;
}

/** Days since 1 January 1970 on this device's calendar. The phone app picks its daily puzzle the same way. */
export function epochDay(now = new Date()) {
  return Math.floor(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate()) / 86_400_000);
}

/** The next puzzle for a round: today's one for a new day, otherwise one that has not been played yet. */
export function nextRound<S>(allowed: number[], old: Round<S> | null, day: number, daily: boolean, random = Math.random): Round<S> {
  const base = { day, done: false, state: null, solved: old?.solved ?? 0, level: old?.level ?? "" };
  if (daily) {
    const index = allowed[day % allowed.length];
    return { ...base, index, seed: 0, number: 0, seen: [...(old?.seen ?? []).filter((i) => i !== index), index] };
  }
  const seen = old?.seen ?? [];
  const fresh = allowed.filter((i) => !seen.includes(i));
  // Once every puzzle was played, start over, but never with the one just finished.
  const others = allowed.filter((i) => i !== old?.index);
  const pool = fresh.length ? fresh : others.length ? others : allowed;
  const index = pool[Math.floor(random() * pool.length)];
  const kept = fresh.length ? seen : seen.filter((i) => !allowed.includes(i));
  return { ...base, index, seed: 1 + Math.floor(random() * 2_000_000_000), number: (old?.number ?? 0) + 1, seen: [...kept, index] };
}

export function usePuzzle<P, S>({ id, file, parse, start, levelOf }: {
  id: string;
  file: string;
  parse: (line: string, seed: number) => P | null;
  start: (puzzle: P, seed: number) => S;
  /** For games with a difficulty choice: the level of a puzzle line. */
  levelOf?: (line: string) => string;
}) {
  const [lines, setLines] = useState<string[] | null>(null);
  const [round, setRound] = useState<Round<S> | null>(null);
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const game = useRef({ parse, start, levelOf });
  const key = `puzzle-${id}`;

  const allowed = useCallback((all: string[], level: string) => {
    const every = all.map((_, i) => i);
    const { levelOf: of } = game.current;
    return of && level ? every.filter((i) => of(all[i]) === level) : every;
  }, []);

  useEffect(() => {
    let live = true;
    setFailed(false);
    void Promise.all([loadLines(file), readCover<Round<S> | null>(key, null).catch(() => null)])
      .then(([all, saved]) => {
        if (!live) return;
        const day = epochDay();
        const usable = saved && saved.index < all.length ? saved : null;
        // An unfinished puzzle stays open. After a finished one, opening the page again starts a new one.
        const fits = !!usable && usable.print === fingerprint(all[usable.index]) && game.current.parse(all[usable.index], usable.seed) !== null;
        const next = usable && fits && usable.day === day && !usable.done
          ? usable
          : nextRound(allowed(all, usable?.level ?? ""), usable && usable.day !== day ? { ...usable, number: 0 } : usable, day, (usable?.day !== day || (!fits && !usable.done)) && !usable?.level);
        setLines(all);
        setRound(next);
      })
      .catch(() => { if (live) setFailed(true); });
    return () => { live = false; };
  }, [allowed, attempt, file, key]);

  const save = useCallback((next: Round<S>) => {
    const kept = lines ? { ...next, print: fingerprint(lines[next.index]) } : next;
    setRound(kept);
    void writeCover(key, kept).catch(() => {});
  }, [key, lines]);

  const line = lines && round ? lines[round.index] : null;
  const seed = round?.seed ?? 0;
  const puzzle = useMemo(() => (line === null ? null : game.current.parse(line, seed)), [line, seed]);
  const state = useMemo(
    () => (puzzle ? round?.state ?? game.current.start(puzzle, seed || epochDay()) : null),
    [puzzle, round?.state, seed],
  );

  return {
    failed: failed || (line !== null && !puzzle),
    retry: () => setAttempt((n) => n + 1),
    puzzle,
    state,
    round,
    /** Saves the board. Pass true when the round has just ended. */
    update: (next: S, done = false, won = done) => {
      if (round) save({ ...round, state: next, done: round.done || done, solved: round.solved + (done && won && !round.done ? 1 : 0) });
    },
    next: (level = round?.level ?? "") => {
      if (lines && round) save(nextRound(allowed(lines, level), { ...round, level }, epochDay(), false));
    },
    restart: () => { if (round) save({ ...round, state: null, done: false }); },
  };
}
