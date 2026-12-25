// Safe-app users: Home, with the plan's progress, people to call, chats, a quick note and every tool.
import { useEffect, useState, type ReactNode } from "react";
import {
  ArrowRight, BookOpen, Check, ChevronRight, Ear, FileLock2, HeartHandshake, History, MapPinned, MessageCircle,
  MonitorSmartphone, NotebookPen, Phone, PhoneCall, ShieldCheck, Siren, UserCheck, UserRound, Users, type LucideIcon,
} from "lucide-react";
import type { Page } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import { accounts } from "../../../services/AccountService";
import * as messaging from "../../../services/MessagingService";
import { Button } from "../../../components/SharedComponents";
import { NoteQuickAdd } from "../../user/contacts_and_notes/NoteQuickAdd";
import { ChatAvatar, inboxTime } from "./InboxParts";
import { nearbyLines, type HelpLine } from "./hotlineRegions";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";
import { useHomeSummary, type PlanSection } from "./useHomeSummary";

type Tool = { page: Page; label: string; icon: LucideIcon; shape: Shape; tint: Tint };
const tool: Record<"notes" | "documents" | "messages" | "location" | "walkthrough" | "contacts" | "staff" | "hotlines", Tool> = {
  notes: { page: "Notes", label: "Notes & incidents", icon: NotebookPen, shape: "flower", tint: "sun" },
  documents: { page: "Documents", label: "Documents", icon: FileLock2, shape: "square", tint: "rose" },
  messages: { page: "Messages", label: "Friends & messages", icon: MessageCircle, shape: "burst", tint: "sky" },
  location: { page: "Location", label: "Location", icon: MapPinned, shape: "circle", tint: "mint" },
  walkthrough: { page: "Walkthrough", label: "Walkthrough", icon: BookOpen, shape: "circle", tint: "sun" },
  contacts: { page: "Contacts", label: "Trusted contacts", icon: Users, shape: "square", tint: "rose" },
  staff: { page: "StaffHelp", label: "Staff help", icon: HeartHandshake, shape: "clover", tint: "sky" },
  hotlines: { page: "Hotlines", label: "Hotlines", icon: PhoneCall, shape: "cookie", tint: "mint" },
};
const count = (value: number, one: string, many = `${one}s`) => `${value} ${value === 1 ? one : many}`;

function Tools({ title, items, details }: { title: string; items: Tool[]; details: Partial<Record<Page, string>> }) {
  const session = useSession();
  return (
    <section className="safe-dashboard-section">
      <h2>{title}</h2>
      <div className="safe-shortcuts">
        {items.map(({ page, label, icon: Icon, shape, tint }) => (
          <button className="safe-task" key={page} type="button" aria-label={label}
            aria-describedby={details[page] ? `home-${page}` : undefined} onClick={() => session.setPage(page)}>
            <ShapeMark shape={shape} tint={tint}><Icon size={28} /></ShapeMark>
            <strong>{label}</strong>
            {details[page] && <small id={`home-${page}`}>{details[page]}</small>}
            <ChevronRight className="safe-task-arrow" size={20} aria-hidden="true" />
          </button>
        ))}
      </div>
    </section>
  );
}

