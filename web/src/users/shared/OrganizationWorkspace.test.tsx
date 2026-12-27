// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Home, Shield } from "lucide-react";
import { OrganizationWorkspace, type WorkspacePage } from "./OrganizationWorkspace";

const { useSession } = vi.hoisted(() => ({ useSession: vi.fn() }));
vi.mock("../../session/SessionProvider", () => ({ useSession }));
vi.mock("../../components/AppearanceSettings", () => ({ ThemePullChain: () => <button type="button">Appearance</button> }));

type View = "overview" | "people";
const pages: WorkspacePage<View>[] = [
  { id: "overview", label: "Overview", description: "Workspace overview", icon: Home },
  { id: "people", label: "People", title: "Team directory", description: "Manage team access", icon: Shield },
];

describe("organization workspace", () => {
  afterEach(() => { cleanup(); vi.clearAllMocks(); localStorage.clear(); });

  it("shows the role, active page and alert count, and routes the selected page", () => {
    useSession.mockReturnValue({ profile: { fullName: "Maya Lee", username: "maya" }, message: "", perform: vi.fn(), signOut: vi.fn() });
    const onNavigate = vi.fn();
    const view = render(<OrganizationWorkspace role="Administrator" pages={pages} view="overview" onNavigate={onNavigate} alerts={{ view: "people", count: 3 }}>
      <p>Overview content</p>
    </OrganizationWorkspace>);

    expect(screen.getByText("Administrator workspace")).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Overview" })).toBeTruthy();
    expect(screen.getByRole("button", { name: /People/ }).textContent).toContain("3");
    expect(screen.getByRole("button", { name: /Overview/ }).getAttribute("aria-current")).toBe("page");
    fireEvent.click(screen.getByRole("button", { name: /People/ }));
    expect(onNavigate).toHaveBeenCalledWith("people");
    expect(screen.getByText("Overview content")).toBeTruthy();
    view.rerender(<OrganizationWorkspace role="Administrator" pages={pages} view="people" onNavigate={onNavigate} alerts={{ view: "people", count: 3 }}>
      <p>Directory content</p>
    </OrganizationWorkspace>);
    expect(screen.getByRole("heading", { name: "Team directory" })).toBeTruthy();
    expect(document.activeElement).toBe(screen.getByRole("heading", { name: "Team directory" }));
    expect(screen.getByText("Directory content")).toBeTruthy();
  });

  it("runs sign out through the session action", () => {
    const signOut = vi.fn();
    const perform = vi.fn();
    useSession.mockReturnValue({ profile: { fullName: "Maya Lee", username: "maya" }, message: "", perform, signOut });
    render(<OrganizationWorkspace role="Staff" pages={pages} view="overview" onNavigate={vi.fn()}>
      <p>Overview content</p>
    </OrganizationWorkspace>);
    fireEvent.click(screen.getByRole("button", { name: "Sign out" }));
    expect(perform).toHaveBeenCalledWith(signOut);
    expect(signOut).not.toHaveBeenCalled();
  });

  it("shows session errors where the workspace user can act on them", () => {
    useSession.mockReturnValue({ profile: { fullName: "Maya Lee", username: "maya" }, message: "Access was refused.", perform: vi.fn(), signOut: vi.fn() });
    render(<OrganizationWorkspace role="Staff" pages={pages} view="people" onNavigate={vi.fn()}>
      <p>Directory</p>
    </OrganizationWorkspace>);
    expect(screen.getByRole("alert").textContent).toBe("Access was refused.");
    expect(screen.getByRole("heading", { name: "Team directory" })).toBeTruthy();
  });
});
