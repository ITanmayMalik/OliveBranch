// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SessionContext } from "../../../session/SessionContext";
import { emptyProfile } from "../../../domain/DomainModels";
import { createMockSession, installDomMocks, renderWithSession } from "../../../test-utils/domTestHarness";

const mocks = vi.hoisted(() => ({
  identity: { uid: "uid-1", username: "user_one", role: "USER" as const } as {
    uid: string;
    username: string;
    role: "USER" | "SAFE_CONTACT" | "STAFF" | "ADMIN";
  },
  pinLockRemainingMs: vi.fn(async () => 0),
  cloudMode: true,
  triggerHash: vi.fn(async (phrase: string) => `hash:${phrase}`),
  claimFriendInvite: vi.fn(async (_code: string) => ({ username: "friend_one" })),
}));

vi.mock("../../../services/AccountService", () => ({
  pinLockRemainingMs: mocks.pinLockRemainingMs,
  get cloudMode() {
    return mocks.cloudMode;
  },
  accounts: {
    get identity() {
      return mocks.identity;
    },
  },
  triggerHash: (...args: [string]) => mocks.triggerHash(...args),
}));

vi.mock("../../../services/FriendInviteService", () => ({
  claimFriendInvite: (...args: [string]) => mocks.claimFriendInvite(...args),
  createFriendInvite: vi.fn(),
  subscribeFriendInvite: vi.fn(),
}));

vi.mock("../../../session/SessionProvider", async () => {
  const { useSession } = await import("../../../session/SessionContext");
  return { useSession };
});

import { AuthPage, Setup } from "./AccountEntryPage";
import { easyPin, PinLock, PinPad, PinPlaces } from "./PinSetup";
import BrowserPinGate from "./BrowserPinGate";
import { PasswordRecoveryCard } from "../PasswordRecoveryCard";

const createEnrollment = (pinLength?: number) => ({ ...createMockSession().enrollment!, pinLength });

describe("PIN lock, places and pad", () => {
  afterEach(cleanup);

  it("draws a lock that screen readers skip", () => {
    const { container } = render(<PinLock />);
    expect(container.querySelector("svg.pin-lock")?.getAttribute("aria-hidden")).toBe("true");
  });

  it("fills one place for each digit and writes a digit only when shown", () => {
    const view = render(<PinPlaces typed="48" count={4} />);
    const places = () => [...view.container.querySelectorAll<HTMLElement>(".pin-dot")];
    expect(places().map((place) => place.classList.contains("filled"))).toEqual([true, true, false, false]);
    expect(places().map((place) => place.dataset.next)).toEqual(["false", "false", "true", "false"]);
    expect(view.container.textContent).toBe("");
    expect(view.container.innerHTML).not.toMatch(/48/);
    view.rerender(<PinPlaces typed="48" count={4} shown />);
    expect(places().map((place) => place.textContent)).toEqual(["4", "8", "", ""]);
    view.rerender(<PinPlaces typed="48" count={4} active={false} />);
    expect(places().some((place) => place.dataset.next === "true")).toBe(false);
    view.rerender(<PinPlaces typed="4826" count={4} />);
    expect(places().every((place) => place.classList.contains("filled"))).toBe(true);
  });

  it("sends pad presses, keeps the cursor and disables what cannot be used", () => {
    const onDigit = vi.fn();
    const onDelete = vi.fn();
    const pad = (props: { disabled?: boolean; full?: boolean; empty?: boolean }) => (
      <PinPad disabled={false} empty={false} onDigit={onDigit} onDelete={onDelete} {...props} />
    );
    const view = render(pad({}));
    const group = within(screen.getByRole("group", { name: "PIN keypad" }));
    const digits = () => [..."1234567890"].map((name) => group.getByRole<HTMLButtonElement>("button", { name }));
    const remove = () => group.getByRole<HTMLButtonElement>("button", { name: "Delete digit" });
    digits().forEach((button) => fireEvent.click(button));
    expect(onDigit.mock.calls.flat().join("")).toBe("1234567890");
    fireEvent.click(remove());
    expect(onDelete).toHaveBeenCalledTimes(1);
    // A prevented mouse press leaves the focus in the PIN field.
    expect(fireEvent.mouseDown(digits()[0])).toBe(false);
    view.rerender(pad({ full: true }));
    expect(digits().every((button) => button.disabled)).toBe(true);
    expect(remove().disabled).toBe(false);
    view.rerender(pad({ empty: true }));
    expect(digits().some((button) => button.disabled)).toBe(false);
    expect(remove().disabled).toBe(true);
    view.rerender(pad({ disabled: true }));
    expect([...digits(), remove()].every((button) => button.disabled)).toBe(true);
  });
});

