// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import GroveAccount from "./GroveAccount";

const { readCover, writeCover } = vi.hoisted(() => ({ readCover: vi.fn(), writeCover: vi.fn() }));
vi.mock("../services/CoverStateStore", () => ({ readCover, writeCover }));

describe("Grove account", () => {
  beforeEach(() => {
    readCover.mockImplementation(async (_id: string, fallback: unknown) => fallback);
    writeCover.mockResolvedValue(undefined);
    vi.stubGlobal("matchMedia", vi.fn(() => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() })));
  });
  afterEach(() => { cleanup(); vi.useRealTimers(); vi.unstubAllGlobals(); vi.clearAllMocks(); });

  it("keeps only the normalized email and clears the password while saving", async () => {
    vi.useFakeTimers();
    render(<GroveAccount onLastTile={vi.fn()} onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "  MAYA@example.com " } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "private phrase" } });
    fireEvent.click(screen.getByLabelText("Email").closest("form")!.querySelector('button[type="submit"]')!);

    expect((screen.getByLabelText("Password") as HTMLInputElement).value).toBe("");
    expect((screen.getByRole("button", { name: /One moment/ }) as HTMLButtonElement).disabled).toBe(true);
    expect(writeCover).not.toHaveBeenCalled();
    await act(async () => { await vi.advanceTimersByTimeAsync(700); });
    expect(writeCover).toHaveBeenCalledWith("account", { email: "maya@example.com", open: true });
    expect(document.body.textContent).not.toContain("private phrase");
    expect(screen.getByText("maya@example.com")).toBeTruthy();
  });

  it("refuses malformed email and short passwords without saving either value", async () => {
    render(<GroveAccount onLastTile={vi.fn()} onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "not-an-email" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "short" } });
    fireEvent.click(screen.getByLabelText("Email").closest("form")!.querySelector('button[type="submit"]')!);
    expect(screen.getByRole("alert").textContent).toBe("Enter your email address.");
    expect((screen.getByLabelText("Password") as HTMLInputElement).value).toBe("");
    expect(writeCover).not.toHaveBeenCalled();
  });

  it("refuses a short password when the email is valid", () => {
    render(<GroveAccount onLastTile={vi.fn()} onBack={vi.fn()} />);
    fireEvent.change(screen.getByLabelText("Email"), { target: { value: "maya@example.com" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "short" } });
    fireEvent.click(screen.getByLabelText("Email").closest("form")!.querySelector('button[type="submit"]')!);
    expect(screen.getByRole("alert").textContent).toBe("Use a password with at least 8 characters.");
    expect((screen.getByLabelText("Password") as HTMLInputElement).value).toBe("");
    expect(writeCover).not.toHaveBeenCalled();
  });

  it("restores the saved account and keeps it locally signed out", async () => {
    readCover.mockImplementation(async (id: string, fallback: unknown) =>
      id === "account" ? { email: "maya@example.com", open: true } : fallback);
    render(<GroveAccount onLastTile={vi.fn()} onBack={vi.fn()} />);
    expect(await screen.findByRole("heading", { name: "Your progress is saved" })).toBeTruthy();
    expect(screen.getByText("maya@example.com")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(screen.getByRole("heading", { name: "Welcome back" })).toBeTruthy();
    expect(writeCover).toHaveBeenCalledWith("account", { email: "maya@example.com", open: false });
  });

  it("lets the last tile go back to the games", () => {
    const onBack = vi.fn();
    render(<GroveAccount onLastTile={vi.fn()} onBack={onBack} />);
    fireEvent.click(screen.getByRole("button", { name: "Back to the games" }));
    expect(onBack).toHaveBeenCalledTimes(1);
  });
});
