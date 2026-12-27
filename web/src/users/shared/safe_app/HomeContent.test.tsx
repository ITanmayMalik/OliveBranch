// @vitest-environment happy-dom
// Safe-app users: Home shows live progress, chats and local numbers without showing private words.
import { cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emptyHistory, emptyProfile } from "../../../domain/DomainModels";
import resources from "../../../domain/hotline-resources.json";
import { writeSafetyChecklist } from "../../../services/SafetyChecklistCodec";
import { installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({ chats: [] as object[], fields: {} as Record<string, { value: string }>, stop: vi.fn(), fail: false }));
vi.mock("../../../services/AccountService", () => ({
  cloudMode: true, accounts: { identity: { uid: "me", username: "me", role: "USER" } },
}));
vi.mock("../../../services/MessagingService", () => ({
  conversationName: (chat: { name: string }) => chat.name,
  subscribeConversations: async (_uid: string, update: (rows: object[]) => void) => {
    if (mocks.fail) throw new Error("offline");
    update(mocks.chats);
    return mocks.stop;
  },
}));
vi.mock("../../../services/MediaService", () => ({ listBrowserDocuments: async () => {
  if (mocks.fail) throw new Error("offline");
  return [{ id: "a" }, { id: "b" }];
} }));
vi.mock("../../../services/SafetyPlanService", () => ({
  observePlan: async (_uid: string, update: (plan: object) => void) => {
    if (mocks.fail) throw new Error("offline");
    update({ fields: mocks.fields });
    return mocks.stop;
  },
  sharedPlans: async () => [{ ownerUid: "o", ownerName: "Maya" }],
}));
vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

import Home from "./SafeAppDashboard";
import { PageGuide } from "./PageGuide";
import { nearbyLines } from "./hotlineRegions";

const profile = {
  ...emptyProfile("me", "USER"),
  address: { line1: "", line2: "", city: "Calgary", province: "AB", postalCode: "", country: "Canada" },
};
const chat = (id: string, extra = {}) => ({ id, name: `friend_${id}`, lastMessage: "secret words", updatedAt: 1, type: "DIRECT", closedAt: 0, ...extra });

describe("Home content", () => {
  beforeEach(() => {
    installDomMocks();
    mocks.fail = false;
    mocks.stop.mockClear();
    mocks.chats = [chat("1"), chat("closed", { closedAt: 9 })];
    mocks.fields = { primary_documents: { value: writeSafetyChecklist([
      { id: "a", text: "Hidden passport place", checked: true }, { id: "b", text: "Other", checked: false },
    ]) } };
  });
  afterEach(cleanup);

  it("counts plan steps, notes and files, and opens a chat without showing any private words", async () => {
    const setPage = vi.fn();
    const setRequestedConversation = vi.fn();
    const entry = { id: "n", timestamp: 1, updatedAt: 1, kind: "Note" as const, title: "Private title", body: "Private body", pinned: false, edits: [] };
    // Notes are optional in the Home shortcuts.
    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("v1:4:me"));
    const key = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
    localStorage.setItem(key, "95");
    const { container, unmount } = renderWithSession(<Home />, {
      profile, setPage, setRequestedConversation,
      history: { ...emptyHistory(), private_entries: [entry, { ...entry, id: "i", kind: "Incident" }, { ...entry, id: "gone", deletedAt: 5 }] },
    });
    expect(await screen.findByText("1 of 2 steps ready")).toBeTruthy();
    expect(await screen.findByText("2 files")).toBeTruthy();
    expect(await screen.findByText("1 note, 1 incident")).toBeTruthy();
    expect(screen.queryByText("friend_closed")).toBeNull();
    for (const secret of ["secret words", "Hidden passport place", "Private title", "Private body"])
      expect(container.textContent).not.toContain(secret);
    fireEvent.click(screen.getByRole("button", { name: /friend_1/ }));
    expect(setRequestedConversation).toHaveBeenCalledWith({ id: "1", uid: "me" });
    expect(setPage).toHaveBeenCalledWith("Messages");
    localStorage.removeItem(key);
    unmount();
    await waitFor(() => expect(mocks.stop).toHaveBeenCalledTimes(2));
  });

  it("shows the plan's progress at 0 percent, and greets with the first name only", async () => {
    mocks.fields = {};
    renderWithSession(<Home />, { profile: { ...profile, fullName: "Alex Rivera" } });
    expect(await screen.findByText("Start your plan")).toBeTruthy();
    expect(screen.getByText("0%")).toBeTruthy();
    expect(screen.getByRole("progressbar", { name: "Plan progress" }).getAttribute("aria-valuenow")).toBe("0");
    expect(screen.getByText(/^Good (morning|afternoon|evening), Alex$/)).toBeTruthy();
  });

  it("still works when nothing can load, with 911 and 211 ready to call", async () => {
    mocks.fail = true;
    renderWithSession(<Home />, { profile: emptyProfile("me", "USER") });
    expect(screen.getByRole("link", { name: /Call 911/ }).getAttribute("href")).toBe("tel:911");
    expect(screen.getByRole("link", { name: /211 Canada/ }).getAttribute("href")).toBe("tel:211");
    expect(screen.getByText("Your next steps and backup plan.")).toBeTruthy();
    expect(await screen.findByRole("button", { name: "Add someone" })).toBeTruthy();
  });

  it("lists phone lines from the person's own province with their city first", () => {
    const lines = nearbyLines(resources, profile, 40);
    expect(lines.length).toBeGreaterThan(1);
    expect(lines.every((line) => line.region === "AB" && line.group === "Hotlines")).toBe(true);
    const inCity = lines.map((line) => line.city === "Calgary");
    expect(inCity.lastIndexOf(true)).toBeLessThan(inCity.indexOf(false));
    expect(nearbyLines(resources, emptyProfile("me", "USER"), 3)).toEqual([]);
  });

  it("shows safe contacts who shared a plan, and gives other pages a guide", async () => {
    renderWithSession(<Home />, { profile: emptyProfile("s", "SAFE_CONTACT") });
    expect(await screen.findByText("Maya")).toBeTruthy();
    cleanup();
    const setPage = vi.fn();
    renderWithSession(<PageGuide page="Contacts" />, { profile, setPage });
    fireEvent.click(screen.getByRole("button", { name: "Add them to your plan" }));
    expect(setPage).toHaveBeenCalledWith("SafetyPlan");
    cleanup();
    expect(renderWithSession(<PageGuide page="Location" />, { profile }).container.textContent).toBe("");
  });
});
