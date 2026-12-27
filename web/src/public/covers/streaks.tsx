// Cover users: counts how many days in a row each game was played, and shows it as a small flame.
import { useCallback, useEffect, useRef, useState } from "react";
import { Flame } from "lucide-react";
import { readCover, writeCover } from "../../services/CoverStateStore";
import type { GroveGameId } from "./grove-games";
import { epochDay } from "./puzzles/usePuzzle";

export interface Streak { days: number; last: number }
export type Streaks = Partial<Record<GroveGameId, Streak>>;

/** The streak after playing on this day. A missed day starts again at one. */
export function played(old: Streak | undefined, day: number): Streak {
  if (old && old.last >= day) return old;
  return { days: old && old.last === day - 1 ? old.days + 1 : 1, last: day };
}

/** The streak worth showing: it survives until a whole day was missed. */
export function streakDays(streak: Streak | undefined, day: number) {
  return streak && streak.last >= day - 1 ? streak.days : 0;
}

export function useStreaks() {
  const [streaks, setStreaks] = useState<Streaks>({});
  // Null until the saved streaks are read. Games played before that wait here.
  const saved = useRef<Streaks | null>(null);
  const waiting = useRef(new Set<GroveGameId>());

  const play = useCallback((id: GroveGameId) => {
    if (!saved.current) { waiting.current.add(id); return; }
    const old = saved.current[id];
    const next = played(old, epochDay());
    if (next === old) return;
    saved.current = { ...saved.current, [id]: next };
    setStreaks(saved.current);
    void writeCover("grove-streaks", saved.current).catch(() => {});
  }, []);

  useEffect(() => {
    let live = true;
    void readCover<Streaks>("grove-streaks", {}).catch(() => ({})).then((found) => {
      if (!live) return;
      saved.current = found;
      setStreaks(found);
      waiting.current.forEach(play);
      waiting.current.clear();
    });
    return () => { live = false; };
  }, [play]);

  return { streaks, play };
}

export function StreakFlame({ streak, small = false }: { streak: Streak | undefined; small?: boolean }) {
  const day = epochDay();
  const days = streakDays(streak, day);
  if (!days || (small && days < 2)) return null;
  const today = streak!.last >= day;
  const text = `${days} ${days === 1 ? "day" : "days"}`;
  return (
    <span className="streak" key={days} data-today={today} data-small={small || undefined} role="img"
      aria-label={small ? undefined : today ? `Streak: ${text}` : `Streak: ${text}. Play today to keep it.`}
      aria-hidden={small || undefined}
      title={small ? undefined : today ? `${text} in a row` : "Play today to keep your streak"}>
      <Flame size={small ? 13 : 17} aria-hidden="true" />
      <span>{days}{!small && <span className="streak-word"> {days === 1 ? "day" : "days"}</span>}</span>
    </span>
  );
}
