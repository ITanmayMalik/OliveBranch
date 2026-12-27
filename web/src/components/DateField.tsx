// All roles: picks a day, a range of days or a time. Dates of birth use BirthdayField.
import {
  useEffect, useId, useLayoutEffect, useRef, useState,
  type KeyboardEvent, type MouseEvent as ReactMouseEvent, type PointerEvent, type ReactNode, type RefObject,
} from "react";
import { CalendarDays, ChevronLeft, ChevronRight, Clock } from "lucide-react";
import { Button, Modal } from "./FormElements";

const panelGap = 8;
const swipeLength = 48;
const typingPause = 1000;
const earliestDay = "1900-01-01";
const latestDay = "2100-12-31";
const twoMonths = "(min-width: 48rem)";

const locale = new Intl.DateTimeFormat().resolvedOptions().locale;
const numberText = new Intl.NumberFormat(locale, { useGrouping: false });
const twoDigits = new Intl.NumberFormat(locale, { minimumIntegerDigits: 2 });

export type DateRange = { from: string; to: string };
type End = keyof DateRange;

function clamp(value: number, min: number, max: number) {
  return Math.max(min, Math.min(max, value));
}

function clampDay(day: string, min: string, max: string) {
  return day < min ? min : day > max ? max : day;
}

function toDay(date: Date) {
  return [String(date.getFullYear()).padStart(4, "0"), String(date.getMonth() + 1).padStart(2, "0"), String(date.getDate()).padStart(2, "0")].join("-");
}

function toDate(day: string) {
  const [year, month, date] = day.split("-").map(Number);
  return new Date(year, month - 1, date);
}

/** Today as YYYY-MM-DD. */
export const dayToday = () => toDay(new Date());

/** A saved value that is not a real day counts as empty, like in a browser's own date field. */
function realDay(value: string) {
  return /^\d{4}-\d{2}-\d{2}$/.test(value) && toDay(toDate(value)) === value ? value : "";
}

function addDays(day: string, amount: number) {
  const date = toDate(day);
  date.setDate(date.getDate() + amount);
  return toDay(date);
}

// Months are counted from year 0, so stepping is plain adding.
function monthOf(day: string) {
  return Number(day.slice(0, 4)) * 12 + Number(day.slice(5, 7)) - 1;
}

function dayIn(month: number, date: number) {
  const year = Math.floor(month / 12);
  return toDay(new Date(year, month % 12, Math.min(date, new Date(year, (month % 12) + 1, 0).getDate())));
}

function addMonths(day: string, amount: number) {
  return dayIn(monthOf(day) + amount, Number(day.slice(8)));
}

function dateText(day: string, options: Intl.DateTimeFormatOptions) {
  return toDate(day).toLocaleDateString(locale, { calendar: "gregory", ...options });
}

const longDate = (day: string) => dateText(day, { weekday: "long", year: "numeric", month: "long", day: "numeric" });
const shortDate = (day: string) => dateText(day, { year: "numeric", month: "short", day: "numeric" });
const weekdayDate = (day: string) => dateText(day, { weekday: "short", year: "numeric", month: "short", day: "numeric" });

/** 0 is Sunday. */
const weekStart = (() => {
  const info = new Intl.Locale(locale) as Intl.Locale & {
    getWeekInfo?: () => { firstDay: number };
    weekInfo?: { firstDay: number };
  };
  const first = (info.getWeekInfo?.() ?? info.weekInfo)?.firstDay;
  if (first) return first % 7;
  // Firefox does not tell.
  return /^(US|CA|MX|BR|IN|JP|KR|IL|PH|ZA)$/.test(info.maximize().region ?? "") ? 0 : 1;
})();

function weekday(day: string) {
  return (toDate(day).getDay() - weekStart + 7) % 7;
}

// 7 January 2024 was a Sunday.
const weekdays = Array.from({ length: 7 }, (_, index) => {
  const day = addDays("2024-01-07", weekStart + index);
  return { short: dateText(day, { weekday: "short" }), narrow: dateText(day, { weekday: "narrow" }), long: dateText(day, { weekday: "long" }) };
});
// Some languages have no short names that fit above a day.
const narrowNames = weekdays.some(({ short }) => short.length > 5);

