// All roles: a date of birth field with three wheels, Month, Day and Year.
import { useEffect, useId, useLayoutEffect, useRef, useState, type KeyboardEvent, type PointerEvent, type RefObject } from "react";
import { CalendarDays, X } from "lucide-react";
import { Button, Modal } from "./FormElements";
import { clearFieldInvalid, shakeFormElement, shouldTriggerControlledFieldShake } from "./FormShake";

const firstBirthYear = 1927;
const wheelPull = 30; // Trackpad pixels for one row.
const typingPause = 1000;
const panelGap = 8;

type Option = { value: number; label: string; keys: string[] };

function formatDate(year: number, month: number, day: number) {
  return [String(year).padStart(4, "0"), String(month).padStart(2, "0"), String(day).padStart(2, "0")].join("-");
}

function longDate(year: number, month: number, day: number) {
  return new Date(year, month - 1, day)
    .toLocaleDateString(undefined, { year: "numeric", month: "long", day: "numeric" });
}

function daysIn(year: number, month: number) {
  return new Date(year, month, 0).getDate();
}

function numbers(min: number, max: number) {
  return Array.from({ length: max - min + 1 }, (_, index) => min + index);
}

function clamp(value: number, min: number, max: number) {
  return Math.max(min, Math.min(max, value));
}

function numberOption(value: number): Option {
  return { value, label: String(value), keys: [String(value), String(value).padStart(2, "0")] };
}

const allDays = numbers(1, 31).map(numberOption);
const allMonths = numbers(1, 12).map((value): Option => {
  const label = new Date(2000, value - 1, 1).toLocaleDateString(undefined, { month: "long" });
  return { ...numberOption(value), label, keys: [label.toLowerCase(), ...numberOption(value).keys] };
});

