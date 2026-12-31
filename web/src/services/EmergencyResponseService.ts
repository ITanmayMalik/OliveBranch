// Users & Admins: submits emergency alerts, observes active alerts/locations, opens encrypted report PDFs, and resolves or reopens requests.
import { collection, onSnapshot, query, where } from "firebase/firestore";
import { onValue, ref, set } from "firebase/database";
import { firebase } from "./AccountService";
import type {
  BrowserDocument,
  EmergencyAdminRecipient,
} from "./MediaService";
import { buildEmergencyReportPdf, type EmergencyLocationSnapshot } from "./EmergencyReportPdf";
import type { Entry, Identity, Profile } from "../domain/DomainModels";
import { parseEmergencyAssignment, type EmergencyAssignments } from "../domain/EmergencyAssignment";

export interface EmergencyReport {
  id: string;
  ownerUid: string;
  ownerName: string;
  createdAt: number;
  mediaId: string;
  status: string;
  resolvedAt: number;
  resolvedBy: string;
}

export interface AdminLiveLocation {
  uid: string;
  name: string;
  latitude: number;
  longitude: number;
  accuracy: number | null;
  updatedAt: number;
  active: boolean;
}

function toMillis(value: unknown): number {
  if (typeof value === "number" && Number.isFinite(value)) return value;
  const candidate = value as { toMillis?: () => number } | null | undefined;
  return typeof candidate?.toMillis === "function" ? candidate.toMillis() : 0;
}

export function parseEmergencyReport(
  id: string,
  data: Record<string, unknown> | undefined | null,
): EmergencyReport | null {
  if (!data) return null;
  const ownerUid = typeof data.ownerUid === "string" ? data.ownerUid.trim() : "";
  if (!ownerUid) return null;
  const ownerName =
    typeof data.ownerName === "string" && data.ownerName.trim()
      ? data.ownerName.trim()
      : ownerUid;
  const mediaId = typeof data.mediaId === "string" ? data.mediaId.trim() : "";
  const status = typeof data.status === "string" ? data.status.trim() : "";
  const resolvedBy = typeof data.resolvedBy === "string" ? data.resolvedBy.trim() : "";
  return {
    id,
    ownerUid,
    ownerName,
    createdAt: toMillis(data.createdAt),
    mediaId,
    status,
    resolvedAt: toMillis(data.resolvedAt),
    resolvedBy,
  };
}