function weeksOf(month: number) {
  const first = dayIn(month, 1);
  const days: string[] = Array(weekday(first)).fill("");
  for (let day = first; monthOf(day) === month; day = addDays(day, 1)) days.push(day);
  while (days.length % 7) days.push("");
  return Array.from({ length: days.length / 7 }, (_, week) => days.slice(week * 7, week * 7 + 7));
}

function isRtl(element: Element) {
  return getComputedStyle(element).direction === "rtl";
}

function useMedia(query: string) {
  const [matches, setMatches] = useState(() => Boolean(window.matchMedia?.(query).matches));
  useEffect(() => {
    const media = window.matchMedia?.(query);
    const update = () => setMatches(Boolean(media?.matches));
    media?.addEventListener?.("change", update);
    return () => media?.removeEventListener?.("change", update);
  }, [query]);
  return matches;
}

/** Label and button; the button reads out its label and its value. */
function PickerField({ label, text, empty, icon, open, buttonRef, describedBy, onOpen }: {
  label: string;
  text: string;
  empty: string;
  icon: ReactNode;
  open: boolean;
  buttonRef: RefObject<HTMLButtonElement | null>;
  describedBy?: string;
  onOpen: () => void;
}) {
  const id = useId();
  return (
    <div className="field date-field">
      <label id={`${id}-label`} htmlFor={id}>{label}</label>
      <button
        type="button"
        id={id}
        ref={buttonRef}
        className="date-trigger"
        data-empty={!text}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-labelledby={`${id}-label ${id}-value`}
        aria-describedby={describedBy}
        onClick={onOpen}
      >
        <span id={`${id}-value`}>{text || empty}</span>
        {icon}
      </button>
    </div>
  );
}

/** The panel at the field, or the sheet on a phone. Its frame is shared with the date of birth panel. */
function PickerPanel({ title, kind, anchor, canClear, onClear, onDone, onClose, children }: {
  title: string;
  kind: "day" | "range" | "time";
  anchor: RefObject<HTMLButtonElement | null>;
  canClear: boolean;
  onClear: () => void;
  onDone: () => void;
  onClose: () => void;
  children: ReactNode;
}) {
  const panel = useRef<HTMLDivElement>(null);
  const close = useRef(onClose);
  close.current = onClose;

  // Runs after the dialog has opened, which would focus its Close button.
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
      const left = isRtl(dialog) ? field.right - width : field.left;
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
    place();
    dialog.querySelector<HTMLElement>("[data-first-focus]")?.focus();
    const resized = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(place);
    resized?.observe(dialog);
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, true);
    dialog.addEventListener("click", onOutside);
    return () => {
      resized?.disconnect();
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, true);
      dialog.removeEventListener("click", onOutside);
    };
  }, []);

  return (
    <Modal title={title} onClose={onClose}>
      <div className="birthday-picker date-picker" data-kind={kind} ref={panel}>
        {children}
        <div className="date-actions">
          {canClear && <Button variant="outline" onClick={onClear}>Clear</Button>}
          <Button onClick={onDone}>Done</Button>
        </div>
      </div>
    </Modal>
  );
}

function QuickChoices<T>({ choices, isChosen, onChoose }: {
  choices: { label: string; value: T }[];
  isChosen: (value: T) => boolean;
  onChoose: (value: T) => void;
}) {
  return (
    <div className="date-chips" role="group" aria-label="Quick choices">
      {choices.map(({ label, value }) => (
        <button key={label} type="button" className="chip" aria-pressed={isChosen(value)} onClick={() => onChoose(value)}>{label}</button>
      ))}
    </div>
  );
}

