// @vitest-environment happy-dom
import { useState } from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installDomMocks } from "../test-utils/domTestHarness";
import { DateField, DateRangeField, TimeField, type DateRange } from "./DateField";

const button = (name: string | RegExp) => screen.getByRole("button", { name });
const day = (name: string) => screen.getByRole("gridcell", { name, hidden: true });
const key = (name: string, options = {}) => fireEvent.keyDown(document.activeElement!, { key: name, ...options });
const focused = () => document.activeElement?.getAttribute("aria-label");

function Day({ saved, start = "", ...limits }: { saved: (value: string) => void; start?: string; min?: string; max?: string }) {
  const [value, setValue] = useState(start);
  return <DateField label="Date of incident" value={value} onChange={(next) => { saved(next); setValue(next); }} {...limits} />;
}

function Range({ saved, start = { from: "", to: "" }, max }: { saved: (value: DateRange) => void; start?: DateRange; max?: string }) {
  const [value, setValue] = useState(start);
  return <DateRangeField value={value} max={max} onChange={(next) => { saved(next); setValue(next); }} />;
}

function Time({ saved, start = "" }: { saved: (value: string) => void; start?: string }) {
  const [value, setValue] = useState(start);
  return <TimeField label="Time" value={value} onChange={(next) => { saved(next); setValue(next); }} />;
}

describe("DateField", () => {
  const saved = vi.fn();
  beforeEach(() => {
    installDomMocks();
    saved.mockClear();
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 11, 27, 20, 30));
  });
  afterEach(() => { cleanup(); vi.useRealTimers(); });

  it("saves the chosen day only on Done", () => {
    render(<Day saved={saved} />);
    const field = screen.getByLabelText("Date of incident");
    expect(field.textContent).toBe("Choose date");
    fireEvent.click(field);
    expect(day("Sunday, December 27, 2026").getAttribute("aria-current")).toBe("date");
    fireEvent.click(day("Thursday, December 3, 2026"));
    expect(day("Thursday, December 3, 2026").getAttribute("aria-selected")).toBe("true");
    fireEvent.click(button("Close dialog"));
    expect(saved).not.toHaveBeenCalled();
    fireEvent.click(field);
    fireEvent.click(button("Yesterday"));
    fireEvent.click(button("Done"));
    expect(saved.mock.calls).toEqual([["2026-12-26"]]);
    expect(field.textContent).toBe("Sat, Dec 26, 2026");
    fireEvent.click(field);
    fireEvent.click(button("Clear"));
    expect(saved).toHaveBeenLastCalledWith("");
  });

  it("moves by day, week, month and year with the keys", () => {
    render(<Day saved={saved} start="2026-01-31" />);
    fireEvent.click(screen.getByLabelText("Date of incident"));
    expect(focused()).toBe("Saturday, January 31, 2026");
    for (const [name, expected, options] of [
      ["PageDown", "Saturday, February 28, 2026"],
      ["ArrowRight", "Sunday, March 1, 2026"],
      ["End", "Saturday, March 7, 2026"],
      ["Home", "Sunday, March 1, 2026"],
      ["ArrowDown", "Sunday, March 8, 2026"],
      ["ArrowUp", "Sunday, March 1, 2026"],
      ["ArrowLeft", "Saturday, February 28, 2026"],
      ["PageUp", "Wednesday, January 28, 2026"],
      ["PageUp", "Tuesday, January 28, 2025", { shiftKey: true }],
    ] as const) {
      key(name, options);
      expect(focused(), name).toBe(expected);
    }
    key("Enter");
    fireEvent.click(button("Done"));
    expect(saved).toHaveBeenCalledWith("2025-01-28");
  });

  it("does not leave its limits", () => {
    render(<Day saved={saved} min="2026-12-10" max="2026-12-27" />);
    fireEvent.click(screen.getByLabelText("Date of incident"));
    key("ArrowRight");
    expect(focused()).toBe("Sunday, December 27, 2026");
    key("PageUp");
    expect(focused()).toBe("Thursday, December 10, 2026");
    expect(day("Monday, December 28, 2026").getAttribute("aria-disabled")).toBe("true");
    fireEvent.click(day("Monday, December 28, 2026"));
    fireEvent.click(button("Done"));
    expect(saved).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("opens months and years from the title", () => {
    render(<Day saved={saved} />);
    fireEvent.click(screen.getByLabelText("Date of incident"));
    fireEvent.click(button("December 2026, choose month and year"));
    fireEvent.click(button("2026, choose year"));
    fireEvent.click(button("Previous years"));
    fireEvent.click(button("2014"));
    fireEvent.click(button("February 2014"));
    expect(focused()).toBe("Thursday, February 27, 2014");
  });

  it("treats a value that is not a day as empty", () => {
    render(<Day saved={saved} start="2026-02-31" />);
    expect(screen.getByLabelText("Date of incident").textContent).toBe("Choose date");
  });
});

