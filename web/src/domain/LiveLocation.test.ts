// Web developers: checks when a shared position may be called live.
import { expect, it } from "vitest";
import { isLiveLocation, LIVE_LOCATION_MAX_AGE_MS, locationAge } from "./LiveLocation";

const now = 1_700_000_000_000;

it("is live only when active and updated within two minutes either way", () => {
  const at = (offset: number, active = true) => isLiveLocation({ active, updatedAt: now + offset }, now);
  expect(at(0)).toBe(true);
  expect(at(-LIVE_LOCATION_MAX_AGE_MS)).toBe(true);
  expect(at(LIVE_LOCATION_MAX_AGE_MS)).toBe(true);
  expect(at(-LIVE_LOCATION_MAX_AGE_MS - 1)).toBe(false);
  expect(at(LIVE_LOCATION_MAX_AGE_MS + 1)).toBe(false);
  expect(at(0, false)).toBe(false);
});

it("describes the age of a last known position", () => {
  expect(locationAge(now - 30_000, now)).toBe("less than a minute ago");
  expect(locationAge(now - 60_000, now)).toBe("1 minute ago");
  expect(locationAge(now - 3 * 3_600_000, now)).toBe("3 hours ago");
  expect(locationAge(now - 3 * 86_400_000, now)).toBe("3 days ago");
  expect(locationAge(now + 600_000, now)).toBe("time not reliable");
});
