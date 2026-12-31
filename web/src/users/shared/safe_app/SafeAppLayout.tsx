// All safe-app roles: routes signed-in users between safe-app pages.
import { EmergencyActionContext } from "../MapFrame";
import { lazy, Suspense, useEffect, useRef, useState, type ComponentType } from "react";
import {
  AlertTriangle,
  History as HistoryIcon,
  ArrowLeft,
  BookOpen,
  Menu,
  X,
  FileLock2,
  HeartHandshake,
  House,
  LogOut,
  MessageCircle,
  MapPinned,
  NotebookPen,
  Settings,
  ShieldCheck,
  UserRound,
  Users,
  PhoneCall,
} from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { extendIdleTimeoutOptions } from "../../../session/useSessionSecurity";
import { Button, Modal } from "../../../components/SharedComponents";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import { friendlyError, newEvent, type Page } from "../../../domain/DomainModels";
import { accounts } from "../../../services/AccountService";
import { ProfileAvatar } from "../auth/ProfilePhoto";
import { observeEmergencyRead, observePlan, type PlanAccessEntry } from "../../../services/SafetyPlanService";
import { register } from "../../../services/MessagingService";
import {
  attachEmergencyMaterial,
  claimEmergencyLog,
  discardEmergency,
  observeEmergency,
  retryEmergency,
  sendEmergency,
  type EmergencyMaterial,
  type SosStatus,
} from "../../../services/PendingEmergency";
import Activity from "./ActivityHistoryPage";
import Home from "./SafeAppDashboard";
import { PageGuide } from "./PageGuide";
import { topicTint } from "./QuickMenu";
import "./safe-feedback.css";
import { BrandMark, MenuAccount, MenuGlide, MenuTip, MenuToggle, TopicMark, useMenuFold } from "../WorkspaceMenu";
import Profile from "./AccountProfilePage";
import SettingsPage from "./AccountSettingsPage";
import Contacts from "../../user/contacts_and_notes/UserContactsPage";
import Notes from "../../user/contacts_and_notes/UserNotesPage";
import WalkthroughPage from "./WalkthroughPage";
import { WalkthroughActionContext, WalkthroughCoachmark } from "./WalkthroughCoachmark";
import {
  firstWalkthroughStepForTopic,
  walkthroughTourStepsForRole,
} from "./WalkthroughCatalog";
import {
  DocumentsPage,
  LocationPage,
  StaffHelpPage,
} from "./SupportAndLocationPages";

const Messages = lazy(() => import("./FriendsAndMessagesPage"));
const SafetyPlan = lazy(() => import("./SafetyPlanPage"));
const HotlinesPage = lazy(() => import("./HotlinesPage"));
type NavItem = { page: Page; label: string; icon: typeof House; userOnly?: boolean };
const navigation: { label: string; items: NavItem[] }[] = [
  { label: "Workspace", items: [
    { page: "Home", label: "Home", icon: House },
    { page: "SafetyPlan", label: "Safety plan", icon: ShieldCheck },
    { page: "Notes", label: "Notes & incidents", icon: NotebookPen },
    { page: "Documents", label: "Documents", icon: FileLock2 },
  ] },
  { label: "Connections", items: [
    { page: "Messages", label: "Friends & messages", icon: MessageCircle },
    { page: "Contacts", label: "Trusted contacts", icon: Users, userOnly: true },
    { page: "Location", label: "Location", icon: MapPinned },
    { page: "StaffHelp", label: "Staff help", icon: HeartHandshake, userOnly: true },
    { page: "Hotlines", label: "Hotlines", icon: PhoneCall, userOnly: true },
  ] },
  { label: "Account", items: [
    { page: "Profile", label: "My profile", icon: UserRound },
    { page: "Activity", label: "Account activity", icon: HistoryIcon },
    { page: "Walkthrough", label: "Walkthrough", icon: BookOpen },
    { page: "Settings", label: "Settings", icon: Settings },
  ] },
];
const contactNavigation = [
  { label: "Shared with you", items: [
    { page: "Home", label: "Home", icon: House },
    { page: "SafetyPlan", label: "Shared safety plans", icon: ShieldCheck },
    { page: "Messages", label: "Friends & messages", icon: MessageCircle },
    { page: "Documents", label: "Documents", icon: FileLock2 },
  ] },
  { label: "Personal tools", items: [
    { page: "Notes", label: "Notes & incidents", icon: NotebookPen },
    { page: "Location", label: "Location", icon: MapPinned },
  ] },
  navigation[2],
] satisfies typeof navigation;

