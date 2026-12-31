// Admins: shows account totals, staff workload, emergency response, live map, escalated chats, and settings.
import { useEffect, useState } from "react";
import { encryptionSwitches } from "../../services/EncryptionSwitches";
import {
  AlertTriangle,
  Briefcase,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Clock,
  EllipsisVertical,
  LayoutDashboard,
  Lock,
  MapPin,
  MessageCircle,
  Plus,
  RefreshCw,
  Settings as SettingsIcon,
  ShieldCheck,
  Trash2,
  UserRound,
  Users,
  type LucideIcon,
} from "lucide-react";
import { BirthdayField } from "../../components/BirthdayField";
import {
  Button,
  Empty,
  Field,
  Form,
  Modal,
  shakeNamedFields,
} from "../../components/SharedComponents";
import type { Role } from "../../domain/DomainModels";
import { accounts as cloudAccounts, cloudMode } from "../../services/AccountService";
import { useSession } from "../../session/SessionProvider";
import { ShapeMark, type Shape, type Tint } from "../shared/safe_app/ShapeMark";
import {
  createAccount,
  deleteAccount,
  restoreAccount,
  listAccounts,
  listStaffWorkloads,
  loadAdminSummary,
  type AdminDashboardSummary,
  type ManagedAccount,
} from "./AdminAccountApi";
import {
  observeAdminLiveLocations,
  observeEmergencyAssignments,
  observeEmergencyReports,
  setEmergencyResolved,
  type AdminLiveLocation,
  type EmergencyReport,
} from "../../services/EmergencyResponseService";
import { emergencyPopupKey, type EmergencyAssignments } from "../../domain/EmergencyAssignment";
import { AdminEmergencyAlertModal } from "./AdminEmergencyAlertModal";
import { DeleteAccountDialog } from "./DeleteAccountDialog";
import { PlanReasonDialog } from "./PlanReasonDialog";
import { AdminEmergencyResponsePanel } from "./AdminEmergencyResponsePanel";
import { OrganizationLiveMap } from "../shared/OrganizationLiveMap";
import { StaffAccountSettingsPanel } from "../shared/StaffAccountSettingsPanel";
import OrganizationSupportInbox from "../shared/OrganizationSupportInbox";
import {
  openPlanSection,
  planReasonRequired,
  staffConsultations,
  type SafetyPlan,
} from "../../services/SafetyPlanService";
import { useKeptWhileLocked } from "../../session/useKeptWhileLocked";
import { ConsultationWorkspace } from "../staff/ConsultationWorkspace";
import {
  OrganizationWorkspace,
  WorkspaceShortcuts,
  type WorkspacePage,
} from "../shared/OrganizationWorkspace";

type AdminView =
  | "home"
  | "emergencies"
  | "accounts"
  | "staff"
  | "plans"
  | "messages"
  | "map"
  | "settings";

const pages: WorkspacePage<AdminView>[] = [
  {
    id: "home",
    label: "Overview",
    title: "Administrator overview",
    description:
      "What needs attention, and your organization at a glance.",
    icon: LayoutDashboard,
  },
  {
    id: "emergencies",
    label: "Emergencies",
    title: "Emergency response",
    description: "Alerts, reports, and live locations.",
    icon: AlertTriangle,
    tone: "danger",
  },
  {
    id: "accounts",
    label: "Accounts",
    description: "Find, create, and remove accounts.",
    icon: Users,
    tone: "plum",
  },
  {
    id: "staff",
    label: "Staff management",
    title: "Staff management",
    description: "Plans and chats assigned to each person.",
    icon: Briefcase,
    tone: "info",
  },
  {
    id: "plans",
    label: "Consultations",
    title: "Safety-plan consultations",
    description: "Active and unassigned safety plans.",
    icon: ShieldCheck,
    tone: "olive",
  },
  {
    id: "messages",
    label: "Escalation chats",
    description: "Tickets that need an administrator.",
    icon: MessageCircle,
    tone: "info",
  },
  {
    id: "map",
    label: "Live map",
    title: "Organization live map",
    description: "Live and last-known shared locations.",
    icon: MapPin,
    tone: "gold",
  },
  {
    id: "settings",
    label: "Settings",
    title: "Account settings",
    description: "Your details and password.",
    icon: SettingsIcon,
    tone: "plum",
  },
];

