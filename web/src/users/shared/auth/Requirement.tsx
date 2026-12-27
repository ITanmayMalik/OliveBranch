// New accounts: one rule under a field. It gets a tick as soon as the typed text follows it.
import { Circle, CircleCheck } from "lucide-react";

export function Requirements({ typed, rules }: { typed: boolean; rules: [text: string, met: boolean][] }) {
  return (
    <ul className="requirements">
      {rules.map(([text, met]) => {
        const Icon = typed && met ? CircleCheck : Circle;
        return (
          <li key={text} data-state={!typed ? "waiting" : met ? "met" : "missing"}>
            <Icon size={18} aria-hidden="true" /> {text}
            {typed && <span className="sr-only" aria-live="polite">{met ? ", done" : ", not yet"}</span>}
          </li>
        );
      })}
    </ul>
  );
}
