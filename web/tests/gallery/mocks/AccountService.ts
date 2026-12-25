// Gallery only: a signed-in shared account with no Firebase behind it.
import { history, identity, profile } from "./data";
export * from "../../../src/services/AccountService";

export const cloudMode = true;
export const accountKeysetSession = { current: () => ({}), set: () => {}, clear: () => {} };
export async function firebase(): Promise<never> {
  throw new Error("Gallery: this action needs a live service.");
}
export async function notifyAccountChanged() {}
export async function observeAccountChanges() { return () => {}; }
const signedIn = async () => ({ profile, history: history() });
const known: Record<string, unknown> = {
  identity,
  load: signedIn,
  authenticate: signedIn,
  unlock: signedIn,
  saveProfile: async (next: unknown) => next,
};
export const accounts = new Proxy(known, {
  get: (target, key) => (typeof key !== "string" || key === "then" ? undefined : key in target ? target[key] : async () => undefined),
});
