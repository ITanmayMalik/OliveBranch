import { expect, it, vi } from "vitest";
import { sessionEnded } from "./AccountDevicesService";

vi.mock("./AccountService", () => ({ accounts: {}, firebase: async () => ({}) }));
vi.mock("./LocalDataStore", () => ({ database: Promise.resolve({}) }));

it("does not treat a failed App Check as an ended session", () => {
  const refusal = (message: string) => Object.assign(new Error(message), { code: "functions/unauthenticated" });
  expect(sessionEnded(refusal("This session has ended. Sign in again."))).toBe(true);
  expect(sessionEnded(refusal("Unauthenticated"))).toBe(false);
});
