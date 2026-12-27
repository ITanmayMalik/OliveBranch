import { useEffect, useState } from "react";
import { AlertTriangle, BookOpen, FileLock2, MapPinned, MessageCircle, NotebookPen, PhoneCall, ShieldCheck, Users } from "lucide-react";
import type { Page } from "../../../domain/DomainModels";
import { ShapeMark, type Tint } from "./ShapeMark";

export const topicTint: Record<Page, Tint> = {
  Home: "mint", SafetyPlan: "sun", Notes: "sun", Documents: "sky",
  Messages: "mint", Contacts: "lilac", Location: "teal", StaffHelp: "teal", Hotlines: "sky",
  Profile: "lilac", Activity: "sun", Walkthrough: "teal", Settings: "mint",
};

export const choices = [
  { page: "Documents", label: "Documents", icon: FileLock2 },
  { page: "Location", label: "Location", icon: MapPinned },
  { page: "Hotlines", label: "Hotlines", icon: PhoneCall },
  { page: "Contacts", label: "Trusted contacts", icon: Users },
  { page: "Walkthrough", label: "Walkthrough", icon: BookOpen },
  { page: "Messages", label: "Friends & messages", icon: MessageCircle },
  { page: "Notes", label: "Notes & incidents", icon: NotebookPen },
  { page: "SafetyPlan", label: "Safety plan", icon: ShieldCheck },
] as const;

// Store only a digest and a bit mask. Zero is a valid selection.
const defaults = 0b11111;
async function preferenceKey(account: string) {
  const bytes = new TextEncoder().encode("v1:4:" + account);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

export function useQuickMenu(account: string) {
  const [state, setState] = useState({ account: "", key: "", mask: defaults });
  useEffect(() => {
    if (!account) return;
    let active = true;
    void preferenceKey(account).then((key) => {
      if (!active) return;
      const raw = localStorage.getItem(key);
      const mask = raw !== null && /^\d{1,3}$/.test(raw) && Number(raw) < (1 << choices.length)
        ? Number(raw) : defaults;
      setState({ account, key, mask });
    }).catch(() => {
      if (active) setState({ account, key: "", mask: defaults });
    });
    return () => { active = false; };
  }, [account]);
  const ready = state.account === account;
  const mask = ready ? state.mask : defaults;
  const toggle = (index: number) => {
    const next = mask ^ (1 << index);
    try {
      localStorage.setItem(state.key, String(next));
      setState({ ...state, mask: next });
    } catch {
      setState({ ...state, key: "" });
    }
  };
  return { mask, ready, available: ready && !!state.key, toggle };
}

export function QuickMenuSettings({ account }: { account: string }) {
  const { mask, ready, available, toggle } = useQuickMenu(account);
  return (
    <section className="settings-group" aria-labelledby="quick-menu-title">
      <h2 id="quick-menu-title">Quick menu</h2>
      <div className="settings-card">
        <div className="settings-item">
          <span className="quick-danger"><AlertTriangle size={22} aria-hidden="true" /></span>
          <span className="settings-copy"><strong>Emergency</strong><small>Always first on Home</small></span>
        </div>
        {choices.map(({ page, label, icon: Icon }, index) => (
          <label key={page} className="settings-item">
            <ShapeMark tint={topicTint[page]} solid><Icon size={22} /></ShapeMark>
            <span className="settings-copy"><strong>{label}</strong></span>
            <input type="checkbox" role="switch" disabled={!available}
              checked={Boolean(mask & (1 << index))} onChange={() => toggle(index)} />
          </label>
        ))}
      </div>
      {ready && !available && <p role="status">This browser cannot save shortcuts.</p>}
    </section>
  );
}
