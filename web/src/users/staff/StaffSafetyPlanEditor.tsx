// Staff: lets staff edit a user safety plan during consultation.
import { useCallback, useEffect, useRef, useState } from "react";
import { Button } from "../../components/SharedComponents";
import { accounts } from "../../services/AccountService";
import { completePlans, observeSafetyAccess, openPlanSection, planAccessEnded, readSafetyChecklist, safetyChecklistText, safetySectionLabels, safetySections, saveField, sealedNotice, writeSafetyChecklist, type SafetyPlan } from "../../services/SafetyPlanService";
import KeyChangeWarning from "../shared/safe_app/KeyChangeWarning";
import { observeBrowserDocuments, openBrowserDocument, type BrowserDocument } from "../../services/MediaService";
import { useSession } from "../../session/SessionProvider";
import { SafeMediaViewer } from "../shared/safe_app/SafeMediaViewer";
import { SectionBadge, sectionTint } from "../shared/safe_app/SafetyPlanPage";

const connectionLost = "Unable to load this section. Check your connection.";

interface SafetyPlanEditorProps {
  plan: SafetyPlan;
  onChange: (plan: SafetyPlan | null) => void;
  onCompleted?: () => void;
}

export default function SafetyPlanEditor({ plan, onChange, onCompleted }: SafetyPlanEditorProps) {
  const session = useSession();
  const identity = accounts.identity;
  const [drafts, setDrafts] = useState<Record<string, { key: string; itemId: string; text: string; revision: number; baseValue: string }>>({});
  const lastAttempt = useRef<{ draftKey: string; text: string } | null>(null);
  const retryAccepted = useRef(false);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  const [documents, setDocuments] = useState<BrowserDocument[]>([]);
  const [viewer, setViewer] = useState<{ document: BrowserDocument; url: string } | null>(null);
  const [feedback, setFeedback] = useState("");
  const [kind, setKind] = useState<"primary" | "backup">("primary");
  // One section is open at a time, so the owner's list names exactly what was opened.
  const [section, setSection] = useState<string>("documents");
  const openKey = `${kind}_${section}`;
  const [loadedKey, setLoadedKey] = useState("");
  const readOnly = Boolean(plan.emergencyUntil);
  const latest = useRef({ plan, openKey, loadedKey });
  latest.current = { plan, openKey, loadedKey };
  useEffect(() => setDrafts({}), [plan.ownerUid]);
  const request = useRef(0);
  const refresh = useCallback(async () => {
    const token = ++request.current;
    const { plan: { ownerUid }, openKey: key } = latest.current;
    try {
      const next = await openPlanSection(ownerUid, key);
      if (!mounted.current || token !== request.current) return;
      // Sections opened earlier stay only until their last edit is saved. They are not shown again without an opening.
      onChange({ ...next, fields: { ...latest.current.plan.fields, ...next.fields } });
      setLoadedKey(key);
      setFeedback((current) => current === connectionLost ? "" : current);
    } catch (error) {
      if (!mounted.current || token !== request.current) return;
      if (planAccessEnded(error)) onChange(null);
      else setFeedback(connectionLost);
    }
  }, [onChange]);
  useEffect(() => {
    setLoadedKey("");
    void refresh();
  }, [plan.ownerUid, openKey, refresh]);
  // The access marker carries no plan content. It only says that something changed.
  useEffect(() => {
    if (!identity) return;
    let active = true;
    let first = true;
    let stop: (() => void) | undefined;
    void observeSafetyAccess(identity.uid, () => {
      if (active && !first) void refresh();
      first = false;
    }, () => undefined).then((cleanup) => { if (active) stop = cleanup; else cleanup(); }).catch(() => undefined);
    return () => { active = false; stop?.(); };
  }, [identity?.uid, refresh]);
  useEffect(() => {
    if (!plan.emergencyUntil) return;
    // This computer's clock can be wrong, so the wait stays between one minute and the full 30 minutes.
    const wait = Math.min(30 * 60_000, Math.max(60_000, plan.emergencyUntil - Date.now()));
    const timer = window.setTimeout(() => onChange(null), wait);
    return () => window.clearTimeout(timer);
  }, [plan.emergencyUntil, onChange]);
  const saveSection = async (key: string, value: string, revision?: number, baseValue?: string) => {
    const result = await saveField(plan, key, value, revision, baseValue, true);
    // A refresh that started before this save would bring back the older text.
    request.current++;
    if (!mounted.current) return;
    onChange({ ...latest.current.plan, ...result.plan, fields: { ...latest.current.plan.fields, ...result.plan.fields } });
    if (latest.current.openKey !== key || latest.current.loadedKey !== key) void refresh();
    setFeedback(result.conflicts.length ? "The plan owner will resolve the conflicting edit." : "");
  };
  useEffect(() => {
    if (!identity) return;
    let active = true;
    let stop: (() => void) | undefined;
    const failed = () => { if (active) setFeedback("Unable to load documents."); };
    void observeBrowserDocuments(identity, (rows) => { if (active) setDocuments(rows); }, failed)
      .then((cleanup) => { if (active) stop = cleanup; else cleanup(); }).catch(failed);
    return () => { active = false; stop?.(); };
  }, [identity?.uid]);
  useEffect(() => {
    if (viewer) return () => URL.revokeObjectURL(viewer.url);
  }, [viewer]);
  useEffect(() => {
    if (viewer && !documents.some((file) => file.id === viewer.document.id && file.approved)) setViewer(null);
  }, [viewer, documents]);
  const saveStep = async (key: string, itemId: string, change: { text?: string; checked?: boolean }, revision?: number, baseValue?: string) => {
    const items = readSafetyChecklist(plan.fields[key]?.value ?? "");
    const item = items.find((row) => row.id === itemId);
    if (!item) throw new Error("This step was removed. Review the updated plan.");
    await saveSection(key, writeSafetyChecklist(
      items.map((current) => current.id === itemId ? { ...current, ...change } : current),
    ), revision, baseValue);
    setDrafts((current) => {
      if (current[`${key}:${itemId}`]?.text !== change.text) return current;
      const next = { ...current };
      delete next[`${key}:${itemId}`];
      return next;
    });
  };
  useEffect(() => {
    if (session.busy) return;
    const next = Object.entries(drafts).find(([key, draft]) =>
      lastAttempt.current?.draftKey !== key || lastAttempt.current.text !== draft.text,
    );
    if (!next) { retryAccepted.current = false; return; }
    const [draftKey, draft] = next;
    const timer = window.setTimeout(() => {
      retryAccepted.current = false;
      lastAttempt.current = { draftKey, text: draft.text };
      void session.perform(() => saveStep(draft.key, draft.itemId, { text: draft.text }, draft.revision, draft.baseValue));
    }, retryAccepted.current ? 0 : 800); // Each save is one line in the owner's list, so typing is not saved letter by letter.
    return () => window.clearTimeout(timer);
  }, [drafts, plan, session.busy]);
  const sections = [...safetySections, ...(plan.olderSections ?? [])
    .filter((key) => key.startsWith(kind + "_")).map((key) => key.slice(kind.length + 1))];
  return (
    <section className="panel safety-plan-group consultation-editor">
      <h2>{plan.ticketNumber !== undefined && plan.ticketNumber >= 0 ? "Consult Ticket #" + plan.ticketNumber : "Consult Ticket"}</h2>
      {identity && <KeyChangeWarning plan={plan} viewerUid={identity.uid} onAccepted={() => {
        lastAttempt.current = null;
        retryAccepted.current = true;
        setDrafts(current => ({ ...current }));
      }} />}
      <p className="help-note">{readOnly
        ? `Emergency read, read only until ${new Date(plan.emergencyUntil!).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}. This person can see your name, your reason and each section you open.`
        : "This person can see your name and each section you open or change."}</p>
      <div className="safety-workspace">
        <div className="safety-workspace-nav">
          <div className="safety-plan-tabs" aria-label="Safety plans" role="group" data-kind={kind}>
            {(["primary", "backup"] as const).map((planKind) => (
              <button key={planKind} type="button" aria-pressed={planKind === kind} onClick={() => {
                setKind(planKind);
                if (!(safetySections as readonly string[]).includes(section)) setSection("documents");
              }}>
                {planKind === "primary" ? "Primary plan" : "Backup plan"}
              </button>
            ))}
          </div>
          <nav className="safety-section-links" aria-label="Jump to a checklist">
            {sections.map((name) => (
              <button key={name} type="button" className="chip" aria-current={name === section ? "true" : undefined}
                onClick={() => setSection(name)}>{safetySectionLabels[name]}</button>
            ))}
          </nav>
        </div>
        <div className="safety-checklist-stack">
          {loadedKey !== openKey && <p role="status">Opening section…</p>}
          {loadedKey === openKey && [section].map((section) => {
            const key = openKey;
            const field = plan.fields[key];
            const items = readSafetyChecklist(field?.value ?? "");
            const fixed = readOnly || field?.locked === true;
            return (
              <fieldset className="safety-checklist" key={key} id={"consultation-" + kind + "-" + section} tabIndex={-1}
                data-tint={sectionTint(section)}>
                <legend><SectionBadge section={section} /><span>{safetySectionLabels[section]}</span></legend>
                <p className="safety-progress">
                  {field?.locked ? "Encrypted" : `${items.filter((item) => item.checked).length} of ${items.length} prepared`}
                </p>
                {field?.locked && <p className="help-note">{sealedNotice()}</p>}
                {items.map((item) => {
                  const draftKey = `${key}:${item.id}`;
                  const draft = drafts[draftKey];
                  return <div key={item.id}>
                    <label className="safety-checklist-row">
                      <input type="checkbox" checked={item.checked} disabled={session.busy || fixed}
                        aria-label={`Complete ${item.text}`} onChange={(event) => {
                          const checked = event.currentTarget.checked;
                          void session.perform(() => saveStep(key, item.id, { checked }));
                        }} />
                      {item.id.startsWith("trusted-contact:") ? (
                        <span className={item.checked ? "completed" : ""}>{safetyChecklistText(item)}</span>
                      ) : (
                      <input type="text" className={item.checked ? "completed" : ""} value={draft?.text ?? item.text} maxLength={1000}
                        aria-label={`${kind} ${section} step`} readOnly={session.busy || fixed}
                        onChange={(event) => {
                          lastAttempt.current = null;
                          const text = event.currentTarget.value;
                          setDrafts((current) => ({ ...current, [draftKey]: {
                            key, itemId: item.id, text, revision: draft?.revision ?? field.revision,
                            baseValue: draft?.baseValue ?? field.value,
                          } }));
                        }}
                        onBlur={() => {
                          if (session.busy) return;
                          if (draft && draft.text !== item.text) {
                            void session.perform(() => saveStep(key, item.id, { text: draft.text }, draft.revision, draft.baseValue));
                          }
                          else if (draft) setDrafts((current) => {
                            const next = { ...current };
                            delete next[draftKey];
                            return next;
                          });
                        }} />
                      )}
                    </label>
                    {(item.attachmentIds ?? []).map((id) => {
                      const document = documents.find((file) => file.id === id && file.ownerUid === plan.ownerUid);
                      return document?.approved ? <button key={id} type="button" className="text-link" disabled={session.busy}
                        onClick={() => void session.perform(async () => {
                          const url = await openBrowserDocument(document);
                          if (mounted.current) setViewer({ document, url });
                          else URL.revokeObjectURL(url);
                        })}>{document.name}</button> : <span key={id}>Document unavailable</span>;
                    })}
                  </div>;
                })}
                {!fixed && <Button variant="outline" disabled={session.busy || items.length >= 80}
                  onClick={() => void session.perform(() => saveSection(key, writeSafetyChecklist([
                    ...items, { id: crypto.randomUUID(), text: "", checked: false },
                  ])))}>Add step</Button>}
              </fieldset>
            );
          })}
        </div>
      </div>
      {feedback && <p className="status-banner" role="status">{feedback}</p>}
      {identity?.role === "STAFF" && plan.staffUid === identity.uid && plan.consultationConversationId && (
        <Button disabled={session.busy || Object.keys(drafts).length > 0} onClick={() => void session.perform(async () => {
          await completePlans(plan.consultationConversationId!);
          onChange(null);
          onCompleted?.();
        })}>Mark complete</Button>
      )}
      {viewer && <SafeMediaViewer {...viewer} onClose={() => setViewer(null)} />}
    </section>
  );
}
