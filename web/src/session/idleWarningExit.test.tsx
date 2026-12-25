// @vitest-environment happy-dom
// Private pages: proves the idle warning's Quick Exit really leaves, using the real lock code.
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useRef, useState } from "react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

vi.mock("../services/LocalDataStore", () => ({ database: new Promise(() => {}) }));
vi.mock("../services/AccountService", () => ({ accounts: { lock: vi.fn() } }));

import { installDomMocks } from "../test-utils/domTestHarness";
import { Modal } from "../components/SharedComponents";
import { SessionContext, type SessionValue } from "./SessionContext";
import { useSessionSecurity } from "./useSessionSecurity";

const quickExit = vi.fn();

function PrivatePage() {
  const [idleSeconds, setIdleSeconds] = useState<number | null>(null);
  const ignore = vi.fn();
  const security = useSessionSecurity({
    enrollment: null, entryOwner: useRef(null), epoch: useRef(0), mode: "app" as never,
    pendingEntry: useRef(null), phase: "safe", role: "USER", quickExit, setIdleSeconds,
    setBusy: ignore, setEnrollmentAttempt: ignore, setHistory: ignore, setMessage: ignore,
    setOnboardingProfile: ignore, setPath: ignore, setPersonalLink: ignore, setPhase: ignore, setProfile: ignore,
  });
  const session = { phase: "safe", profile: { role: "USER" }, quickExit } as unknown as SessionValue;
  return (
    <SessionContext.Provider value={session}>
      <button type="button">Page button</button>
      {idleSeconds !== null && (
        <Modal title="About to lock" onClose={security.noteInteraction}><div data-idle-modal="true">Soon</div></Modal>
      )}
    </SessionContext.Provider>
  );
}

beforeEach(() => { installDomMocks(); vi.useFakeTimers(); quickExit.mockClear(); });
afterEach(() => { cleanup(); vi.useRealTimers(); });

function openWarning() {
  render(<PrivatePage />);
  act(() => { vi.advanceTimersByTime(50_000); });
  return screen.getByRole("button", { name: "Quick Exit", hidden: true });
}

it("leaves when the warning's Quick Exit is pressed with a pointer", () => {
  const exit = openWarning();
  fireEvent.pointerDown(exit);
  expect(exit.isConnected).toBe(true);
  fireEvent.click(exit);
  expect(quickExit).toHaveBeenCalledTimes(1);
});

it.each(["Enter", " "])("leaves when the warning's Quick Exit is pressed with key %j", (key) => {
  const exit = openWarning();
  fireEvent.keyDown(exit, { key });
  expect(exit.isConnected).toBe(true);
  fireEvent.click(exit);
  expect(quickExit).toHaveBeenCalledTimes(1);
});

it("still dismisses the warning when the page itself is used", () => {
  openWarning();
  fireEvent.pointerDown(screen.getByRole("button", { name: "Page button", hidden: true }));
  expect(screen.queryByText("About to lock")).toBeNull();
  expect(quickExit).not.toHaveBeenCalled();
});
