// All safe-app roles: pure TypeScript walkthrough catalog, multi-step tour targets, and non-overlapping placement.
import type { Page, Role } from "../../../domain/DomainModels";

export type WebWalkthroughCategory =
  | "privacy"
  | "tools"
  | "support"
  | "account";

export interface WebWalkthroughTopic {
  category: WebWalkthroughCategory;
  id: string;
  title: string;
  summary: string;
  steps: [string, string, string];
  targetPage: Page;
  targetLabel: string;
  tourPage: Page;
  userOnly?: boolean;
}

export interface WebWalkthroughTourStep {
  id: string;
  topicId: string;
  title: string;
  body: string;
  tourPage: Page;
  targetSelector?: string;
  action?: string;
  opensPopup?: boolean;
  userOnly?: boolean;
}

export interface WebCoachmarkRect {
  left: number;
  top: number;
  right: number;
  bottom: number;
  width: number;
  height: number;
}

export interface WebWalkthroughCategoryMeta {
  id: WebWalkthroughCategory;
  label: string;
}

export const WALKTHROUGH_CATEGORIES: WebWalkthroughCategoryMeta[] = [
  { id: "privacy", label: "Privacy & entry" },
  { id: "tools", label: "Safety tools" },
  { id: "support", label: "Support & contacts" },
  { id: "account", label: "Account & security" },
];

const ALL_TOPICS: WebWalkthroughTopic[] = [
  {
    category: "privacy",
    id: "quick_exit",
    title: "Home & Quick Exit",
    summary: "Move around and leave fast.",
    steps: [
      "Tap Quick Exit to lock and return to your cover.",
      "Sign in only on a device you trust.",
      "Set the auto-lock time in Settings.",
    ],
    targetPage: "Home",
    targetLabel: "Home",
    tourPage: "Home",
    userOnly: true,
  },
  {
    category: "tools",
    id: "safety_plan",
    title: "Safety plan",
    summary: "Your steps, backup and sharing.",
    steps: [
      "Fill in your plan and checklists.",
      "Choose who can see it.",
      "Ask staff to review it.",
    ],
    targetPage: "SafetyPlan",
    targetLabel: "Safety plan",
    tourPage: "SafetyPlan",
  },
  {
    category: "tools",
    id: "notes_incidents",
    title: "Notes & incidents",
    summary: "Save notes and dated records.",
    steps: [
      "Add a note or an incident.",
      "Search, filter and pin.",
      "See edit history or restore from trash.",
    ],
    targetPage: "Notes",
    targetLabel: "Notes & incidents",
    tourPage: "Notes",
  },
  {
    category: "tools",
    id: "documents",
    title: "Documents",
    summary: "Keep files safe and share them.",
    steps: [
      "Add a file.",
      "Choose who can open it.",
      "Voice messages stay in chat.",
    ],
    targetPage: "Documents",
    targetLabel: "Documents",
    tourPage: "Documents",
  },
  {
    category: "tools",
    id: "messaging_voice",
    title: "Friends & messages",
    summary: "Invite, chat and share.",
    steps: [
      "Invite a friend or enter a code.",
      "Send messages, files or voice.",
      "Search or unsend.",
    ],
    targetPage: "Messages",
    targetLabel: "Friends & messages",
    tourPage: "Messages",
  },
  {
    category: "tools",
    id: "location",
    title: "Location",
    summary: "Check where you are.",
    steps: [
      "Check your location.",
      "See locations shared with you.",
      "Live sharing is in the Android app.",
    ],
    targetPage: "Location",
    targetLabel: "Location",
    tourPage: "Location",
  },
  {
    category: "support",
    id: "staff_help",
    title: "Staff help",
    summary: "Chat privately with staff.",
    steps: [
      "Ask staff for help.",
      "Cancel before someone takes it.",
      "Chat in Friends & messages.",
    ],
    targetPage: "StaffHelp",
    targetLabel: "Staff help",
    tourPage: "StaffHelp",
    userOnly: true,
  },
  {
    category: "support",
    id: "hotlines_contacts",
    title: "Hotlines & contacts",
    summary: "Help lines and your people.",
    steps: [
      "Find help near you.",
      "Search by place or type.",
      "Add trusted contacts.",
    ],
    targetPage: "Hotlines",
    targetLabel: "Hotlines",
    tourPage: "Hotlines",
    userOnly: true,
  },
  {
    category: "account",
    id: "activity_settings",
    title: "Account activity",
    summary: "See changes and sign-in checks.",
    steps: [
      "Filter by type or date.",
      "Update your profile and passwords.",
      "Keep recovery up to date.",
    ],
    targetPage: "Activity",
    targetLabel: "Account activity",
    tourPage: "Activity",
  },
  {
    category: "privacy",
    id: "cover_entry",
    title: "Settings & recovery",
    summary: "Lock, link, passwords and PIN.",
    steps: [
      "Set the auto-lock time.",
      "Change your trigger or PIN.",
      "Turn on recovery before changing browsers.",
    ],
    targetPage: "Settings",
    targetLabel: "Settings",
    tourPage: "Settings",
  },
];

