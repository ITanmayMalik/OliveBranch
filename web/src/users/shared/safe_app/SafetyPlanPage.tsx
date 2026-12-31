// All safe-app roles: shows and edits safety plans for allowed roles.
import { useEffect, useRef, useState } from "react";
import {
  Backpack, Car, Check, ChevronRight, FileText, Heart, House, Package, Paperclip, Plus, ShieldCheck, UserRound, Users, Wallet,
} from "lucide-react";
import { Button, Empty, Modal } from "../../../components/SharedComponents";
import { accounts, cloudMode } from "../../../services/AccountService";
import {
  consultation,
  keepPlanSealed,
  loadPlan,
  observePlan,
  observeSafetyAccess,
  planMediaRecipients,
  resolvePlanConflict,
  readSafetyChecklist,
  safetyChecklistConflictPreview,
  safetyChecklistText,
  safetySections,
  olderSafetySections,
  safetySectionLabels,
  saveField,
  sealedNotice,
  sharedPlans,
  sharePlanWithContacts,
  writeSafetyChecklist,
  type SafetyChecklistItem,
  type SafetyPlan as Plan,
} from "../../../services/SafetyPlanService";
import KeyChangeWarning from "./KeyChangeWarning";
import { useSession } from "../../../session/SessionProvider";
import {
  observeBrowserDocuments,
  observeDocumentRecipientDevices,
  openBrowserDocument,
  shareBrowserPlanDocument,
  uploadBrowserDocument,
  type BrowserDocument,
} from "../../../services/MediaService";
import { SafeMediaViewer } from "./SafeMediaViewer";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";
import { GoldCard } from "./GoldCard";
import { PlanAccessPanel } from "./PlanAccessPanel";
import { subscribeSocial, type Friend } from "../../../services/MessagingService";
import { useWalkthroughAction } from "./WalkthroughCoachmark";

// Changes a safety-plan field key into a readable section label.
const label = (value: string) =>
  safetySectionLabels[value] ?? value.replace(
    /(^|_)(\w)/g,
    (_, space, letter) => `${space ? " " : ""}${letter.toUpperCase()}`,
  );
// Short names used by the section tabs.
const tabLabel = (section: string) =>
  section === "documents" ? "Documents" : section === "grab" ? "Quick-grab" : label(section);
