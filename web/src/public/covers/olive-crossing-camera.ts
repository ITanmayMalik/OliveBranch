// Cover users: a calm camera that stays still for single hops and glides after the olive in a longer run.
export interface GlideState {
  /** Lanes the olive is ahead of its resting place in the picture. */
  lead: number;
  leadSpeed: number;
  /** World position in the middle of the picture. */
  center: number;
  centerSpeed: number;
}

/** The olive may be this many lanes ahead before the camera moves at all. */
export const LEAD_FREE = 1.2;
/** Only very fast button mashing gets here. The spare lanes behind the olive reach this far. */
export const LEAD_MOST = 5.5;
const LEAD_RATE = 6.5;
const CENTER_RATE = 5;

/** One exact step of a critically damped spring, so it is the same at every frame rate and never overshoots. */
export function damp(value: number, speed: number, target: number, rate: number, seconds: number) {
  const offset = value - target;
  const push = speed + rate * offset;
  const decay = Math.exp(-rate * seconds);
  return { value: target + (offset + push * seconds) * decay, speed: (speed - rate * push * seconds) * decay };
}

/** Moves the camera for one frame. `low` and `high` are the picture centers that keep the olive well inside. */
export function glideCamera(state: GlideState, low: number, high: number, seconds: number): GlideState {
  const lead = state.lead > LEAD_FREE
    ? damp(state.lead, state.leadSpeed, LEAD_FREE, LEAD_RATE, seconds)
    : { value: state.lead, speed: 0 };
  const target = Math.max(low, Math.min(high, state.center));
  const center = target === state.center
    ? { value: state.center, speed: 0 }
    : damp(state.center, state.centerSpeed, target, CENTER_RATE, seconds);
  return {
    lead: Math.min(LEAD_MOST, lead.value), leadSpeed: lead.speed,
    center: center.value, centerSpeed: center.speed,
  };
}
