// @vitest-environment happy-dom
import { useState } from "react";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { emptyIntake, SafetyQuestions } from "./SafetyQuestions";

afterEach(() => { cleanup(); localStorage.clear(); sessionStorage.clear(); });

describe("optional safety questions", () => {
  it("starts with no sensitive selections and lets people decline the single-choice questions", () => {
    render(<SafetyQuestions value={emptyIntake()} onChange={vi.fn()} />);
    expect(screen.getByText("Optional and private. Change it anytime.")).toBeTruthy();
    expect(screen.getAllByRole("checkbox").every((input) => !(input as HTMLInputElement).checked)).toBe(true);
    expect(screen.getAllByRole("radio", { name: "Prefer not to say" }).every((input) => (input as HTMLInputElement).checked)).toBe(true);
    expect(screen.getAllByRole("group")).toHaveLength(6);
  });

  it("adds and removes multiple answers while keeping unrelated private answers intact", () => {
    const original = { ...emptyIntake(), completed: true, dependants: ["PETS"] };
    const onChange = vi.fn();
    function Questions() {
      const [value, setValue] = useState(original);
      return <SafetyQuestions value={value} onChange={(next) => { onChange(next); setValue(next); }} />;
    }
    render(<Questions />);
    fireEvent.click(screen.getByRole("checkbox", { name: "Physical abuse" }));
    fireEvent.click(screen.getByRole("checkbox", { name: "Financial or economic abuse" }));
    expect(onChange).toHaveBeenLastCalledWith({ ...original, abuseTypes: ["FINANCIAL", "PHYSICAL"] });
    fireEvent.click(screen.getByRole("checkbox", { name: "Physical abuse" }));
    expect(onChange).toHaveBeenLastCalledWith({ ...original, abuseTypes: ["FINANCIAL"] });
    expect((screen.getByRole("checkbox", { name: "Pets or assistance animals" }) as HTMLInputElement).checked).toBe(true);
    expect(original.abuseTypes).toEqual([]);
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it("replaces a single answer and allows returning to prefer not to say", () => {
    const onChange = vi.fn();
    function Questions() {
      const [value, setValue] = useState(emptyIntake());
      return <SafetyQuestions value={value} onChange={(next) => { onChange(next); setValue(next); }} />;
    }
    render(<Questions />);
    const money = within(screen.getByRole("group", { name: "Access to money" }));
    fireEvent.click(money.getByRole("radio", { name: "Accounts are shared or monitored" }));
    expect(onChange).toHaveBeenLastCalledWith({ ...emptyIntake(), financialSituation: "SHARED_OR_MONITORED" });
    expect((money.getByRole("radio", { name: "Prefer not to say" }) as HTMLInputElement).checked).toBe(false);
    fireEvent.click(money.getByRole("radio", { name: "Prefer not to say" }));
    expect(onChange).toHaveBeenLastCalledWith(emptyIntake());
    expect((money.getByRole("radio", { name: "Accounts are shared or monitored" }) as HTMLInputElement).checked).toBe(false);
  });

  it("creates independent empty answers for separate accounts", () => {
    const first = emptyIntake();
    first.abuseTypes.push("PHYSICAL");
    first.dependants.push("CHILDREN");
    expect(emptyIntake()).toEqual({
      completed: false, abuseTypes: [], immigrationStatus: "PREFER_NOT_TO_SAY", dependants: [],
      financialSituation: "PREFER_NOT_TO_SAY", transportSituation: "PREFER_NOT_TO_SAY", circumstances: [],
    });
  });
});