// Each topic keeps the phone's icon, colour and badge shape.
const sectionMarks: Record<string, [typeof Heart, Tint, Shape]> = {
  documents: [FileText, "sun", "cookie"],
  grab: [Backpack, "rose", "clover"],
  destination: [House, "sky", "flower"],
  travel: [Car, "mint", "cookie"],
  contacts: [Users, "lilac", "square"],
  finances: [Wallet, "sun", "cookie"],
  aftercare: [Heart, "rose", "clover"],
  essentials: [Package, "sun", "cookie"],
  dependants: [Users, "lilac", "square"],
};
export const sectionTint = (section: string): Tint => sectionMarks[section]?.[1] ?? "mint";
export function SectionBadge({ section }: { section: string }) {
  const [Icon, tint, shape] = sectionMarks[section] ?? [Heart, "mint", "cookie"];
  return <ShapeMark shape={shape} tint={tint} solid><Icon size={18} /></ShapeMark>;
}
// An answer open in the question sheet. The text it started from shows whether someone else changed the step.
type OpenAnswer = {
  openId: string;
  key: string;
  section: string;
  itemId: string;
  text: string;
  originalText: string;
  isNew: boolean;
  error?: string;
};
export default function SafetyPlan() {
  const session = useSession();
  const identity = accounts.identity;
  const [plan, setPlan] = useState<Plan | null>(null);
  const [edit, setEdit] = useState<OpenAnswer | null>(null);
  const [activeSection, setActiveSection] = useState("");
  const answerRef = useRef<HTMLTextAreaElement>(null);
  // Slow saves and uploads finish later, so they read the newest plan and check the page is still open.
  const planRef = useRef(plan);
  planRef.current = plan;
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  const [feedback, setFeedback] = useState("");
  const [activeKind, setActiveKind] = useState<"primary" | "backup">("primary");
  const wt = useWalkthroughAction();
  useEffect(() => {
    if (wt.action === "plan_primary") setActiveKind("primary");
    else if (wt.action === "plan_backup") setActiveKind("backup");
  }, [wt.stepId, wt.action]);
  const editable = identity?.role === "USER";
  const [documents, setDocuments] = useState<BrowserDocument[]>([]);
  const [viewer, setViewer] = useState<{ document: BrowserDocument; url: string } | null>(null);
  const [documentError, setDocumentError] = useState("");
  const [sharedOwnerUid, setSharedOwnerUid] = useState("");
  const [sharedOwners, setSharedOwners] = useState<Awaited<ReturnType<typeof sharedPlans>>>([]);
  const [friends, setFriends] = useState<Friend[]>([]);
  const [selectedContacts, setSelectedContacts] = useState<string[]>([]);
  const [localConflict, setLocalConflict] = useState<{ key: string; mine: string } | null>(null);
  const [keepMine, setKeepMine] = useState(false);
  // A conflict that cannot be opened here is kept for a device that can.
  const remoteConflictKey = Object.keys(plan?.pendingConflicts ?? {}).find((key) =>
    !plan?.fields[key]?.locked && !plan?.pendingConflicts?.[key]?.locked);
  const conflictKey = localConflict?.key ?? remoteConflictKey;
  useEffect(() => setKeepMine(false), [conflictKey, plan?.pendingConflicts?.[conflictKey ?? ""]?.mutationId]);

  useEffect(() => {
    if (!identity || !cloudMode) return;
    let active = true;
    let stop: (() => void) | undefined;
    setDocuments([]);
    setDocumentError("");
    const failed = () => {
      if (active) setDocumentError("Unable to load your documents.");
    };
    void observeBrowserDocuments(identity, (files) => {
      if (active) {
        setDocuments(files);
        setDocumentError("");
      }
    }, failed).then((unsubscribe) => {
      if (active) stop = unsubscribe;
      else unsubscribe();
    }).catch(failed);
    return () => {
      active = false;
      stop?.();
    };
  }, [identity?.uid]);

  useEffect(() => {
    if (!viewer) return;
    return () => URL.revokeObjectURL(viewer.url);
  }, [viewer]);
  useEffect(() => {
    if (viewer && !documents.some((file) => file.id === viewer.document.id && file.approved)) setViewer(null);
  }, [documents, viewer]);
  useEffect(() => {
    if (!identity || !cloudMode || editable) return;
    let active = true;
    let stop: (() => void) | undefined;
    let request = 0;
    const refresh = () => {
      const token = ++request;
      void sharedPlans().then((plans) => {
        if (!active || token !== request) return;
        setSharedOwners(plans);
        setSharedOwnerUid((uid) => plans.some((item) => item.ownerUid === uid) ? uid : plans[0]?.ownerUid ?? "");
        setFeedback(plans.length ? "" : "No safety plan is currently shared with you.");
      }).catch(() => { if (active) setFeedback("Unable to load shared plans."); });
    };
    refresh();
    void observeSafetyAccess(identity.uid, refresh, () => undefined).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    });
    return () => { active = false; stop?.(); };
  }, [identity?.uid, editable]);
  useEffect(() => {
    if (!identity || !cloudMode || !editable) return;
    let active = true;
    let stop: (() => void) | undefined;
    void subscribeSocial(identity.uid, (value) => {
      if (active) setFriends(value.friends);
    }, () => undefined).then((cleanup) => {
      if (active) stop = cleanup;
      else cleanup();
    }).catch(() => undefined);
    return () => { active = false; stop?.(); };
  }, [identity?.uid, editable]);
  // Encrypts, or wraps for new readers, whenever the owner's plan changes.
  useEffect(() => {
    if (!editable || !cloudMode || !plan || plan.ownerUid !== identity?.uid) return;
    void keepPlanSealed(plan).then((next) => {
      // A newer snapshot may have arrived meanwhile. It arrives again through the listener.
      if (next && mounted.current && planRef.current === plan) setPlan(next);
    });
  }, [plan, editable, identity?.uid]);
  const sharedContacts = JSON.stringify(plan?.safeContactUids ?? []);
  useEffect(() => setSelectedContacts(plan?.safeContactUids ?? []), [sharedContacts]);
  const attachedIds = plan ? [...new Set(Object.values(plan.fields).flatMap((field) =>
    readSafetyChecklist(field.value).flatMap((item) => item.attachmentIds ?? []),
  ))] : [];
  const attachmentScope = JSON.stringify([attachedIds, plan?.staffUid, plan?.safeContactUids]);
  useEffect(() => {
    if (!editable || !identity || !attachedIds.length) return;
    let active = true;
    let stop: (() => void) | undefined;
    let timer: number | undefined;
    void planMediaRecipients().then(async (recipients) => {
      if (!active || !recipients.length) return;
      const share = () => {
        if (!active) return;
        window.clearTimeout(timer);
        timer = window.setTimeout(() => {
          void Promise.allSettled(attachedIds.map((id) => shareBrowserPlanDocument(id, identity, recipients)))
            .then((results) => {
              if (active && results.some((result) => result.status === "rejected")) {
                setDocumentError("Unable to share one or more attached documents.");
              }
            });
        }, 100);
      };
      share();
      const cleanup = await observeDocumentRecipientDevices(recipients, share);
      if (active) stop = cleanup;
      else cleanup();
    }).catch(() => { if (active) setDocumentError("Unable to share one or more attached documents."); });
    return () => {
      active = false;
      window.clearTimeout(timer);
      stop?.();
    };
  }, [editable, identity?.uid, attachmentScope]);
  // Copy new plan data into the editor without replacing unsaved typing.
  useEffect(() => {
    if (!cloudMode || !identity) return;
    let live = true;
    let stop: (() => void) | undefined;
    const ownerUid = editable ? identity.uid : sharedOwnerUid;
    setPlan(null);
    setViewer(null);
    setLocalConflict(null);
    setEdit(null);
    if (!ownerUid) return;
    void loadPlan(ownerUid, editable && Boolean(session.profile?.affectedNames.trim()))
      .then(async (value) => {
        if (!live) return;
        setPlan(value);
        const cleanup = await observePlan(
          value.ownerUid,
          (remote) => {
            if (live) setPlan(remote);
          },
          (error) => {
            if (!live) return;
            setFeedback(error.message);
            if (!editable) {
              setPlan(null);
              setViewer(null);
              setEdit(null);
            }
          },
        );
        if (live) stop = cleanup;
        else cleanup();
      })
      .catch((error) => {
        if (live)
          setFeedback(
            error instanceof Error ? error.message : "Unable to open the plan.",
          );
      });
    return () => {
      live = false;
      stop?.();
    };
  }, [identity?.uid, sharedOwnerUid, editable, session.profile?.affectedNames]);
  const updateSection = async (
    key: string,
    items: SafetyChecklistItem[],
    message: string,
    revision?: number,
    baseValue?: string,
  ) => {
    const latest = planRef.current;
    if (!latest) return;
    const value = writeSafetyChecklist(items);
    if (value.length > 4000) throw new Error("This section is full. Remove a step or document before adding more.");
    const { plan: next, conflicts, conflictValues } = await saveField(latest, key, value, revision, baseValue);
    planRef.current = next;
    setPlan(next);
    if (conflicts.includes(key) && next.fields[key]?.value !== value) {
      setLocalConflict({ key, mine: conflictValues?.[key] ?? value });
      return;
    }
    setFeedback(message);
    return next;
  };

  // A slow save must not close or mark a sheet that was opened after it started.
  const closeAnswer = (openId: string) => setEdit((current) => current?.openId === openId ? null : current);
  // Errors are repeated inside the sheet because the page banner is hidden behind it.
  const sheetAction = (work: () => Promise<void>) => {
    const openId = edit?.openId;
    const mark = (error?: string) =>
      setEdit((current) => current && current.openId === openId ? { ...current, error } : current);
    mark();
    void session.perform(async () => {
      try {
        await work();
      } catch (error) {
        mark(error instanceof Error && error.message.startsWith("This section is full")
          ? error.message : "Not saved. Try again.");
        throw error;
      }
    });
  };

  useEffect(() => {
    if (!edit?.isNew) return;
    const timer = window.setTimeout(() => answerRef.current?.focus(), 0);
    return () => window.clearTimeout(timer);
  }, [edit?.itemId]);

  if (!cloudMode)
    return (
      <section className="panel safety-plan-empty">
        <Empty title="Safety plans use your shared account.">
          Connect this browser to Firebase to sync with the phone app.
        </Empty>
      </section>
    );
  if (!plan)
    return (
      <Empty title={!editable && feedback ? feedback : "Opening safety plans…"}>
        {editable && feedback ? feedback : null}
      </Empty>
    );

  const changeAttachment = async (
    key: string, itemId: string, documentId: string, attach: boolean,
  ) => {
    const items = readSafetyChecklist(planRef.current?.fields[key]?.value ?? "");
    await updateSection(key, items.map((item) => {
      if (item.id !== itemId) return item;
      const attachmentIds = (item.attachmentIds ?? []).filter((id) => id !== documentId);
      const excludedAttachmentIds = (item.excludedAttachmentIds ?? []).filter((id) => id !== documentId);
      return {
        ...item,
        attachmentIds: attach ? [...attachmentIds, documentId].slice(-80) : attachmentIds,
        excludedAttachmentIds: attach ? excludedAttachmentIds : [...excludedAttachmentIds, documentId].slice(-80),
      };
    }), attach ? "Document attached." : "Document removed from this step.");
  };

  const attachmentsFor = (key: string, item: SafetyChecklistItem) => {
    const tag = ("safety-plan:" + key + ":" + item.id).slice(0, 80);
    return [...new Set([
      ...(item.attachmentIds ?? []),
      ...documents.filter((file) => file.tags?.includes(tag)).map((file) => file.id),
    ])].filter((id) => !item.excludedAttachmentIds?.includes(id));
  };
  const documentLink = (id: string) => {
    const document = documents.find((file) => file.id === id && file.ownerUid === plan.ownerUid);
    return document?.approved ? (
      <button type="button" className="text-link" disabled={session.busy}
        onClick={() => void session.perform(async () => {
          const url = await openBrowserDocument(document);
          if (mounted.current) setViewer({ document, url });
          else URL.revokeObjectURL(url);
        })}>
        {document.name}
      </button>
    ) : <span>{document?.name ?? "Document unavailable"}</span>;
  };
  const openAnswer = (key: string, section: string, item: SafetyChecklistItem, isNew = false) => {
    setEdit({
      openId: crypto.randomUUID(), key, section, itemId: item.id,
      text: item.text, originalText: item.text, isNew,
    });
  };
  const saveAnswer = () => {
    if (!edit) return;
    const field = plan.fields[edit.key];
    const latest = readSafetyChecklist(field?.value ?? "");
    const current = latest.find((item) => item.id === edit.itemId);
    if (!edit.isNew && (edit.text === edit.originalText || current?.text === edit.text)) {
      setEdit(null);
      return;
    }
    const items = current
      ? latest.map((item) => item.id === edit.itemId ? { ...item, text: edit.text } : item)
      : [...latest, { id: edit.itemId, text: edit.text, checked: false }];
    // Someone else changed or removed this step while it was open, so the user chooses which to keep.
    if (!edit.isNew && current?.text !== edit.originalText) {
      setLocalConflict({ key: edit.key, mine: writeSafetyChecklist(items) });
      setEdit(null);
      return;
    }
    sheetAction(async () => {
      await updateSection(edit.key, items, `${label(edit.section)} ${edit.isNew ? "step added." : "saved."}`,
        field?.revision ?? 0, field?.value ?? "");
      // A conflict is shown in its own dialog, which holds what was typed.
      closeAnswer(edit.openId);
    });
  };

  const kind = activeKind;
  const sections = [...safetySections, ...olderSafetySections.filter((section) =>
    plan.fields[`${kind}_${section}`]?.locked || readSafetyChecklist(plan.fields[`${kind}_${section}`]?.value ?? "").length > 0,
  )];
  const allItems = sections.flatMap((section) => readSafetyChecklist(plan.fields[`${kind}_${section}`]?.value ?? ""));
  const ready = allItems.filter((item) => item.checked).length;
  const editingItem = edit
    ? readSafetyChecklist(plan.fields[edit.key]?.value ?? "").find((item) => item.id === edit.itemId)
    : undefined;
  return (
    <div className="safety-plan-web">
      {identity && <KeyChangeWarning plan={plan} viewerUid={identity.uid} onAccepted={() => {
        // Encrypts for the accepted key now instead of waiting for the next change.
        if (editable && cloudMode) void keepPlanSealed(plan).then((next) => {
          if (next && mounted.current && planRef.current === plan) setPlan(next);
        });
      }} />}
      {feedback && (
        <div className="status-banner status-success" role="status">
          <span>{feedback}</span>
          <Button variant="quiet" onClick={() => setFeedback("")}>
            Dismiss
          </Button>
        </div>
      )}
      {!editable && (
        <section className="panel shared-plan-heading">
          <div>
            <h2>{plan.ownerName ? plan.ownerName + "’s safety plan" : "Shared safety plan"}</h2>
          </div>
          {sharedOwners.length > 1 && (
            <label className="field">
              <span>Choose a shared plan</span>
              <select value={sharedOwnerUid} onChange={(event) => setSharedOwnerUid(event.currentTarget.value)}>
                {sharedOwners.map((owner) => (
                  <option key={owner.ownerUid} value={owner.ownerUid}>{owner.ownerName || "Shared plan"}</option>
                ))}
              </select>
            </label>
          )}
        </section>
      )}
      <div className="safety-workspace">
        <div className="safety-workspace-nav">
          <GoldCard as="section" className="safety-plan-header">
            <p><strong>{ready} of {allItems.length}</strong> ready</p>
            <progress max={Math.max(allItems.length, 1)} value={ready} aria-label="Plan progress" />
          </GoldCard>
          <div className="safety-plan-tabs" role="tablist" aria-label="Safety plans" data-kind={activeKind}>
            {(["primary", "backup"] as const).map((kind) => (
              <button
                key={kind}
                type="button"
                id={kind + "-plan-tab"}
                role="tab"
                tabIndex={activeKind === kind ? 0 : -1}
                aria-selected={activeKind === kind}
                aria-controls={activeKind === kind ? `${kind}-plan-panel` : undefined}
                onClick={() => setActiveKind(kind)}
                onKeyDown={(event) => {
                  if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
                  event.preventDefault();
                  const next = event.key === "Home" ? "primary" : event.key === "End" ? "backup"
                    : kind === "primary" ? "backup" : "primary";
                  setActiveKind(next);
                  document.getElementById(next + "-plan-tab")?.focus();
                }}
              >
                {label(kind)} plan
              </button>
            ))}
          </div>
          <nav className="safety-section-links" aria-label="Jump to a checklist">
            {safetySections.map((section) => {
              const items = readSafetyChecklist(plan.fields[`${kind}_${section}`]?.value ?? "");
              const complete = items.length > 0 && items.every((item) => item.checked);
              return (
                <button key={section} type="button" className="chip" aria-current={activeSection === section ? "true" : undefined}
                  onClick={() => {
                    setActiveSection(section);
                    const checklist = document.getElementById(`${activeKind}_${section}`);
                    checklist?.focus({ preventScroll: true });
                    checklist?.scrollIntoView({ block: "start" });
                  }}>
                  {tabLabel(section)}
                  {complete && <Check size={16} aria-hidden="true" />}
                </button>
              );
            })}
          </nav>
        </div>
        <section key={kind} className="safety-plan-group" id={kind + "-plan-panel"}
          role="tabpanel" aria-labelledby={kind + "-plan-tab"}>
          <div className="safety-checklist-stack">
            {sections.map((section) => {
              const key = `${kind}_${section}`;
              const items = readSafetyChecklist(plan.fields[key]?.value ?? "");
              const locked = plan.fields[key]?.locked === true;
              const canChange = editable && !locked;
              return (
                <fieldset className="safety-checklist" id={key} key={key} tabIndex={-1} data-tint={sectionTint(section)}>
                  <legend><SectionBadge section={section} /><span>{label(section)}</span></legend>
                  <p className="safety-progress">
                    {plan.fields[key]?.locked ? "Encrypted" : `${items.filter((item) => item.checked).length} of ${items.length} prepared`}
                  </p>
                  {locked && <p className="help-note">{sealedNotice()}</p>}
                  <div className="safety-checklist-items">
                    {items.map((item, index) => {
                      const linkedContact = item.id.startsWith("trusted-contact:");
                      const files = section === "documents" ? attachmentsFor(key, item) : [];
                      return (
                        <div className={"safety-question" + (item.checked ? " done" : "")} key={item.id}>
                          <label className="safety-question-check">
                            <input
                              type="checkbox"
                              checked={item.checked}
                              disabled={!canChange || session.busy}
                              aria-label={`${safetyChecklistText(item)}, ${item.checked ? "checked" : "unchecked"}`}
                              onChange={(event) => {
                                const changed = items.map((candidate) =>
                                  candidate.id === item.id
                                    ? { ...candidate, checked: event.target.checked }
                                    : candidate,
                                );
                                void session.perform(async () => {
                                  await updateSection(key, changed, `${label(section)} saved.`);
                                });
                              }}
                            />
                          </label>
                          {linkedContact || !canChange ? (
                            <span className="safety-question-text">
                              {safetyChecklistText(item) || "Empty step"}
                            </span>
                          ) : (
                            <button type="button" className="safety-question-open"
                              aria-label={`${label(section)} step ${index + 1}: ${item.text || "Add answer"}`}
                              onClick={() => openAnswer(key, section, item)}>
                              <span className="safety-question-text">{item.text || "Add answer"}</span>
                              {files.length > 0 && <span className="safety-question-files">
                                <Paperclip size={14} aria-hidden="true" />{files.length}
                              </span>}
                              <ChevronRight size={20} aria-hidden="true" />
                            </button>
                          )}
                          {files.length > 0 && (
                            <div className="safety-step-documents">
                              {files.map((id) => <div className="safety-step-document" key={id}>{documentLink(id)}</div>)}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                  {canChange && items.length < 80 && (
                    <Button
                      variant="outline"
                      disabled={session.busy}
                      onClick={() => openAnswer(key, section,
                        { id: crypto.randomUUID(), text: "", checked: false }, true)}
                    >
                      <Plus size={18} aria-hidden="true" /> Add step
                    </Button>
                  )}
                </fieldset>
              );
            })}
          </div>
        </section>
      </div>
      {editable && <div className="safety-plan-extras">
      <section className="panel safety-plan-summary">
        <ShapeMark shape="flower" tint="sky" solid><ShieldCheck size={20} /></ShapeMark>
        <div>
          <h2>Plan consultation</h2>
          {plan.staffUid && <small>A support staff member is working with you.</small>}
          {!plan.consultationRequested && Boolean(plan.plansCompletedAt) &&
            <p role="status">Your safety plan and backup plan are complete.</p>}
          {plan.consultationRequested && plan.consultationConversationId && identity && (
            <Button variant="quiet" onClick={() => {
              session.setRequestedConversation({ id: plan.consultationConversationId!, uid: identity.uid });
              session.setPage("Messages");
            }}>Open consultation ticket</Button>
          )}
        </div>
          <Button
            variant="outline"
            disabled={session.busy}
            onClick={() =>
              void session.perform(async () => {
                const next = await consultation(
                  plan.consultationRequested ? "stop" : "request",
                );
                setPlan(next);
                if (identity && next.consultationRequested && next.consultationConversationId) {
                  if (attachedIds.length) {
                    void planMediaRecipients().then((recipients) => Promise.allSettled(
                      attachedIds.map((id) => shareBrowserPlanDocument(id, identity, recipients)),
                    )).catch(() => undefined);
                  }
                  session.setRequestedConversation({ id: next.consultationConversationId, uid: identity.uid });
                  session.setPage("Messages");
                }
              })
            }
          >
            {plan.consultationRequested
              ? "End consultation request"
              : "Request consultation"}
          </Button>
      </section>
      {(friends.length > 0 || selectedContacts.length > 0) && (
        <section className="panel safety-plan-share" data-walkthrough-id="safety-share-contacts">
          <h3><ShapeMark shape="square" tint="lilac" solid><UserRound size={18} /></ShapeMark>Share with safe contacts</h3>
          {friends.map((friend) => (
            <label className="field" key={friend.friendUid}>
              <span><input type="checkbox" checked={selectedContacts.includes(friend.friendUid)}
                disabled={session.busy || (selectedContacts.length >= 10 && !selectedContacts.includes(friend.friendUid))}
                onChange={(event) => {
                  const checked = event.currentTarget.checked;
                  setSelectedContacts((current) => checked
                    ? [...current, friend.friendUid]
                    : current.filter((uid) => uid !== friend.friendUid));
                }} /> {friend.friendUsername}</span>
            </label>
          ))}
          <Button disabled={session.busy} onClick={() => void session.perform(async () => {
            const selected = friends.filter((friend) => selectedContacts.includes(friend.friendUid));
            setPlan(await sharePlanWithContacts(selected));
            setFeedback("Safe contact access updated.");
          })}>Save sharing</Button>
        </section>
      )}
      <PlanAccessPanel ownerUid={plan.ownerUid} />
      </div>}
      {documentError && <p className="error" role="status">{documentError}</p>}
      {edit && editable && (
        <Modal title={label(edit.section)} wide onClose={() => setEdit(null)}>
          <form className="safety-sheet" onSubmit={(event) => { event.preventDefault(); saveAnswer(); }}>
            <div className="safety-sheet-body">
              <label className="field">
                <span>Your answer</span>
                <textarea ref={answerRef} rows={7} maxLength={1000} autoComplete="off" spellCheck={false}
                  value={edit.text}
                  onChange={(event) => {
                    const text = event.currentTarget.value;
                    setEdit((current) => current && { ...current, text });
                  }} />
              </label>
              {edit.section === "documents" && !edit.isNew && editingItem && identity && (() => {
                const files = attachmentsFor(edit.key, editingItem);
                const step = readSafetyChecklist(plan.fields[edit.key]?.value ?? "")
                  .findIndex((item) => item.id === edit.itemId) + 1;
                return (
                  <div className="safety-sheet-documents">
                    {files.map((id) => (
                      <div className="safety-step-document" key={id}>
                        {documentLink(id)}
                        <button type="button" className="safety-remove-step" disabled={session.busy}
                          aria-label={"Remove attachment " + (documents.find((file) => file.id === id)?.name ?? "from step " + step)}
                          onClick={() => sheetAction(() => changeAttachment(edit.key, edit.itemId, id, false))}>
                          Remove
                        </button>
                      </div>
                    ))}
                    <label className="field">
                      <span>Attach a saved document</span>
                      <select aria-label={"Attach a saved document to step " + step}
                        value="" disabled={session.busy}
                        onChange={(event) => {
                          const id = event.currentTarget.value;
                          if (id) sheetAction(() => changeAttachment(edit.key, edit.itemId, id, true));
                        }}>
                        <option value="">Choose a document</option>
                        {documents.filter((file) => file.ownerUid === identity.uid && !files.includes(file.id))
                          .map((file) => <option key={file.id} value={file.id}>{file.name}</option>)}
                      </select>
                    </label>
                    <label className="button outline">
                      Upload and attach
                      <input type="file" className="sr-only" disabled={session.busy}
                        aria-label={"Upload a document for step " + step}
                        onChange={(event) => {
                          const file = event.currentTarget.files?.[0];
                          event.currentTarget.value = "";
                          if (!file) return;
                          sheetAction(async () => {
                            const id = await uploadBrowserDocument(file, identity);
                            await changeAttachment(edit.key, edit.itemId, id, true);
                          });
                        }} />
                    </label>
                  </div>
                );
              })()}
              {!edit.isNew && (
                <button type="button" className="safety-remove-step" disabled={session.busy}
                  onClick={() => sheetAction(async () => {
                    const items = readSafetyChecklist(plan.fields[edit.key]?.value ?? "");
                    await updateSection(edit.key, items.filter((item) => item.id !== edit.itemId),
                      `${label(edit.section)} step removed.`);
                    closeAnswer(edit.openId);
                  })}>
                  Remove step
                </button>
              )}
            </div>
            {edit.error && <p className="error" role="alert">{edit.error}</p>}
            <div className="safety-sheet-actions">
              <Button type="button" variant="outline" onClick={() => setEdit(null)}>Cancel</Button>
              <Button type="submit" disabled={session.busy || (edit.isNew && !edit.text.trim())}>Save</Button>
            </div>
          </form>
        </Modal>
      )}
      {viewer && <SafeMediaViewer {...viewer} onClose={() => setViewer(null)} />}
      {editable && conflictKey && (
        <Modal title="Conflicts">
          {[
            { mine: true, label: "Your change", value: localConflict?.mine ?? plan.fields[conflictKey]?.value ?? "" },
            { mine: false, label: "Incoming change", value: localConflict
              ? plan.fields[conflictKey]?.value ?? ""
              : plan.pendingConflicts?.[conflictKey]?.value ?? "" },
          ].map((choice) => (
            <label className="field" key={choice.label}>
              <span><input type="radio" name="safety-conflict" checked={keepMine === choice.mine}
                onChange={() => setKeepMine(choice.mine)} /> {choice.label}</span>
              {(() => {
                const conflicts = safetyChecklistConflictPreview(
                  localConflict?.mine ?? plan.fields[conflictKey]?.value ?? "",
                  localConflict
                    ? plan.fields[conflictKey]?.value ?? ""
                    : plan.pendingConflicts?.[conflictKey]?.value ?? "",
                  choice.mine,
                );
                return conflicts === null ? (
                  <span>{readSafetyChecklist(choice.value).map((item) =>
                    (item.checked ? "☑ " : "☐ ") + safetyChecklistText(item),
                  ).join(" · ") || "Empty section"}</span>
                ) : conflicts.map((conflict, index) => (
                  <span key={`${conflict.item}-${conflict.property}-${index}`}>
                    {conflict.item}: {conflict.property}: {conflict.value}
                  </span>
                ));
              })()}
            </label>
          ))}
          <div className="modal-actions">
            <Button disabled={session.busy} onClick={() => void session.perform(async () => {
              if (!localConflict) {
                setPlan(await resolvePlanConflict(plan, conflictKey, !keepMine));
                return;
              }
              if (keepMine) {
                const result = await saveField(plan, conflictKey, localConflict.mine);
                setPlan(result.plan);
                if (result.conflicts.includes(conflictKey)) return;
              }
              setLocalConflict(null);
            })}>{keepMine ? "Keep my change" : "Use incoming change"}</Button>
          </div>
        </Modal>
      )}
    </div>
  );
}