describe("DateRangeField", () => {
  const saved = vi.fn();
  beforeEach(() => {
    installDomMocks();
    saved.mockClear();
    vi.useFakeTimers({ toFake: ["Date"] });
    vi.setSystemTime(new Date(2026, 11, 27, 20, 30));
  });
  afterEach(() => { cleanup(); vi.useRealTimers(); });

  it("chooses first and last day with a preview between them", () => {
    render(<Range saved={saved} max="2026-12-27" />);
    fireEvent.click(screen.getByLabelText("From date"));
    fireEvent.click(day("Thursday, December 3, 2026"));
    fireEvent.pointerEnter(day("Saturday, December 5, 2026"), { pointerType: "mouse" });
    expect(day("Friday, December 4, 2026").dataset.band).toBe("middle");
    expect(day("Friday, December 4, 2026").getAttribute("aria-selected")).toBe("false");
    fireEvent.click(day("Wednesday, December 9, 2026"));
    expect(day("Friday, December 4, 2026").getAttribute("aria-selected")).toBe("true");
    fireEvent.click(button("Done"));
    expect(saved.mock.calls).toEqual([[{ from: "2026-12-03", to: "2026-12-09" }]]);
    expect(screen.getByLabelText("To date").textContent).toBe("Dec 9, 2026");
  });

  it("starts again when the last day is before the first", () => {
    render(<Range saved={saved} start={{ from: "2026-12-10", to: "2026-12-12" }} />);
    fireEvent.click(screen.getByLabelText("To date"));
    fireEvent.click(day("Wednesday, December 2, 2026"));
    fireEvent.click(day("Friday, December 4, 2026"));
    fireEvent.click(button("Done"));
    expect(saved).toHaveBeenCalledWith({ from: "2026-12-02", to: "2026-12-04" });
  });

  it("keeps an open end", () => {
    render(<Range saved={saved} />);
    fireEvent.click(screen.getByLabelText("To date"));
    fireEvent.click(day("Wednesday, December 2, 2026"));
    fireEvent.click(button("Done"));
    expect(saved).toHaveBeenCalledWith({ from: "", to: "2026-12-02" });
  });

  it.each([
    ["Today", "2026-12-27", "2026-12-27"],
    ["Last 7 days", "2026-12-21", "2026-12-27"],
    ["Last 30 days", "2026-11-28", "2026-12-27"],
    ["This month", "2026-12-01", "2026-12-27"],
    ["All time", "", ""],
  ])("offers %s", (name, from, to) => {
    render(<Range saved={saved} start={{ from: "2026-05-01", to: "" }} max="2026-12-27" />);
    fireEvent.click(screen.getByLabelText("From date"));
    fireEvent.click(button(name));
    fireEvent.click(button("Done"));
    expect(saved).toHaveBeenCalledWith({ from, to });
  });
});

describe("TimeField", () => {
  const saved = vi.fn();
  beforeEach(() => { installDomMocks(); saved.mockClear(); });
  afterEach(cleanup);

  it("takes typed hours, minutes and half of the day", () => {
    render(<Time saved={saved} />);
    fireEvent.click(screen.getByLabelText("Time"));
    const type = (wheel: string, text: string) => {
      screen.getByRole("listbox", { name: wheel }).focus();
      for (const letter of text) key(letter);
    };
    type("Hour", "12");
    type("Minute", "05");
    type("AM or PM", "a");
    key("Enter");
    expect(saved).toHaveBeenCalledWith("00:05");
    expect(screen.getByLabelText("Time").textContent).toMatch(/12:05\sa\.?m/i);
  });

  it("keeps a saved time until Done and can be cleared", () => {
    render(<Time saved={saved} start="18:30" />);
    fireEvent.click(screen.getByLabelText("Time"));
    screen.getByRole("listbox", { name: "Hour" }).focus();
    key("ArrowDown");
    fireEvent.click(button("Close dialog"));
    expect(saved).not.toHaveBeenCalled();
    fireEvent.click(screen.getByLabelText("Time"));
    fireEvent.click(button("Clear"));
    expect(saved.mock.calls).toEqual([[""]]);
  });
});
