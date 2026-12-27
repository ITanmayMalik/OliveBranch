// All app roles: the PIN places and number pad, and the new account page that creates a browser PIN.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { CircleAlert, CircleCheck, Delete, Eye, EyeOff, RotateCcw } from "lucide-react";
import { clearFieldInvalid, shakeFormElement } from "../../../components/SharedComponents";
import { validPin } from "../../../domain/DomainModels";

const MAX = 6;
const onlyDigits = (value: string) => value.replace(/\D/g, "").slice(0, MAX);

/** True for a PIN people try first: one digit or a short part repeated, or digits that run up or down. */
export function easyPin(pin: string): boolean {
  if (!validPin(pin)) return false;
  if (/^(\d{1,3})\1+$/.test(pin)) return true;
  const steps = [...pin].slice(1).map((digit, index) => (Number(digit) - Number(pin[index]) + 10) % 10);
  return steps.every((step) => step === 1) || steps.every((step) => step === 9);
}

/** The lock. Its bow swings open or shut with the state of the page around it. */
export function PinLock() {
  return (
    <svg className="pin-lock" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M8 11V7.5a4 4 0 0 1 8 0V11" />
      <rect x="5" y="11" width="14" height="9" rx="2.5" />
    </svg>
  );
}

/** The round places. A digit is only written into the page while the PIN is shown. */
export function PinPlaces({ typed, count, shown = false, active = true }: { typed: string; count: number; shown?: boolean; active?: boolean }) {
  return (
    <span className="pin-places" data-active={active} aria-hidden="true">
      {Array.from({ length: count }, (_, index) => (
        <span key={index} data-next={active && index === typed.length} className={index < typed.length ? "pin-dot filled" : "pin-dot"}>
          {shown && typed[index]}
        </span>
      ))}
    </span>
  );
}

/** Mouse and touch keys. The text cursor stays in the PIN field, so the keyboard keeps working. */
export function PinPad({ disabled, full = false, empty, onDigit, onDelete, extra }: {
  disabled: boolean; full?: boolean; empty: boolean; onDigit: (digit: string) => void; onDelete: () => void; extra?: ReactNode;
}) {
  const key = (digit: string) => (
    <button key={digit} type="button" disabled={disabled || full} onClick={() => onDigit(digit)}>{digit}</button>
  );
  return (
    <div className="pin-pad" role="group" aria-label="PIN keypad" onMouseDown={(event) => event.preventDefault()}>
      {[..."123456789"].map(key)}
      {extra ?? <span />}
      {key("0")}
      <button type="button" className="pin-pad-quiet" aria-label="Delete digit" disabled={disabled || empty} onClick={onDelete}>
        <Delete size={22} aria-hidden="true" />
      </button>
    </div>
  );
}

