// @vitest-environment happy-dom
// Safe-app users: the gold line card and the icon badges.
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { GoldCard } from "./GoldCard";
import { ShapeMark } from "./ShapeMark";

afterEach(cleanup);

it("draws nine leaves, a stem and two olives behind its content", () => {
  const { container } = render(<GoldCard as="section" aria-label="Plan">3 of 8</GoldCard>);
  expect(screen.getByRole("region", { name: "Plan" }).textContent).toBe("3 of 8");
  expect(container.querySelectorAll(".gold-card-leaf")).toHaveLength(9);
  expect(container.querySelectorAll("ellipse")).toHaveLength(2);
  expect(container.innerHTML).not.toContain("NaN");
  expect(container.querySelector(".gold-card-branch")?.getAttribute("aria-hidden")).toBe("true");
});

it("is one button when it has an action", () => {
  const open = vi.fn();
  render(<GoldCard onClick={open}>Open plan</GoldCard>);
  fireEvent.click(screen.getByRole("button", { name: "Open plan" }));
  expect(open).toHaveBeenCalledOnce();
});

it("gives each topic colour its own outline", () => {
  const { container } = render(<><ShapeMark tint="mint">a</ShapeMark><ShapeMark tint="rose">b</ShapeMark><ShapeMark tint="teal">c</ShapeMark></>);
  const outlines = [...container.querySelectorAll("path")].map((path) => path.getAttribute("d"));
  expect(new Set(outlines).size).toBe(3);
});