const pages: Record<Page, ComponentType> = {
  Home, Notes, Contacts, Profile, Settings: SettingsPage, Activity,
  SafetyPlan, Documents: DocumentsPage, Location: LocationPage,
  Hotlines: HotlinesPage, StaffHelp: StaffHelpPage, Messages,
  Walkthrough: WalkthroughPage,
};

export default function SafeApp() {
  const s = useSession();
  const p = s.profile!;
  const identity = accounts.identity;
  const uid = identity?.uid;
  const heading = useRef<HTMLHeadingElement>(null);
  const previousPage = useRef(s.page);
  const [menuOpen, setMenuOpen] = useState(false);
  const [activeTourStepId, setActiveTourStepId] = useState<string | null>(null);
  const [completedAt, setCompletedAt] = useState(0);
  const [dismissedAt, setDismissedAt] = useState(0);
  const [emergencyRead, setEmergencyRead] = useState<PlanAccessEntry | null>(null);
  const [emergencyOpen, setEmergencyOpen] = useState(false);
  const [emergencyBusy, setEmergencyBusy] = useState(false);
  const [sos, setSos] = useState<SosStatus | null>(null);
  const [resultOpen, setResultOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const [hiddenSos, setHiddenSos] = useState("");
  const material = useRef<EmergencyMaterial>(null!);
  const currentAccount = useRef(uid || p.username);
  const openDocuments = useRef(false);
  const resultPanel = useRef<HTMLDivElement>(null);
  useEffect(() => {
    currentAccount.current = uid || p.username;
    return () => { currentAccount.current = ""; };
  }, [uid, p.username]);
  material.current = {
    identity: identity ?? { uid: p.username, username: p.username, role: p.role },
    profile: p,
    entries: s.history.private_entries,
    stillOpen: () => currentAccount.current === (uid || p.username),
  };
  const sosOwner = material.current.identity.uid;
  useEffect(() => {
    if (!s.cloudMode || p.role !== "USER") return;
    const stop = observeEmergency(sosOwner, setSos);
    const detach = attachEmergencyMaterial(sosOwner, () => material.current);
    return () => { stop(); detach(); };
  }, [sosOwner, p.role, s.cloudMode]);
  useEffect(() => {
    if (sos?.alert !== "sent" || !material.current.stillOpen() || !claimEmergencyLog(sos.id)) return;
    void Promise.resolve().then(() => s.record("triggers", newEvent("Sent emergency alert"))).catch(() => undefined);
  }, [sos?.id, sos?.alert]);
  const showResult = resultOpen && Boolean(notice || sos);
  useEffect(() => {
    if (showResult) resultPanel.current?.querySelector("button")?.focus();
    else if (openDocuments.current) {
      openDocuments.current = false;
      heading.current?.focus();
    }
  }, [showResult]);
  useEffect(() => {
    window.scrollTo({ top: 0, behavior: "instant" });
    if (previousPage.current !== s.page) heading.current?.focus({ preventScroll: true });
    previousPage.current = s.page;
  }, [s.page]);
  useEffect(() => {
    if (identity && s.cloudMode) void register(identity).catch(() => undefined);
  }, [uid, s.cloudMode]);
  useEffect(() => {
    if (!uid || p.role !== "USER" || !s.cloudMode) return;
    let active = true;
    let stop: (() => void) | undefined;
    void observePlan(uid, (plan) => {
      if (active) setCompletedAt(plan.consultationRequested ? 0 : plan.plansCompletedAt ?? 0);
    }, () => undefined).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    }).catch(() => undefined);
    return () => { active = false; stop?.(); };
  }, [uid, p.role, s.cloudMode]);
  // Shown until the person dismisses it, also after signing in again.
  const emergencyReadKey = `olive-notice-seen:${uid}`;
  useEffect(() => {
    setEmergencyRead(null);
    if (!uid || p.role !== "USER" || !s.cloudMode) return;
    let active = true;
    let stop: (() => void) | undefined;
    void observeEmergencyRead(uid, (entry) => {
      let seen = 0;
      try { seen = Number(window.localStorage.getItem(emergencyReadKey)) || 0; } catch { /* Show it again. */ }
      if (active && entry.at > seen) setEmergencyRead(entry);
    }).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    }).catch(() => undefined);
    return () => { active = false; stop?.(); };
  }, [uid, p.role, s.cloudMode]);
  const dismissEmergencyRead = () => {
    try { window.localStorage.setItem(emergencyReadKey, String(emergencyRead?.at ?? 0)); } catch { /* Shown next time. */ }
    setEmergencyRead(null);
  };
  const isSafeContact = p.role === "SAFE_CONTACT";
  const groups = isSafeContact ? contactNavigation : navigation;
  const CurrentPage = pages[s.page];
  const title = s.page === "Home"
    ? isSafeContact ? "Safe contact space" : "Your Safe Space"
    : groups.flatMap(({ items }) => items).find(({ page }) => page === s.page)?.label;
  const navigate = (page: Page, clearTour = true) => {
    setMenuOpen(false);
    s.clearMessage();
    if (clearTour) setActiveTourStepId(null);
    if (s.page === page) heading.current?.focus();
    s.setPage(page);
  };
  const startTour = (targetId: string) => {
    const steps = walkthroughTourStepsForRole(p.role);
    const step = steps.find((item) => item.id === targetId) ?? firstWalkthroughStepForTopic(p.role, targetId);
    if (!step) return;
    setActiveTourStepId(step.id);
    if (s.page !== step.tourPage) navigate(step.tourPage, false);
  };
  useEffect(() => {
    if (!uid) return;
    const key = `olive-walkthrough-seen:${uid}`;
    let seen = false;
    try {
      seen = window.localStorage.getItem(key) === "1";
      if (!seen) window.localStorage.setItem(key, "1");
    } catch {
      seen = true;
    }
    if (!seen) {
      const firstStep = walkthroughTourStepsForRole(p.role)[0];
      if (firstStep) {
        setActiveTourStepId(firstStep.id);
        if (s.page !== firstStep.tourPage) navigate(firstStep.tourPage, false);
      }
    }
  }, [uid]);
  const activeTourStep = activeTourStepId
    ? walkthroughTourStepsForRole(p.role).find((step) => step.id === activeTourStepId)
    : undefined;
  // The step that points at the menu needs its names.
  const fold = useMenuFold(activeTourStep?.id === "home_sidebar_nav");
  const triggerQuickExit = () => {
    setActiveTourStepId(null);
    currentAccount.current = "";
    s.quickExit();
  };

  const showEmergency = () => {
    if (emergencyBusy) return;
    setActiveTourStepId(null);
    setEmergencyOpen(true);
  };

  const handleConfirmEmergency = async () => {
    if (emergencyBusy) return;
    setResultOpen(false);
    setNotice("");
    setHiddenSos("");
    setEmergencyBusy(true);
    setEmergencyOpen(false);
    const { stillOpen } = material.current;
    try {
      if (!s.cloudMode) {
        setNotice("Local preview. No alert was sent.");
        setResultOpen(true);
        return;
      }
      const status = await sendEmergency(material.current);
      if (!stillOpen()) return;
      setSos(status);
      setResultOpen(true);
    } catch (error) {
      if (!stillOpen()) return;
      setNotice(friendlyError(error));
      setResultOpen(true);
    } finally {
      setEmergencyBusy(false);
    }
  };
  const closeResult = () => setResultOpen(false);
  const unsent = sos && sos.alert !== "sent";
  const noAdmins = sos?.alert === "sent" && sos.adminCount === 0;
  const sosTitle = !sos ? "Emergency alert not sent"
    : sos.alert === "sent" ? (noAdmins ? "Emergency alert saved" : "Emergency alert sent")
      : sos.unconfirmed ? "Emergency alert not confirmed"
        : sos.alert === "waiting" ? "Emergency alert not sent yet" : "Emergency alert not sent";
  const sosMessage = !sos ? notice
    : sos.alert === "sent" ? (noAdmins
      ? "Your alert was saved, but there is no administrator to receive it. Contact emergency services or someone you trust."
      : sos.adminCount === undefined ? "Alert sent to Olive Branch."
        : "Alert sent to administrators. This doesn't mean anyone has seen it yet.")
      : sos.alert === "refused" ? "Not sent. Olive Branch refused this alert."
        : sos.alert === "waiting" ? (sos.unconfirmed ? "Not confirmed yet. Trying again." : "Not sent yet. Trying again.")
          : sos.unconfirmed ? "Not confirmed. It has been more than 30 minutes, so it will not be sent again automatically."
            : "Not sent. It has been more than 30 minutes, so it will not be sent automatically.";
  const sosSteps = sos && (
    <>
      <p>{sos.location === "sent" ? "Location sent once. It will not update."
        : sos.location === "pending" ? "Location not sent yet." : "Location not sent."}</p>
      <p>{sos.pdf === "sent" ? "PDF saved in Documents."
        : sos.pdf === "pending" ? "PDF not saved yet." : "PDF not saved."}</p>
      <p>This does not call 911 or emergency services.</p>
    </>
  );
  const sosActions = sos && (unsent || noAdmins) && (
    <>
      <a className="button outline" href="tel:911"><PhoneCall size={16} aria-hidden="true" /> Call 911</a>
      {unsent && sos.alert !== "refused" && (
        <Button onClick={() => void retryEmergency(sosOwner)}>{sos.alert === "expired" ? "Send now" : "Try again"}</Button>
      )}
      {(sos.alert === "expired" || sos.alert === "refused") && (
        <Button variant="quiet" onClick={() => { setResultOpen(false); void discardEmergency(sosOwner); }}>Discard</Button>
      )}
    </>
  );
  const sosKey = sos ? `${sos.id}:${sos.alert}:${sos.location}:${sos.pdf}` : "";

  return (
    <WalkthroughActionContext.Provider
      value={{
        stepId: activeTourStep?.id ?? null,
        action: activeTourStep?.action ?? null,
      }}
    >
    <div className="safe-shell private-shell user-shell" data-menu={fold.folded ? "slim" : undefined}>
      <aside className="safe-sidebar" data-menu-open={menuOpen}
        onBlur={(event) => {
          // Moving on to the page puts the phone's menu sheet away.
          if (menuOpen && event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setMenuOpen(false);
        }}>
        <button className="safe-brand" type="button" onClick={() => navigate("Home")}>
          <BrandMark />
          <span>Olive Branch <small>Safe Space</small></span>
        </button>
        <button className="safe-menu-toggle" type="button" aria-label="Navigation"
          aria-expanded={menuOpen} aria-controls="safe-navigation" onClick={() => setMenuOpen((open) => !open)}>
          {menuOpen ? <X size={22} aria-hidden="true" /> : <Menu size={22} aria-hidden="true" />}
        </button>
        <MenuToggle fold={fold} controls="safe-navigation" />
        <div className="workspace-scrim" aria-hidden="true" onClick={() => setMenuOpen(false)} />
        <div className="workspace-menu">
          <nav id="safe-navigation" aria-label="Safe Space navigation">
            <MenuGlide active={s.page} />
            {groups.map(({ label, items }) => (
              <div className="safe-nav-group" key={label}>
                <p>{label}</p>
                {items.filter(({ userOnly }) => !userOnly || p.role === "USER").map(({ page, label: itemLabel, icon }) => (
                  <button key={page} type="button" data-tip={itemLabel} aria-current={s.page === page ? "page" : undefined}
                    onClick={() => navigate(page)}>
                    <TopicMark tint={topicTint[page]} icon={icon} />
                    <span>{itemLabel}</span>
                  </button>
                ))}
              </div>
            ))}
          </nav>
          <MenuAccount className="safe-sidebar-bottom" folded={fold.folded}
            avatar={<ProfileAvatar uid={uid} name={p.fullName || p.username} />}
            name={p.fullName || `@${p.username}`} detail={p.fullName ? `@${p.username}` : "Signed in"}
            onSignOut={() => { currentAccount.current = ""; setActiveTourStepId(null); void s.perform(s.signOut); }} />
        </div>
        <MenuTip folded={fold.folded} />
      </aside>
      <div className="safe-main" data-page={s.page}>
        <header className="safe-header" data-settings-header="true">
          <div className="safe-heading">
            {s.page !== "Home" && (
              <button type="button" className="safe-icon-button" aria-label="Back to Safe Space"
                onClick={() => navigate("Home")}><ArrowLeft size={24} aria-hidden="true" /></button>
            )}
            <h1 tabIndex={-1} ref={heading}>{title}</h1>
            {s.page === "Home" && (
              <button type="button" className="safe-icon-button safe-open-settings" aria-label="Open settings"
                onClick={() => navigate("Settings")}>
                <Settings size={24} aria-hidden="true" />
              </button>
            )}
          </div>
          {p.role === "USER" && (
            <div className="safe-header-actions safe-exit-actions">
              <Button
                variant="emergency"
                aria-disabled={emergencyBusy}
                onClick={showEmergency}
              >
                <AlertTriangle size={18} aria-hidden="true" /> {emergencyBusy ? "Sending..." : "Emergency"}
              </Button>
              <Button variant="exit floating-quick-exit" onClick={triggerQuickExit}>
                <LogOut size={18} aria-hidden="true" /> Quick Exit
              </Button>
            </div>
          )}
        </header>
        {/* Outside the sticky header, so the chain scrolls away instead of covering the page. */}
        <div className="safe-theme-chain"><ThemePullChain /></div>
        {/* A new key per page lets the content arrive again. */}
        <main id="main" key={s.page} tabIndex={-1}>
          {s.page !== "SafetyPlan" && completedAt > dismissedAt && (
            <div className="status-banner" role="status">
              Your safety plan and backup plan are complete.
              <button className="text-link" onClick={() => setDismissedAt(completedAt)}>Dismiss</button>
            </div>
          )}
          {emergencyRead && (
            <div className="status-banner" role="status">
              An administrator{emergencyRead.name ? ` (${emergencyRead.name})` : ""} read your safety plan during an
              emergency on {new Date(emergencyRead.at).toLocaleString()}. Reason: {emergencyRead.reason}{" "}
              {s.page !== "SafetyPlan" && (
                <button className="text-link" onClick={() => navigate("SafetyPlan")}>Open safety plan</button>
              )}{" "}
              <button className="text-link" onClick={dismissEmergencyRead}>Dismiss</button>
            </div>
          )}
          {sos && !showResult && !emergencyBusy && hiddenSos !== sosKey && (
            <div className="status-banner status-error" role="status">
              <div className="emergency-result">
                <p>{sosMessage}</p>
                {sosSteps}
                {sosActions}
              </div>
              {!unsent && <button className="text-link" onClick={() => setHiddenSos(sosKey)}>Dismiss</button>}
            </div>
          )}
          {s.message && (
            <div className="status-banner" role="status">
              {s.message}
              <button className="text-link" onClick={s.clearMessage}>Dismiss</button>
            </div>
          )}
          <Suspense fallback={<p role="status">Opening {title?.toLowerCase()}…</p>}>
            {s.page === "Walkthrough" ? <WalkthroughPage onStartTour={startTour} /> : <EmergencyActionContext.Provider value={p.role === "USER" && !emergencyBusy ? showEmergency : null}>
            <CurrentPage />
            <PageGuide page={s.page} />
          </EmergencyActionContext.Provider>}
          </Suspense>
        </main>
      </div>
      {/* A step belongs to one page, so opening another page puts its card away. */}
      {s.idleSeconds === null && activeTourStep?.tourPage === s.page && (
        <WalkthroughCoachmark
          role={p.role}
          activeStepId={activeTourStepId}
          onAdvance={(nextId) => {
            if (!nextId) navigate("Home");
            else startTour(nextId);
          }}
          onOpenContents={() => {
            setActiveTourStepId(null);
            navigate("Walkthrough");
          }}
          onSkip={() => navigate("Home")}
        />
      )}
      {s.idleSeconds !== null && (
        <Modal title="Your Safe Space is about to lock" onClose={s.noteInteraction}>
          <div className="idle-lock" data-idle-modal="true">
            <p>Little Grove will reopen in {s.idleSeconds} seconds.</p>
            {p.role === "USER" && extendIdleTimeoutOptions(s.idleTimeoutSeconds).length > 0 && (
              <div className="idle-lock-extend">
                <span>Extend idle timeout</span>
                <div className="idle-lock-actions">
                  {extendIdleTimeoutOptions(s.idleTimeoutSeconds).map((seconds) => (
                    <Button
                      key={seconds}
                      variant="outline"
                      data-testid={`idle-extend-${seconds}`}
                      onClick={() => void s.perform(() => s.setIdleTimeoutSeconds(seconds))}
                    >
                      {seconds === 450 ? "7 min 30 sec" : `${seconds / 60} min`}
                    </Button>
                  ))}
                </div>
              </div>
            )}
            <div className="idle-lock-actions">
              <Button onClick={s.noteInteraction}>Stay here</Button>
            </div>
          </div>
        </Modal>
      )}
      {showResult && (
        <Modal title={sosTitle} onClose={closeResult}>
          <div className="emergency-result" ref={resultPanel}>
            <div className="emergency-result" role="status">
              <p>{sosMessage}</p>
              {sosSteps}
            </div>
            {sos?.alert === "sent" && sos.pdf === "sent" && (
              <Button onClick={() => {
                openDocuments.current = true;
                setHiddenSos(sosKey);
                closeResult();
                navigate("Documents");
              }}>Open Documents</Button>
            )}
            {sosActions}
            <Button variant="quiet" onClick={() => {
              if (!unsent) setHiddenSos(sosKey);
              closeResult();
            }}>OK</Button>
          </div>
        </Modal>
      )}
      {emergencyOpen && (
        <Modal title="Send emergency alert?" onClose={() => setEmergencyOpen(false)}>
          <div className="emergency-confirm-modal" data-testid="user-emergency-confirm-modal">
            <p>
              Send an alert to admins only and save a private PDF in Documents. The English report includes all saved, non-deleted incidents, not just records marked as evidence.
              Your location is sent once if you allow it. Admins and staff can see it. This does not call 911 or emergency services.
            </p>
            <div className="emergency-confirm-actions">
              <Button variant="emergency" onClick={() => void handleConfirmEmergency()}>
                <AlertTriangle size={16} aria-hidden="true" /> Send emergency alert
              </Button>
              <a className="button outline" href="tel:911">
                <PhoneCall size={16} aria-hidden="true" /> Call 911
              </a>
              <Button variant="quiet" onClick={() => setEmergencyOpen(false)}>Cancel</Button>
            </div>
          </div>
        </Modal>
      )}
    </div>
    </WalkthroughActionContext.Provider>
  );
}
