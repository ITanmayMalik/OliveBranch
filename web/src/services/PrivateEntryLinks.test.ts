import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { ensureBrowserEntry, issueEntryLink, savedEntryLink, sharedEntryLink, tokenDigest, verifyEntryLink } from "./PrivateEntryLinks";

const state = vi.hoisted(() => ({
  uid: "owner",
  remote: new Map<string, { tokenHash: string }>(),
  local: new Map<string, string>(),
  covers: new Map<string, string>(),
}));
vi.mock("./AccountService", () => ({ cloudMode: true, firebase: async () => ({ db: {}, auth: { currentUser: { uid: state.uid } } }) }));
vi.mock("./LocalDataStore", () => ({ database: Promise.resolve({
  put: (_store: string, value: string, key: string) => state.local.set(key, value),
  get: (_store: string, key: string) => state.local.get(key),
}) }));
vi.mock("./CoverStateStore", () => ({
  writeCover: (key: string, value: string) => state.covers.set(key, value),
  readCover: (key: string, fallback: string | null) => state.covers.get(key) ?? fallback,
}));
vi.mock("firebase/firestore", () => ({
  doc: (_db: unknown, collection: string, uid: string) => collection + "/" + uid,
  serverTimestamp: () => 1,
  setDoc: (path: string, value: { tokenHash: string }) => state.remote.set(path, value),
  getDoc: (path: string) => ({ data: () => state.remote.get(path) }),
}));
function newBrowser() {
  return { local: new Map<string, string>(), covers: new Map<string, string>() };
}

beforeEach(() => {
  state.uid = "owner";
  state.remote.clear();
  Object.assign(state, newBrowser());
  vi.stubGlobal("location", { origin: "https://example.invalid" });
});
afterEach(() => vi.unstubAllGlobals());

it("rotates private entry links and syncs only the active token hash to cloud", async () => {
  expect(await savedEntryLink("owner")).toBeNull();
  const first = await issueEntryLink("owner");
  const token = state.covers.get("owner:personal-link")!;
  expect(first).toContain(token);
  expect(state.remote.get("webEntryLinks/owner")?.tokenHash).toBe(await tokenDigest(token));
  expect(state.remote.get("webEntryLinks/owner")?.tokenHash).not.toBe(token);
  expect(await savedEntryLink("owner")).toBe(first);
  const second = await issueEntryLink("owner");
  expect(second).not.toBe(first);
  expect(await verifyEntryLink("owner", token)).toBe(false);
});

it("binds verification to the authenticated account and checks local-only links without a cloud lookup", async () => {
  await issueEntryLink("owner");
  const token = state.covers.get("owner:personal-link")!;
  state.local.clear();
  expect(await verifyEntryLink("owner", token)).toBe(true);
  expect(state.local.get("entry-hash:owner")).toBe(await tokenDigest(token));
  state.uid = "other";
  expect(await verifyEntryLink("owner", token)).toBe(false);
  expect(await verifyEntryLink("owner", token, true)).toBe(true);
  await expect(issueEntryLink("owner")).rejects.toThrow("Sign in again");
});

it("keeps saved entry working after opening the shared link over a browser token", async () => {
  const shared = await issueEntryLink("owner");
  Object.assign(state, newBrowser());
  expect(await ensureBrowserEntry("owner")).not.toBe(shared);
  expect(await verifyEntryLink("owner", new URL(shared).hash.slice(1))).toBe(true);
  expect(await savedEntryLink("owner")).toBe(shared);
  expect(await sharedEntryLink("owner")).toBe(shared);
});

it("keeps both browsers active until the shared link is replaced", async () => {
  const first = { local: state.local, covers: state.covers };
  const second = newBrowser();
  const shared = await ensureBrowserEntry("owner");
  const firstToken = new URL(shared).hash.slice(1);
  const sharedHash = await tokenDigest(firstToken);
  expect(await sharedEntryLink("owner")).toBe(shared);

  Object.assign(state, second);
  const own = await ensureBrowserEntry("owner");
  const secondToken = new URL(own).hash.slice(1);
  expect(own).not.toBe(shared);
  expect(state.remote.get("webEntryLinks/owner")?.tokenHash).toBe(sharedHash);
  expect(await verifyEntryLink("owner", secondToken)).toBe(true);
  expect(await ensureBrowserEntry("owner")).toBe(own);
  expect(await sharedEntryLink("owner")).toBeNull();

  Object.assign(state, first);
  expect(await verifyEntryLink("owner", firstToken)).toBe(true);
  expect(await verifyEntryLink("owner", secondToken)).toBe(false);
  expect(await ensureBrowserEntry("owner")).toBe(shared);
  const replacement = await issueEntryLink("owner");
  expect(await sharedEntryLink("owner")).toBe(replacement);

  Object.assign(state, second);
  expect(await verifyEntryLink("owner", secondToken)).toBe(false);
  expect(await verifyEntryLink("owner", firstToken)).toBe(false);
  expect(await savedEntryLink("owner")).toBeNull();
});

it("rejects another account's shared and browser-only tokens on the same device", async () => {
  const shared = await issueEntryLink("owner");
  Object.assign(state, newBrowser());
  const own = await ensureBrowserEntry("owner");
  state.uid = "other";
  const other = await ensureBrowserEntry("other");
  for (const link of [shared, own]) {
    const token = new URL(link).hash.slice(1);
    expect(await verifyEntryLink("other", token)).toBe(false);
    expect(await verifyEntryLink("other", token, true)).toBe(false);
  }
  expect(await savedEntryLink("other")).toBe(other);
});