function PlanCard({ sections }: { sections: PlanSection[] | null }) {
  const session = useSession();
  const ready = sections?.reduce((sum, section) => sum + section.ready, 0) ?? 0;
  const total = sections?.reduce((sum, section) => sum + section.total, 0) ?? 0;
  return (
    <section className="safe-plan-feature" aria-labelledby="home-plan-heading">
      <div className="safe-plan-feature-copy">
        <h2 id="home-plan-heading">Your safety plan</h2>
        <p>{total ? `${ready} of ${total} steps ready` : "Your next steps and backup plan."}</p>
        {total > 0 && <progress max={total} value={ready} aria-label="Plan progress" />}
        <Button onClick={() => session.setPage("SafetyPlan")}>
          Open safety plan <ArrowRight size={17} aria-hidden="true" />
        </Button>
      </div>
      <div className="safe-plan-feature-mark">
        <ShapeMark shape="cookie" tint="mint" solid><ShieldCheck strokeWidth={1.6} /></ShapeMark>
      </div>
      {total > 0 && (
        <ul className="home-plan-sections" aria-label="Checklists">
          {sections!.filter((section) => section.total > 0).map((section) => (
            <li key={section.id} data-done={section.ready === section.total}>
              {section.ready === section.total && <Check size={16} aria-hidden="true" />}
              <span>{section.label}</span> <b>{section.ready}/{section.total}</b>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function SharedPlansCard({ owners }: { owners: { ownerUid: string; ownerName: string }[] | null }) {
  const session = useSession();
  return (
    <section className="safe-plan-feature" aria-labelledby="home-plan-heading">
      <div className="safe-plan-feature-copy">
        <h2 id="home-plan-heading">Shared safety plans</h2>
        <p>{owners && !owners.length ? "No plans shared yet." : "Plans people have shared with you."}</p>
        <Button onClick={() => session.setPage("SafetyPlan")}>
          View shared plans <ArrowRight size={17} aria-hidden="true" />
        </Button>
      </div>
      <div className="safe-plan-feature-mark">
        <ShapeMark shape="cookie" tint="mint" solid><ShieldCheck strokeWidth={1.6} /></ShapeMark>
      </div>
      {Boolean(owners?.length) && (
        <ul className="home-plan-sections" aria-label="People sharing a plan">
          {owners!.map((owner) => (
            <li key={owner.ownerUid}><UserRound size={16} aria-hidden="true" /> <span>{owner.ownerName}</span></li>
          ))}
        </ul>
      )}
    </section>
  );
}

function CallCard() {
  const session = useSession();
  const [lines, setLines] = useState<HelpLine[]>([]);
  useEffect(() => {
    let active = true;
    void import("../../../domain/hotline-resources.json").then((file) => {
      if (active) setLines(nearbyLines(file.default, session.profile, 3));
    }).catch(() => undefined);
    return () => { active = false; };
  }, [session.profile]);
  return (
    <section className="home-card home-call" aria-labelledby="home-call-heading">
      <h2 id="home-call-heading">Talk to someone</h2>
      <a className="home-call-urgent" href="tel:911"><Phone size={20} aria-hidden="true" /> In danger? Call 911</a>
      <ul>
        {lines.map((line) => (
          <li key={line.name + line.phone}>
            <a href={`tel:${line.phone.replace(/[^\d+]/g, "")}`}>
              <span><strong>{line.name}</strong><small>{line.hours}</small></span>
              <b>{line.phone}</b>
            </a>
          </li>
        ))}
        {!lines.length && <li><a href="tel:211">
          <span><strong>211 Canada</strong><small>Local help and shelters</small></span><b>211</b>
        </a></li>}
      </ul>
      <button type="button" className="text-link" onClick={() => session.setPage("Hotlines")}>More numbers and shelters</button>
    </section>
  );
}

function ChatsCard({ chats }: { chats: messaging.Conversation[] | null }) {
  const session = useSession();
  const identity = accounts.identity;
  const recent = chats?.slice(0, 4) ?? [];
  return (
    <section className="home-card home-chats" aria-labelledby="home-chats-heading">
      <h2 id="home-chats-heading">Recent chats</h2>
      {identity && recent.length > 0 ? (
        <ul>
          {recent.map((chat) => {
            const name = messaging.conversationName(chat, identity);
            return (
              <li key={chat.id}>
                <button type="button" onClick={() => {
                  session.setRequestedConversation({ id: chat.id, uid: identity.uid });
                  session.setPage("Messages");
                }}>
                  <ChatAvatar conversation={chat} identity={identity} />
                  <strong>{name}</strong>
                  {chat.updatedAt > 0 && <time dateTime={new Date(chat.updatedAt).toISOString()}>{inboxTime(chat.updatedAt)}</time>}
                </button>
              </li>
            );
          })}
        </ul>
      ) : (
        <>
          <p>Add someone you trust to start a chat.</p>
          <Button variant="outline" onClick={() => session.setPage("Messages")}>Add someone</Button>
        </>
      )}
    </section>
  );
}

function Tips({ title, items }: { title: string; items: [ReactNode, LucideIcon][] }) {
  const looks: { shape: Shape; tint: Tint }[] = [
    { shape: "burst", tint: "lilac" }, { shape: "square", tint: "sun" }, { shape: "clover", tint: "rose" },
  ];
  return (
    <section className="page-guide" aria-labelledby="home-tips-heading">
      <div className="page-guide-head"><h2 id="home-tips-heading">{title}</h2></div>
      <ul>
        {items.map(([text, Icon], index) => (
          <li key={index} data-tint={looks[index].tint}>
            <ShapeMark {...looks[index]} solid><Icon size={26} /></ShapeMark>
            {text}
          </li>
        ))}
      </ul>
    </section>
  );
}

export default function Home() {
  const session = useSession();
  const isUser = session.profile?.role === "USER";
  const { sections, chats, files, owners } = useHomeSummary(isUser);
  const entries = (session.history?.private_entries ?? []).filter((entry) => !entry.deletedAt);
  const incidents = entries.filter((entry) => entry.kind === "Incident").length;
  const people = session.profile?.contacts?.length ?? 0;
  const details: Partial<Record<Page, string>> = {
    Notes: entries.length ? [
      entries.length > incidents && count(entries.length - incidents, "note"),
      incidents > 0 && count(incidents, "incident"),
    ].filter(Boolean).join(", ") : "Write or record something",
    Documents: files ? count(files, "file") : "Keep papers and photos safe",
    Messages: chats?.length ? count(chats.length, "chat") : "Chat with people you trust",
    Location: "See where you are",
    Walkthrough: "Learn your way around",
    Contacts: people ? count(people, "person", "people") : "Add people you trust",
    StaffHelp: "Chat with Olive staff",
    Hotlines: "Find help near you",
  };
  const hour = new Date().getHours();
  const greeting = hour >= 5 && hour < 12 ? "Good morning" : hour >= 12 && hour < 17 ? "Good afternoon" : "Good evening";
  // The person's own name only. The username is never used to greet them.
  const name = session.profile?.fullName.trim();
  return (
    <div className="safe-dashboard home-page">
      <p className="home-greeting">{name ? `${greeting}, ${name}` : greeting}</p>
      <div className="home-grid">
        <section className="home-card home-documents" aria-labelledby="home-documents-heading">
          <h2 id="home-documents-heading">Documents</h2>
          <p>{details.Documents}</p>
          <Button variant="outline" onClick={() => session.setPage("Documents")}>
            <FileLock2 size={17} aria-hidden="true" /> Open files
          </Button>
        </section>
        {isUser ? <PlanCard sections={sections} /> : <SharedPlansCard owners={owners} />}
        <ChatsCard chats={chats} />
        <section className="home-card home-note" aria-labelledby="home-note-heading">
          <h2 id="home-note-heading">Quick note</h2>
          <NoteQuickAdd />
        </section>
      </div>
      {isUser ? <CallCard /> : (
          <section className="home-card home-call" aria-labelledby="home-help-heading">
            <h2 id="home-help-heading">If they are in danger</h2>
            <a className="home-call-urgent" href="tel:911"><Phone size={20} aria-hidden="true" /> Call 911</a>
            <ul><li><a href="tel:211">
              <span><strong>211 Canada</strong><small>Local help and shelters</small></span><b>211</b>
            </a></li></ul>
          </section>
        )}
      {isUser ? (
        <>
          <Tools title="Your tools" items={[tool.notes, tool.messages, tool.location, tool.contacts]} details={details} />
          <Tools title="Find support" items={[tool.staff, tool.hotlines, tool.walkthrough]} details={details} />
          <Tips title="Good to know" items={[
            ["Quick Exit does not clear your browser history.", History],
            ["Use a device only you can check.", MonitorSmartphone],
            ["Emergency alerts Olive Branch. It does not call 911.", Siren],
          ]} />
        </>
      ) : (
        <>
          <Tools title="Stay connected" items={[tool.messages]} details={details} />
          <Tools title="Personal tools" items={[tool.notes, tool.location, tool.walkthrough]} details={details} />
          <Tips title="How to help" items={[
            ["Listen, and believe them.", Ear],
            ["Let them choose what happens next.", UserCheck],
            ["Ask before you call or visit.", PhoneCall],
          ]} />
        </>
      )}
    </div>
  );
}
