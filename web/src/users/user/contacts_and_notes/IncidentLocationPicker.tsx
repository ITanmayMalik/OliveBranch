// User incident notes: lets the user search for an address or place a pin on a map.
import { useEffect, useRef, useState } from "react";
import { LocateFixed, MapPin } from "lucide-react";
import { FadedMap } from "../../shared/FadedMap";

type LocationResult = {
  label: string;
  latitude: number;
  longitude: number;
};

type IncidentLocationPickerProps = {
  label: string;
  latitude?: number;
  longitude?: number;
  onChange: (result: LocationResult) => void;
};

// Keeps the current GPS dot separate from the selected incident pin.
function IncidentMap({ latitude, longitude, onChange }: Omit<IncidentLocationPickerProps, "label">) {
  const [current, setCurrent] = useState<{ latitude: number; longitude: number }>();
  const [locationError, setLocationError] = useState("");
  const selected = latitude !== undefined && longitude !== undefined &&
    Number.isFinite(latitude) && Number.isFinite(longitude) ? { latitude, longitude } : undefined;
  return (
    <div className="incident-map-wrap">
      <button type="button" className="button outline" onClick={() => {
        setLocationError("");
        const failed = () => setLocationError("Your location is unavailable. You can still use the map.");
        if (!navigator.geolocation) return failed();
        navigator.geolocation.getCurrentPosition(
          ({ coords }) => setCurrent({ latitude: coords.latitude, longitude: coords.longitude }),
          failed,
          { maximumAge: 60_000, timeout: 10_000 },
        );
      }}>
        <LocateFixed aria-hidden="true" size={17} /> Show my current location
      </button>
      {locationError && <small className="error" role="alert">{locationError}</small>}
      <FadedMap
        className="incident-map"
        label="Incident location map"
        current={current}
        selected={selected}
        onSelect={(point) => onChange({
          ...point,
          label: "Dropped pin (" + point.latitude.toFixed(5) + ", " + point.longitude.toFixed(5) + ")",
        })}
      />
      <small>Choose a spot on the map. Drag the pin to adjust it.</small>
    </div>
  );
}

const MAX_CACHE_ENTRIES = 64;
const addressCache = new Map<string, LocationResult[]>();

// Fetches the map code early, only once the user reaches for the map button.
const warmUpMap = () => void import("mapbox-gl").catch(() => undefined);

// Suggestions follow the typing. A slower answer to an older search is dropped.
export function IncidentLocationPicker({
  label,
  latitude,
  longitude,
  onChange,
}: IncidentLocationPickerProps) {
  const [query, setQuery] = useState(label);
  // The parent stores each typed letter as the label, so a search depends on typing, not on a different label.
  const [typing, setTyping] = useState(false);
  const [results, setResults] = useState<LocationResult[]>([]);
  const [message, setMessage] = useState("");
  const [mapOpen, setMapOpen] = useState(false);
  const reverseLookup = useRef<AbortController | null>(null);

  useEffect(() => () => reverseLookup.current?.abort(), []);

  useEffect(() => setQuery(label), [label]);
  useEffect(() => {
    const trimmed = query.trim();
    if (trimmed.length < 2 || !typing) {
      setResults([]);
      setMessage("");
      return;
    }
    const cacheKey = trimmed.toLowerCase().replace(/\s+/g, " ");
    const cached = addressCache.get(cacheKey);
    if (cached) {
      setResults(cached);
      setMessage("");
      return;
    }
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      fetch(`/api/locations?q=${encodeURIComponent(trimmed)}`, {
        signal: controller.signal,
      })
        .then(async (response) => {
          const body = await response.json();
          if (controller.signal.aborted) return;
          if (!response.ok) throw new Error(body.error ?? "Address search failed.");
          const locations: LocationResult[] = body.locations ?? [];
          if (addressCache.size >= MAX_CACHE_ENTRIES) {
            const oldestKey = addressCache.keys().next().value;
            if (oldestKey !== undefined) addressCache.delete(oldestKey);
          }
          addressCache.set(cacheKey, locations);
          setResults(locations);
          setMessage("");
        })
        .catch((failure) => {
          if (controller.signal.aborted || failure.name === "AbortError") return;
          setResults([]);
          setMessage(failure.message);
        });
    }, 50);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [query, typing]);

  // A map selection is reverse-geocoded when possible, but coordinates remain usable if lookup fails.
  function chooseMapPoint(result: LocationResult) {
    reverseLookup.current?.abort();
    const controller = new AbortController();
    reverseLookup.current = controller;
    chooseLocation(result);
    void fetch("/api/locations?latitude=" + result.latitude + "&longitude=" + result.longitude, {
      signal: controller.signal,
    })
      .then(async (response) => {
        const body = await response.json();
        const label = body.locations?.[0]?.label;
        if (!controller.signal.aborted && response.ok && typeof label === "string" && label) {
          chooseLocation({ ...result, label });
        }
      })
      .catch(() => undefined);
  }

  function chooseLocation(result: LocationResult) {
    setTyping(false);
    onChange(result);
    setQuery(result.label);
    setResults([]);
  }

  return (
    <div className="incident-location-picker">
      <div className="field">
        <label htmlFor="incident-location-input">Location of incident</label>
        <div className="incident-location-input">
          <input
            id="incident-location-input"
            value={query}
            onChange={(event) => {
              reverseLookup.current?.abort();
              setTyping(true);
              setQuery(event.target.value);
              onChange({ label: event.target.value, latitude: NaN, longitude: NaN });
            }}
            autoComplete="off"
          />
          <button
            type="button"
            aria-label={mapOpen ? "Hide incident location map" : "Choose incident location on map"}
            aria-expanded={mapOpen}
            onPointerEnter={warmUpMap}
            onFocus={warmUpMap}
            onClick={() => setMapOpen((open) => !open)}
          >
            <MapPin aria-hidden="true" size={20} />
          </button>
        </div>
      </div>
      {results.length > 0 && (
        <ul className="incident-address-results" aria-label="Address suggestions">
          {results.map((result, index) => (
            <li key={`${result.latitude}:${result.longitude}:${index}`}>
              <button type="button" onClick={() => {
                  reverseLookup.current?.abort();
                  chooseLocation(result);
                }}>
                {result.label}
              </button>
            </li>
          ))}
        </ul>
      )}
      {message && <small className="error" role="alert">{message} You can still type the location or use the map.</small>}
      {mapOpen && <IncidentMap latitude={latitude} longitude={longitude} onChange={chooseMapPoint} />}
    </div>
  );
}
