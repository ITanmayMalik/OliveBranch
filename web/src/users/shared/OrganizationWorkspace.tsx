// Staff and admins: draws the shared navigation, page header, and shortcut cards.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { ChevronRight, Menu, X, type LucideIcon } from "lucide-react";
import { ThemePullChain } from "../../components/AppearanceSettings";
import { useSession } from "../../session/SessionProvider";
import { ProfileAvatar } from "./auth/ProfilePhoto";
import type { Tint } from "./safe_app/ShapeMark";
import { BrandMark, MenuAccount, MenuGlide, MenuTip, MenuToggle, TopicMark, useMenuFold } from "./WorkspaceMenu";

export type WorkspaceTone = "olive" | "info" | "plum" | "gold" | "danger";

export interface WorkspacePage<View extends string> {
  id: View;
  label: string;
  title?: string;
  description: string;
  icon: LucideIcon;
  tone?: WorkspaceTone;
}

// One colour per topic, the same as in the Safe Space.
const topicTint: Record<string, Tint> = {
  home: "mint", plans: "mint", messages: "sky", map: "teal", settings: "mint", accounts: "lilac", staff: "sky",
};
const toneTint: Record<WorkspaceTone, Tint> = { olive: "mint", info: "sky", plum: "lilac", gold: "sun", danger: "rose" };

function PageMark<View extends string>({ page: { id, tone = "olive", icon } }: { page: WorkspacePage<View> }) {
  return <TopicMark tint={topicTint[id] ?? toneTint[tone]} danger={tone === "danger"} icon={icon} />;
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
  const fold = useMenuFold();
  const username = session.profile?.username ? `@${session.profile.username}` : "";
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
    <div className="safe-shell private-shell organization-workspace" data-menu={fold.folded ? "slim" : undefined}>
      <aside className="organization-rail" data-menu-open={menuOpen}
        onBlur={(event) => {
          // Moving on to the page puts the phone's menu sheet away.
          if (menuOpen && event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setMenuOpen(false);
        }}
        onKeyDown={(event) => {
          if (event.key !== "Escape" || !menuOpen) return;
          setMenuOpen(false);
          menuToggle.current?.focus();
        }}>
        <div className="organization-brand">
          <BrandMark />
          <div><strong>Olive Branch</strong><small>{role} workspace</small></div>
        </div>
        <button ref={menuToggle} type="button" className="organization-menu-toggle"
          aria-expanded={menuOpen} aria-controls="organization-pages"
          onClick={() => setMenuOpen((open) => !open)}>
          {menuOpen ? <X size={20} aria-hidden="true" /> : <Menu size={20} aria-hidden="true" />} Menu
        </button>
        <MenuToggle fold={fold} controls="organization-pages" />
        <div className="workspace-scrim" aria-hidden="true" onClick={() => setMenuOpen(false)} />
        <div className="workspace-menu">
          <nav id="organization-pages" className="safe-nav-group" aria-label={role + " workspace"}>
            <MenuGlide active={view} />
            {pages.map((item) => (
              <button key={item.id} type="button" data-tip={item.label} aria-current={view === item.id ? "page" : undefined}
                onClick={() => openPage(item.id)}>
                <PageMark page={item} />
                <span>{item.label}</span>
                {alerts?.view === item.id && alerts.count > 0 && (
                  <span className="organization-nav-alert">
                    {alerts.count}<span className="sr-only"> active</span>
                  </span>
                )}
              </button>
            ))}
          </nav>
          <MenuAccount className="organization-session" folded={fold.folded}
            avatar={<ProfileAvatar name={session.profile?.fullName || session.profile?.username || role} />}
            name={session.profile?.fullName || username || role}
            detail={session.profile?.fullName ? username : undefined}
            onSignOut={() => void session.perform(session.signOut)} />
        </div>
        <MenuTip folded={fold.folded} />
      </aside>
      <div className="safe-main organization-main">
        <header className="organization-header" data-settings-header="true">
          <div>
            <h1 tabIndex={-1} ref={heading}>{page?.title ?? page?.label}</h1>
            <p>{page?.description}</p>
          </div>
          <ThemePullChain />
        </header>
        <main id="main" key={view} tabIndex={-1}>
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
      {pages.map((page) => (
        <button className="safe-task" type="button" key={page.id} onClick={() => onNavigate(page.id)}>
          <PageMark page={page} />
          <span className="safe-task-copy"><strong>{page.label}</strong><span>{page.description}</span></span>
          <ChevronRight className="safe-task-arrow" size={18} aria-hidden="true" />
        </button>
      ))}
    </div>
  );
}
