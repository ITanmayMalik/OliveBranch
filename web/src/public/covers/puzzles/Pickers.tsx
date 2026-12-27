// Cover users: small pickers for a game's size and level.
import { useId, useRef, useState, type KeyboardEvent } from "react";
import { Check, ChevronDown } from "lucide-react";

export interface Choice<T extends string | number> { value: T; label: string; name?: string }

/** A few choices side by side, all in view. */
export function ChoiceRow<T extends string | number>({ label, title = label, value, choices, onPick }: {
  /** What a screen reader calls the group. `title` is the shorter text on screen. */
  label: string; title?: string; value: T; choices: Choice<T>[]; onPick: (value: T) => void;
}) {
  return (
    <div className="choice-row" role="group" aria-label={label}>
      <span aria-hidden="true">{title}</span>
      <div>
        {choices.map((choice) => (
          <button key={choice.value} type="button" aria-pressed={choice.value === value} aria-label={choice.name}
            onClick={(event) => { event.currentTarget.blur(); if (choice.value !== value) onPick(choice.value); }}>{choice.label}</button>
        ))}
      </div>
    </div>
  );
}

/** One button that opens a menu. The menu opens above everything else, on the side that has room. */
export function ChoiceMenu<T extends string | number>({ label, value, choices, onPick }: {
  label: string; value: T; choices: Choice<T>[]; onPick: (value: T) => void;
}) {
  const id = useId();
  const button = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const now = choices.find((choice) => choice.value === value) ?? choices[0];

  function place() {
    const list = menu.current, box = button.current?.getBoundingClientRect();
    if (!list || !box) return;
    const up = box.top > innerHeight - box.bottom;
    list.style.minWidth = `${box.width}px`;
    list.style.left = `${Math.max(8, Math.min(box.left, innerWidth - Math.max(list.offsetWidth, box.width) - 8))}px`;
    list.style.top = up ? "auto" : `${box.bottom + 6}px`;
    list.style.bottom = up ? `${innerHeight - box.top + 6}px` : "auto";
    list.style.transformOrigin = up ? "bottom" : "top";
    list.querySelector<HTMLElement>("[aria-checked=true]")?.focus();
  }
  function move(event: KeyboardEvent) {
    const items = [...(menu.current?.querySelectorAll<HTMLElement>("button") ?? [])];
    const at = items.indexOf(document.activeElement as HTMLElement);
    const to = { ArrowDown: at + 1, ArrowUp: at - 1, Home: 0, End: items.length - 1 }[event.key];
    if (event.key === "Tab") menu.current?.hidePopover();
    if (to === undefined) return;
    event.preventDefault();
    items[(to + items.length) % items.length].focus();
  }
  return (
    <div className="choice-menu">
      <span aria-hidden="true">{label}</span>
      <button ref={button} type="button" aria-label={`${label}: ${now.label}`} aria-haspopup="menu" aria-expanded={open} popoverTarget={id}>
        {now.label}<ChevronDown size={17} aria-hidden="true" />
      </button>
      <div ref={menu} id={id} popover="auto" role="menu" aria-label={label} onKeyDown={move}
        onToggle={(event) => { const shown = event.newState === "open"; setOpen(shown); if (shown) place(); }}>
        {choices.map((choice) => (
          <button key={choice.value} type="button" role="menuitemradio" aria-checked={choice.value === value} tabIndex={-1}
            onClick={() => { menu.current?.hidePopover(); if (choice.value !== value) onPick(choice.value); }}>
            {choice.label}<Check size={17} aria-hidden="true" />
          </button>
        ))}
      </div>
    </div>
  );
}