export function parseAdminLiveLocation(
  uid: string,
  raw: unknown,
): AdminLiveLocation | null {
  if (!uid || !raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const value = raw as Record<string, unknown>;
  const latitude = typeof value.latitude === "number" ? value.latitude : Number.NaN;
  const longitude = typeof value.longitude === "number" ? value.longitude : Number.NaN;
  if (
    !Number.isFinite(latitude) ||
    !Number.isFinite(longitude) ||
    latitude < -90 ||
    latitude > 90 ||
    longitude < -180 ||
    longitude > 180
  ) {
    return null;
  }
  const updatedAt = typeof value.updatedAt === "number" && Number.isFinite(value.updatedAt) ? value.updatedAt : 0;
  if (!updatedAt) return null;
  const name =
    typeof value.name === "string" && value.name.trim() ? value.name.trim() : uid;
  // Zero means the accuracy is unknown, so no "within 0 m" is shown.
  const accuracy =
    typeof value.accuracy === "number" && Number.isFinite(value.accuracy) && value.accuracy > 0
      ? value.accuracy
      : null;
  return {
    uid,
    name,
    latitude,
    longitude,
    accuracy,
    updatedAt,
    active: value.active === true,
  };
}

export async function observeEmergencyReports(
  onUpdate: (reports: EmergencyReport[]) => void,
  onError: (message: string) => void,
): Promise<() => void> {
  const { db } = await firebase();
  return onSnapshot(
    collection(db, "emergencyReports"),
    (snapshot) => {
      const reports = snapshot.docs
        .map((doc) => parseEmergencyReport(doc.id, doc.data()))
        .filter((item): item is EmergencyReport => item !== null)
        .sort((a, b) => b.createdAt - a.createdAt);
      onUpdate(reports);
    },
    (error) => {
      onError(error instanceof Error ? error.message : "Unable to load emergency requests.");
    },
  );
}

export async function observeAdminLiveLocations(
  onUpdate: (locations: Record<string, AdminLiveLocation>) => void,
  onError: (message: string) => void,
): Promise<() => void> {
  const { rtdb } = await firebase();
  return onValue(
    ref(rtdb, "adminLiveLocations"),
    (snapshot) => {
      const next: Record<string, AdminLiveLocation> = {};
      const val = snapshot.val() as Record<string, unknown> | null;
      if (val && typeof val === "object") {
        for (const [uid, entry] of Object.entries(val)) {
          const parsed = parseAdminLiveLocation(uid, entry);
          if (parsed) next[uid] = parsed;
        }
      }
      onUpdate(next);
    },
    (error) => {
      onError(error instanceof Error ? error.message : "Unable to observe live emergency locations.");
    },
  );
}

// Admins only: who is working on each open emergency. The person who asked for help cannot read this.
export async function observeEmergencyAssignments(
  onUpdate: (assignments: NonNullable<EmergencyAssignments>) => void,
  onError: () => void,
): Promise<() => void> {
  const { db } = await firebase();
  let answered = false;
  return onSnapshot(
    query(collection(db, "emergencyResponses"), where("open", "==", true)),
    { includeMetadataChanges: true },
    (snapshot) => {
      // Rows from the cache may name the wrong person. After the first answer they mean that this may be out of date.
      if (!snapshot.metadata.fromCache) {
        answered = true;
        onUpdate(Object.fromEntries(
          snapshot.docs.map((doc) => [doc.id, parseEmergencyAssignment(doc.id, doc.data())]),
        ));
      } else if (answered) onError();
    },
    onError,
  );
}

export type EmergencyAction = "emergencyTake" | "emergencyStillWorking" | "emergencyHandBack";

// The server decides, and refuses with a reason when somebody else was first.
export async function respondToEmergency(id: string, action: EmergencyAction): Promise<void> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  await httpsCallable(functions, action)({ id });
}

export async function setEmergencyResolved(id: string, resolved: boolean): Promise<void> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  await httpsCallable(functions, resolved ? "emergencyResolve" : "emergencyReopen")({ id });
}

export async function openEmergencyReportPdf(
  identity: Identity,
  mediaId: string,
): Promise<{ document: BrowserDocument; url: string }> {
  const { loadBrowserDocumentById, openBrowserDocument } = await import("./MediaService");
  const document = await loadBrowserDocumentById(identity, mediaId);
  const url = await openBrowserDocument(document);
  return { document, url };
}

async function captureCurrentLocation(stillOpen: () => boolean): Promise<EmergencyLocationSnapshot | null> {
  if (typeof navigator === "undefined" || !navigator.geolocation?.getCurrentPosition) return null;
  if (!stillOpen()) {
    const permission = await navigator.permissions?.query({ name: "geolocation" });
    if (permission?.state !== "granted") return null;
  }

  return new Promise((resolve) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords, timestamp }) => {
        const { latitude, longitude, accuracy } = coords;
        if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
          resolve(null);
          return;
        }
        resolve({
          latitude,
          longitude,
          accuracy: Number.isFinite(accuracy) ? accuracy : null,
          timestamp: Number.isFinite(timestamp) ? timestamp : Date.now(),
        });
      },
      () => resolve(null),
      { enableHighAccuracy: true, timeout: 5500, maximumAge: 15000 },
    );
  });
}

export interface SubmitEmergencyResult {
  emergencyId: string;
  locationShared: boolean;
  pdfAttached: boolean;
}

// One step of an attempt, reported so an unfinished alert can be saved and retried.
export interface EmergencyProgress {
  alert?: "sending" | "sent";
  adminCount?: number;
  // The alert had arrived earlier and is already resolved, so nobody is alerted by it now.
  closed?: boolean;
  location?: "sent" | "unavailable" | "failed";
  pdf?: "sent" | "failed";
  // Whether the server asks for a copy of the safety plan, and later whether it was sent.
  planCopy?: boolean;
  plan?: "sent" | "failed";
}