// Emergencies and escalated chats already lead the overview, so they are not repeated below it.
const managePages = pages.filter(({ id }) => !["home", "emergencies", "messages"].includes(id));

const roleOrder: Role[] = ["ADMIN", "STAFF", "USER", "SAFE_CONTACT"];
const roleLabels: Record<Role, string> = {
  USER: "User",
  SAFE_CONTACT: "Safe contact",
  STAFF: "Staff",
  ADMIN: "Administrator",
};
const roleGroupLabels: Record<Role, string> = {
  ADMIN: "Administrators",
  STAFF: "Staff",
  USER: "Users",
  SAFE_CONTACT: "Safe contacts",
};

// Each role keeps one badge colour and shape, matching the phone.
const roleDisplay: Record<Role, { icon: LucideIcon; tint: Tint; shape: Shape }> = {
  USER: { icon: UserRound, tint: "mint", shape: "cookie" },
  SAFE_CONTACT: { icon: Users, tint: "teal", shape: "circle" },
  STAFF: { icon: Briefcase, tint: "sky", shape: "flower" },
  ADMIN: { icon: ShieldCheck, tint: "lilac", shape: "square" },
};

// The shared tiles name their badge colours by tone.
const tones: Record<Tint, string> = { mint: "olive", teal: "teal", sky: "info", lilac: "plum", sun: "gold", rose: "danger" };

function CountCard({ icon: Icon, tint, value, label }: {
  icon: LucideIcon;
  tint: Tint;
  value: number;
  label: string;
}) {
  return (
    <article>
      <span className="organization-icon" data-tone={tones[tint]}><Icon size={20} aria-hidden="true" /></span>
      <strong>{value}</strong>
      <span>{label}</span>
    </article>
  );
}

const initials = (name: string) => {
  const words = name.trim().split(/[\s_.-]+/).filter(Boolean);
  return ((words[0]?.[0] ?? "") + (words.length > 1 ? words[words.length - 1][0] : "")).toUpperCase();
};

export const acknowledgedEmergenciesKey = (username?: string) => `olive_admin_ack_emergencies_${username || "admin"}`;

export function readAcknowledgedEmergencyIds(storageKey: string): Set<string> {
  try {
    const raw = window.localStorage.getItem(storageKey);
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    if (!Array.isArray(parsed)) return new Set();
    return new Set(parsed.filter((value): value is string => typeof value === "string" && value.length > 0));
  } catch {
    return new Set();
  }
}

