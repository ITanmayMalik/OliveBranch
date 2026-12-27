// Cover users: turns finger or mouse movement on the crossing board into single hops.
import type { CrossingDirection } from "./olive-crossing";

export const SWIPE = {
  /** Movement up to here is still a tap. */
  tap: 12,
  /** The first hop fires during the move once the finger has gone this far. */
  first: 24,
  /** A longer swipe or a turn needs this much more for each extra hop. */
  next: 45,
  /** Movement in the same direction this soon after a hop belongs to the same flick. */
  flickMs: 200,
};

export interface SwipeState {
  x: number;
  y: number;
  last: CrossingDirection | null;
  hopAt: number;
}

export interface SwipeStep {
  state: SwipeState;
  direction: CrossingDirection | null;
}

export const startSwipe = (x: number, y: number): SwipeState => ({ x, y, last: null, hopAt: 0 });

function dominant(dx: number, dy: number): CrossingDirection {
  if (Math.abs(dx) > Math.abs(dy)) return dx > 0 ? "right" : "left";
  return dy > 0 ? "down" : "up";
}

/** Follows the pointer and reports a hop as soon as it has moved far enough. */
export function moveSwipe(state: SwipeState, x: number, y: number, time: number): SwipeStep {
  const dx = x - state.x;
  const dy = y - state.y;
  const direction = dominant(dx, dy);
  if (state.last === direction && time - state.hopAt < SWIPE.flickMs) {
    // The rest of a quick flick is not a second hop.
    return { state: { ...state, x, y }, direction: null };
  }
  const needed = state.last ? SWIPE.next : SWIPE.first;
  if (Math.max(Math.abs(dx), Math.abs(dy)) < needed) return { state, direction: null };
  return { state: { x, y, last: direction, hopAt: time }, direction };
}

/** Reports the hop for a lifted pointer: a tap goes forward, a short flick goes its own way. */
export function endSwipe(state: SwipeState, x: number, y: number): CrossingDirection | null {
  if (state.last) return null;
  const dx = x - state.x;
  const dy = y - state.y;
  return Math.max(Math.abs(dx), Math.abs(dy)) <= SWIPE.tap ? "up" : dominant(dx, dy);
}