export function PinSetup({ pin, confirmation, repeating, busy, onPin, onConfirmation, onRepeating }: {
  pin: string; confirmation: string; repeating: boolean; busy: boolean;
  onPin: (pin: string) => void; onConfirmation: (confirmation: string) => void; onRepeating: (repeating: boolean) => void;
}) {
  const row = useRef<HTMLDivElement>(null);
  const first = useRef<HTMLInputElement>(null);
  const second = useRef<HTMLInputElement>(null);
  const [shown, setShown] = useState(false);
  const [wrong, setWrong] = useState("");
  const [failed, setFailed] = useState(false);
  const [counted, setCounted] = useState("");
  // The page's own number pad replaces the touch keyboard, which would cover it.
  const [touch] = useState(() => window.matchMedia?.("(pointer: coarse)")?.matches === true);
  const ready = validPin(pin);
  const matched = repeating && ready && confirmation === pin;
  const typed = repeating ? confirmation : pin;

  useEffect(() => {
    (repeating ? second : first).current?.focus({ preventScroll: true });
  }, [repeating]);
  // The wrong digits stay just long enough to be seen shaking.
  useEffect(() => {
    if (!wrong) return;
    const timer = window.setTimeout(() => setWrong(""), 450);
    return () => window.clearTimeout(timer);
  }, [wrong]);

  function typePin(value: string) {
    clearFieldInvalid(row.current);
    setFailed(false);
    setWrong("");
    onPin(onlyDigits(value));
  }
  function typeRepeat(value: string) {
    const digits = onlyDigits(value);
    const mistake = digits.length >= pin.length && digits !== pin;
    clearFieldInvalid(row.current);
    setFailed(mistake);
    setWrong(mistake ? digits : "");
    onConfirmation(mistake ? "" : digits);
    if (mistake) shakeFormElement(row.current);
  }
  function press(value: string) {
    (repeating ? typeRepeat : typePin)(value);
    setCounted(`${value.length} ${value.length === 1 ? "digit" : "digits"} entered`);
  }
  function startOver() {
    typePin("");
    setCounted("");
    first.current?.focus({ preventScroll: true });
  }

  const input = {
    type: shown ? "text" : "password", inputMode: touch ? "none" : "numeric", autoComplete: "new-password",
    readOnly: busy, "aria-required": true, "aria-describedby": "pin-line pin-only-here",
  } as const;
  const easy = !repeating && easyPin(pin);
  return (
    <div className="pin-setup" data-repeating={repeating} data-matched={matched}>
      <div className="pin-moment">
        <PinLock />
        <h2 key={String(repeating)}>{repeating ? "Repeat your PIN" : "Create a PIN"}</h2>
        <div ref={row} className="pin-dots pin-row">
          <PinPlaces typed={pin} count={Math.max(4, pin.length)} shown={shown && !repeating} active={!repeating} />
          <PinPlaces typed={wrong || confirmation} count={Math.max(4, pin.length)} shown={shown && repeating} active={repeating} />
          <label className="sr-only" htmlFor="new-pin">Browser PIN</label>
          <input {...input} ref={first} id="new-pin" name="pin" value={pin} tabIndex={repeating ? -1 : undefined}
            onFocus={() => { if (repeating) onRepeating(false); }} onChange={(event) => typePin(event.target.value)} />
          <label className="sr-only" htmlFor="new-pin-again">Confirm PIN</label>
          {/* Tab from a finished PIN also moves on to repeating it. */}
          <input {...input} ref={second} id="new-pin-again" name="confirmation" value={confirmation} disabled={!ready} aria-invalid={failed}
            onFocus={() => { if (!repeating) onRepeating(true); }} onChange={(event) => typeRepeat(event.target.value)} />
        </div>
        <div className="pin-line" id="pin-line" data-tone={failed ? "wrong" : matched ? "match" : easy ? "easy" : undefined}>
          {failed ? <p role="alert"><CircleAlert size={18} aria-hidden="true" /> PINs do not match. Try again.</p>
            : <p aria-live="polite">{matched ? <><CircleCheck size={18} aria-hidden="true" /> PINs match</>
              : easy ? <><CircleAlert size={18} aria-hidden="true" /> Easy to guess</>
                : repeating ? "Type the same digits." : "4–6 digits"}</p>}
        </div>
        {repeating && <button type="button" className="text-link pin-again" disabled={busy} onClick={startOver}>
          <RotateCcw size={16} aria-hidden="true" /> Start over
        </button>}
      </div>
      <span className="sr-only" role="status">{counted}</span>
      <PinPad disabled={busy} full={matched || typed.length >= MAX} empty={!typed} onDigit={(digit) => press(typed + digit)} onDelete={() => press(typed.slice(0, -1))}
        extra={<button type="button" className="pin-pad-quiet" aria-label={shown ? "Hide PIN" : "Show PIN"} onClick={() => setShown(!shown)}>
          {shown ? <EyeOff size={22} aria-hidden="true" /> : <Eye size={22} aria-hidden="true" />}
        </button>} />
    </div>
  );
}