const ALL_TOUR_STEPS: WebWalkthroughTourStep[] = [
  {
    id: "home_sidebar_nav",
    topicId: "quick_exit",
    title: "Menu",
    body: "Move between your tools here.",
    tourPage: "Home",
    targetSelector: "#safe-navigation",
    userOnly: true,
  },
  {
    id: "home_dashboard_cards",
    topicId: "quick_exit",
    title: "Shortcuts",
    body: "Open a tool from Home.",
    tourPage: "Home",
    targetSelector: ".safe-dashboard",
    userOnly: true,
  },
  {
    id: "quick_exit_fab",
    topicId: "quick_exit",
    title: "Quick Exit",
    body: "Locks and returns to your cover.",
    tourPage: "Home",
    targetSelector: ".floating-quick-exit",
    userOnly: true,
  },
  {
    id: "plan_primary_tab",
    topicId: "safety_plan",
    title: "Primary plan",
    body: "Add your steps and checklists.",
    tourPage: "SafetyPlan",
    targetSelector: "#primary-plan-tab, #main .panel",
    action: "plan_primary",
  },
  {
    id: "plan_section_jumps",
    topicId: "safety_plan",
    title: "Jump to a list",
    body: "Go straight to a checklist.",
    tourPage: "SafetyPlan",
    targetSelector: ".safety-section-links, #main .panel",
    action: "plan_primary",
    userOnly: true,
  },
  {
    id: "plan_backup_tab",
    topicId: "safety_plan",
    title: "Backup plan",
    body: "A second plan if the first changes.",
    tourPage: "SafetyPlan",
    targetSelector: "#backup-plan-tab, #main .panel",
    action: "plan_backup",
  },
  {
    id: "plan_consultation",
    topicId: "safety_plan",
    title: "Ask staff",
    body: "Staff can review your plan with you.",
    tourPage: "SafetyPlan",
    targetSelector: ".safety-plan-summary",
    userOnly: true,
  },
  {
    id: "plan_share_contacts",
    topicId: "safety_plan",
    title: "Share your plan",
    body: "Choose who can see it. Stop anytime.",
    tourPage: "SafetyPlan",
    targetSelector: "[data-walkthrough-id='safety-share-contacts'], .safety-plan-summary",
    userOnly: true,
  },
  {
    id: "notes_toolbar_filter",
    topicId: "notes_incidents",
    title: "Find a record",
    body: "Search, filter or pin.",
    tourPage: "Notes",
    targetSelector: ".page-toolbar",
  },
  {
    id: "notes_editor_modal",
    topicId: "notes_incidents",
    title: "New incident",
    body: "Add the date, place and files.",
    tourPage: "Notes",
    targetSelector: "[data-walkthrough-id='active-modal']",
    action: "notes_open_incident_editor",
    opensPopup: true,
  },
  {
    id: "notes_trash_view",
    topicId: "notes_incidents",
    title: "Trash",
    body: "Restore deleted entries here.",
    tourPage: "Notes",
    targetSelector: "[data-walkthrough-id='notes-trash-toggle']",
    action: "notes_open_trash",
  },
  {
    id: "docs_upload_controls",
    topicId: "documents",
    title: "Add a file",
    body: "Files are encrypted before upload.",
    tourPage: "Documents",
    targetSelector: "[data-walkthrough-id='documents-upload'], #main .panel",
  },
  {
    id: "docs_vault_sharing",
    topicId: "documents",
    title: "Your files",
    body: "Open, mark as evidence or share.",
    tourPage: "Documents",
    targetSelector: "#main .safe-feature-page > .document-grid, #main .safe-feature-page > .empty",
  },
  {
    id: "chat_tabs_dms",
    topicId: "messaging_voice",
    title: "Chats and tickets",
    body: "Switch between friends and staff.",
    tourPage: "Messages",
    targetSelector: ".message-tabs, #main .empty",
    action: "messages_tab_dms",
  },
  {
    id: "chat_invite_modal",
    topicId: "messaging_voice",
    title: "Invite a friend",
    body: "Share the code or link. It works once.",
    tourPage: "Messages",
    targetSelector: "[data-walkthrough-id='active-modal'], #main .empty",
    action: "messages_open_invite",
    opensPopup: true,
  },
  {
    id: "chat_enter_code",
    topicId: "messaging_voice",
    title: "Enter a code",
    body: "Paste a friend's code here.",
    tourPage: "Messages",
    targetSelector: "[data-walkthrough-id='messages-invite-code'], #main .empty",
    action: "messages_tab_dms",
  },
  {
    id: "chat_in_chat_tools",
    topicId: "messaging_voice",
    title: "In a chat",
    body: "Send files, voice or your plan.",
    tourPage: "Messages",
    targetSelector: ".chat-panel, .conversation-sidebar, #main .empty",
    action: "messages_tab_dms",
  },
  {
    id: "chat_tickets_tab",
    topicId: "messaging_voice",
    title: "Ticket chats",
    body: "Your chats with staff.",
    tourPage: "Messages",
    targetSelector: ".message-tabs, #main .empty",
    action: "messages_tab_tickets",
  },
  {
    id: "location_lookup",
    topicId: "location",
    title: "Check location",
    body: "Looks once. Nothing is saved.",
    tourPage: "Location",
    targetSelector: "#main .panel:first-child",
  },
  {
    id: "location_map_view",
    topicId: "location",
    title: "Map",
    body: "Live sharing is in the Android app.",
    tourPage: "Location",
    targetSelector: "#main .safe-map, #main .empty",
  },
  {
    id: "staff_request",
    topicId: "staff_help",
    title: "Get staff help",
    body: "Your safety plan is not shared.",
    tourPage: "StaffHelp",
    targetSelector: "#main .safe-feature-page button, #main .panel",
    userOnly: true,
  },
  {
    id: "staff_ticket_chat",
    topicId: "staff_help",
    title: "Your ticket",
    body: "Chat in Friends & messages.",
    tourPage: "StaffHelp",
    targetSelector: "#main .safe-feature-page, #main .panel",
    userOnly: true,
  },
  {
    id: "hotlines_quick_links",
    topicId: "hotlines_contacts",
    title: "Urgent help",
    body: "Call 911 or 211.",
    tourPage: "Hotlines",
    targetSelector: "#main .panel:first-child",
    userOnly: true,
  },
  {
    id: "hotlines_filters",
    topicId: "hotlines_contacts",
    title: "Find help",
    body: "Filter by place or type.",
    tourPage: "Hotlines",
    targetSelector: "#main .form-grid",
    userOnly: true,
  },
  {
    id: "contacts_add_modal",
    topicId: "hotlines_contacts",
    title: "Add a contact",
    body: "Save someone you trust.",
    tourPage: "Contacts",
    targetSelector: "[data-walkthrough-id='active-modal']",
    action: "contacts_open_add_modal",
    opensPopup: true,
    userOnly: true,
  },
  {
    id: "profile_overview",
    topicId: "activity_settings",
    title: "My profile",
    body: "Update your details.",
    tourPage: "Profile",
    targetSelector: ".profile-form",
  },
  {
    id: "activity_filters",
    topicId: "activity_settings",
    title: "Filter activity",
    body: "Pick a type or dates.",
    tourPage: "Activity",
    targetSelector: ".page-toolbar",
  },
  {
    id: "activity_log",
    topicId: "activity_settings",
    title: "Activity",
    body: "Recent changes and sign-in checks.",
    tourPage: "Activity",
    targetSelector: ".activity-list",
  },
  {
    id: "settings_privacy_idle",
    topicId: "cover_entry",
    title: "Auto-lock",
    body: "Choose when to lock.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-privacy']",
    userOnly: true,
  },
  {
    id: "settings_entry_link",
    topicId: "cover_entry",
    title: "Entry link",
    body: "Your private way back in.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-entry-link']",
  },
  {
    id: "settings_entry_link_modal",
    topicId: "cover_entry",
    title: "New link",
    body: "The old link stops working.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='active-modal']",
    action: "settings_open_replace_link",
    opensPopup: true,
  },
  {
    id: "settings_password",
    topicId: "cover_entry",
    title: "Password",
    body: "Change your password.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-password']",
  },
  {
    id: "settings_browser_pin",
    topicId: "cover_entry",
    title: "PIN",
    body: "Change your 4–6 digit PIN.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-browser-pin']",
    userOnly: true,
  },
  {
    id: "settings_android_trigger",
    topicId: "cover_entry",
    title: "Trigger phrase",
    body: "Opens the app from the Android cover.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-android-trigger']",
    userOnly: true,
  },
  {
    id: "settings_account_sync",
    topicId: "cover_entry",
    title: "Refresh",
    body: "Get the latest from your account.",
    tourPage: "Settings",
    targetSelector: "[data-walkthrough-id='settings-account-sync']",
  },
];