describe("Auth, Setup, BrowserPinGate, and PasswordRecoveryCard", () => {
  beforeEach(() => {
    installDomMocks();
    vi.clearAllMocks();
    mocks.identity = { uid: "uid-1", username: "user_one", role: "USER" };
    mocks.cloudMode = true;
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    mocks.pinLockRemainingMs.mockResolvedValue(0);
  });

  it("drives AuthPage across sign-in, create, validation errors, and organization modes", async () => {
    const authenticate = vi
      .fn()
      .mockRejectedValueOnce(new Error("Wrong username"))
      .mockRejectedValueOnce(new Error("Wrong password"))
      .mockResolvedValue(undefined);
    const go = vi.fn();
    const clearMessage = vi.fn();

    // Sign-in route + error branches + utility links + local preview banner.
    renderWithSession(<AuthPage />, {
      path: "/account/sign-in",
      cloudMode: false,
      authenticate,
      go,
      clearMessage,
      message: "Invalid login",
    });

    fireEvent.click(screen.getByRole("button", { name: /Back to Little Grove/i }));
    expect(screen.getByRole("heading", { name: "Welcome" })).toBeTruthy();
    expect(screen.queryByLabelText("Username")).toBeNull();
    fireEvent.click(screen.getByText("Sign in to an existing account"));
    expect(screen.getByText("Step 1 of 2")).toBeTruthy();
    fireEvent.click(screen.getByText("Forgot your PIN?"));
    fireEvent.click(screen.getByRole("button", { name: /Create a new account/i }));
    expect(go).toHaveBeenCalledWith("/");
    expect(go).toHaveBeenCalledWith("/account/link");
    expect(go).toHaveBeenCalledWith("/account/create");
    expect(clearMessage).toHaveBeenCalled();

    expect(screen.getByRole("group", { name: "Account type" })).toBeTruthy();
    expect(screen.getByRole<HTMLInputElement>("radio", { name: "User" }).checked).toBe(true);
    fireEvent.click(screen.getByRole("radio", { name: "Safe Contact" }));
    expect(screen.getByText("A trusted person helping someone").getAttribute("aria-hidden")).toBe("false");
    fireEvent.click(screen.getByText("Sign in to an existing account"));
    expect(screen.getByText("Safe Contact sign in")).toBeTruthy();
    expect(screen.queryByRole("radio")).toBeNull();
    fireEvent.click(screen.getByText("Back"));
    expect(screen.getByRole<HTMLInputElement>("radio", { name: "Safe Contact" }).checked).toBe(true);
    fireEvent.click(screen.getByText("Sign in to an existing account"));
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "user_one" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "Pass123!" } });
    fireEvent.submit(screen.getByRole("button", { name: /Sign in/i }).closest("form")!);
    await waitFor(() => expect(authenticate).toHaveBeenCalledTimes(1));

    fireEvent.submit(screen.getByRole("button", { name: /Sign in/i }).closest("form")!);
    await waitFor(() => expect(authenticate).toHaveBeenCalledTimes(2));

    // Create route: validation branches + valid submit.
    cleanup();
    renderWithSession(<AuthPage />, {
      path: "/account/create",
      authenticate,
      go,
      clearMessage,
    });
    expect(screen.getByText("Create your User account")).toBeTruthy();
    expect(screen.getByText("Step 1 of 7")).toBeTruthy();

    const form = () => screen.getByRole("button", { name: /Create account/i }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "bad" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "Pass123!" } });
    fireEvent.change(screen.getByLabelText("Confirm password"), { target: { value: "Pass123!" } });
    await expect(form()).toBeTruthy();
    fireEvent.submit(form());

    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "valid_user_1" } });
    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "weak" } });
    fireEvent.change(screen.getByLabelText("Confirm password"), { target: { value: "weak" } });
    fireEvent.submit(form());

    fireEvent.change(screen.getByLabelText("Password"), { target: { value: "Valid123!" } });
    fireEvent.change(screen.getByLabelText("Confirm password"), { target: { value: "Other123!" } });
    fireEvent.submit(form());

    fireEvent.change(screen.getByLabelText("Confirm password"), { target: { value: "Valid123!" } });
    fireEvent.submit(form());
    await waitFor(() => expect(authenticate).toHaveBeenCalledWith("valid_user_1", "Valid123!", "USER", true));
    cleanup();

    renderWithSession(<AuthPage />, { path: "/account/link", go });
    expect(screen.getByText("User sign in")).toBeTruthy();
    expect(screen.getByLabelText("Username")).toBeTruthy();
    fireEvent.click(screen.getByText("Back"));
    expect(go).toHaveBeenLastCalledWith("/account/sign-in");
    cleanup();

    // Organization mode.
    renderWithSession(<AuthPage organizationOnly />, { path: "/account/sign-in", authenticate });
    expect(screen.getByRole<HTMLInputElement>("radio", { name: "Staff" }).checked).toBe(true);
    fireEvent.click(screen.getByRole("radio", { name: "Admin" }));
    expect(screen.getByRole<HTMLInputElement>("radio", { name: "Admin" }).checked).toBe(true);
    expect(screen.getByText("Organization administrator").getAttribute("aria-hidden")).toBe("false");
    expect(screen.getByLabelText("Username or email")).toBeTruthy();
  });

  it("carries the selected account type into registration without another picker", () => {
    const { rerender, session } = renderWithSession(<AuthPage />, { path: "/account/sign-in" });
    fireEvent.click(screen.getByRole("radio", { name: "Safe Contact" }));
    fireEvent.click(screen.getByRole("button", { name: "Create a new account" }));
    expect(session.go).toHaveBeenCalledWith("/account/create");
    rerender(
      <SessionContext.Provider value={{ ...session, path: "/account/create" }}>
        <AuthPage />
      </SessionContext.Provider>,
    );
    expect(screen.getByRole("heading", { name: "Create your Safe Contact account" })).toBeTruthy();
    expect(screen.getByText("Step 1 of 4")).toBeTruthy();
    expect(screen.queryByRole("radio")).toBeNull();
  });

  it("drives Setup across step 1 validations, affected people, email consent, and PIN setup", async () => {
    const completeSetup = vi.fn().mockRejectedValueOnce(new Error("PIN error")).mockResolvedValue(undefined);
    const signOut = vi.fn(async () => {});
    const baseProfile = {
      ...emptyProfile("user_one", "USER"),
      affectedNames: "Pat (10)\nSam",
      email: "bad-email",
      address: { ...emptyProfile("user_one", "USER").address, city: "" },
    };

    renderWithSession(<Setup />, { onboardingProfile: baseProfile, completeSetup, signOut });

    fireEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(signOut).toHaveBeenCalled();

    // Add/edit/remove affected person fields.
    fireEvent.click(screen.getByRole("button", { name: "Add another person" }));
    fireEvent.change(screen.getByLabelText("Person 3 name"), { target: { value: "Lee" } });
    fireEvent.change(screen.getByLabelText("Person 3 age (optional)"), { target: { value: "7" } });
    fireEvent.click(screen.getByRole("button", { name: "Remove person 2" }));

    // Step 1 email + consent + required fields validations.
    const step1Form = () => screen.getByRole("button", { name: "Next" }).closest("form")!;
    fireEvent.submit(step1Form()); // invalid email

    fireEvent.change(screen.getByLabelText("Email (optional)"), { target: { value: "user@example.com" } });
    fireEvent.submit(step1Form()); // missing consent checkbox

    fireEvent.click(screen.getByRole("checkbox"));
    fireEvent.submit(step1Form()); // missing name/dob

    fireEvent.change(screen.getByLabelText("Full name"), { target: { value: "Alex Rivera" } });
    fireEvent.change(screen.getByLabelText(/Abuser's name/i), { target: { value: "None" } });
    fireEvent.change(screen.getByLabelText(/Brief description/i), { target: { value: "Notes" } });

    // Pick date via BirthdayField dialog.
    fireEvent.click(screen.getByRole("button", { name: /Choose date of birth/i }));
    fireEvent.click(screen.getByRole("option", { name: "2000" }));
    fireEvent.click(screen.getByRole("option", { name: "January" }));
    fireEvent.click(screen.getByRole("option", { name: "10" }));
    fireEvent.click(screen.getByRole("button", { name: "Done" }));

    fireEvent.submit(step1Form());
    await waitFor(() => expect(screen.getByText("Location")).toBeTruthy());
    fireEvent.click(screen.getByText("Back"));
    expect(screen.getByText("Personal details")).toBeTruthy();
    const advance = async (title: string) => {
      fireEvent.submit(step1Form());
      await waitFor(() => expect(screen.getByRole("heading", { name: title })).toBeTruthy());
    };
    await advance("Location");
    fireEvent.change(screen.getByLabelText("City"), { target: { value: "Edmonton" } });
    await advance("Safe entry");
    fireEvent.change(screen.getByLabelText("Trigger word or phrase"), { target: { value: "ab" } });
    fireEvent.submit(step1Form());
    expect(screen.getByText("Safe entry")).toBeTruthy();
    fireEvent.change(screen.getByLabelText("Trigger word or phrase"), { target: { value: "mysecret" } });
    await advance("Invite code");
    await advance("Safety plan questionnaire");
    expect(screen.getAllByText("Choose any that apply.")).toHaveLength(3);
    expect(document.querySelector(".safety-questions details")).toBeNull();
    fireEvent.click(screen.getByLabelText("Children"));
    await advance("Protect your safe area");
    expect(screen.getByText("Step 7 of 7")).toBeTruthy();
    expect(screen.getByLabelText("Browser PIN")).toBeTruthy();
    const step2Form = () => screen.getByRole("button", { name: "Finish" }).closest("form")!;
    fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "1234" } });
    fireEvent.change(screen.getByLabelText("Confirm PIN"), { target: { value: "9999" } });
    fireEvent.submit(step2Form());
    expect(completeSetup).not.toHaveBeenCalled();
    fireEvent.change(screen.getByLabelText("Confirm PIN"), { target: { value: "1234" } });
    fireEvent.submit(step2Form()); // first call rejects
    await waitFor(() => expect(completeSetup).toHaveBeenCalledTimes(1));

    fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "1234" } });
    fireEvent.change(screen.getByLabelText("Confirm PIN"), { target: { value: "1234" } });
    fireEvent.submit(step2Form());
    await waitFor(() => expect(completeSetup).toHaveBeenCalledTimes(2));

    expect(completeSetup).toHaveBeenLastCalledWith(expect.objectContaining({
      affectedNames: "Pat (10)\nLee (7)", triggerHash: "hash:mysecret",
      safetyIntake: expect.objectContaining({ dependants: ["CHILDREN"] }),
    }), "1234");

    // Safe contacts finish at the invite step.
    cleanup();
    mocks.identity = { uid: "uid-2", username: "safe_one", role: "SAFE_CONTACT" };
    renderWithSession(<Setup />, {
      onboardingProfile: { ...emptyProfile("safe_one", "SAFE_CONTACT"), fullName: "Safe One", dob: "1995-05-05", address: { ...emptyProfile("safe_one", "SAFE_CONTACT").address, city: "Calgary" } },
      completeSetup,
    });
    expect(screen.getByText("Step 2 of 4")).toBeTruthy();
    await advance("Location");
    await advance("Invite code");
    fireEvent.submit(step2Form());
    await waitFor(() => expect(completeSetup).toHaveBeenCalledTimes(3));
  });

  it("creates a PIN with the pad, warns about an easy one and repeats it", async () => {
    const completeSetup = vi.fn(async () => {});
    const profile = emptyProfile("back_again", "USER");
    mocks.identity = { uid: "uid-9", username: "back_again", role: "USER" };
    renderWithSession(<Setup />, {
      onboardingProfile: { ...profile, fullName: "Back Again", dob: "1990-01-01", triggerHash: "hash", address: { ...profile.address, city: "Calgary" } },
      completeSetup,
    });
    const press = (digits: string) => { for (const name of digits) fireEvent.click(screen.getByRole("button", { name })); };
    const field = (name: string) => screen.getByLabelText<HTMLInputElement>(name);
    expect(screen.getByText("Step 2 of 2")).toBeTruthy();
    expect(document.activeElement).toBe(field("Browser PIN"));
    expect(field("Confirm PIN").disabled).toBe(true);
    press("123");
    fireEvent.click(screen.getByRole("button", { name: "Continue" }));
    await waitFor(() => expect(screen.getByRole("heading", { name: "Create a PIN" })).toBeTruthy());
    press("4");
    expect(screen.getByText("Easy to guess")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Delete digit" }));
    press("85");
    expect(screen.queryByText("Easy to guess")).toBeNull();
    expect(document.querySelectorAll('.pin-places[data-active="true"] .pin-dot')).toHaveLength(5);
    expect(document.body.textContent).not.toContain("12385");
    fireEvent.click(screen.getByRole("button", { name: "Continue" }));
    expect(screen.getByRole("heading", { name: "Repeat your PIN" })).toBeTruthy();
    expect(document.activeElement).toBe(field("Confirm PIN"));
    press("12386");
    expect(screen.getByRole("alert").textContent).toContain("PINs do not match");
    expect(field("Confirm PIN").value).toBe("");
    expect(field("Browser PIN").value).toBe("12385");
    fireEvent.click(screen.getByRole("button", { name: "Start over" }));
    expect(field("Browser PIN").value).toBe("");
    expect(document.activeElement).toBe(field("Browser PIN"));
    press("48261");
    // Tab from a finished PIN also moves on.
    act(() => field("Confirm PIN").focus());
    press("48261");
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.getByText("PINs match")).toBeTruthy();
    expect(screen.getByText("4 of 4 required")).toBeTruthy();
    expect(completeSetup).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Finish" }));
    await waitFor(() => expect(completeSetup).toHaveBeenCalledWith(expect.anything(), "48261"));
  });

  it("only calls simple patterns easy", () => {
    for (const pin of ["1234", "0000", "9876", "7890", "1212", "123123", "345678"]) expect(easyPin(pin)).toBe(true);
    for (const pin of ["123", "4826", "1357", "120394", "1223"]) expect(easyPin(pin)).toBe(false);
  });

  it("restores a PIN delay, counts down quietly and enables entry at expiry", async () => {
    vi.useFakeTimers();
    mocks.pinLockRemainingMs.mockResolvedValue(61000);
    await act(async () => { renderWithSession(<BrowserPinGate />); });
    expect(mocks.pinLockRemainingMs).toHaveBeenCalledWith("uid-1");
    expect(screen.getByText("Too many tries. Try again in 1:01")).toBeTruthy();
    const announcement = screen.getByRole("status").textContent;
    const field = screen.getByLabelText<HTMLInputElement>("Browser PIN");
    expect(field.disabled).toBe(true);
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Unlock" }).disabled).toBe(true);
    for (const name of ["Quick Exit", "Forgot your PIN?"]) {
      expect(screen.getByRole<HTMLButtonElement>("button", { name }).disabled).toBe(false);
    }
    for (let i = 0; i < 2; i++) await act(async () => vi.advanceTimersByTimeAsync(1000));
    expect(screen.getByText("Too many tries. Try again in 0:59")).toBeTruthy();
    expect(screen.getByRole("status").textContent).toBe(announcement);
    await act(async () => vi.advanceTimersByTimeAsync(59000));
    expect(field.disabled).toBe(false);
    fireEvent.change(field, { target: { value: "123456" } });
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Unlock" }).disabled).toBe(false);
  });

  it("blocks another submission when an unlock attempt starts a delay", async () => {
    const unlock = vi.fn(async () => {
      mocks.pinLockRemainingMs.mockResolvedValue(30000);
      throw new Error("Too many tries");
    });
    renderWithSession(<BrowserPinGate />, { unlock });
    const field = screen.getByLabelText<HTMLInputElement>("Browser PIN");
    fireEvent.change(field, { target: { value: "123456" } });
    const form = screen.getByRole("button", { name: "Unlock" }).closest("form")!;
    fireEvent.submit(form);
    await waitFor(() => expect(field.disabled).toBe(true));
    expect(screen.getByText("Too many tries. Try again in 0:30")).toBeTruthy();
    fireEvent.submit(form);
    expect(unlock).toHaveBeenCalledTimes(1);
  });

  it("unlocks on the last typed digit only when the length is known", async () => {
    const press = (digits: string) => { for (const name of digits) fireEvent.click(screen.getByRole("button", { name })); };
    const unlock = vi.fn(async () => {});
    const known = createEnrollment(4);
    const view = renderWithSession(<BrowserPinGate />, { unlock, enrollment: known });
    press("482");
    expect(unlock).not.toHaveBeenCalled();
    press("6");
    await waitFor(() => expect(unlock).toHaveBeenCalledWith("4826"));
    fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "4826" } });
    expect(unlock).toHaveBeenCalledTimes(1);
    view.unmount();

    unlock.mockClear();
    renderWithSession(<BrowserPinGate />, { unlock, enrollment: createEnrollment(undefined) });
    expect(screen.getByText("4–6 digits").className).toBe("");
    press("482615");
    expect(unlock).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Unlock" }));
    await waitFor(() => expect(unlock).toHaveBeenCalledWith("482615"));
  });

  it("drives BrowserPinGate and PasswordRecoveryCard", async () => {
    const unlock = vi.fn().mockRejectedValueOnce(new Error("Bad PIN")).mockResolvedValue(undefined);
    const quickExit = vi.fn();
    const go = vi.fn();
    const clearMessage = vi.fn();

    renderWithSession(<BrowserPinGate />, {
      message: "Try again",
      unlock,
      quickExit,
      go,
      clearMessage,
    });

    fireEvent.click(screen.getByRole("button", { name: /Quick Exit/i }));
    expect(quickExit).toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "1" }));
    fireEvent.click(screen.getByRole("button", { name: "2" }));
    fireEvent.click(screen.getByRole("button", { name: "Delete digit" }));
    fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "123456" } });
    fireEvent.submit(screen.getByRole("button", { name: /Unlock/i }).closest("form")!);
    await waitFor(() => expect(unlock).toHaveBeenCalledWith("123456"));

    fireEvent.change(screen.getByLabelText("Browser PIN"), { target: { value: "654321" } });
    fireEvent.submit(screen.getByRole("button", { name: /Unlock/i }).closest("form")!);
    await waitFor(() => expect(unlock).toHaveBeenCalledTimes(2));

    fireEvent.click(screen.getByRole("button", { name: /Forgot your PIN/i }));
    expect(go).toHaveBeenCalledWith("/account/link");

    // PasswordRecoveryCard states.
    cleanup();
    const onNotice = vi.fn();
    const recoverEncryptedAccess = vi.fn(async () => {});
    const enablePasswordRecovery = vi.fn(async () => {});

    const c0 = renderWithSession(<PasswordRecoveryCard onNotice={onNotice} />, { cloudMode: false });
    expect(c0.container.textContent).toBe("");
    c0.unmount();

    const c1 = renderWithSession(<PasswordRecoveryCard onNotice={onNotice} />, { passwordRecoveryEnrolled: null });
    expect(screen.getByText(/Checking recovery status/i)).toBeTruthy();
    c1.unmount();

    const c2 = renderWithSession(<PasswordRecoveryCard onNotice={onNotice} />, {
      passwordRecoveryEnrolled: true,
      hasEncryptedAccess: false,
      recoverEncryptedAccess,
    });
    fireEvent.change(screen.getByLabelText("Account password"), { target: { value: "Pass123!" } });
    fireEvent.submit(screen.getByRole("button", { name: /Unlock encrypted access/i }).closest("form")!);
    await waitFor(() => expect(recoverEncryptedAccess).toHaveBeenCalledWith("Pass123!", false));
    expect(onNotice).toHaveBeenCalled();
    c2.unmount();

    const c3 = renderWithSession(<PasswordRecoveryCard onNotice={onNotice} />, {
      passwordRecoveryEnrolled: false,
      passwordRecoveryKeysetExists: true,
    });
    expect(screen.getByText(/already exists on another device/i)).toBeTruthy();
    c3.unmount();

    renderWithSession(<PasswordRecoveryCard onNotice={onNotice} />, {
      passwordRecoveryEnrolled: false,
      passwordRecoveryKeysetExists: false,
      enablePasswordRecovery,
    });
    fireEvent.change(screen.getByLabelText("Account password"), { target: { value: "Pass123!" } });
    fireEvent.submit(screen.getByRole("button", { name: /Enable password recovery/i }).closest("form")!);
    await waitFor(() => expect(enablePasswordRecovery).toHaveBeenCalledWith("Pass123!"));
  });
});
