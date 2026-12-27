// Cover users: the shared finger rules of the puzzles: quick presses, sliding over letters and swiping between clues.
import { useRef, type MouseEvent, type PointerEvent } from "react";

const byFinger = (event: PointerEvent) => event.pointerType === "touch" || event.pointerType === "pen";

let pressed: EventTarget | null = null;
/** A finger acts the moment it lands, also while another one is still down. Mouse, keys and screen readers act on the click. */
export const quickPress = (act: () => void) => ({
  "data-quick": true,
  onPointerDown: (event: PointerEvent) => {
    pressed = byFinger(event) ? event.currentTarget : null;
    if (pressed) act();
  },
  onClick: (event: MouseEvent) => {
    const again = event.detail > 0 && pressed === event.currentTarget;
    pressed = null;
    if (!again) act();
  },
});

export interface Spot { x: number; y: number; reach: number }

/** The letters that a finger passes between two points, in order. Only the middle of a letter counts. */
export function spotsBetween(spots: Spot[], from: { x: number; y: number }, to: { x: number; y: number }): number[] {
  const steps = Math.max(1, Math.ceil(Math.hypot(to.x - from.x, to.y - from.y) / 4));
  const passed: number[] = [];
  for (let step = 1; step <= steps; step++) {
    const x = from.x + ((to.x - from.x) * step) / steps, y = from.y + ((to.y - from.y) * step) / steps;
    const spot = spots.findIndex((item) => Math.hypot(x - item.x, y - item.y) <= item.reach);
    if (spot >= 0 && spot !== passed.at(-1)) passed.push(spot);
  }
  return passed;
}

/** Follows one finger, or the mouse, over the `[data-spot]` letters of a ring. Other fingers wait. */
export function useLetterSlide({ onStart, onEnter, onEnd, onCancel }: {
  onStart: (spot: number) => void; onEnter: (spot: number) => void; onEnd: (slid: boolean) => void; onCancel: () => void;
}) {
  const now = useRef<{ id: number; x: number; y: number; spots: Spot[]; over: number; slid: boolean } | null>(null);
  return {
    onPointerDown: (event: PointerEvent<HTMLElement>) => {
      const letter = (event.target as HTMLElement).closest<HTMLElement>("[data-spot]");
      if (now.current || !letter || event.button > 0) return;
      const spots: Spot[] = [];
      for (const item of event.currentTarget.querySelectorAll<HTMLElement>("[data-spot]")) {
        const box = item.getBoundingClientRect();
        spots[Number(item.dataset.spot)] = { x: box.x + box.width / 2, y: box.y + box.height / 2, reach: box.width * 0.34 };
      }
      const over = Number(letter.dataset.spot);
      now.current = { id: event.pointerId, x: event.clientX, y: event.clientY, spots, over, slid: false };
      try { event.currentTarget.setPointerCapture?.(event.pointerId); } catch { /* The pointer is already gone. */ }
      onStart(over);
    },
    onPointerMove: (event: PointerEvent<HTMLElement>) => {
      const slide = now.current;
      if (slide?.id !== event.pointerId) return;
      const to = { x: event.clientX, y: event.clientY };
      for (const spot of spotsBetween(slide.spots, slide, to)) {
        if (spot === slide.over) continue;
        slide.over = spot;
        slide.slid = true;
        onEnter(spot);
      }
      Object.assign(slide, to);
    },
    onPointerUp: (event: PointerEvent<HTMLElement>) => {
      if (now.current?.id !== event.pointerId) return;
      const { slid } = now.current;
      now.current = null;
      onEnd(slid);
    },
    onPointerCancel: (event: PointerEvent<HTMLElement>) => {
      if (now.current?.id !== event.pointerId) return;
      now.current = null;
      onCancel();
    },
  };
}

/** A swipe to the left asks for the next clue, one to the right for the clue before. */
export const clueSwipe = (dx: number, dy: number) => (Math.abs(dx) < 32 || Math.abs(dx) < Math.abs(dy) * 1.5 ? 0 : dx < 0 ? 1 : -1);
