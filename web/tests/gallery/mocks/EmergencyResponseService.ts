// Gallery only: one made-up emergency and live location.
import type { AdminLiveLocation, EmergencyReport } from "../../../src/services/EmergencyResponseService";
import { HOUR, MIN, NOW } from "./data";
export * from "../../../src/services/EmergencyResponseService";

export async function observeEmergencyReports(update: (rows: EmergencyReport[]) => void) {
  update([
    { id: "em1", ownerUid: "u-maya", ownerName: "Maya Rivers", createdAt: NOW - 4 * MIN, mediaId: "letter", status: "OPEN", resolvedAt: 0, resolvedBy: "" },
    { id: "em0", ownerUid: "u-rae", ownerName: "Rae Wilson", createdAt: NOW - 30 * HOUR, mediaId: "letter", status: "RESOLVED", resolvedAt: NOW - 28 * HOUR, resolvedBy: "u-admin" },
  ]);
  return () => {};
}
export async function observeAdminLiveLocations(update: (rows: Record<string, AdminLiveLocation>) => void) {
  update({
    "u-maya": { uid: "u-maya", name: "Maya Rivers", latitude: 53.5461, longitude: -113.4938, accuracy: 12, updatedAt: NOW - MIN, active: true },
    "u-rae": { uid: "u-rae", name: "Rae Wilson", latitude: 53.5232, longitude: -113.5263, accuracy: 30, updatedAt: NOW - 3 * HOUR, active: false },
  });
  return () => {};
}
export async function setEmergencyResolved() {}
export async function openEmergencyReportPdf() {}
export async function submitEmergencyAlert() { return { emergencyId: "gallery", locationShared: true, pdfAttached: true }; }
