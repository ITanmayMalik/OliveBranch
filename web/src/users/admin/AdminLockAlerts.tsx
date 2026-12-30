// Admins: tells a locked tab that an alert is waiting, without saying who or where.
import { useEffect, useState } from "react";
import { emergencyPopupKey, type EmergencyAssignments } from "../../domain/EmergencyAssignment";
import { playTone } from "../../public/covers/game-audio";
import { accounts } from "../../services/AccountService";
import {
  observeEmergencyAssignments, observeEmergencyReports, type EmergencyReport,
} from "../../services/EmergencyResponseService";
import { acknowledgedEmergenciesKey, readAcknowledgedEmergencyIds } from "./AdminDashboardPage";

export default function AdminLockAlerts({ username }: { username?: string }) {
  const [waiting, setWaiting] = useState(false);
  const [reportsFailed, setReportsFailed] = useState(false);
  const [assignmentsFailed, setAssignmentsFailed] = useState(false);
  useEffect(() => {
    let active = true;
    let reports: EmergencyReport[] = [];
    let assignments: EmergencyAssignments = null;
    const stops: (() => void)[] = [];
    const heard = new Set<string>();
    // The same rule as the popup of an open tab, so every repeated alert is heard here too.
    const check = () => {
      const acknowledged = readAcknowledgedEmergencyIds(acknowledgedEmergenciesKey(username));
      const uid = accounts.lockedIdentity?.uid ?? "";
      const keys = reports.filter((report) => report.resolvedAt <= 0)
        .map(({ id }) => emergencyPopupKey(id, assignments?.[id], uid, acknowledged))
        .filter((key): key is string => key !== null);
      if (keys.some((key) => !heard.has(key))) playTone(880, 0.6, "sine", 0.3, 660);
      keys.forEach((key) => heard.add(key));
      setWaiting(keys.length > 0);
    };
    const keep = (start: Promise<() => void>, fail: () => void) => void start
      .then((stop) => { if (active) stops.push(stop); else stop(); }).catch(fail);
    const failReports = () => { if (active) setReportsFailed(true); };
    const failAssignments = () => { if (active) setAssignmentsFailed(true); };
    keep(observeEmergencyReports((rows) => {
      if (!active) return;
      setReportsFailed(false);
      reports = rows;
      check();
    }, failReports), failReports);
    keep(observeEmergencyAssignments((rows) => {
      if (!active) return;
      setAssignmentsFailed(false);
      assignments = rows;
      check();
    }, failAssignments), failAssignments);
    return () => { active = false; stops.forEach((stop) => stop()); };
  }, [username]);
  useEffect(() => {
    if (!waiting) return;
    const title = document.title;
    document.title = `(!) New alert · ${title}`;
    return () => { document.title = title; };
  }, [waiting]);
  return (
    <div role="alert">
      {waiting && <p className="form-error">New alert. Unlock to see it.</p>}
      {(reportsFailed || assignmentsFailed) && (
        <p className="form-error">This tab cannot check for alerts. Unlock it to try again.</p>
      )}
    </div>
  );
}