/** One wheel: drag, swipe, scroll, click, use the arrow keys or type. */
function Wheel({ label, options, typed = options, value, page, onChoose, onDone }: {
  label: string;
  options: Option[];
  /** What typing can reach. A typed 29 waits for a leap year. */
  typed?: Option[];
  value: number;
  page: number;
  onChoose: (value: number) => void;
  onDone: () => void;
}) {
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const index = Math.max(0, options.findIndex((option) => option.value === value));
  const position = useRef(index);
  const frame = useRef(0);
  const drag = useRef<{ y: number; from: number; moved: boolean; lastY: number; lastTime: number; speed: number } | null>(null);
  const buffer = useRef({ text: "", time: 0 });

  // Places every row by its distance from the middle.
  function draw() {
    root.current?.querySelectorAll<HTMLElement>('[role="option"]').forEach((row, i) => {
      const offset = i - position.current;
      const far = Math.abs(offset);
      row.style.transform = `translateY(${offset * 100}%)`;
      row.style.opacity = String(far <= 2 ? 1 - far * 0.18 : Math.max(0, 0.64 * (3 - far)));
      (row.firstElementChild as HTMLElement).style.transform = `scale(${1 - Math.min(far, 3) * 0.1})`;
    });
  }

  function rollTo(target: number) {
    cancelAnimationFrame(frame.current);
    if (window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) {
      position.current = target;
      draw();
      return;
    }
    let last = performance.now();
    const step = (now: number) => {
      position.current += (target - position.current) * (1 - Math.exp(-Math.max(0, now - last) / 75));
      last = now;
      if (Math.abs(target - position.current) < 0.004) position.current = target;
      else frame.current = requestAnimationFrame(step);
      draw();
    };
    frame.current = requestAnimationFrame(step);
  }

  function chooseIndex(next: number) {
    const target = clamp(next, 0, options.length - 1);
    onChoose(options[target].value);
    rollTo(target);
  }

  useLayoutEffect(draw);
  useEffect(() => {
    if (!drag.current) rollTo(index);
  }, [index]);
  useEffect(() => () => cancelAnimationFrame(frame.current), []);

  const latest = useRef({ index, chooseIndex });
  latest.current = { index, chooseIndex };
  useEffect(() => {
    const element = root.current;
    let pulled = 0;
    // React listens passively, so the page would scroll too.
    const onWheel = (event: WheelEvent) => {
      if (event.ctrlKey) return;
      event.preventDefault();
      const notch = event.deltaMode !== 0 || Math.abs(event.deltaY) >= 60;
      pulled = notch ? Math.sign(event.deltaY) * wheelPull : pulled + event.deltaY;
      const rows = Math.trunc(pulled / wheelPull);
      if (!rows) return;
      pulled -= rows * wheelPull;
      latest.current.chooseIndex(latest.current.index + rows);
    };
    element?.addEventListener("wheel", onWheel, { passive: false });
    return () => element?.removeEventListener("wheel", onWheel);
  }, []);

  function onPointerDown(event: PointerEvent<HTMLDivElement>) {
    if (event.button !== 0) return;
    cancelAnimationFrame(frame.current);
    drag.current = {
      y: event.clientY, from: position.current, moved: false,
      lastY: event.clientY, lastTime: event.timeStamp, speed: 0,
    };
  }

  function onPointerMove(event: PointerEvent<HTMLDivElement>) {
    const held = drag.current;
    if (!held) return;
    if (!held.moved) {
      if (Math.abs(event.clientY - held.y) < 5) return;
      held.moved = true;
      // Captured only now, so a plain click still reaches its row.
      event.currentTarget.setPointerCapture(event.pointerId);
    }
    const row = rowHeight(event.currentTarget);
    const time = Math.max(1, event.timeStamp - held.lastTime);
    held.speed = held.speed * 0.4 + ((held.lastY - event.clientY) / row / time) * 0.6;
    held.lastY = event.clientY;
    held.lastTime = event.timeStamp;
    position.current = clamp(held.from + (held.y - event.clientY) / row, -0.4, options.length - 0.6);
    draw();
    onChoose(options[clamp(Math.round(position.current), 0, options.length - 1)].value);
  }

  function onPointerEnd(event: PointerEvent<HTMLDivElement>) {
    const held = drag.current;
    if (!held) return;
    drag.current = null;
    if (!held.moved) {
      rollTo(index);
      return;
    }
    const flick = event.type === "pointerup" && event.timeStamp - held.lastTime < 80 ? held.speed * 260 : 0;
    chooseIndex(Math.round(position.current + flick));
  }

  function type(key: string) {
    const now = Date.now();
    const before = now - buffer.current.time < typingPause ? buffer.current.text : "";
    const find = (text: string) =>
      typed.find(({ keys }) => keys.includes(text)) ?? typed.find(({ keys }) => keys.some((k) => k.startsWith(text)));
    const text = [before + key, key].find(find);
    if (!text) return;
    buffer.current = { text, time: now };
    onChoose(find(text)!.value);
  }

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    const steps: Record<string, number> = {
      ArrowUp: index - 1, ArrowDown: index + 1, PageUp: index - page, PageDown: index + page, Home: 0, End: options.length - 1,
    };
    if (event.key in steps) chooseIndex(steps[event.key]);
    else if (event.key === "ArrowLeft" || event.key === "ArrowRight") {
      const next = event.key === "ArrowLeft" ? event.currentTarget.previousElementSibling : event.currentTarget.nextElementSibling;
      (next as HTMLElement | null)?.focus();
    } else if (event.key === "Enter") onDone();
    else if (event.key.length === 1 && event.key !== " ") type(event.key.toLowerCase());
    else if (event.key !== " ") return;
    event.preventDefault();
  }

  return (
    <div
      ref={root}
      className="birthday-wheel"
      role="listbox"
      tabIndex={0}
      aria-label={label}
      aria-activedescendant={`${id}-${value}`}
      onKeyDown={onKeyDown}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={onPointerEnd}
      onPointerCancel={onPointerEnd}
    >
      {options.map((option, i) => (
        <div key={option.value} id={`${id}-${option.value}`} role="option" aria-selected={option.value === value} onClick={() => chooseIndex(i)}>
          <span>{option.label}</span>
        </div>
      ))}
    </div>
  );
}

