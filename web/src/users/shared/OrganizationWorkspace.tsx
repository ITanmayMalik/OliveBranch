// Staff and admins: draws the shared navigation, page header, and shortcut cards.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { ChevronRight, Leaf, LogOut, Menu, X, type LucideIcon } from "lucide-react";
import { ThemePullChain } from "../../components/AppearanceSettings";
import { useSession } from "../../session/SessionProvider";

export type WorkspaceTone = "olive" | "info" | "plum" | "gold" | "danger";

export interface WorkspacePage<View extends string> {
  id: View;
  label: string;
  title?: string;
  description: string;
  icon: LucideIcon;
  tone?: WorkspaceTone;
}

export function OrganizationWorkspace<View extends string>({ role, pages, view, onNavigate, alerts, children }: {
  role: "Staff" | "Administrator";
  pages: readonly WorkspacePage<View>[];
  view: View;
  onNavigate: (view: View) => void;
  /** Marks one page in the navigation while something there needs a response. */
  alerts?: { view: View; count: number };
  children: ReactNode;
}) {
  const session = useSession();
  const heading = useRef<HTMLHeadingElement>(null);
  const menuToggle = useRef<HTMLButtonElement>(null);
  const previousView = useRef(view);
  const [menuOpen, setMenuOpen] = useState(false);
  const page = pages.find(({ id }) => id === view);

  useEffect(() => {
    if (previousView.current === view) return;
    window.scrollTo({ top: 0, behavior: "instant" });
    heading.current?.focus({ preventScroll: true });
    previousView.current = view;
  }, [view]);

  const openPage = (next: View) => {
    if (menuOpen) {
      setMenuOpen(false);
      // The page heading takes focus only when the page changes.
      if (next === view) menuToggle.current?.focus();
    }
    onNavigate(next);
  };

  return (
    <div className="safe-shell private-shell organization-workspace">
      <aside className="organization-rail" data-menu-open={menuOpen}
        onKeyDown={(event) => {
          if (event.key !== "Escape" || !menuOpen) return;
          setMenuOpen(false);
          menuToggle.current?.focus();
        }}>
        <div className="organization-brand">
          <span className="safe-brand-mark"><Leaf size={21} aria-hidden="true" /></span>
          <div><strong>Olive Branch</strong><small>{role} workspace</small></div>
        </div>
        <button ref={menuToggle} type="button" className="organization-menu-toggle"
          aria-expanded={menuOpen} aria-controls="organization-pages"
          onClick={() => setMenuOpen((open) => !open)}>
          {menuOpen ? <X size={20} aria-hidden="true" /> : <Menu size={20} aria-hidden="true" />} Menu
        </button>
        <nav id="organization-pages" className="safe-nav-group" aria-label={role + " workspace"}>
          {pages.map(({ id, label, icon: Icon }) => (
            <button key={id} type="button" aria-current={view === id ? "page" : undefined}
              onClick={() => openPage(id)}>
              <Icon size={18} aria-hidden="true" /> {label}
              {alerts?.view === id && alerts.count > 0 && (
                <span className="organization-nav-alert">
                  {alerts.count}<span className="sr-only"> active</span>
                </span>
              )}
            </button>
          ))}
        </nav>
        <div className="organization-session">
          <span>@{session.profile?.username}</span>
          <button type="button" onClick={() => void session.perform(session.signOut)}>
            <LogOut size={17} aria-hidden="true" /> Sign out
          </button>
        </div>
      </aside>
      <div className="safe-main organization-main">
        <header className="organization-header" data-settings-header="true">
          <div>
            <h1 tabIndex={-1} ref={heading}>{page?.title ?? page?.label}</h1>
            <p>{page?.description}</p>
          </div>
          <ThemePullChain />
        </header>
        <main id="main" tabIndex={-1}>
          {session.message && <p role="alert" className="form-error">{session.message}</p>}
          {children}
        </main>
      </div>
    </div>
  );
}

export function WorkspaceShortcuts<View extends string>({ pages, onNavigate }: {
  pages: readonly WorkspacePage<View>[];
  onNavigate: (view: View) => void;
}) {
  return (
    <div className="safe-shortcuts">
      {pages.map(({ id, label, description, icon: Icon, tone }) => (
        <button className="safe-task" type="button" key={id} onClick={() => onNavigate(id)}>
          <span className="safe-task-icon" data-tone={tone}><Icon size={22} aria-hidden="true" /></span>
          <span className="safe-task-copy"><strong>{label}</strong><span>{description}</span></span>
          <ChevronRight className="safe-task-arrow" size={18} aria-hidden="true" />
        </button>
      ))}
    </div>
  );
}
