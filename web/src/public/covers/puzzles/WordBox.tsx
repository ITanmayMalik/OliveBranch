// Cover users: the text box where a word appears as they tap or type its letters.
import { useEffect, useRef } from "react";
import { Delete } from "lucide-react";
import { Button } from "../../../components/SharedComponents";

/** `wrong` counts refused words. Each one shakes the box. `centre` is a letter to point out. */
export function WordBox({ word, wrong, centre, disabled, onKey }: {
  word: string; wrong: number; centre?: string; disabled?: boolean; onKey: (name: string) => void;
}) {
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!wrong || window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return;
    box.current?.animate?.({ transform: [0, -9, 8, -6, 4, 0].map((x) => `translateX(${x}px)`) }, { duration: 360, easing: "ease-out" });
  }, [wrong]);
  return (
    <div className="word-box" ref={box} data-typing={word !== ""} data-long={word.length > 9}>
      <p aria-live="polite" aria-label={word || "No letters yet"}>
        {[...word].map((letter, i) => <span key={i} data-centre={letter === centre}>{letter}</span>)}
        <i className="cursor" />
        {!word && <small>Type or tap letters</small>}
      </p>
      <Button variant="quiet" aria-label="Delete" disabled={disabled || !word} onClick={() => onKey("Backspace")}><Delete size={20} aria-hidden="true" /></Button>
      <Button disabled={disabled} onClick={() => onKey("Enter")}>Enter</Button>
    </div>
  );
}