function rowHeight(wheel: HTMLElement) {
  return (wheel.firstElementChild as HTMLElement | null)?.offsetHeight || 44;
}

/** The panel under the field, or the sheet on a phone. */
function BirthdayPicker({ start, earliest, latest, anchor, onDone, onClose }: {
  start: string;
  earliest: string;
  latest: string;
  anchor: RefObject<HTMLButtonElement | null>;
  onDone: (value: string) => void;
  onClose: () => void;
}) {
  // The wish is kept, so 31 comes back after passing a shorter month.
  const [wish, setWish] = useState(() => start.split("-").map(Number));
  const panel = useRef<HTMLDivElement>(null);
  const close = useRef(onClose);
  close.current = onClose;

  const firstYear = Number(earliest.slice(0, 4));
  const years = numbers(firstYear, Number(latest.slice(0, 4))).map(numberOption);
  const year = wish[0];
  const months = allMonths.filter(({ value }) =>
    formatDate(year, value, 1) <= latest && formatDate(year, value, daysIn(year, value)) >= earliest);
  const month = clamp(wish[1], months[0].value, months[months.length - 1].value);
  const days = allDays.slice(0, daysIn(year, month)).filter(({ value }) =>
    formatDate(year, month, value) >= earliest && formatDate(year, month, value) <= latest);
  const day = clamp(wish[2], days[0].value, days[days.length - 1].value);
  const choose = (part: number) => (value: number) => setWish((now) => now.map((old, i) => (i === part ? value : old)));
  const done = () => onDone(formatDate(year, month, day));

  useEffect(() => {
    const dialog = panel.current?.closest("dialog");
    if (!dialog) return;
    function place() {
      const field = anchor.current?.getBoundingClientRect();
      if (!field || !dialog) return;
      const { offsetWidth: width, offsetHeight: height } = dialog;
      const below = field.bottom + panelGap;
      const above = field.top - panelGap - height;
      const lowest = window.innerHeight - height - panelGap;
      const up = below > lowest && above >= panelGap;
      const left = getComputedStyle(dialog).direction === "rtl" ? field.right - width : field.left;
      dialog.dataset.side = up ? "top" : "bottom";
      dialog.style.setProperty("--picker-x", `${clamp(left, panelGap, Math.max(panelGap, window.innerWidth - width - panelGap))}px`);
      dialog.style.setProperty("--picker-y", `${up ? above : Math.max(panelGap, Math.min(below, lowest))}px`);
    }
    function onOutside(event: MouseEvent) {
      if (event.target !== dialog) return;
      const inside = (box: DOMRect) => event.clientX >= box.left && event.clientX <= box.right &&
        event.clientY >= box.top && event.clientY <= box.bottom;
      if (inside(dialog!.getBoundingClientRect())) return;
      const exit = [...document.querySelectorAll<HTMLElement>(".floating-quick-exit")]
        .find((button) => inside(button.getBoundingClientRect()));
      close.current();
      // Quick Exit stays in sight, so one press must be enough.
      exit?.click();
    }
    // The dialog opens after this effect.
    const opened = requestAnimationFrame(place);
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, true);
    dialog.addEventListener("click", onOutside);
    return () => {
      cancelAnimationFrame(opened);
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, true);
      dialog.removeEventListener("click", onOutside);
    };
  }, []);

  return (
    <div className="birthday-picker" ref={panel}>
      <p className="birthday-date" aria-live="polite" aria-atomic="true">{longDate(year, month, day)}</p>
      <div className="birthday-wheels">
        <Wheel label="Month" options={months} typed={allMonths} value={month} page={3} onChoose={choose(1)} onDone={done} />
        <Wheel label="Day" options={days} typed={allDays} value={day} page={7} onChoose={choose(2)} onDone={done} />
        <Wheel label="Year" options={years} value={year} page={10} onChoose={choose(0)} onDone={done} />
      </div>
      <Button onClick={done}>Done</Button>
    </div>
  );
}

