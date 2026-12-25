// User map: looks up places while typing and drops any answer that belongs to older text.
import { useEffect, useState } from "react";

export type Place = { label: string; latitude: number; longitude: number };
export type PlaceSearch = {
  status: "idle" | "loading" | "ready" | "error";
  places: Place[];
};

const IDLE: PlaceSearch = { status: "idle", places: [] };
const TYPING_PAUSE_MS = 150;

function isPlace(value: unknown): value is Place {
  const place = value as Partial<Place> | null;
  return typeof place?.label === "string" && place.label !== "" &&
    Number.isFinite(place.latitude) && Number.isFinite(place.longitude);
}

export async function searchPlaces(query: string, signal?: AbortSignal): Promise<Place[]> {
  const response = await fetch(`/api/locations?q=${encodeURIComponent(query)}`, { signal });
  if (!response.ok) throw new Error("Place search failed.");
  const body: { locations?: unknown } = await response.json();
  return Array.isArray(body.locations) ? body.locations.filter(isPlace) : [];
}

/** Searches after a short pause. Pass an empty string to stop searching. */
export function usePlaceSearch(query: string): PlaceSearch {
  const text = query.trim();
  const [search, setSearch] = useState<PlaceSearch>(IDLE);

  useEffect(() => {
    if (text.length < 2) {
      setSearch(IDLE);
      return;
    }
    const controller = new AbortController();
    setSearch((current) => ({ status: "loading", places: current.places }));
    const timer = window.setTimeout(() => {
      searchPlaces(text, controller.signal)
        .then((places) => {
          if (!controller.signal.aborted) setSearch({ status: "ready", places });
        })
        .catch(() => {
          if (!controller.signal.aborted) setSearch({ status: "error", places: [] });
        });
    }, TYPING_PAUSE_MS);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [text]);

  return search;
}

/** Straight-line distance, worded for a short label such as "2.4 km away". */
export function distanceAway(
  from: { latitude: number; longitude: number },
  to: { latitude: number; longitude: number },
): string {
  const radians = (degrees: number) => (degrees * Math.PI) / 180;
  const a =
    Math.sin(radians(to.latitude - from.latitude) / 2) ** 2 +
    Math.cos(radians(from.latitude)) * Math.cos(radians(to.latitude)) *
      Math.sin(radians(to.longitude - from.longitude) / 2) ** 2;
  const km = 12742 * Math.asin(Math.min(1, Math.sqrt(a)));
  if (km < 1) return `${Math.round((km * 1000) / 10) * 10} m away`;
  return `${km < 10 ? km.toFixed(1) : Math.round(km)} km away`;
}