export function computeWebCoachmarkPlacement({
  targetRect,
  viewportWidth,
  viewportHeight,
  cardWidth,
  cardHeight,
  safeTop = 16,
  safeBottom = viewportHeight - 84,
  margin = 16,
  gap = 12,
}: {
  targetRect: WebCoachmarkRect;
  viewportWidth: number;
  viewportHeight: number;
  cardWidth: number;
  cardHeight: number;
  safeTop?: number;
  safeBottom?: number;
  margin?: number;
  gap?: number;
}): { left: number; top: number } {
  const minLeft = margin;
  const maxLeft = Math.max(minLeft, viewportWidth - margin - cardWidth);
  const centerX = targetRect.left + targetRect.width / 2;
  const left = Math.min(maxLeft, Math.max(minLeft, centerX - cardWidth / 2));
  const maxTop = Math.max(safeTop, safeBottom - cardHeight);
  const targetCenterY = targetRect.top + targetRect.height / 2;
  const spaceBelow = safeBottom - targetRect.bottom;
  const spaceAbove = targetRect.top - safeTop;
  const preferBelow =
    spaceBelow >= cardHeight + gap &&
    (targetCenterY < viewportHeight * 0.55 || spaceBelow >= spaceAbove);
  let top: number;
  if (preferBelow) {
    top = Math.min(maxTop, Math.max(safeTop, targetRect.bottom + gap));
  } else if (spaceAbove >= cardHeight + gap) {
    top = Math.min(maxTop, Math.max(safeTop, targetRect.top - gap - cardHeight));
  } else if (spaceBelow >= spaceAbove) {
    top = Math.min(maxTop, Math.max(safeTop, targetRect.bottom + gap));
  } else {
    top = Math.min(maxTop, Math.max(safeTop, targetRect.top - gap - cardHeight));
  }
  return { left, top };
}