export function BirthdayField({
  defaultValue = "",
  required = false,
  error,
  shakeTrigger = 0,
  onChange,
}: {
  defaultValue?: string;
  onChange?: (value: string) => void;
  required?: boolean;
  error?: string;
  shakeTrigger?: number;
}) {
  const today = new Date();
  const currentYear = today.getFullYear();
  const currentMonth = today.getMonth() + 1;
  const earliestYear = currentYear - 130;
  const earliestDay = Math.min(today.getDate(), daysIn(earliestYear, currentMonth));
  const earliest = formatDate(earliestYear, currentMonth, earliestDay);
  const latest = formatDate(currentYear, currentMonth, today.getDate());
  const firstPick = earliestYear >= firstBirthYear ? earliest : formatDate(firstBirthYear, 1, 1);
  // About 25 years ago, in a leap year so that every day is on the wheel.
  const adultYear = currentYear - 25 - ((currentYear - 25) % 4);
  const [value, setValue] = useState(() => {
    const [y, m, d] = defaultValue.split("-").map(Number);
    const date = new Date(y, m - 1, d);
    return defaultValue >= earliest && defaultValue <= latest &&
      date.getFullYear() === y && date.getMonth() === m - 1 && date.getDate() === d ? defaultValue : "";
  });
  const [open, setOpen] = useState(false);
  const wrapperRef = useRef<HTMLFieldSetElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const lastError = useRef<string | undefined>(error);
  const lastTrigger = useRef<number>(shakeTrigger);
  const errorId = useId();

  useEffect(() => {
    if (shouldTriggerControlledFieldShake(lastError.current, error, lastTrigger.current, shakeTrigger)) {
      shakeFormElement(wrapperRef.current);
    }
    lastError.current = error;
    lastTrigger.current = shakeTrigger;
  }, [error, shakeTrigger]);

  // Runs after the dialog has opened, which would focus its Close button.
  useEffect(() => {
    if (open) wrapperRef.current?.querySelector<HTMLElement>(".birthday-wheel")?.focus();
  }, [open]);

  function save(next: string) {
    setValue(next);
    onChange?.(next);
    clearFieldInvalid(wrapperRef.current);
    setOpen(false);
    triggerRef.current?.focus();
  }

  const [savedYear, savedMonth, savedDay] = value.split("-").map(Number);
  return (
    <fieldset ref={wrapperRef} className={error ? "birthday-field field-invalid" : "birthday-field"}>
      <legend>Date of birth{required ? " (required)" : " (optional)"}</legend>
      <Button
        ref={triggerRef}
        variant="outline birthday-trigger"
        onClick={() => setOpen(true)}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-describedby={error ? errorId : undefined}
        data-empty={!value}
      >
        <span>{value ? longDate(savedYear, savedMonth, savedDay) : "Choose date of birth"}</span>
        <CalendarDays size={20} aria-hidden="true" />
      </Button>
      {!required && value && (
        <button type="button" className="birthday-clear" aria-label="Clear date of birth" onClick={() => save("")}>
          <X size={18} aria-hidden="true" />
        </button>
      )}
      <input type="hidden" name="dob" value={value} />
      {error && <small id={errorId} className="error" role="alert">{error}</small>}
      {open && (
        <Modal title="Choose date of birth" onClose={() => setOpen(false)}>
          <BirthdayPicker
            // An older date already on a profile stays as it is until another one is chosen.
            start={value || formatDate(adultYear, 1, 1)}
            earliest={value && value < firstPick ? formatDate(savedYear, 1, 1) : firstPick}
            latest={latest}
            anchor={triggerRef}
            onDone={save}
            onClose={() => setOpen(false)}
          />
        </Modal>
      )}
    </fieldset>
  );
}
