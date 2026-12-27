// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MenuAccount, MenuGlide, MenuTip, MenuToggle, useMenuFold } from "./WorkspaceMenu";

const signOut = vi.fn();
const setWidth = (wide: boolean) =>
  vi.stubGlobal("matchMedia", vi.fn(() => ({ matches: wide, addEventListener: vi.fn(), removeEventListener: vi.fn() })));

function Menu({ keepOpen = false }: { keepOpen?: boolean }) {
  const fold = useMenuFold(keepOpen);
  return (
    <aside data-testid="menu" data-folded={fold.folded}>
      <MenuToggle fold={fold} controls="pages" />
      <nav id="pages"><button type="button" data-tip="Notes">Notes</button></nav>
      <MenuAccount className="account" folded={fold.folded} avatar={<span>M</span>} name="Maya Lee" detail="@maya" onSignOut={signOut} />
      <MenuTip folded={fold.folded} />
    </aside>
  );
}
const toggle = () => screen.getByRole("button", { name: "Side menu" });
const folded = () => screen.getByTestId("menu").dataset.folded;

describe("folding side menu", () => {
  beforeEach(() => { localStorage.clear(); signOut.mockClear(); setWidth(true); });
  afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

  it("folds, opens and remembers the choice without naming anything private", () => {
    const view = render(<Menu />);
    expect(toggle().getAttribute("aria-expanded")).toBe("true");
    expect(toggle().getAttribute("aria-controls")).toBe("pages");
    expect(localStorage.length).toBe(0);
    fireEvent.click(toggle());
    expect(toggle().getAttribute("aria-expanded")).toBe("false");
    expect({ ...localStorage }).toEqual({ "olive-layout": "slim" });
    view.unmount();
    render(<Menu />);
    expect(folded()).toBe("true");
    expect(screen.getByRole("button", { name: "Notes" })).toBeTruthy();
    fireEvent.click(toggle());
    expect(folded()).toBe("false");
    expect(localStorage.length).toBe(0);
  });

  it("never lets the icons slide sideways, and still scrolls up and down", () => {
    render(<nav aria-label="Pages"><MenuGlide active="Notes" /><button type="button" aria-current="page">Notes</button></nav>);
    const nav = screen.getByRole("navigation");
    nav.scrollLeft = 189;
    nav.scrollTop = 40;
    fireEvent.scroll(nav);
    expect(nav.scrollLeft).toBe(0);
    expect(nav.scrollTop).toBe(40);
  });

  it("stays as it was on phones and tablets", () => {
    localStorage.setItem("olive-layout", "slim");
    setWidth(false);
    render(<Menu />);
    expect(folded()).toBe("false");
    expect(screen.queryByRole("button", { name: "Side menu" })).toBeNull();
  });

  it("opens for a walkthrough step, folds again after it, and still obeys the toggle", () => {
    localStorage.setItem("olive-layout", "slim");
    const view = render(<Menu keepOpen />);
    expect(folded()).toBe("false");
    view.rerender(<Menu />);
    expect(folded()).toBe("true");
    view.rerender(<Menu keepOpen />);
    expect(folded()).toBe("false");
    fireEvent.click(toggle());
    expect(folded()).toBe("true");
  });

  it("tells the page to measure again once the menu has settled", () => {
    vi.useFakeTimers();
    const onResize = vi.fn();
    window.addEventListener("resize", onResize);
    render(<Menu />);
    fireEvent.click(toggle());
    expect(onResize).not.toHaveBeenCalled();
    act(() => { vi.advanceTimersByTime(400); });
    expect(onResize).toHaveBeenCalledTimes(1);
    window.removeEventListener("resize", onResize);
    vi.useRealTimers();
  });

  it("shows a badge's name on hover while folded only", () => {
    render(<Menu />);
    const tip = () => document.querySelector<HTMLElement>(".menu-tip")!;
    fireEvent.pointerOver(screen.getByRole("button", { name: "Notes" }));
    expect(tip().hidden).toBe(true);
    fireEvent.click(toggle());
    fireEvent.pointerOver(screen.getByRole("button", { name: "Notes" }));
    expect(tip().hidden).toBe(false);
    expect(tip().textContent).toBe("Notes");
    fireEvent.pointerDown(screen.getByRole("button", { name: "Notes" }));
    expect(tip().hidden).toBe(true);
  });

  it("offers Sign out in a card behind the picture when folded", () => {
    render(<Menu />);
    expect(screen.queryByRole("button", { name: "Account, Maya Lee" })).toBeNull();
    fireEvent.click(toggle());
    expect(screen.queryByRole("button", { name: "Sign out" })).toBeNull();
    const account = screen.getByRole("button", { name: "Account, Maya Lee" });
    fireEvent.click(account);
    expect(account.getAttribute("aria-expanded")).toBe("true");
    fireEvent.pointerDown(document.body);
    expect(screen.queryByRole("button", { name: "Sign out" })).toBeNull();
    fireEvent.click(account);
    fireEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(signOut).toHaveBeenCalledTimes(1);
    fireEvent.keyDown(document, { key: "Escape" });
    expect(screen.queryByRole("group", { name: "Account" })).toBeNull();
    expect(document.activeElement).toBe(account);
  });
});
