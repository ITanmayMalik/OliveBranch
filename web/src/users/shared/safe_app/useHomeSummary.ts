// Safe-app users: the live numbers on Home. Home still works when any part of this cannot load.
import { useEffect, useState } from "react";
import { accounts, cloudMode } from "../../../services/AccountService";
import * as media from "../../../services/MediaService";
import * as messaging from "../../../services/MessagingService";
import type { Conversation } from "../../../services/MessagingService";
import * as plans from "../../../services/SafetyPlanService";
import { readSafetyChecklist, safetySectionLabels, safetySections } from "../../../services/SafetyChecklistCodec";

export type PlanSection = { id: string; label: string; ready: number; total: number };
type SharedOwner = { ownerUid: string; ownerName: string };

/** Counts the ready steps of the primary plan. The steps' own words are left out. */
export function planSections(fields: Record<string, { value: string }> | undefined): PlanSection[] {
  return safetySections.map((id) => {
    const items = readSafetyChecklist(fields?.[`primary_${id}`]?.value ?? "");
    return { id, label: safetySectionLabels[id], ready: items.filter((item) => item.checked).length, total: items.length };
  });
}

export function useHomeSummary(isUser: boolean) {
  const identity = accounts.identity;
  const [sections, setSections] = useState<PlanSection[] | null>(null);
  const [chats, setChats] = useState<Conversation[] | null>(null);
  const [files, setFiles] = useState<number | null>(null);
  const [owners, setOwners] = useState<SharedOwner[] | null>(null);
  useEffect(() => {
    setSections(null);
    setChats(null);
    setFiles(null);
    setOwners(null);
    if (!cloudMode || !identity) return;
    let active = true;
    const stops: (() => void)[] = [];
    const watch = async (start: () => Promise<() => void>) => {
      const stop = await start();
      if (active) stops.push(stop);
      else stop();
    };
    const quietly = (work: () => Promise<void>) => void work().catch(() => undefined);
    quietly(() => watch(() => messaging.subscribeConversations(identity.uid, (rows) => {
      if (active) setChats(rows.filter((row) => !row.closedAt));
    }, () => undefined)));
    quietly(async () => {
      const documents = await media.listBrowserDocuments(identity);
      if (active) setFiles(documents.length);
    });
    if (isUser) quietly(() => watch(() => plans.observePlan(identity.uid, (plan) => {
      if (active) setSections(planSections(plan.fields));
    }, () => undefined)));
    else quietly(async () => {
      const shared = await plans.sharedPlans();
      if (active) setOwners(shared);
    });
    return () => {
      active = false;
      stops.forEach((stop) => stop());
    };
  }, [identity?.uid, isUser]);
  return { sections, chats, files, owners };
}