/** One or two months. Arrows, swipes and keys turn them; the title opens the months and years. */
function Calendar({ range, choosing, start, min, max, panes, onPick }: {
  range: DateRange;
  /** Set while the last day of a range is being chosen. */
  choosing?: End;
  start: string;
  min: string;
  max: string;
  panes: 1 | 2;
  onPick: (day: string) => void;
}) {
  const today = dayToday();
  const root = useRef<HTMLDivElement>(null);
  const sheet = useRef<HTMLDivElement>(null);
  const focusDay = useRef(false);
  const swipe = useRef<{ x: number; y: number; moved: boolean } | null>(null);
  const [cursor, setCursor] = useState(() => clampDay(start, min, max));
  const [wantedView, setView] = useState(() => monthOf(clampDay(start, min, max)));
  const [direction, setDirection] = useState<"next" | "back">();
  const [hover, setHover] = useState("");
  const [mode, setMode] = useState<"days" | "months" | "years">("days");
  const [pane, setPane] = useState(0);
  const [year, setYear] = useState(0);

  const firstMonth = monthOf(min);
  const lastMonth = monthOf(max);
  const lastView = Math.max(firstMonth, lastMonth - panes + 1);
  const view = clamp(wantedView, firstMonth, lastView);
  const months = Array.from({ length: panes }, (_, index) => view + index);
  const shown = (day: string) => monthOf(day) >= view && monthOf(day) < view + panes;
  const active = shown(cursor) ? cursor : clampDay(dayIn(view, 1), min, max);
  const firstOfYears = year - (year % 12);

  function turnTo(month: number) {
    const next = clamp(month, firstMonth, lastView);
    if (next !== view) setDirection(next > view ? "next" : "back");
    setView(next);
    return next;
  }

  function turn(amount: number) {
    const next = turnTo(view + amount);
    const month = monthOf(active);
    if (month < next || month >= next + panes) setCursor(clampDay(addMonths(active, next - view), min, max));
    setHover("");
  }

  function moveTo(day: string) {
    const next = clampDay(day, min, max);
    const month = monthOf(next);
    if (month < view) turnTo(month);
    else if (month >= view + panes) turnTo(month - panes + 1);
    setCursor(next);
    focusDay.current = true;
  }

  useLayoutEffect(() => {
    if (!focusDay.current || mode !== "days") return;
    focusDay.current = false;
    root.current?.querySelector<HTMLElement>('td[tabindex="0"]')?.focus();
  });
  useEffect(() => {
    if (mode === "days") return;
    const find = (state: string) => root.current?.querySelector<HTMLElement>(`.date-pick button${state}:not(:disabled)`);
    (find('[aria-pressed="true"]') ?? find(""))?.focus();
  }, [mode]);

  function onDayKey(event: KeyboardEvent<HTMLTableCellElement>, day: string) {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    const forward = isRtl(event.currentTarget) ? -1 : 1;
    const steps: Record<string, () => string> = {
      ArrowLeft: () => addDays(day, -forward),
      ArrowRight: () => addDays(day, forward),
      ArrowUp: () => addDays(day, -7),
      ArrowDown: () => addDays(day, 7),
      Home: () => addDays(day, -weekday(day)),
      End: () => addDays(day, 6 - weekday(day)),
      PageUp: () => addMonths(day, event.shiftKey ? -12 : -1),
      PageDown: () => addMonths(day, event.shiftKey ? 12 : 1),
    };
    if (event.key in steps) moveTo(steps[event.key]());
    else if (event.key === "Enter" || event.key === " ") pick(day);
    else return;
    event.preventDefault();
  }

  function pick(day: string) {
    if (day < min || day > max) return;
    setCursor(day);
    onPick(day);
  }

  function onPickKey(event: KeyboardEvent<HTMLDivElement>) {
    const across = isRtl(event.currentTarget) ? -1 : 1;
    const step = ({ ArrowLeft: -across, ArrowRight: across, ArrowUp: -3, ArrowDown: 3 } as Record<string, number>)[event.key];
    if (!step) return;
    event.preventDefault();
    const buttons = [...event.currentTarget.querySelectorAll<HTMLButtonElement>("button")];
    const next = buttons[buttons.indexOf(event.target as HTMLButtonElement) + step];
    if (next && !next.disabled) next.focus();
  }

  function onPointerDown(event: PointerEvent<HTMLDivElement>) {
    if (event.pointerType !== "mouse" && event.isPrimary) swipe.current = { x: event.clientX, y: event.clientY, moved: false };
  }

  function onPointerMove(event: PointerEvent<HTMLDivElement>) {
    const held = swipe.current;
    if (!held || !sheet.current) return;
    const x = event.clientX - held.x;
    if (!held.moved && Math.abs(x) < 10) return;
    held.moved = true;
    sheet.current.style.translate = `${x * 0.6}px 0`;
  }

  function onPointerEnd(event: PointerEvent<HTMLDivElement>) {
    const held = swipe.current;
    swipe.current = null;
    if (!held?.moved || !sheet.current) return;
    sheet.current.style.translate = "";
    const x = event.clientX - held.x;
    if (event.type === "pointerup" && Math.abs(x) >= swipeLength) turn(x > 0 === isRtl(event.currentTarget) ? 1 : -1);
  }

  // The band runs to the day under the pointer until the last day is chosen.
  const previewing = choosing === "to" && range.from !== "" && hover > range.from && hover !== range.to;
  const bandEnd = previewing ? hover : range.to;
  const hasBand = range.from !== "" && bandEnd > range.from;

  const yearButtons = mode === "years" ? Array.from({ length: 12 }, (_, index) => firstOfYears + index) : [];
  const stepYears = mode === "years" ? 12 : 1;
  const canGo = (way: -1 | 1) => mode === "days"
    ? (way < 0 ? view > firstMonth : view < lastView)
    : mode === "months"
      ? year + way >= Math.floor(firstMonth / 12) && year + way <= Math.floor(lastMonth / 12)
      : (way < 0 ? firstOfYears > Math.floor(firstMonth / 12) : firstOfYears + 12 <= Math.floor(lastMonth / 12));
  function go(way: -1 | 1) {
    if (!canGo(way)) return;
    if (mode === "days") turn(way);
    else setYear(clamp(year + way * stepYears, Math.floor(firstMonth / 12), Math.floor(lastMonth / 12)));
  }
  const unit = mode === "days" ? "month" : mode === "months" ? "year" : "years";
  const monthTitle = (month: number) => dateText(dayIn(month, 1), { month: "long", year: "numeric" });

  return (
    <div className="date-calendar" data-panes={mode === "days" ? panes : 1} ref={root}>
      <div className="date-nav">
        <button type="button" className="date-arrow" aria-label={`Previous ${unit}`} aria-disabled={!canGo(-1)} onClick={() => go(-1)}>
          <ChevronLeft size={22} aria-hidden="true" />
        </button>
        {mode === "days" ? months.map((month, index) => (
          <button key={index} type="button" className="date-title" aria-label={`${monthTitle(month)}, choose month and year`}
            onClick={() => { setPane(index); setYear(Math.floor(month / 12)); setMode("months"); }}>
            <span>{monthTitle(month)}</span>
          </button>
        )) : mode === "months" ? (
          <button type="button" className="date-title" aria-label={`${year}, choose year`} onClick={() => setMode("years")}>
            <span>{numberText.format(year)}</span>
          </button>
        ) : (
          <p className="date-title"><span>{numberText.format(firstOfYears)} – {numberText.format(firstOfYears + 11)}</span></p>
        )}
        <button type="button" className="date-arrow" aria-label={`Next ${unit}`} aria-disabled={!canGo(1)} onClick={() => go(1)}>
          <ChevronRight size={22} aria-hidden="true" />
        </button>
        <p className="sr-only" aria-live="polite">
          {mode === "days" ? months.map(monthTitle).join(", ") : mode === "months" ? year : `${firstOfYears} – ${firstOfYears + 11}`}
        </p>
      </div>
      {mode === "days" ? (
        <div className="date-swipe" onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerEnd}
          onPointerCancel={onPointerEnd} onPointerLeave={() => setHover("")}>
          {/* A new key plays the slide again. */}
          <div className="date-months" key={view} data-direction={direction} data-preview={previewing || undefined} ref={sheet}>
            {months.map((month) => (
              <table key={month} role="grid" aria-label={monthTitle(month)}>
                <thead>
                  <tr>{weekdays.map(({ short, narrow, long }) => <th key={long} scope="col" abbr={long}>{narrowNames ? narrow : short}</th>)}</tr>
                </thead>
                <tbody>
                  {weeksOf(month).map((week, index) => (
                    <tr key={index}>
                      {week.map((day, column) => {
                        if (!day) return <td key={column} />;
                        const chosen = day === range.from || day === range.to;
                        const off = day < min || day > max;
                        return (
                          <td
                            key={column}
                            role="gridcell"
                            data-day={day}
                            tabIndex={day === active ? 0 : -1}
                            data-first-focus={day === active || undefined}
                            aria-label={longDate(day)}
                            aria-selected={chosen || (range.from !== "" && day > range.from && day < range.to)}
                            aria-current={day === today ? "date" : undefined}
                            aria-disabled={off || undefined}
                            data-chosen={chosen || undefined}
                            data-band={!hasBand || day < range.from || day > bandEnd ? undefined
                              : day === range.from ? "start" : day === bandEnd ? "end" : "middle"}
                            onClick={() => pick(day)}
                            onKeyDown={(event) => onDayKey(event, day)}
                            onFocus={() => setHover(day)}
                            onPointerEnter={(event) => { if (event.pointerType === "mouse" && !off) setHover(day); }}
                          >
                            <span>{numberText.format(Number(day.slice(8)))}</span>
                          </td>
                        );
                      })}
                    </tr>
                  ))}
                </tbody>
              </table>
            ))}
          </div>
        </div>
      ) : (
        <div className="date-pick" role="group" aria-label={mode === "months" ? "Month" : "Year"} onKeyDown={onPickKey}>
          {mode === "months" ? Array.from({ length: 12 }, (_, index) => {
            const month = year * 12 + index;
            return (
              <button key={index} type="button" aria-label={monthTitle(month)} disabled={month < firstMonth || month > lastMonth}
                aria-pressed={month === view + pane}
                onClick={() => {
                  setDirection(undefined);
                  setView(month - pane);
                  setCursor(clampDay(dayIn(month, Number(active.slice(8))), min, max));
                  focusDay.current = true;
                  setMode("days");
                }}>
                {dateText(dayIn(month, 1), { month: "short" })}
              </button>
            );
          }) : yearButtons.map((value) => (
            <button key={value} type="button" disabled={value * 12 + 11 < firstMonth || value * 12 > lastMonth}
              aria-pressed={value === year} onClick={() => { setYear(value); setMode("months"); }}>
              {numberText.format(value)}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

/** One day, saved as YYYY-MM-DD or empty. */
export function DateField({ label, value, onChange, min = earliestDay, max = latestDay }: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  min?: string;
  max?: string;
}) {
  const day = realDay(value);
  const trigger = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  return (
    <>
      <PickerField label={label} text={day && weekdayDate(day)} empty="Choose date" open={open} buttonRef={trigger}
        icon={<CalendarDays size={20} aria-hidden="true" />} onOpen={() => setOpen(true)} />
      {open && (
        <DayPicker value={day} min={min} max={max} anchor={trigger} onClose={() => setOpen(false)}
          onSave={(next) => { if (next !== day) onChange(next); setOpen(false); trigger.current?.focus(); }} />
      )}
    </>
  );
}

function DayPicker({ value, min, max, anchor, onSave, onClose }: {
  value: string;
  min: string;
  max: string;
  anchor: RefObject<HTMLButtonElement | null>;
  onSave: (value: string) => void;
  onClose: () => void;
}) {
  const today = dayToday();
  const [day, setDay] = useState(value);
  const [jumps, setJumps] = useState(0);
  const choices = [{ label: "Today", value: today }, { label: "Yesterday", value: addDays(today, -1) }]
    .filter((choice) => choice.value >= min && choice.value <= max);
  return (
    <PickerPanel title="Choose a date" kind="day" anchor={anchor} canClear={value !== ""} onClear={() => onSave("")}
      onDone={() => onSave(day)} onClose={onClose}>
      <p className="birthday-date" aria-live="polite" aria-atomic="true">{day ? weekdayDate(day) : "Choose a day"}</p>
      <QuickChoices choices={choices} isChosen={(choice) => choice === day}
        onChoose={(choice) => { setDay(choice); setJumps(jumps + 1); }} />
      <Calendar key={jumps} range={{ from: day, to: day }} start={day || today} min={min} max={max} panes={1} onPick={setDay} />
    </PickerPanel>
  );
}

/** Two fields, first and last day, that share one calendar. Either end may stay empty. */
export function DateRangeField({ value, onChange, labels = ["From date", "To date"], min = earliestDay, max = latestDay }: {
  value: DateRange;
  onChange: (value: DateRange) => void;
  labels?: [string, string];
  min?: string;
  max?: string;
}) {
  const range = { from: realDay(value.from), to: realDay(value.to) };
  const triggers = { from: useRef<HTMLButtonElement>(null), to: useRef<HTMLButtonElement>(null) };
  const [open, setOpen] = useState<End | null>(null);
  return (
    <>
      {(["from", "to"] as const).map((end, index) => (
        <PickerField key={end} label={labels[index]} text={range[end] && shortDate(range[end])} empty="Any date" open={open === end}
          buttonRef={triggers[end]} icon={<CalendarDays size={20} aria-hidden="true" />} onOpen={() => setOpen(end)} />
      ))}
      {open && (
        <RangePicker value={range} first={open} min={min} max={max} anchor={triggers[open]} onClose={() => setOpen(null)}
          onSave={(next) => { onChange(next); setOpen(null); triggers[open].current?.focus(); }} />
      )}
    </>
  );
}

function RangePicker({ value, first, min, max, anchor, onSave, onClose }: {
  value: DateRange;
  first: End;
  min: string;
  max: string;
  anchor: RefObject<HTMLButtonElement | null>;
  onSave: (value: DateRange) => void;
  onClose: () => void;
}) {
  const today = dayToday();
  const wide = useMedia(twoMonths);
  const [range, setRange] = useState(value);
  const [choosing, setChoosing] = useState<End>(first);
  const [jumps, setJumps] = useState(0);
  const choices = [
    { label: "Today", value: { from: today, to: today } },
    { label: "Last 7 days", value: { from: addDays(today, -6), to: today } },
    { label: "Last 30 days", value: { from: addDays(today, -29), to: today } },
    { label: "This month", value: { from: dayIn(monthOf(today), 1), to: today } },
    { label: "All time", value: { from: "", to: "" } },
  ];

  function pick(day: string) {
    if (choosing === "from") {
      setRange({ from: day, to: range.to >= day ? range.to : "" });
      setChoosing("to");
    } else if (range.from && day < range.from) {
      // Before the first day: start again from here.
      setRange({ from: day, to: "" });
    } else {
      setRange({ ...range, to: day });
      setChoosing("from");
    }
  }

  const spoken = range.from && range.to ? `${longDate(range.from)} to ${longDate(range.to)}`
    : range.from ? `From ${longDate(range.from)}` : range.to ? `Until ${longDate(range.to)}` : "All time";
  return (
    <PickerPanel title="Choose dates" kind="range" anchor={anchor} canClear={Boolean(value.from || value.to)}
      onClear={() => onSave({ from: "", to: "" })} onDone={() => onSave(range)} onClose={onClose}>
      <div className="date-ends" role="group" aria-label="Day to choose">
        {(["from", "to"] as const).map((end) => (
          <button key={end} type="button" aria-pressed={choosing === end} onClick={() => setChoosing(end)}>
            <small>{end === "from" ? "Start" : "End"}</small>
            <span>{range[end] ? shortDate(range[end]) : "Any date"}</span>
          </button>
        ))}
      </div>
      <p className="sr-only" aria-live="polite" aria-atomic="true">{spoken}</p>
      <QuickChoices choices={choices} isChosen={(choice) => choice.from === range.from && choice.to === range.to}
        onChoose={(choice) => { setRange(choice); setChoosing("from"); setJumps(jumps + 1); }} />
      <Calendar key={jumps} range={range} choosing={choosing} start={(jumps ? "" : range[first]) || range.from || range.to || today}
        min={min} max={max} panes={wide ? 2 : 1} onPick={pick} />
    </PickerPanel>
  );
}

type TimeOption = { value: number; label: string; keys: string[] };

const hour12 = /^h1[12]$/.test(new Intl.DateTimeFormat(locale, { hour: "numeric" }).resolvedOptions().hourCycle ?? "");
const hourParts = (hour: number) => new Intl.DateTimeFormat(locale, { hour: "numeric", hour12: true }).formatToParts(new Date(2000, 0, 1, hour));
const halves = [9, 21].map((hour, value): TimeOption => {
  const label = hourParts(hour).find(({ type }) => type === "dayPeriod")?.value ?? ["AM", "PM"][value];
  return { value, label, keys: [label.toLowerCase(), ["am", "pm"][value]] };
});
const halfFirst = hourParts(9).findIndex(({ type }) => type === "dayPeriod") < hourParts(9).findIndex(({ type }) => type === "hour");
const hours = Array.from({ length: hour12 ? 12 : 24 }, (_, value): TimeOption => {
  const shown = hour12 ? value || 12 : value;
  return { value, label: (hour12 ? numberText : twoDigits).format(shown), keys: [String(shown), String(shown).padStart(2, "0")] };
});
const minutes = Array.from({ length: 60 }, (_, value): TimeOption =>
  ({ value, label: twoDigits.format(value), keys: [String(value).padStart(2, "0"), String(value)] }));

function realTime(value: string) {
  return /^([01]\d|2[0-3]):[0-5]\d$/.test(value) ? value : "";
}

const timeOf = (hour: number, minute: number) => [hour, minute].map((part) => String(part).padStart(2, "0")).join(":");
function timeText(time: string) {
  const [hour, minute] = time.split(":").map(Number);
  return new Date(2000, 0, 1, hour, minute).toLocaleTimeString(locale, { hour: "numeric", minute: "2-digit" });
}

/** One wheel: swipe, scroll, drag, click, use the arrow keys or type. */
function TimeWheel({ label, options, value, page, firstFocus, onChoose, onDone }: {
  label: string;
  options: TimeOption[];
  value: number;
  page: number;
  firstFocus?: boolean;
  onChoose: (value: number) => void;
  onDone: () => void;
}) {
  const id = useId();
  const root = useRef<HTMLDivElement>(null);
  const index = Math.max(0, options.findIndex((option) => option.value === value));
  /** The row the wheel was last sent to, or was turned to by hand. */
  const at = useRef(index);
  const rolling = useRef(false);
  const drag = useRef<{ y: number; top: number; moved: boolean } | null>(null);
  const dragged = useRef(false);
  const buffer = useRef({ text: "", time: 0 });
  const rowHeight = () => (root.current?.firstElementChild as HTMLElement | null)?.offsetHeight || 44;
  const choose = (next: number) => onChoose(options[clamp(next, 0, options.length - 1)].value);

  useEffect(() => {
    // The dialog opens after this effect, and only then can the wheel scroll.
    const opened = requestAnimationFrame(() => {
      if (root.current) root.current.scrollTop = at.current * rowHeight();
    });
    return () => cancelAnimationFrame(opened);
  }, []);
  useEffect(() => {
    const element = root.current;
    if (!element || at.current === index) return;
    at.current = index;
    const top = index * rowHeight();
    if (window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) element.scrollTop = top;
    else {
      rolling.current = true;
      element.scrollTo?.({ top, behavior: "smooth" });
    }
  }, [index]);

  const latest = useRef({ index, choose });
  latest.current = { index, choose };
  useEffect(() => {
    const element = root.current;
    // One notch of a mouse wheel is one row. A trackpad scrolls freely.
    const onWheel = (event: WheelEvent) => {
      if (event.ctrlKey) return;
      if (event.deltaMode === 0 && Math.abs(event.deltaY) < 60) {
        rolling.current = false;
        return;
      }
      event.preventDefault();
      latest.current.choose(latest.current.index + Math.sign(event.deltaY));
    };
    element?.addEventListener("wheel", onWheel, { passive: false });
    return () => element?.removeEventListener("wheel", onWheel);
  }, []);

  function onScroll() {
    const row = (root.current?.scrollTop ?? 0) / rowHeight();
    if (rolling.current) {
      if (Math.abs(row - at.current) < 0.05) rolling.current = false;
      return;
    }
    const next = clamp(Math.round(row), 0, options.length - 1);
    if (next === at.current) return;
    at.current = next;
    choose(next);
  }

  function onPointerDown(event: PointerEvent<HTMLDivElement>) {
    rolling.current = false;
    dragged.current = false;
    if (event.pointerType === "mouse" && event.button === 0) drag.current = { y: event.clientY, top: event.currentTarget.scrollTop, moved: false };
  }

  function onPointerMove(event: PointerEvent<HTMLDivElement>) {
    const held = drag.current;
    if (!held || (!held.moved && Math.abs(event.clientY - held.y) < 5)) return;
    if (!held.moved) {
      held.moved = true;
      dragged.current = true;
      event.currentTarget.setPointerCapture(event.pointerId);
      event.currentTarget.style.scrollSnapType = "none";
    }
    event.currentTarget.scrollTop = held.top + held.y - event.clientY;
  }

  function onPointerEnd(event: PointerEvent<HTMLDivElement>) {
    if (drag.current?.moved) event.currentTarget.style.scrollSnapType = "";
    drag.current = null;
  }

  function onClickCapture(event: ReactMouseEvent) {
    if (dragged.current) event.stopPropagation();
    dragged.current = false;
  }

  function type(key: string) {
    const now = Date.now();
    const before = now - buffer.current.time < typingPause ? buffer.current.text : "";
    const find = (text: string) => {
      const exact = options.findIndex(({ keys }) => keys.includes(text));
      return exact >= 0 ? exact : options.findIndex(({ keys }) => keys.some((k) => k.startsWith(text)));
    };
    const text = [before + key, key].find((candidate) => find(candidate) >= 0);
    if (!text) return;
    buffer.current = { text, time: now };
    choose(find(text));
  }

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    const steps: Record<string, number> = {
      ArrowUp: index - 1, ArrowDown: index + 1, PageUp: index - page, PageDown: index + page, Home: 0, End: options.length - 1,
    };
    if (event.key in steps) choose(steps[event.key]);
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
      className="time-wheel"
      role="listbox"
      tabIndex={0}
      data-first-focus={firstFocus || undefined}
      aria-label={label}
      aria-activedescendant={`${id}-${value}`}
      onScroll={onScroll}
      onKeyDown={onKeyDown}
      onPointerDown={onPointerDown}
      onPointerMove={onPointerMove}
      onPointerUp={onPointerEnd}
      onPointerCancel={onPointerEnd}
      onClickCapture={onClickCapture}
    >
      {options.map((option, i) => (
        <div key={option.value} id={`${id}-${option.value}`} role="option" aria-selected={option.value === value} onClick={() => choose(i)}>
          {option.label}
        </div>
      ))}
    </div>
  );
}

/** A time of day, saved as HH:MM or empty. */
export function TimeField({ label, value, onChange, start, required = false, describedBy }: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  /** Where the wheels stand while the field is empty. The present hour if not given. */
  start?: string;
  required?: boolean;
  describedBy?: string;
}) {
  const time = realTime(value);
  const trigger = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);
  return (
    <>
      <PickerField label={label} text={time && timeText(time)} empty="Choose time" open={open} buttonRef={trigger}
        describedBy={describedBy} icon={<Clock size={20} aria-hidden="true" />} onOpen={() => setOpen(true)} />
      {open && (
        <TimePicker value={time} start={time || start || timeOf(new Date().getHours(), 0)} required={required} anchor={trigger}
          onClose={() => setOpen(false)}
          onSave={(next) => { if (next !== time) onChange(next); setOpen(false); trigger.current?.focus(); }} />
      )}
    </>
  );
}

function TimePicker({ value, start, required, anchor, onSave, onClose }: {
  value: string;
  start: string;
  required: boolean;
  anchor: RefObject<HTMLButtonElement | null>;
  onSave: (value: string) => void;
  onClose: () => void;
}) {
  const [[hour, minute], setTime] = useState(() => start.split(":").map(Number));
  const setHour = (change: (hour: number) => number) => setTime(([h, m]) => [change(h), m]);
  const time = timeOf(hour, minute);
  const done = () => onSave(time);
  const half = hour12 && (
    <TimeWheel label="AM or PM" options={halves} value={Math.floor(hour / 12)} page={1} onDone={done}
      onChoose={(next) => setHour((h) => (h % 12) + next * 12)} />
  );
  return (
    <PickerPanel title="Choose a time" kind="time" anchor={anchor} canClear={!required && value !== ""} onClear={() => onSave("")}
      onDone={done} onClose={onClose}>
      <p className="birthday-date" aria-live="polite" aria-atomic="true">{timeText(time)}</p>
      <div className="birthday-wheels time-wheels" data-columns={hour12 ? 3 : 2}>
        {halfFirst && half}
        <TimeWheel label="Hour" options={hours} value={hour12 ? hour % 12 : hour} page={3} firstFocus onDone={done}
          onChoose={(next) => setHour((h) => (hour12 ? Math.floor(h / 12) * 12 + next : next))} />
        <TimeWheel label="Minute" options={minutes} value={minute} page={10} onDone={done}
          onChoose={(next) => setTime(([h]) => [h, next])} />
        {!halfFirst && half}
      </div>
    </PickerPanel>
  );
}
