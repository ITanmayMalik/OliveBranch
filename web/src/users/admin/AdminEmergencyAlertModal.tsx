// Admins: interrupts any page with the newest emergency that has not been acknowledged.
import { AlertTriangle, Clock, ExternalLink, FileText, MapPin } from "lucide-react";
import { Button, Modal } from "../../components/SharedComponents";
import type { AdminLiveLocation, EmergencyReport } from "../../services/EmergencyResponseService";
import { isLiveLocation, locationAge, useNow } from "../../domain/LiveLocation";
import type { EmergencyAssignments } from "../../domain/EmergencyAssignment";
import { AdminEmergencyAssignment } from "./AdminEmergencyAssignment";
import { openStreetMapUrl } from "../shared/OrganizationLiveMapModel";

export function AdminEmergencyAlertModal({
  alert,
  livePoint,
  activeCount,
  onDismiss,
  onTrack,
  onOpenResponse,
  assignments = null,
  assignmentsFailed = false,
  onResolve,
}: {
  alert: EmergencyReport;
  livePoint: AdminLiveLocation | null;
  activeCount: number;
  onDismiss: () => void;
  onTrack: () => void;
  onOpenResponse: () => void;
  assignments?: EmergencyAssignments;
  assignmentsFailed?: boolean;
  onResolve?: () => Promise<void>;
}) {
  const now = useNow();
  return (
    <Modal title="Emergency response alert" onClose={onDismiss}>
      <div className="emergency-alert-modal" data-testid="admin-emergency-alert-modal">
        <div className="admin-alert-banner">
          <div className="admin-alert-meta">
            <span className="admin-alert-pill">
              <AlertTriangle size={14} aria-hidden="true" /> Emergency
            </span>
            {activeCount > 1 && <span>1 of {activeCount} active</span>}
          </div>
          <h3>{alert.ownerName}</h3>
          {alert.createdAt > 0 && (
            <small>
              <Clock size={13} aria-hidden="true" /> {new Date(alert.createdAt).toLocaleString()}
            </small>
          )}
        </div>

        <AdminEmergencyAssignment alertId={alert.id} assignments={assignments} failed={assignmentsFailed}
          onTaken={onOpenResponse} onResolve={onResolve} />

        <div className="admin-location">
          {livePoint ? (
            <>
              <p className="admin-alert-meta">
                <span
                  className={`org-map-dot ${isLiveLocation(livePoint, now) ? "live" : "last-known"}`}
                  aria-hidden="true"
                />
                <strong>{isLiveLocation(livePoint, now) ? "Live sharing active" : "Last known location"}</strong>
                {!isLiveLocation(livePoint, now) && <span>· {locationAge(livePoint.updatedAt, now)}</span>}
                <span>· Updated {new Date(livePoint.updatedAt).toLocaleString()}</span>
              </p>
              <p>
                Coordinates: {livePoint.latitude.toFixed(5)}, {livePoint.longitude.toFixed(5)}
                {livePoint.accuracy !== null ? ` (±${Math.round(livePoint.accuracy)} m)` : ""}
              </p>
              <a
                className="text-link"
                href={openStreetMapUrl(livePoint.latitude, livePoint.longitude)}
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

        <p className="help-note">This workspace does not dispatch emergency services.</p>

        <div className="admin-alert-buttons">
          <Button onClick={onTrack}>
            <MapPin size={16} aria-hidden="true" /> Track live location
          </Button>
          <Button variant="outline" onClick={onOpenResponse}>
            <FileText size={16} aria-hidden="true" /> Review emergency response
          </Button>
          <Button variant="quiet" onClick={onDismiss}>
            Dismiss
          </Button>
        </div>
      </div>
    </Modal>
  );
}