export default function AdminPortal() {
  const session = useSession();
  const ackStorageKey = acknowledgedEmergenciesKey(session.profile?.username);
  const [acknowledgedIds, setAcknowledgedIds] = useState<Set<string>>(() =>
    readAcknowledgedEmergencyIds(ackStorageKey),
  );
  const [accounts, setAccounts] = useState<ManagedAccount[]>([]);
  const [summary, setSummary] = useState<AdminDashboardSummary | null>(null);
  const [staffWorkloads, setStaffWorkloads] = useState<ManagedAccount[]>([]);
  const [staffLoaded, setStaffLoaded] = useState(false);
  const [search, setSearch] = useState("");
  const [profileStatus, setProfileStatus] = useState<"all" | "complete" | "required">("all");
  const [expandedRoles, setExpandedRoles] = useState<Record<Role, boolean>>({
    ADMIN: true,
    STAFF: true,
    USER: true,
    SAFE_CONTACT: true,
  });
  const [creating, setCreating] = useState(false);
  const [creatingBusy, setCreatingBusy] = useState(false);
  const [createRole, setCreateRole] = useState<Role>("USER");
  // With profile encryption on, only the person's own device writes these private details.
  const [deviceOnlyFields, setDeviceOnlyFields] = useState(false);
  useEffect(() => {
    if (!cloudMode || !creating) return;
    void encryptionSwitches().then((switches) => setDeviceOnlyFields(switches?.encryptProfiles === true));
  }, [creating]);
  const [removing, setRemoving] = useState<ManagedAccount | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [menuUid, setMenuUid] = useState<string | null>(null);
  const [plans, setPlans] = useState<
    {
      ownerUid: string;
      ownerName: string;
      updatedAt: number;
      ticketNumber: number;
      staffUid?: string;
      staffName?: string;
    }[]
  >([]);
  const [selectedPlan, setSelectedPlan] = useState<SafetyPlan | null>(null);
  const [reasonFor, setReasonFor] = useState("");
  const [emergencies, setEmergencies] = useState<EmergencyReport[]>([]);
  const [emergenciesLoading, setEmergenciesLoading] = useState(cloudMode);
  const [emergenciesError, setEmergenciesError] = useState("");
  const [assignments, setAssignments] = useState<EmergencyAssignments>(null);
  const [assignmentsFailed, setAssignmentsFailed] = useState(false);
  const [liveLocations, setLiveLocations] = useState<Record<string, AdminLiveLocation>>({});
  const [locationsLoading, setLocationsLoading] = useState(cloudMode);
  const [locationsError, setLocationsError] = useState("");
  const [mapFollowUid, setMapFollowUid] = useState<string | null>(null);
  const [view, setView] = useKeptWhileLocked<AdminView>("admin-view", "home");

  // Web admin: Reloads the latest account directory and summary totals.
  async function refresh() {
    const [nextAccounts, nextSummary] = await Promise.all([
      listAccounts(),
      loadAdminSummary().catch(() => null),
    ]);
    setAccounts(nextAccounts);
    if (nextSummary) setSummary(nextSummary);
  }

  async function refreshStaff() {
    const nextStaff = await listStaffWorkloads();
    setStaffWorkloads(nextStaff);
    setStaffLoaded(true);
  }

  useEffect(() => {
    void session.perform(async () => {
      await refresh();
      const value = await staffConsultations();
      setPlans(value.plans);
    });
  }, []);

  useEffect(() => {
    if (view === "staff" && !staffLoaded) {
      void session.perform(refreshStaff);
    }
  }, [view, staffLoaded]);

  useEffect(() => {
    if (!cloudMode) {
      setEmergenciesLoading(false);
      setLocationsLoading(false);
      return;
    }
    let active = true;
    let stopReports = () => {};
    let stopLocations = () => {};
    let stopAssignments = () => {};
    void observeEmergencyAssignments(
      (rows) => {
        if (!active) return;
        setAssignments(rows);
        setAssignmentsFailed(false);
      },
      () => { if (active) setAssignmentsFailed(true); },
    )
      .then((stop) => {
        if (active) stopAssignments = stop;
        else stop();
      })
      .catch(() => { if (active) setAssignmentsFailed(true); });
    void observeEmergencyReports(
      (reports) => {
        if (!active) return;
        setEmergencies(reports);
        setEmergenciesLoading(false);
        setEmergenciesError("");
      },
      (message) => {
        if (!active) return;
        setEmergenciesLoading(false);
        setEmergenciesError(message);
      },
    )
      .then((stop) => {
        if (active) stopReports = stop;
        else stop();
      })
      .catch(() => {
        if (active) setEmergenciesLoading(false);
      });
    void observeAdminLiveLocations(
      (points) => {
        if (!active) return;
        setLiveLocations(points);
        setLocationsLoading(false);
        setLocationsError("");
      },
      (message) => {
        if (!active) return;
        setLocationsLoading(false);
        setLocationsError(message);
      },
    )
      .then((stop) => {
        if (active) stopLocations = stop;
        else stop();
      })
      .catch(() => {
        if (active) setLocationsLoading(false);
      });
    return () => {
      active = false;
      stopReports();
      stopLocations();
      stopAssignments();
    };
  }, []);

  useEffect(() => {
    setAcknowledgedIds(readAcknowledgedEmergencyIds(ackStorageKey));
  }, [ackStorageKey]);

  const acknowledgeEmergencies = (ids: string[]) => {
    if (ids.length === 0) return;
    setAcknowledgedIds((previous) => {
      const next = new Set(previous);
      ids.forEach((id) => next.add(id));
      try {
        window.localStorage.setItem(ackStorageKey, JSON.stringify([...next]));
      } catch {
        // Ignore storage errors (e.g. private browsing restrictions).
      }
      return next;
    });
  };

  const activeEmergencies = emergencies.filter((item) => item.resolvedAt <= 0);
  const activeEmergencyCount = activeEmergencies.length;
  const popup =
    !creating && !removing && view !== "emergencies"
      ? (activeEmergencies
          .map((alert) => ({
            alert,
            key: emergencyPopupKey(alert.id, assignments?.[alert.id], cloudAccounts.identity?.uid ?? "", acknowledgedIds),
          }))
          .find((item) => item.key !== null) ?? null)
      : null;
  const popupAlert = popup?.alert ?? null;
  // Hides the shown round of this one alert in this browser. Other alerts and other administrators are not affected.
  const acknowledgePopup = () => {
    if (popup?.key) acknowledgeEmergencies([popup.alert.id, popup.key]);
  };

  const matchingAccounts = accounts.filter(
    (account) =>
      (profileStatus === "all" ||
        Boolean(account.profileComplete) === (profileStatus === "complete")) &&
      [account.username, account.fullName, account.email, account.role, roleLabels[account.role]]
        .join(" ")
        .toLowerCase()
        .includes(search.trim().toLowerCase()),
  );

  const allExpanded = roleOrder.every((role) => expandedRoles[role]);
  const toggleAllRoles = () => {
    const next = !allExpanded;
    setExpandedRoles({
      ADMIN: next,
      STAFF: next,
      USER: next,
      SAFE_CONTACT: next,
    });
  };

  const navigate = (next: AdminView) => {
    if (next !== "plans") setSelectedPlan(null);
    if (next !== "map") setMapFollowUid(null);
    setView(next);
  };

  const showPlan = (plan: SafetyPlan) => {
    navigate("plans");
    setSelectedPlan(plan);
  };
  // An administrator who is not assigned gives a reason first, and the server allows it only in an open emergency.
  const openPlan = (ownerUid: string) => void session.perform(async () => {
    try {
      showPlan(await openPlanSection(ownerUid, "primary_documents"));
    } catch (error) {
      if (!planReasonRequired(error)) throw error;
      setReasonFor(ownerUid);
    }
  });

  const overviewCounts = {
    USER: summary?.counts.USER ?? accounts.filter((account) => account.role === "USER").length,
    SAFE_CONTACT:
      summary?.counts.SAFE_CONTACT ??
      accounts.filter((account) => account.role === "SAFE_CONTACT").length,
    STAFF: summary?.counts.STAFF ?? accounts.filter((account) => account.role === "STAFF").length,
    ADMIN: summary?.counts.ADMIN ?? accounts.filter((account) => account.role === "ADMIN").length,
  };

  return (
    <OrganizationWorkspace role="Administrator" pages={pages} view={view} onNavigate={navigate}
      alerts={{ view: "emergencies", count: activeEmergencyCount }}>
      {view === "home" && (
        <>
          <section className="panel admin-attention" data-active={activeEmergencyCount > 0}>
            <div className="admin-attention-head">
              {activeEmergencyCount > 0 ? (
                <ShapeMark shape="burst" tint="rose" solid><AlertTriangle size={24} /></ShapeMark>
              ) : (
                <ShapeMark shape="cookie" tint="mint" solid><CheckCircle2 size={24} /></ShapeMark>
              )}
              <div>
                <h2>Emergency response</h2>
                <p>
                  {activeEmergencyCount > 0
                    ? `${activeEmergencyCount} active emergency alert${activeEmergencyCount === 1 ? "" : "s"} awaiting review.`
                    : "No active emergency alerts."}{" "}
                  This dashboard does not dispatch emergency services.
                </p>
              </div>
            </div>
            <div className="toolbar-actions">
              <Button onClick={() => navigate("emergencies")}>Open emergency response</Button>
              <Button variant="outline" onClick={() => navigate("map")}>
                Open live map
              </Button>
              <Button variant="outline" onClick={() => navigate("messages")}>
                Open escalation chats
              </Button>
            </div>
          </section>
          <section className="panel organization-overview">
            <h2>Organization overview</h2>
            <div className="organization-counts">
              {(["USER", "SAFE_CONTACT", "STAFF", "ADMIN"] as const).map((role) => (
                <CountCard key={role} {...roleDisplay[role]}
                  value={overviewCounts[role]} label={roleGroupLabels[role]} />
              ))}
            </div>
            {summary && (
              <div className="organization-ticket-counts" aria-label="Support ticket totals">
                <CountCard icon={MessageCircle} tint="sun"
                  value={summary.tickets.open} label="Open tickets" />
                <CountCard icon={CheckCircle2} tint="mint"
                  value={summary.tickets.closed} label="Closed tickets" />
              </div>
            )}
          </section>
          <h2 className="organization-section-title">Manage</h2>
          <WorkspaceShortcuts pages={managePages} onNavigate={navigate} />
        </>
      )}

      {view === "emergencies" && (
        <AdminEmergencyResponsePanel
          alerts={emergencies}
          locations={liveLocations}
          loading={emergenciesLoading}
          error={emergenciesError}
          assignments={assignments}
          assignmentsFailed={assignmentsFailed}
          onTrackOnMap={(ownerUid) => {
            setMapFollowUid(ownerUid);
            setView("map");
          }}
          onOpenPlan={openPlan}
        />
      )}

      {view === "accounts" && (
        <>
          <div className="panel organization-toolbar account-toolbar admin-search">
            <Field
              label="Search accounts"
              type="search"
              value={search}
              onChange={(event: React.ChangeEvent<HTMLInputElement>) =>
                setSearch(event.target.value)
              }
            />
            <label className="field">
              <span>Profile status</span>
              <select
                value={profileStatus}
                onChange={(event) => {
                  const value = event.currentTarget.value;
                  setProfileStatus(
                    value === "complete" || value === "required" ? value : "all",
                  );
                }}
              >
                <option value="all">All statuses</option>
                <option value="complete">Setup complete</option>
                <option value="required">Setup required</option>
              </select>
            </label>
            <div className="toolbar-actions">
              <Button variant="outline" onClick={toggleAllRoles}>
                {allExpanded ? "Collapse all" : "Expand all"}
              </Button>
              <Button
                variant="outline"
                onClick={() => void session.perform(refresh)}
                disabled={session.busy}
              >
                <RefreshCw size={16} /> Refresh
              </Button>
              <Button
                onClick={() => {
                  setCreateRole("USER");
                  setCreating(true);
                }}
              >
                <Plus size={17} /> Create account
              </Button>
            </div>
          </div>

          <div
            className="admin-accounts"
            role="region"
            aria-label="Account results"
            tabIndex={0}
          >
            {matchingAccounts.length === 0 ? (
              <div className="panel">
                <p>{session.busy ? "Loading accounts…" : "No matching accounts."}</p>
              </div>
            ) : (
              roleOrder.map((role) => {
                const roleAccounts = matchingAccounts.filter(
                  (account) => account.role === role,
                );
                const expanded = expandedRoles[role];
                const { icon: RoleIcon, tint, shape } = roleDisplay[role];
                return (
                  <section className="panel admin-role" key={role}>
                    <button
                      type="button"
                      className="admin-role-toggle"
                      aria-expanded={expanded}
                      onClick={() =>
                        setExpandedRoles((current) => ({
                          ...current,
                          [role]: !current[role],
                        }))
                      }
                    >
                      <ShapeMark shape={shape} tint={tint} solid><RoleIcon size={18} /></ShapeMark>
                      <strong>{roleGroupLabels[role]}</strong>{" "}
                      <span className="admin-count">{roleAccounts.length}</span>
                      {expanded ? (
                        <ChevronUp size={20} aria-hidden="true" />
                      ) : (
                        <ChevronDown size={20} aria-hidden="true" />
                      )}
                    </button>
                    {expanded &&
                      (roleAccounts.length === 0 ? (
                        <p className="admin-role-empty">
                          No matching accounts in this category.
                        </p>
                      ) : (
                        <table className="admin-account-list" role="table">
                          <caption className="sr-only">
                            {roleGroupLabels[role]} managed accounts
                          </caption>
                          {/* Explicit roles keep the table announced when CSS draws it as a list. */}
                          <thead className="sr-only" role="rowgroup">
                            <tr role="row">
                              <th role="columnheader" scope="col">Username</th>
                              <th role="columnheader" scope="col">Name</th>
                              <th role="columnheader" scope="col">Role</th>
                              <th role="columnheader" scope="col">Profile</th>
                              <th role="columnheader" scope="col">Actions</th>
                            </tr>
                          </thead>
                          <tbody role="rowgroup">
                            {roleAccounts.map((account) => (
                              <tr role="row" key={account.uid}>
                                <th role="rowheader" scope="row">
                                  <span className="admin-avatar" data-tint={tint} aria-hidden="true">
                                    {initials(account.fullName || account.username)}
                                  </span>
                                  @{account.username}
                                </th>
                                <td role="cell" className="admin-cell-name">{account.fullName || "—"}</td>
                                <td role="cell" className="admin-cell-role">
                                  <span className="admin-chip" data-tint={tint}>{roleLabels[account.role]}</span>
                                  {account.protected && (
                                    <span className="admin-chip" data-tint="rose">
                                      <Lock size={14} aria-hidden="true" /> Protected
                                    </span>
                                  )}
                                </td>
                                <td role="cell" className="admin-cell-status">
                                  <span className="admin-chip" data-tint={account.profileComplete ? "mint" : "sun"}>
                                    {account.profileComplete
                                      ? <CheckCircle2 size={14} aria-hidden="true" />
                                      : <Clock size={14} aria-hidden="true" />}
                                    {account.profileComplete ? "Complete" : "Needs setup"}
                                  </span>
                                  {account.eraseAt && (
                                    <span className="admin-chip" data-tint="sun">
                                      Locked. Erased on {new Date(account.eraseAt).toLocaleString()}
                                    </span>
                                  )}
                                </td>
                                <td role="cell" className="admin-cell-actions">
                                  <div
                                    className="admin-menu"
                                    onBlur={(event) => {
                                      if (!event.currentTarget.contains(event.relatedTarget)) setMenuUid(null);
                                    }}
                                    onKeyDown={(event) => {
                                      if (event.key !== "Escape") return;
                                      setMenuUid(null);
                                      event.currentTarget.querySelector("button")?.focus();
                                    }}
                                  >
                                    <button
                                      type="button"
                                      className="icon-button"
                                      aria-label={`Actions for @${account.username}`}
                                      aria-expanded={menuUid === account.uid}
                                      onClick={() => setMenuUid((current) => current === account.uid ? null : account.uid)}
                                    >
                                      <EllipsisVertical size={20} aria-hidden="true" />
                                    </button>
                                    {menuUid === account.uid && (
                                      // Keeps focus on the trigger so the menu is not closed before the click lands.
                                      <div className="admin-menu-list" onMouseDown={(event) => event.preventDefault()}>
                                        {account.eraseAt ? <Button
                                          variant="outline"
                                          disabled={session.busy}
                                          onClick={() => {
                                            setMenuUid(null);
                                            void session.perform(async () => {
                                              await restoreAccount(account.uid);
                                              await refresh();
                                            });
                                          }}
                                        >
                                          Restore
                                        </Button> : <Button
                                          variant="outline danger"
                                          disabled={account.protected || session.busy}
                                          onClick={() => {
                                            setMenuUid(null);
                                            session.clearMessage();
                                            setRemoving(account);
                                          }}
                                        >
                                          <Trash2 size={16} aria-hidden="true" /> Delete
                                        </Button>}
                                      </div>
                                    )}
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      ))}
                  </section>
                );
              })
            )}
          </div>
        </>
      )}

      {view === "staff" && (
        <>
          <div className="organization-toolbar admin-heading-row">
            <div>
              <h2>Staff workload</h2>
            </div>
            <Button
              variant="outline"
              onClick={() => void session.perform(refreshStaff)}
              disabled={session.busy}
            >
              <RefreshCw size={16} aria-hidden="true" /> Refresh
            </Button>
          </div>
          {staffWorkloads.length === 0 ? (
            <Empty icon={Users} tint="sky" title={session.busy ? "Loading staff accounts…" : "No staff accounts found."}>
              Create a Staff account from the Accounts section to assign consultations and support tickets.
            </Empty>
          ) : (
            <div className="admin-grid">
              {staffWorkloads.map((member) => (
                <article key={member.uid} className="panel admin-workload">
                  <div className="admin-person">
                    <span className="admin-avatar" data-tint="sky" aria-hidden="true">
                      {initials(member.fullName || member.username)}
                    </span>
                    <div>
                      <h3>@{member.username}</h3>
                      {member.fullName && <p>{member.fullName}</p>}
                    </div>
                  </div>
                  <span className="admin-chip" data-tint="sky">
                    {member.assignedUsers ?? 0} active user
                    {(member.assignedUsers ?? 0) === 1 ? "" : "s"}
                  </span>
                  <dl>
                    <div>
                      <dt>Safety-plan tasks</dt>
                      <dd>
                        {member.safetyPlans ?? 0} ({member.completedSafetyPlans ?? 0} completed)
                      </dd>
                    </div>
                    <div>
                      <dt>Support chat tasks</dt>
                      <dd>
                        {member.supportChats ?? 0} ({member.closedSupportChats ?? 0} closed)
                      </dd>
                    </div>
                  </dl>
                </article>
              ))}
            </div>
          )}
        </>
      )}

      {view === "plans" && (
        <>
          <div className="organization-toolbar admin-heading-row">
            <h2>Consultation queue</h2>
            <Button
              variant="outline"
              disabled={session.busy}
              onClick={() =>
                void session.perform(async () => setPlans((await staffConsultations()).plans))
              }
            >
              <RefreshCw size={16} aria-hidden="true" /> Refresh
            </Button>
          </div>
          <ConsultationWorkspace
            role="ADMIN"
            items={plans}
            plan={selectedPlan}
            busy={session.busy}
            onChange={setSelectedPlan}
            onOpen={openPlan}
          />
        </>
      )}

      {view === "messages" && <OrganizationSupportInbox />}

      {view === "map" && (
        <OrganizationLiveMap
          locations={liveLocations}
          loading={locationsLoading}
          error={locationsError}
          initialFollowUid={mapFollowUid}
          onClearInitialFollow={() => setMapFollowUid(null)}
        />
      )}

      {view === "settings" && <StaffAccountSettingsPanel />}

      {creating && (
        <Modal
          title="Create a managed account"
          onClose={() => {
            if (!creatingBusy) setCreating(false);
          }}
        >
          <Form
            onSubmit={async (data, form) => {
              await session.perform(async () => {
                setCreatingBusy(true);
                try {
                  try {
                    await createAccount(Object.fromEntries(data.entries()));
                  } catch (failure) {
                    const msg = failure instanceof Error ? failure.message.toLowerCase() : "";
                    if (msg.includes("email")) shakeNamedFields(form, ["email"]);
                    else if (msg.includes("username")) shakeNamedFields(form, ["username"]);
                    else if (msg.includes("password")) shakeNamedFields(form, ["password"]);
                    else if (msg.includes("birth") || msg.includes("date"))
                      shakeNamedFields(form, ["dob"]);
                    else shakeNamedFields(form, ["username", "password"]);
                    throw failure;
                  }
                  setCreating(false);
                  await refresh();
                } finally {
                  setCreatingBusy(false);
                }
              });
            }}
          >
            <Field
              label="Username"
              name="username"
              required
              minLength={8}
              maxLength={24}
            />
            <Field
              label="Temporary password"
              name="password"
              type="password"
              required
              minLength={8}
              maxLength={24}
            />
            <label className="field">
              <span>Role</span>
              <select
                name="role"
                value={createRole}
                onChange={(event) => setCreateRole(event.currentTarget.value as Role)}
              >
                <option value="USER">User</option>
                <option value="SAFE_CONTACT">Safe contact</option>
                <option value="STAFF">Staff</option>
                <option value="ADMIN">Administrator</option>
              </select>
            </label>
            <p className="field-help">
              {createRole === "STAFF" || createRole === "ADMIN"
                ? "Staff and administrator usernames must start with org_."
                : "Usernames starting with org_ are reserved for staff and administrators."}
            </p>
            <Field label="Full name" name="fullName" maxLength={120} />
            <BirthdayField />
            {createRole === "STAFF" || createRole === "ADMIN" ? (
              <>
                <Field
                  label="Login email (optional for staff and administrators)"
                  name="email"
                  type="email"
                  maxLength={254}
                />
                <p className="field-help">
                  Use any valid email address, or leave this blank for username
                  sign-in. The login email is set when the account is created.
                </p>
                <Field label="Phone (optional)" name="phone" maxLength={40} />
              </>
            ) : (
              <>
                <Field label="City" name="region" maxLength={160} />
                {createRole === "USER" && !deviceOnlyFields && (
                  <>
                    <Field
                      label="People affected (optional)"
                      name="affectedNames"
                      maxLength={500}
                    />
                    <Field
                      label="Person causing harm (optional)"
                      name="abuserName"
                      maxLength={120}
                    />
                    <label className="field">
                      <span>Situation (optional)</span>
                      <textarea name="situation" maxLength={2000} />
                    </label>
                  </>
                )}
              </>
            )}
            {creatingBusy && (
              <div className="modal-loading" role="status" aria-live="polite">
                <div className="modal-loading-bar" role="progressbar" aria-label="Creating managed account">
                  <span className="modal-loading-bar-fill" />
                </div>
                <p className="modal-loading-text">Creating managed account…</p>
              </div>
            )}
            {session.message && (
              <p role="alert" className="form-error">{session.message}</p>
            )}
            <div className="modal-actions">
              <Button type="submit" disabled={creatingBusy || session.busy}>
                {creatingBusy ? "Creating account…" : "Create account"}
              </Button>
              <Button
                variant="quiet"
                disabled={creatingBusy}
                onClick={() => setCreating(false)}
              >
                Cancel
              </Button>
            </div>
          </Form>
        </Modal>
      )}

      {removing && (
        <DeleteAccountDialog
          account={removing}
          busy={deleting || session.busy}
          deleting={deleting}
          message={session.message}
          onClose={() => setRemoving(null)}
          onDelete={(typed) =>
            void session.perform(async () => {
              setDeleting(true);
              try {
                await deleteAccount(removing.uid, typed);
                setRemoving(null);
                await refresh();
              } finally {
                setDeleting(false);
              }
            })
          }
        />
      )}

      {popupAlert && (
        <AdminEmergencyAlertModal
          alert={popupAlert}
          livePoint={liveLocations[popupAlert.ownerUid] ?? null}
          activeCount={activeEmergencyCount}
          assignments={assignments}
          assignmentsFailed={assignmentsFailed}
          onResolve={() => setEmergencyResolved(popupAlert.id, true)}
          onDismiss={acknowledgePopup}
          onTrack={() => {
            acknowledgePopup();
            setMapFollowUid(popupAlert.ownerUid);
            setView("map");
          }}
          onOpenResponse={() => {
            acknowledgePopup();
            setView("emergencies");
          }}
        />
      )}
      {reasonFor && (
        <PlanReasonDialog
          busy={session.busy}
          onClose={() => setReasonFor("")}
          onSubmit={async (reason) => {
            showPlan(await openPlanSection(reasonFor, "primary_documents", reason));
            setReasonFor("");
          }}
        />
      )}
    </OrganizationWorkspace>
  );
}
