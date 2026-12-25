// User and organization maps: the shared search bar, results sheet, map buttons and status line.
import { createContext, useContext, useEffect, useRef, useState, type PointerEvent, type ReactNode } from "react";
import { AlertTriangle, ChevronDown, ChevronUp, LogOut, Maximize2, Minimize2, Minus, Plus, Search, X } from "lucide-react";
import { Button } from "../../components/SharedComponents";

/** The page header's own Emergency action, so full screen can offer the same button. */
export const EmergencyActionContext = createContext<(() => void) | null>(null);

export type SheetSnap = "peek" | "half" | "full";
const SNAPS: SheetSnap[] = ["peek", "half", "full"];
const PEEK_HEIGHT = 76;
const TOP_BAR_HEIGHT = 80;
const TAP_DISTANCE = 6;

/** Picks the resting place closest to where the sheet was let go. */
export function nearestSnap(height: number, available: number): SheetSnap {
  const share = available > 0 ? height / available : 0;
  if (share < 0.3) return "peek";
  return share < 0.75 ? "half" : "full";
}

// Lays out one map. Full screen fills the page itself, not the browser's own full-screen mode,
// so Escape keeps its Quick Exit meaning and Quick Exit stays inside the view.
export function MapFrame({
  map,
  search,
  sheet,
  controls,
  onQuickExit,
}: {
  map: ReactNode;
  search: ReactNode;
  sheet: ReactNode;
  controls: ReactNode;
  onQuickExit?: () => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  const toggle = useRef<HTMLButtonElement>(null);
  const [full, setFull] = useState(false);
  const openEmergency = useContext(EmergencyActionContext);

  useEffect(() => {
    if (!full) return;
    // The page behind is hidden, so keyboard focus comes back to the map. Dialogs still open on top.
    const keepFocus = (event: FocusEvent) => {
      const target = event.target as Element | null;
      if (!target || root.current?.contains(target) || target.closest?.("dialog, [role='dialog']")) return;
      toggle.current?.focus();
    };
    document.addEventListener("focusin", keepFocus);
    return () => document.removeEventListener("focusin", keepFocus);
  }, [full]);

  return (
    <div ref={root} className={`panel safe-map map-view${full ? " is-full" : ""}`}>
      {map}
      <div className="map-top">
        {search}
        <div className="map-top-actions">
          <button
            ref={toggle}
            type="button"
            className="map-button"
            aria-label={full ? "Exit full screen" : "Full screen"}
            title={full ? "Exit full screen" : "Full screen"}
            onClick={() => setFull((value) => !value)}
          >
            {full ? <Minimize2 size={20} aria-hidden="true" /> : <Maximize2 size={20} aria-hidden="true" />}
          </button>
          {full && openEmergency && (
            <Button
              variant="emergency"
              onClick={() => {
                // The result is shown on the page itself, so full screen closes first.
                setFull(false);
                openEmergency();
              }}
            >
              <AlertTriangle size={17} aria-hidden="true" /> Emergency
            </Button>
          )}
          {full && onQuickExit && (
            <Button variant="exit map-quick-exit" onClick={onQuickExit}>
              <LogOut size={17} aria-hidden="true" /> Quick Exit
            </Button>
          )}
        </div>
      </div>
      <div className="map-dock">
        {sheet}
        <div className="map-controls">{controls}</div>
        <p className="map-share-status">This website is not sharing your live location.</p>
      </div>
    </div>
  );
}

export function MapSearchField({
  label,
  placeholder,
  value,
  onChange,
  onEnter,
}: {
  label: string;
  placeholder: string;
  value: string;
  onChange: (value: string) => void;
  onEnter?: () => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  return (
    <div className="map-search" role="search">
      <Search size={20} aria-hidden="true" />
      <input
        ref={input}
        type="search"
        aria-label={label}
        placeholder={placeholder}
        autoComplete="off"
        value={value}
        onChange={(event) => onChange(event.currentTarget.value)}
        onKeyDown={(event) => {
          if (event.key === "Enter") onEnter?.();
        }}
      />
      {value && (
        <button
          type="button"
          aria-label="Clear search"
          onClick={() => {
            onChange("");
            input.current?.focus();
          }}
        >
          <X size={20} aria-hidden="true" />
        </button>
      )}
    </div>
  );
}

export function MapZoomButtons({ onZoomIn, onZoomOut }: { onZoomIn: () => void; onZoomOut: () => void }) {
  return (
    <div className="map-zoom" role="group" aria-label="Zoom">
      <button type="button" aria-label="Zoom in" title="Zoom in" onClick={onZoomIn}>
        <Plus size={20} aria-hidden="true" />
      </button>
      <button type="button" aria-label="Zoom out" title="Zoom out" onClick={onZoomOut}>
        <Minus size={20} aria-hidden="true" />
      </button>
    </div>
  );
}

// A bottom sheet on narrow maps and a side panel on wide ones; map.css decides which.
export function MapSheet({
  title,
  note,
  snap,
  onSnap,
  children,
}: {
  title: string;
  note?: ReactNode;
  snap: SheetSnap;
  onSnap: (snap: SheetSnap) => void;
  children: ReactNode;
}) {
  const sheet = useRef<HTMLElement>(null);
  const drag = useRef<{ y: number; height: number; available: number; now: number } | null>(null);
  const [height, setHeight] = useState<number | null>(null);
  const level = SNAPS.indexOf(snap);

  function startDrag(event: PointerEvent<HTMLDivElement>) {
    if (event.button !== 0 || !sheet.current) return;
    const view = sheet.current.closest(".map-view");
    const current = sheet.current.offsetHeight;
    drag.current = {
      y: event.clientY,
      height: current,
      available: Math.max(PEEK_HEIGHT, (view?.clientHeight ?? 0) - TOP_BAR_HEIGHT),
      now: current,
    };
    event.currentTarget.setPointerCapture?.(event.pointerId);
  }

  function moveDrag(event: PointerEvent<HTMLDivElement>) {
    const state = drag.current;
    if (!state) return;
    const moved = state.y - event.clientY;
    if (height === null && Math.abs(moved) < TAP_DISTANCE) return;
    state.now = Math.min(state.available, Math.max(PEEK_HEIGHT, state.height + moved));
    setHeight(state.now);
  }

  function endDrag() {
    const state = drag.current;
    drag.current = null;
    if (!state) return;
    if (height === null) onSnap(snap === "peek" ? "half" : "peek");
    else onSnap(nearestSnap(state.now, state.available));
    setHeight(null);
  }

  return (
    <section
      ref={sheet}
      className={`map-sheet${height === null ? "" : " dragging"}`}
      data-snap={snap}
      aria-label={title}
      style={height === null ? undefined : { height }}
    >
      <div className="map-sheet-head">
        <div
          className="map-sheet-grab"
          onPointerDown={startDrag}
          onPointerMove={moveDrag}
          onPointerUp={endDrag}
          onPointerCancel={() => {
            drag.current = null;
            setHeight(null);
          }}
        >
          <h2>{title}</h2>
          {note && <p>{note}</p>}
        </div>
        <div className="map-sheet-steps">
          <button
            type="button"
            aria-label="Show more"
            title="Show more"
            aria-disabled={level === SNAPS.length - 1}
            onClick={() => onSnap(SNAPS[Math.min(level + 1, SNAPS.length - 1)])}
          >
            <ChevronUp size={20} aria-hidden="true" />
          </button>
          <button
            type="button"
            aria-label="Show less"
            title="Show less"
            aria-disabled={level === 0}
            onClick={() => onSnap(SNAPS[Math.max(level - 1, 0)])}
          >
            <ChevronDown size={20} aria-hidden="true" />
          </button>
        </div>
      </div>
      <div className="map-sheet-body">{children}</div>
    </section>
  );
}
