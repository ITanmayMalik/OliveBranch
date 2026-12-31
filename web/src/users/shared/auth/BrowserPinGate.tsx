// All app roles: unlocks the saved browser enrollment with the user's numeric PIN.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { CircleAlert, LogOut } from "lucide-react";
import { Button, clearFieldInvalid, shakeFormElement } from "../../../components/SharedComponents";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import { pinLockRemainingMs } from "../../../services/AccountService";
import { validPin } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import LockedSos from "./LockedSos";
import { PinLock, PinPad, PinPlaces } from "./PinSetup";

const LEAVES = 12;
const LEAVING_MS = 320;
const DELAYS = [30_000, 60_000, 120_000, 240_000, 480_000, 900_000];

/** A picture of the page opens its lock and lifts away over the Safe Space. It holds no PIN, and any key or press ends it. */
function liftAway(page: HTMLElement | null) {
  if (!page?.isConnected || !page.animate || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  const copy = page.cloneNode(true) as HTMLElement;
  const header = copy.querySelector("header");
  if (header) {
    header.style.height = `${page.querySelector("header")!.offsetHeight}px`;
    header.replaceChildren();
  }
  copy.querySelectorAll("input, label, .sr-only").forEach((element) => element.remove());
  [copy, ...copy.querySelectorAll("[id]")].forEach((element) => element.removeAttribute("id"));
  copy.classList.add("pin-leaving");
  copy.setAttribute("aria-hidden", "true");
  copy.inert = true;
  document.body.append(copy);
  void copy.offsetWidth;
  copy.querySelector(".pin-gate")?.setAttribute("data-open", "true");
  copy.animate(
    [{ opacity: 1, transform: "none" }, { opacity: 1, transform: "none", offset: 0.4, easing: "cubic-bezier(.3, 0, .8, .15)" }, { opacity: 0, transform: "translateY(-64px)" }],
    { duration: LEAVING_MS, fill: "forwards" },
  );
  const end = () => {
    window.clearTimeout(timer);
    copy.remove();
    for (const name of ["pointerdown", "keydown"]) window.removeEventListener(name, end, true);
  };
  const timer = window.setTimeout(end, LEAVING_MS);
  for (const name of ["pointerdown", "keydown"]) window.addEventListener(name, end, true);
}

/** @param appLock Set for Safe Contacts, Staff and Admins, whose lock has no cover to exit to. */
export default function BrowserPinGate({ appLock }: { appLock?: { onSignOut: () => void; children?: ReactNode } }) {
  const session = useSession();
  const page = useRef<HTMLElement>(null);
  const row = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLInputElement>(null);
  const [pin, setPin] = useState("");
  const [wrong, setWrong] = useState(0);
  const [counted, setCounted] = useState("");
  // The page's own number pad replaces the touch keyboard, which would cover it.
  const [touch] = useState(() => window.matchMedia?.("(pointer: coarse)")?.matches === true);
  const uid = session.enrollment?.uid;
  const remainingDelay = (id: string) => appLock ? pinLockRemainingMs(id, true) : pinLockRemainingMs(id);
  // Time left in the wait, never a date: changing the computer's date must not change it.
  // Only a wait saved by an earlier version is a date, until the saved remaining time replaces it.
  const [left, setLeft] = useState(() => session.enrollment?.lockLeft || Math.max(0, (session.enrollment?.lockedUntil ?? 0) - Date.now()));
  const [wait, setWait] = useState(DELAYS[0]);
  const locked = left > 0;
  const seconds = Math.ceil(left / 1000);
  // The leaves around the lock grow back while the wait passes.
  const leaves = locked ? Math.floor(LEAVES * Math.max(0, 1 - left / wait)) : LEAVES;
  function startDelay(delay: number) {
    setLeft(delay);
    setWait(DELAYS.find((step) => step >= delay) ?? delay);
  }

  useEffect(() => {
    if (!uid) return;
    let active = true;
    void remainingDelay(uid).then((delay) => {
      if (active) startDelay(delay);
    }).catch(() => {
      // Keep the enrollment delay if storage is unavailable.
    });
    return () => { active = false; };
  }, [uid]);

  useEffect(() => {
    if (!locked) return;
    let active = true;
    let timer: number | undefined;
    let shown = left;
    let at = performance.now();
    async function tick() {
      const current = performance.now();
      let next = Math.max(0, shown - (current - at));
      // The saved time also notes how much was waited, so a reload does not start the wait again.
      if (uid) next = await remainingDelay(uid).catch(() => next);
      if (!active) return;
      shown = next;
      at = current;
      setLeft(next);
      if (next > 0) timer = window.setTimeout(tick, Math.min(next, 1000));
    }
    timer = window.setTimeout(tick, Math.min(left, 1000));
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [locked]);

  // Typing works at once: after a wait, and when a digit is typed with nothing selected.
  useEffect(() => {
    if (locked) return;
    const focusField = () => {
      if (document.activeElement === document.body) field.current?.focus({ preventScroll: true });
    };
    const onKey = (event: KeyboardEvent) => {
      if (/^\d$/.test(event.key) && !event.ctrlKey && !event.metaKey && !event.altKey) focusField();
    };
    focusField();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [locked]);

  // The wrong places stay filled just long enough to be seen shaking.
  useEffect(() => {
    if (!wrong) return;
    const timer = window.setTimeout(() => setWrong(0), 450);
    return () => window.clearTimeout(timer);
  }, [wrong]);

  const storedLength = session.enrollment?.pinLength;
  const pinLength = storedLength === 4 || storedLength === 5 || storedLength === 6
    ? storedLength
    : undefined;
  const maxLength = pinLength ?? 6;
  const complete = (value: string) => validPin(value) && (pinLength === undefined || value.length === pinLength);
  const canUnlock = !locked && complete(pin);
  const failed = !locked && Boolean(session.message);

  function unlock(value: string) {
    if (locked || session.busy || !complete(value)) return;
    void session.perform(async () => {
      try {
        await session.unlock(value);
        liftAway(page.current);
      } catch (failure) {
        const delay = uid ? await remainingDelay(uid).catch(() => 0) : 0;
        if (delay) {
          startDelay(delay);
          session.clearMessage();
          return;
        }
        setWrong(value.length);
        shakeFormElement(row.current);
        field.current?.focus({ preventScroll: true });
        throw failure;
      } finally {
        setPin("");
        setCounted("");
      }
    });
  }

  function updatePin(value: string) {
    if (locked || session.busy) return;
    if (session.message) session.clearMessage();
    clearFieldInvalid(row.current);
    setWrong(0);
    const next = value.replace(/[^0-9]/g, "").slice(0, maxLength);
    setPin(next);
    // Typing the last digit of a known length unlocks. A pasted PIN waits for Unlock.
    if (pinLength && next.length === pinLength && pin.length === pinLength - 1) unlock(next);
  }
  function press(value: string) {
    setCounted(`${value.length} ${value.length === 1 ? "digit" : "digits"} entered`);
    updatePin(value);
  }

  const shown = wrong ? "0".repeat(wrong) : pin;
  return (
    <main id="main" ref={page} className="access-page pin-page private-shell">
      <header className="access-header" data-settings-header="true">
        <div className="access-header-actions">
          {!appLock && session.cloudMode && uid && <LockedSos uid={uid} />}
          {!appLock && <Button variant="exit floating-quick-exit" onClick={session.quickExit}>
            <LogOut size={17} aria-hidden="true" /> Quick Exit
          </Button>}
        </div>
        <ThemePullChain />
      </header>
      <section className="pin-gate setup-step" aria-labelledby="pin-heading">
        <form
          className="gate-form"
          onSubmit={(event) => {
            event.preventDefault();
            unlock(pin);
          }}
        >
          <div className="gate-side">
            <div className="gate-mark" data-waiting={locked}>
              <svg viewBox="0 0 120 120" aria-hidden="true">
                <circle cx="60" cy="60" r="48" />
                {Array.from({ length: LEAVES }, (_, index) => (
                  <g key={index} transform={`rotate(${index * (360 / LEAVES)} 60 60)`}>
                    <path data-grown={index < leaves} d="M60 12C64 4 72 2 80 5C77 13 69 16 60 12Z" />
                  </g>
                ))}
              </svg>
              <PinLock />
            </div>
            <h1 id="pin-heading">Enter PIN</h1>
            <div ref={row} className="pin-dots pin-row" data-disabled={locked}>
              <PinPlaces typed={shown} count={pinLength ?? Math.max(4, shown.length)} />
              <label className="sr-only" htmlFor="browser-pin">Browser PIN</label>
              <input
                ref={field}
                id="browser-pin"
                name="pin"
                type="password"
                inputMode={touch ? "none" : "numeric"}
                autoComplete="off"
                autoFocus
                maxLength={maxLength}
                disabled={locked}
                readOnly={session.busy}
                aria-invalid={failed}
                aria-describedby={locked ? "pin-delay" : failed ? "pin-hint pin-error" : "pin-hint"}
                value={pin}
                // A digit held down must not use up the tries.
                onKeyDown={(event) => { if (event.repeat && /^\d$/.test(event.key)) event.preventDefault(); }}
                onChange={(event) => updatePin(event.target.value)}
              />
            </div>
            <div className="gate-line">
              <p id="pin-hint" className={pinLength || locked || failed ? "sr-only" : undefined}>{pinLength ?? "4–6"} digits</p>
              {locked && (
                <p id="pin-delay" className="gate-wait">
                  Too many tries. Try again in {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, "0")}
                </p>
              )}
              {failed && <p id="pin-error" role="alert" className="gate-wrong"><CircleAlert size={18} aria-hidden="true" /> <span>{session.message}</span></p>}
            </div>
          </div>
          <div role="status" className="sr-only">{locked && "Too many tries. Please wait before trying again."}</div>
          <span aria-live="polite" className="sr-only">{counted}</span>
          <div className="gate-keys">
            <PinPad disabled={locked || session.busy} full={pin.length >= maxLength} empty={pin.length === 0}
              onDigit={(digit) => press(pin + digit)} onDelete={() => press(pin.slice(0, -1))} />
            <Button type="submit" disabled={!canUnlock || session.busy}>
              {session.busy ? "Unlocking…" : "Unlock"}
            </Button>
            {appLock ? <>
              {appLock.children}
              <button className="text-link" type="button" onClick={appLock.onSignOut}>Forgot your PIN?</button>
            </> : <button
              className="text-link"
              type="button"
              onClick={() => {
                session.quickExit();
                session.go("/account/link");
              }}
            >
              Forgot your PIN?
            </button>}
          </div>
        </form>
      </section>
    </main>
  );
}
