// All new accounts: a city field that offers address suggestions while the user types.
import { useEffect, useState, type ChangeEvent } from "react";
import { MapPin } from "lucide-react";
import { Field } from "../../../components/SharedComponents";

/** Suggestions are a convenience only: any typed text is accepted and lookup failures stay quiet. */
export function CityField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<string[]>([]);

  useEffect(() => {
    const trimmed = query.trim();
    setResults([]);
    if (trimmed.length < 2) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      fetch(`/api/locations?q=${encodeURIComponent(trimmed)}`, { signal: controller.signal })
        .then(async (response) => {
          if (!response.ok) return;
          const body: { locations?: { label?: unknown }[] } = await response.json();
          const labels = (body.locations ?? [])
            .map((location) => location.label)
            .filter((label): label is string => typeof label === "string" && label.length > 0)
            .map((label) => label.slice(0, 160));
          if (!controller.signal.aborted) setResults([...new Set(labels)]);
        })
        .catch(() => undefined);
    }, 250);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [query]);

  return (
    <div className="city-field">
      <Field
        label="City"
        name="city"
        value={value}
        onChange={(event: ChangeEvent<HTMLInputElement>) => {
          setQuery(event.target.value);
          onChange(event.target.value);
        }}
        autoComplete="off"
        required
        maxLength={160}
      />
      {results.length > 0 && (
        <ul className="city-suggestions" aria-label="Address suggestions">
          {results.map((label) => (
            <li key={label}>
              <button type="button" onClick={() => {
                setQuery("");
                setResults([]);
                onChange(label);
              }}>
                <MapPin size={16} aria-hidden="true" /> {label}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
