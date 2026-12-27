// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Button, Empty, Field, Form, Modal, StepProgress } from "./FormElements";
import { SessionContext, type SessionValue } from "../session/SessionContext";

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe("shared form controls", () => {
  it("keeps passwords concealed until requested and preserves the value when hidden again", () => {
    render(<Field label="Account password" type="password" defaultValue="private test phrase" />);
    const input = screen.getByLabelText("Account password") as HTMLInputElement;
    expect(input.type).toBe("password");
    expect(screen.queryByText("private test phrase")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Show account password" }));
    expect(input.type).toBe("text");
    expect(input.value).toBe("private test phrase");
    fireEvent.click(screen.getByRole("button", { name: "Hide account password" }));
    expect(input.type).toBe("password");
    expect(input.value).toBe("private test phrase");
  });

  it("associates a field with its error and restores its hint when corrected", () => {
    const view = render(<Field label="Name" hint="Choose a display name" error="Enter a name" />);
    const input = screen.getByRole("textbox", { name: "Name" });
    expect(input.getAttribute("aria-invalid")).toBe("true");
    expect(document.getElementById(input.getAttribute("aria-describedby")!)?.textContent).toBe("Enter a name");
    expect(screen.queryByText("Choose a display name")).toBeNull();
    view.rerender(<Field label="Name" hint="Choose a display name" />);
    expect(input.getAttribute("aria-invalid")).toBe("false");
    expect(document.getElementById(input.getAttribute("aria-describedby")!)?.textContent).toBe("Choose a display name");
  });

  it("submits named values once, including hidden data, and omits disabled fields", () => {
    const onSubmit = vi.fn();
    render(<Form onSubmit={onSubmit}>
      <Field label="Title" name="title" defaultValue="Private draft" />
      <input type="hidden" name="documentId" value="note-7" />
      <Field label="Locked" name="locked" defaultValue="Do not send" disabled />
      <input type="checkbox" name="share" value="yes" defaultChecked />
      <Button type="submit">Save</Button>
    </Form>);
    const form = screen.getByRole("button", { name: "Save" }).closest("form")!;
    expect(fireEvent.submit(form)).toBe(false);
    expect(onSubmit).toHaveBeenCalledTimes(1);
    const [data, submittedForm] = onSubmit.mock.calls[0];
    expect(Object.fromEntries((data as FormData).entries())).toEqual({ title: "Private draft", documentId: "note-7", share: "yes" });
    expect(submittedForm).toBe(form);
  });

  it("does not submit through an ordinary button and refuses clicks while disabled", () => {
    const onSubmit = vi.fn();
    const onClick = vi.fn();
    const view = render(<Form onSubmit={onSubmit}><Button onClick={onClick}>Continue</Button></Form>);
    fireEvent.click(screen.getByRole("button", { name: "Continue" }));
    expect(onClick).toHaveBeenCalledTimes(1);
    expect(onSubmit).not.toHaveBeenCalled();
    view.rerender(<Form onSubmit={onSubmit}><Button disabled onClick={onClick}>Continue</Button></Form>);
    expect((screen.getByRole("button") as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole("button"));
    expect(onClick).toHaveBeenCalledTimes(1);
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it("shows empty-state guidance and lets the person take the offered action", () => {
    const create = vi.fn();
    render(<Empty title="No documents" action={<Button onClick={create}>Create document</Button>}>Your saved documents appear here.</Empty>);
    expect(screen.getByRole("heading", { name: "No documents" })).toBeTruthy();
    expect(screen.getByText("Your saved documents appear here.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Create document" }));
    expect(create).toHaveBeenCalledTimes(1);
  });

  it("names the current setup step and updates it when moving forward", () => {
    const view = render(<StepProgress step={0} steps={["Account", "Safety", "Finish"]} />);
    expect(screen.getByRole("list", { name: "Step 1 of 3: Account" })).toBeTruthy();
    expect(screen.getByText("Account").closest("li")?.getAttribute("aria-current")).toBe("step");
    view.rerender(<StepProgress step={1} steps={["Account", "Safety", "Finish"]} />);
    expect(screen.getByRole("list", { name: "Step 2 of 3: Safety" })).toBeTruthy();
    expect(screen.getByText("Account").closest("li")?.hasAttribute("aria-current")).toBe(false);
    expect(screen.getByText("Safety").closest("li")?.getAttribute("aria-current")).toBe("step");
  });
});

describe("shared dialogs", () => {
  it("opens a named dialog, handles Escape, and restores focus on removal", () => {
    const close = vi.fn();
    const launcher = document.createElement("button");
    document.body.append(launcher);
    launcher.focus();
    const view = render(<Modal title="Private document" onClose={close}><p>Draft content</p></Modal>);
    const dialog = screen.getByRole("dialog", { name: "Private document" });
    expect((dialog as HTMLDialogElement).open).toBe(true);
    expect(fireEvent(dialog, new Event("cancel", { bubbles: false, cancelable: true }))).toBe(false);
    expect(close).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    expect(close).toHaveBeenCalledTimes(2);
    view.unmount();
    expect(document.activeElement).toBe(launcher);
    launcher.remove();
  });

  it("does not dismiss a walkthrough dialog when its content is clicked", () => {
    const close = vi.fn();
    render(<Modal nonModal title="Walkthrough" onClose={close}><button>Keep reading</button></Modal>);
    const dialog = screen.getByRole("dialog", { name: "Walkthrough" });
    expect(dialog.getAttribute("aria-modal")).toBe("false");
    fireEvent.click(screen.getByRole("button", { name: "Keep reading" }));
    expect(close).not.toHaveBeenCalled();
    fireEvent.click(dialog.parentElement!);
    expect(close).toHaveBeenCalledTimes(1);
  });

  it.each(["USER", "SAFE_CONTACT"])("keeps Quick Exit available for a safe %s session", (role) => {
    const quickExit = vi.fn();
    const session = { phase: "safe", profile: { role }, quickExit } as unknown as SessionValue;
    render(<SessionContext.Provider value={session}><Modal nonModal title="Notes"><p>Private content</p></Modal></SessionContext.Provider>);
    fireEvent.click(screen.getByRole("button", { name: "Quick Exit" }));
    expect(quickExit).toHaveBeenCalledTimes(1);
  });

  it.each([
    { phase: "public", role: "USER" },
    { phase: "pin", role: "USER" },
    { phase: "portal", role: "ADMIN" },
    { phase: "safe", role: "ADMIN" },
  ])("does not offer a safe-session action in $phase for $role", ({ phase, role }) => {
    const session = { phase, profile: { role }, quickExit: vi.fn() } as unknown as SessionValue;
    render(<SessionContext.Provider value={session}><Modal nonModal title="Account"><p>Account details</p></Modal></SessionContext.Provider>);
    expect(screen.queryByRole("button", { name: "Quick Exit" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Close dialog" })).toBeNull();
  });
});
