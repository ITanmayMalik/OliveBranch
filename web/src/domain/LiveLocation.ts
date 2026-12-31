// Staff and admins: decides whether a shared position is live or only the last known one.
import { useEffect, useState } from "react";

// Android uploads at least once a minute while tracking, so two minutes without one is not live.
export const LIVE_LOCATION_MAX_AGE_MS = 2 * 60 * 1000;

export function isLiveLocation(point: { active: boolean; updatedAt: number }, now = Date.now()) {
  // A time far in the future comes from a wrong clock and cannot be trusted either.
  return point.active && Math.abs(now - point.updatedAt) <= LIVE_LOCATION_MAX_AGE_MS;
}

export function locationAge(updatedAt: number, now = Date.now()) {
  if (updatedAt - now > LIVE_LOCATION_MAX_AGE_MS) return "time not reliable";
  const minutes = Math.floor(Math.max(0, now - updatedAt) / 60_000);
  if (minutes < 1) return "less than a minute ago";
  const [count, unit] = minutes < 60 ? [minutes, "minute"]
    : minutes < 2880 ? [Math.floor(minutes / 60), "hour"] : [Math.floor(minutes / 1440), "day"];
  return `${count} ${unit}${count === 1 ? "" : "s"} ago`;
}

// Re-renders on a timer so a position stops being live even when no new data arrives.
export function useNow(intervalMs = 10_000) {
  const [, setTick] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setTick((tick) => tick + 1), intervalMs);
    return () => clearInterval(timer);
  }, [intervalMs]);
  return Date.now();
}
