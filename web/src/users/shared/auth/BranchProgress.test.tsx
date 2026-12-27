// @vitest-environment happy-dom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { BranchProgress } from "./BranchProgress";

afterEach(cleanup);

describe("account setup progress", () => {
  it("announces the current step and required answers without exposing answers", () => {
    render(<BranchProgress step={0} steps={4} filled={0} needed={7} />);
    const progress = screen.getByRole("progressbar", { name: "Account setup" });
    expect(progress.getAttribute("aria-valuemin")).toBe("0");
    expect(progress.getAttribute("aria-valuemax")).toBe("7");
    expect(progress.getAttribute("aria-valuenow")).toBe("0");
    expect(progress.getAttribute("aria-valuetext")).toBe("Step 1 of 4, 0 of 7 required");
    expect(screen.getByText("Step 1 of 4")).toBeTruthy();
    expect(screen.getByText("0 of 7 required")).toBeTruthy();
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("updates when answers are added, removed, and the person returns to an earlier step", () => {
    const view = render(<BranchProgress step={1} steps={3} filled={2} needed={5} />);
    const progress = screen.getByRole("progressbar");
    view.rerender(<BranchProgress step={2} steps={3} filled={5} needed={5} ready />);
    expect(progress.getAttribute("aria-valuenow")).toBe("5");
    expect(progress.getAttribute("aria-valuetext")).toBe("Step 3 of 3, 5 of 5 required");
    expect(screen.getByText("Step 3 of 3")).toBeTruthy();
    view.rerender(<BranchProgress step={0} steps={3} filled={1} needed={5} pageComplete={[false, true, true]} />);
    expect(progress.getAttribute("aria-valuenow")).toBe("1");
    expect(progress.getAttribute("aria-valuetext")).toBe("Step 1 of 3, 1 of 5 required");
    expect(screen.queryByText("Step 3 of 3")).toBeNull();
  });

  it("can show a single optional step without claiming required answers", () => {
    render(<BranchProgress step={0} steps={1} filled={0} needed={0} ready />);
    expect(screen.getByRole("progressbar").getAttribute("aria-valuetext")).toBe("Step 1 of 1, 0 of 0 required");
    expect(screen.getByRole("progressbar").getAttribute("aria-valuemax")).toBe("0");
    const drawing = screen.getByRole("progressbar").querySelector("svg")!;
    const invalidPaths = Array.from(drawing.querySelectorAll("path"))
      .map((path) => path.getAttribute("d"))
      .filter((path) => /NaN|Infinity/.test(path ?? ""));
    expect(invalidPaths).toEqual([]);
  });
});