export function walkthroughTopicsForRole(role: Role | undefined): WebWalkthroughTopic[] {
  if (role === "SAFE_CONTACT") {
    return ALL_TOPICS.filter((topic) => !topic.userOnly);
  }
  return ALL_TOPICS;
}

export function walkthroughTourStepsForRole(role: Role | undefined): WebWalkthroughTourStep[] {
  if (role === "SAFE_CONTACT") {
    return ALL_TOUR_STEPS.filter((step) => !step.userOnly);
  }
  return ALL_TOUR_STEPS;
}

export function firstWalkthroughStepForTopic(
  role: Role | undefined,
  topicId: string,
): WebWalkthroughTourStep | undefined {
  return walkthroughTourStepsForRole(role).find((step) => step.topicId === topicId);
}

export function walkthroughStepCountForTopic(role: Role | undefined, topicId: string): number {
  return walkthroughTourStepsForRole(role).filter((step) => step.topicId === topicId).length;
}

export function walkthroughTopicGroups(
  topics: WebWalkthroughTopic[],
): { category: WebWalkthroughCategoryMeta; topics: WebWalkthroughTopic[] }[] {
  return WALKTHROUGH_CATEGORIES.map((category) => ({
    category,
    topics: topics.filter((topic) => topic.category === category.id),
  })).filter((group) => group.topics.length > 0);
}

export function clampWalkthroughStep(stepIndex: number, totalSteps: number): number {
  if (totalSteps <= 1) return 0;
  return Math.max(0, Math.min(totalSteps - 1, stepIndex));
}

export function nextWalkthroughTopicIndex(
  currentIndex: number,
  totalTopics: number,
  delta: number,
): number {
  if (totalTopics <= 1) return 0;
  return Math.max(0, Math.min(totalTopics - 1, currentIndex + delta));
}

export function nextWalkthroughTourStepId(
  steps: WebWalkthroughTourStep[],
  currentStepId: string,
  delta: number,
): string | null {
  const idx = steps.findIndex((step) => step.id === currentStepId);
  if (idx < 0) return null;
  const next = idx + delta;
  return next >= 0 && next < steps.length ? steps[next].id : null;
}

export function nextWalkthroughTourTopicId(
  topics: WebWalkthroughTopic[],
  currentId: string,
  delta: number,
): string | null {
  const idx = topics.findIndex((topic) => topic.id === currentId);
  if (idx < 0) return null;
  const next = idx + delta;
  return next >= 0 && next < topics.length ? topics[next].id : null;
}