export async function submitEmergencyAlert({
  identity,
  profile,
  entries,
  cloudMode,
  stillOpen = () => true,
  emergencyId: savedId,
  locationSent = false,
  planSent = false,
  onProgress,
}: {
  identity: Identity;
  // A retry made while locked has no profile or notes, so it cannot build the PDF.
  profile?: Profile;
  entries?: Entry[];
  cloudMode: boolean;
  stillOpen?: () => boolean;
  emergencyId?: string;
  locationSent?: boolean;
  planSent?: boolean;
  onProgress?: (step: EmergencyProgress) => Promise<void>;
}): Promise<SubmitEmergencyResult> {
  if (!cloudMode) return { emergencyId: "", locationShared: false, pdfAttached: false };

  const emergencyId = savedId ?? crypto.randomUUID();
  const [{ functions, rtdb }, { httpsCallable }] = await Promise.all([firebase(), import("firebase/functions")]);
  const start = httpsCallable<{ id: string }, { recipients?: EmergencyAdminRecipient[]; adminCount?: number; closed?: boolean; planCopy?: boolean }>(
    functions, "emergencyStart");
  await onProgress?.({ alert: "sending" });
  const { data } = await start({ id: emergencyId });
  if (data?.closed === true) {
    await onProgress?.({ closed: true });
    return { emergencyId, locationShared: false, pdfAttached: false };
  }
  await onProgress?.({
    alert: "sent",
    adminCount: typeof data?.adminCount === "number" ? data.adminCount : undefined,
    ...(data?.planCopy === true ? { planCopy: true } : {}),
  });
  // Not waited for, so it can never hold back the location or the report.
  if (data?.planCopy === true && !planSent) {
    void import("./EmergencyPlanCopy")
      .then(({ shareEmergencyPlanCopy }) => shareEmergencyPlanCopy(identity.uid, emergencyId, data.recipients ?? []))
      .catch(() => false)
      .then((sent) => onProgress?.({ plan: sent ? "sent" : "failed" }));
  }

  // Only the PDF has a deadline. A late fix still goes to administrators.
  const location = new Promise<EmergencyLocationSnapshot | null>((resolve) => {
    const timer = setTimeout(() => resolve(null), 8000);
    captureCurrentLocation(stillOpen).catch(() => null).then((coords) => {
      clearTimeout(timer);
      resolve(coords);
      if (locationSent) return;
      if (!coords) void onProgress?.({ location: "unavailable" });
      else void shareLocation(coords).then(
        () => onProgress?.({ location: "sent" }),
        () => onProgress?.({ location: "failed" }),
      );
    });
  });
  async function shareLocation(coords: EmergencyLocationSnapshot) {
    await set(ref(rtdb, "adminLiveLocations/" + identity.uid), {
      name: (profile?.fullName.trim() || profile?.username || identity.username).slice(0, 120),
      latitude: coords.latitude,
      longitude: coords.longitude,
      // The rules require a number up to 100000. Zero is read as unknown.
      accuracy: Math.min(coords.accuracy ?? 0, 100000),
      updatedAt: Date.now(),
      // The web sends one position and does not track, so it is never presented as live.
      active: false,
    });
  }
  const coords = await location;
  const locationShared = Boolean(coords);

  let pdfAttached = false;
  if (!profile || !entries) return { emergencyId, locationShared, pdfAttached };
  try {
    const recipients = Array.isArray(data?.recipients) ? data.recipients : [];
    const pdfBytes = buildEmergencyReportPdf(profile, entries, coords);
    const pdfBuffer = pdfBytes.buffer.slice(
      pdfBytes.byteOffset,
      pdfBytes.byteOffset + pdfBytes.byteLength,
    ) as ArrayBuffer;
    const pdfFile = new File([pdfBuffer], `emergency-report-${emergencyId}.pdf`, {
      type: "application/pdf",
    });
    const { uploadEmergencyReportPdf } = await import("./MediaService");
    const { jobId } = await uploadEmergencyReportPdf(pdfFile, identity, recipients);
    await httpsCallable(functions, "emergencyAttachUpload")({ id: emergencyId, jobId });
    pdfAttached = true;
  } catch {
    pdfAttached = false;
  }
  await onProgress?.({ pdf: pdfAttached ? "sent" : "failed" });

  return { emergencyId, locationShared, pdfAttached };
}
