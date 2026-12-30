// Staff: shows assigned consultations, support chats, live map, and settings to staff.
import { useEffect, useState } from "react";
import {
  LayoutDashboard,
  MapPin,
  MessageCircle,
  Settings as SettingsIcon,
  ShieldCheck,
} from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { useKeptWhileLocked } from "../../session/useKeptWhileLocked";
import { useSession } from "../../session/SessionProvider";
import { accounts, cloudMode } from "../../services/AccountService";
import { register } from "../../services/MessagingService";
import {
  observeAdminLiveLocations,
  type AdminLiveLocation,
} from "../../services/EmergencyResponseService";
import {
  openPlanSection,
  observeSafetyAccess,
  setStaffAvailability,
  staffConsultations,
  type SafetyPlan,
} from "../../services/SafetyPlanService";
import { ConsultationWorkspace } from "./ConsultationWorkspace";
import { StaffShiftCard } from "./StaffShiftCard";
import { OrganizationLiveMap } from "../shared/OrganizationLiveMap";
import { OrganizationSettingsPanel } from "../shared/OrganizationSettingsPanel";
import {
  OrganizationWorkspace,
  WorkspaceShortcuts,
  type WorkspacePage,
} from "../shared/OrganizationWorkspace";
import OrganizationSupportInbox from "../shared/OrganizationSupportInbox";

type StaffView = "home" | "plans" | "messages" | "map" | "settings";
const pages: WorkspacePage<StaffView>[] = [
  {
    id: "home",
    label: "Overview",
    title: "Staff overview",
    description:
      "Your shift and the people waiting on you.",
    icon: LayoutDashboard,
  },
  {
    id: "plans",
    label: "Consultations",
    title: "Safety-plan consultations",
    description: "Plans assigned to you.",
    icon: ShieldCheck,
    tone: "olive",
  },
  {
    id: "messages",
    label: "Support chats",
    description: "Read and reply to your tickets.",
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
    tone: "olive",
  },
];

export default function StaffPortal() {
  const session = useSession();
  const [consultations, setConsultations] = useState<
    { ownerUid: string; ownerName: string; updatedAt: number; ticketNumber: number }[]
  >([]);
  const [available, setAvailable] = useState(true);
  const [plan, setPlan] = useState<SafetyPlan | null>(null);
  const [liveLocations, setLiveLocations] = useState<Record<string, AdminLiveLocation>>({});
  const [locationsLoading, setLocationsLoading] = useState(cloudMode);
  const [locationsError, setLocationsError] = useState("");
  const [view, setView] = useKeptWhileLocked<StaffView>("staff-view", "home");

  // Reload staff tickets when the signed-in session changes.
  const identity = accounts.identity;
  const uid = identity?.uid;
  useEffect(() => {
    if (!uid) return;
    let active = true;
    let stop: (() => void) | undefined;
    let request = 0;
    const refresh = () => {
      const token = ++request;
      void staffConsultations()
        .then((value) => {
          if (!active || token !== request) return;
          setConsultations(value.plans);
          setAvailable(value.available);
        })
        .catch(() => undefined);
    };
    refresh();
    if (identity) void register(identity).catch(() => undefined);
    void observeSafetyAccess(uid, refresh, () => undefined).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    });
    return () => {
      active = false;
      stop?.();
    };
  }, [uid]);

  useEffect(() => {
    if (!cloudMode || view !== "map") {
      setLocationsLoading(false);
      return;
    }
    let active = true;
    let stopLocations = () => {};
    setLocationsLoading(true);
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
      stopLocations();
    };
  }, [view]);

  const availability = (
    <section className="panel organization-toolbar">
      <div>
        <h2>Consultation availability</h2>
        <p className="organization-status" data-on={available}>{available ? "Available for new requests" : "Not accepting new requests"}</p>
      </div>
      <Button
        variant="outline"
        disabled={session.busy}
        onClick={() =>
          void session.perform(async () => {
            const value = await setStaffAvailability(!available);
            setAvailable(value.available);
          })
        }
      >
        {available ? "Pause availability" : "Become available"}
      </Button>
    </section>
  );

  const shiftCard = <StaffShiftCard onChange={(shift) => setAvailable(shift.available)} />;

  const navigate = (next: StaffView) => {
    if (next !== "plans") setPlan(null);
    setView(next);
  };

  return (
    <OrganizationWorkspace role="Staff" pages={pages} view={view} onNavigate={navigate}>
      {view === "home" && (
        <>
          {shiftCard}
          {availability}
          <h2 className="organization-section-title">Your work</h2>
          <WorkspaceShortcuts
            pages={pages.slice(1).map((item) => item.id === "plans" && consultations.length > 0
              ? { ...item, description: `${consultations.length} assigned to you. ${item.description}` }
              : item)}
            onNavigate={navigate}
          />
        </>
      )}
      {view === "plans" && (
        <>
          {shiftCard}
          {availability}
          <ConsultationWorkspace
            role="STAFF"
            items={consultations}
            plan={plan}
            busy={session.busy}
            onChange={setPlan}
            onOpen={(ownerUid) =>
              void session.perform(async () => setPlan(await openPlanSection(ownerUid, "primary_documents")))
            }
            onCompleted={() =>
              setConsultations((current) =>
                current.filter((item) => item.ownerUid !== plan?.ownerUid),
              )
            }
          />
        </>
      )}
      {view === "messages" && <OrganizationSupportInbox />}
      {view === "map" && (
        <OrganizationLiveMap
          locations={liveLocations}
          loading={locationsLoading}
          error={locationsError}
        />
      )}
      {view === "settings" && <OrganizationSettingsPanel />}
    </OrganizationWorkspace>
  );
}
