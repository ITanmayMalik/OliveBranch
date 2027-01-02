// Admins: lists active and resolved emergency alerts, opens encrypted report PDFs, and displays live locations.
import { useEffect, useRef, useState } from "react";
import { AlertTriangle, CheckCircle2, Clock, ExternalLink, FileText, MapPin, RotateCcw, ShieldCheck } from "lucide-react";
import { Button, Empty } from "../../components/SharedComponents";
import {
  openEmergencyReportPdf,
  setEmergencyResolved,
  type AdminLiveLocation,
  type EmergencyReport,
} from "../../services/EmergencyResponseService";
import { isLiveLocation, locationAge, useNow } from "../../domain/LiveLocation";
import type { BrowserDocument } from "../../services/MediaService";
import { staffConsultations } from "../../services/SafetyPlanService";
import { accounts } from "../../services/AccountService";
import type { EmergencyAssignments } from "../../domain/EmergencyAssignment";
import { AdminEmergencyAssignment } from "./AdminEmergencyAssignment";
import { AdminPlanCopy } from "./AdminPlanCopy";
import { SafeMediaViewer } from "../shared/safe_app/SafeMediaViewer";
import { useSession } from "../../session/SessionProvider";

export function AdminEmergencyResponsePanel({
  alerts,
  locations,
  loading,
  error,
  onTrackOnMap,
  assignments = null,
  assignmentsFailed = false,
  onOpenPlan,
}: {
  alerts: EmergencyReport[];
  locations: Record<string, AdminLiveLocation>;
  loading: boolean;
  error: string;
  onTrackOnMap?: (ownerUid: string) => void;
  assignments?: EmergencyAssignments;
  assignmentsFailed?: boolean;
  onOpenPlan?: (ownerUid: string) => void;
}) {
  const session = useSession();
  const [tab, setTab] = useState<"active" | "resolved">("active");
  const [openingId, setOpeningId] = useState<string | null>(null);
  const [resolvingId, setResolvingId] = useState<string | null>(null);
  const [trackingUid, setTrackingUid] = useState<string | null>(null);
  const [cardErrors, setCardErrors] = useState<Record<string, string>>({});
  const [viewer, setViewer] = useState<{ document: BrowserDocument; url: string } | null>(null);

  useEffect(() => {
    const currentUrl = viewer?.url;
    return () => {
      if (currentUrl) URL.revokeObjectURL(currentUrl);
    };
  }, [viewer?.url]);

  // The server opens a plan only for the assigned administrator. The alerts never wait for this answer.
  const [assignedPlans, setAssignedPlans] = useState<string[]>([]);
  const alertOwners = alerts.map((item) => item.ownerUid).sort().join();
  useEffect(() => {
    if (!alertOwners) return;
    let current = true;
    void staffConsultations()
      .then(({ plans }) => {
        if (current) setAssignedPlans(plans.filter((plan) => plan.assigned).map((plan) => plan.ownerUid));
      })
      .catch(() => { if (current) setAssignedPlans([]); });
    return () => { current = false; };
  }, [alertOwners]);

  // Decryption can finish after the page closes, so a late report is dropped at once.
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const activeAlerts = alerts.filter((item) => item.resolvedAt <= 0);
  const resolvedAlerts = alerts.filter((item) => item.resolvedAt > 0);
  const visible = tab === "active" ? activeAlerts : resolvedAlerts;
  const now = useNow();
  const activeLiveLocations = Object.values(locations)
    .filter((point) => isLiveLocation(point, now))
    .sort((a, b) => b.updatedAt - a.updatedAt);

  async function openPdf(alert: EmergencyReport) {
    const identity = accounts.identity;
    if (!identity) {
      setCardErrors((prev) => ({ ...prev, [alert.id]: "Sign in again to open encrypted files." }));
      return;
    }
    setOpeningId(alert.id);
    setCardErrors((prev) => {
      const next = { ...prev };
      delete next[alert.id];
      return next;
    });
    try {
      const opened = await openEmergencyReportPdf(identity, alert.mediaId);
      if (!mounted.current) {
        URL.revokeObjectURL(opened.url);
        return;
      }
      setViewer(opened);
    } catch (failure) {
      setCardErrors((prev) => ({
        ...prev,
        [alert.id]: failure instanceof Error ? failure.message : "Unable to open report PDF.",
      }));
    } finally {
      setOpeningId((current) => (current === alert.id ? null : current));
    }
  }

  async function toggleResolved(alert: EmergencyReport, resolved: boolean) {
    setResolvingId(alert.id);
    setCardErrors((prev) => {
      const next = { ...prev };
      delete next[alert.id];
      return next;
    });
    try {
      await session.perform(() => setEmergencyResolved(alert.id, resolved));
    } catch (failure) {
      setCardErrors((prev) => ({
        ...prev,
        [alert.id]: failure instanceof Error ? failure.message : "Unable to update emergency status.",
      }));
    } finally {
      setResolvingId((current) => (current === alert.id ? null : current));
    }
  }

  return (
    <>
      <div className="organization-toolbar admin-heading-row">
        <div>
          <h2>Emergency alerts</h2>
          <p>
            This workspace does not dispatch emergency services.
          </p>
        </div>
        <div className="segmented admin-tabs" role="tablist" aria-label="Emergency status filter">
          <button
            type="button"
            role="tab"
            aria-selected={tab === "active"}
            onClick={() => setTab("active")}
          >
            <AlertTriangle size={16} aria-hidden="true" /> Active ({activeAlerts.length})
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === "resolved"}
            onClick={() => setTab("resolved")}
          >
            <CheckCircle2 size={16} aria-hidden="true" /> Resolved ({resolvedAlerts.length})
          </button>
        </div>
      </div>

      {error && (
        <div className="panel" role="alert">
          <p className="form-error">{error}</p>
        </div>
      )}

      {loading && alerts.length === 0 ? (
        <div className="panel" role="status">
          <p>Loading emergency requests…</p>
        </div>
      ) : visible.length === 0 ? (
        <Empty
          icon={CheckCircle2}
          title={
            tab === "active"
              ? "No active emergency alerts"
              : "No resolved emergency alerts"
          }
        >
          {tab === "active"
            ? "New requests appear here right away."
            : "Resolved alerts stay here and can be reopened."}
        </Empty>
      ) : (
        <div className="admin-grid">
          {visible.map((alert) => {
            const isResolved = alert.resolvedAt > 0;
            const livePoint = locations[alert.ownerUid];
            const trackingOpen = trackingUid === alert.ownerUid;
            const mapUrl = livePoint
              ? `https://www.openstreetmap.org/?mlat=${livePoint.latitude}&mlon=${livePoint.longitude}#map=16/${livePoint.latitude}/${livePoint.longitude}`
              : "";
            return (
              <article
                key={alert.id}
                className="panel admin-alert"
                data-urgent={!isResolved}
              >
                <div className="admin-alert-head">
                  <div>
                    <h3>{alert.ownerName}</h3>
                    {alert.createdAt > 0 && (
                      <small>
                        <Clock size={13} aria-hidden="true" />{" "}
                        {new Date(alert.createdAt).toLocaleString()}
                      </small>
                    )}
                  </div>
                  <span className="admin-chip" data-tint={isResolved ? "mint" : "rose"}>
                    {isResolved ? (
                      <>
                        <CheckCircle2 size={13} aria-hidden="true" /> Resolved
                      </>
                    ) : (
                      <>
                        <AlertTriangle size={13} aria-hidden="true" /> Emergency
                      </>
                    )}
                  </span>
                </div>

                {!isResolved && (
                  <AdminEmergencyAssignment alertId={alert.id} assignments={assignments} failed={assignmentsFailed} />
                )}

                <div className="admin-alert-actions">
                  <Button
                    variant={isResolved ? "outline" : ""}
                    aria-expanded={onTrackOnMap ? undefined : trackingOpen}
                    onClick={() => {
                      if (onTrackOnMap) onTrackOnMap(alert.ownerUid);
                      else setTrackingUid((cur) => (cur === alert.ownerUid ? null : alert.ownerUid));
                    }}
                  >
                    <MapPin size={16} aria-hidden="true" />{" "}
                    {onTrackOnMap || !trackingOpen ? "Track live location" : "Hide live location"}
                  </Button>

                  {alert.mediaId ? (
                    <Button
                      variant="outline"
                      disabled={openingId === alert.id}
                      onClick={() => void openPdf(alert)}
                    >
                      <FileText size={16} aria-hidden="true" />{" "}
                      {openingId === alert.id ? "Opening PDF…" : "Open report PDF"}
                    </Button>
                  ) : (
                    <p className="admin-waiting">Waiting for report PDF upload…</p>
                  )}

                  {!isResolved && <AdminPlanCopy alertId={alert.id} />}
                  {!isResolved && onOpenPlan && assignedPlans.includes(alert.ownerUid) && (
                    <Button variant="outline" disabled={session.busy} onClick={() => onOpenPlan(alert.ownerUid)}>
                      <ShieldCheck size={16} aria-hidden="true" /> Read safety plan
                    </Button>
                  )}

                  <Button
                    variant="outline"
                    disabled={resolvingId === alert.id || session.busy}
                    onClick={() => void toggleResolved(alert, !isResolved)}
                  >
                    {isResolved ? (
                      <>
                        <RotateCcw size={15} aria-hidden="true" /> Reopen
                      </>
                    ) : (
                      <>
                        <CheckCircle2 size={15} aria-hidden="true" /> Mark as resolved
                      </>
                    )}
                  </Button>
                </div>

                {cardErrors[alert.id] && (
                  <p role="alert" className="form-error">{cardErrors[alert.id]}</p>
                )}

                {trackingOpen && (
                  <div className="admin-location">
                    {livePoint ? (
                      <>
                        <p>
                          <strong>{isLiveLocation(livePoint, now) ? "Live sharing active" : "Last known location"}</strong>
                          {!isLiveLocation(livePoint, now) && ` · ${locationAge(livePoint.updatedAt, now)}`}
                          {" · "}
                          Updated {new Date(livePoint.updatedAt).toLocaleString()}
                        </p>
                        <p>
                          Coordinates: {livePoint.latitude.toFixed(5)}, {livePoint.longitude.toFixed(5)}
                          {livePoint.accuracy !== null ? ` (±${Math.round(livePoint.accuracy)} m)` : ""}
                        </p>
                        <a
                          className="text-link"
                          href={mapUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                        >
                          Open in OpenStreetMap <ExternalLink size={14} aria-hidden="true" />
                        </a>
                      </>
                    ) : (
                      <p>No live location shared yet for this account.</p>
                    )}
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}

      {activeLiveLocations.length > 0 && (
        <section className="panel">
          <h2>Active emergency live locations ({activeLiveLocations.length})</h2>
          <div className="admin-grid">
            {activeLiveLocations.map((point) => (
              <div key={point.uid} className="admin-location">
                <p>
                  <strong>{point.name}</strong> · Updated {new Date(point.updatedAt).toLocaleTimeString()}
                </p>
                <p>
                  {point.latitude.toFixed(5)}, {point.longitude.toFixed(5)}
                  {point.accuracy !== null ? ` (±${Math.round(point.accuracy)} m)` : ""}
                </p>
                <a
                  className="text-link"
                  href={`https://www.openstreetmap.org/?mlat=${point.latitude}&mlon=${point.longitude}#map=16/${point.latitude}/${point.longitude}`}
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  Open in OpenStreetMap <ExternalLink size={14} aria-hidden="true" />
                </a>
                {onTrackOnMap && (
                  <div>
                    <Button variant="outline" onClick={() => onTrackOnMap(point.uid)}>
                      <MapPin size={15} aria-hidden="true" /> Focus on live map
                    </Button>
                  </div>
                )}
              </div>
            ))}
          </div>
        </section>
      )}

      {viewer && (
        <SafeMediaViewer
          document={viewer.document}
          url={viewer.url}
          onClose={() => setViewer(null)}
        />
      )}
    </>
  );
}
