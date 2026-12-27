// Safe-app users: Home, with the gold plan card, support, shortcuts, a quick note, chats and phone lines.
import { useContext, useEffect, useState, type CSSProperties, type ReactNode } from "react";
import {
  AlertTriangle, Check, ChevronRight, Ear, HeartHandshake, History, LifeBuoy,
  MonitorSmartphone, Phone, PhoneCall, Siren, UserCheck, UserRound, type LucideIcon,
} from "lucide-react";
import type { Page } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import { accounts, cloudMode } from "../../../services/AccountService";
import * as messaging from "../../../services/MessagingService";
import { Button } from "../../../components/SharedComponents";
import { NoteQuickAdd } from "../../user/contacts_and_notes/NoteQuickAdd";
import { GoldCard } from "./GoldCard";
import { ChatAvatar, inboxTime } from "./InboxParts";
import { nearbyLines, type HelpLine } from "./hotlineRegions";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";
import { useHomeSummary, type PlanSection } from "./useHomeSummary";
import { EmergencyActionContext } from "../MapFrame";
import { choices, topicTint, useQuickMenu } from "./QuickMenu";

const contactTiles = [choices[0], choices[5], choices[6], choices[1], choices[4]];
/** Plans with more steps than this show one bar, because single segments would be too thin to count. */
const maxSegments = 12;
const count = (value: number, one: string, many = `${one}s`) => `${value} ${value === 1 ? one : many}`;
/** The place of a card in the short arrival, one after another. */
const order = (step: number) => ({ "--order": step }) as CSSProperties;

function Tiles({ details }: { details: Partial<Record<Page, string>> }) {
  const session = useSession();
  const user = session.profile?.role === "USER";
  const emergency = useContext(EmergencyActionContext);
  const { mask } = useQuickMenu(user ? accounts.identity?.uid || session.profile!.username : "");
  const items = user ? choices.filter((_, index) => mask & (1 << index)) : contactTiles;
  return (
    <section className="home-tiles" data-quick-menu={user || undefined} data-count={items.length + Number(user)} aria-label={user ? "Quick menu" : "Your tools"}>
      {user && (
        <button className="home-tile" type="button" aria-disabled={!emergency} onClick={() => emergency?.()} style={order(2)}>
          <span className="quick-danger"><AlertTriangle size={24} aria-hidden="true" /></span>
          <strong>Emergency</strong>
        </button>
      )}
      {items.map(({ page, label, icon: Icon }, index) => (
        <button className="home-tile" key={page} type="button" aria-label={label} style={order(3 + index)}
          aria-describedby={details[page] ? `home-${page}` : undefined} onClick={() => session.setPage(page)}>
          <ShapeMark tint={topicTint[page]} solid><Icon size={24} /></ShapeMark>
          <strong>{label}</strong>
          {details[page] && <small id={`home-${page}`} data-tint={topicTint[page]}>{details[page]}</small>}
        </button>
      ))}
    </section>
  );
}

function PlanCard({ sections }: { sections: PlanSection[] | null }) {
  const session = useSession();
  const ready = sections?.reduce((sum, section) => sum + section.ready, 0) ?? 0;
  const total = sections?.reduce((sum, section) => sum + section.total, 0) ?? 0;
  // Nothing is claimed about the plan until it has loaded. Without the cloud there is no plan to wait for.
  const known = sections !== null || !cloudMode;
  const segments = total > maxSegments ? 1 : Math.max(total, 1);
  return (
    <GoldCard as="section" className="home-plan" aria-labelledby="home-plan-heading" style={order(0)}>
      <h2 id="home-plan-heading">Your safety plan</h2>
      <div className="home-plan-main">
        {total > 0 ? (
          <>
            <span className="home-plan-spoken">{`${ready} of ${total} steps ready`}</span>
            <strong className="home-plan-count" aria-hidden="true">{ready} of {total}</strong>
            <span aria-hidden="true">steps ready</span>
          </>
        ) : (
          <>
            {known && <strong className="home-plan-count is-words">Start your plan</strong>}
            <span>Your next steps and backup plan.</span>
          </>
        )}
        <div className="home-plan-progress">
          <span className="home-plan-bar" role="progressbar" aria-label="Plan progress"
            aria-valuemin={0} aria-valuemax={total || 1} aria-valuenow={ready}>
            {Array.from({ length: segments }, (_, step) => (
              <i key={step} style={{ "--part": segments === 1 ? ready / (total || 1) : Number(step < ready) } as CSSProperties} />
            ))}
          </span>
          {known && <b>{Math.round((ready / (total || 1)) * 100)}%</b>}
        </div>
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
      <Button onClick={() => session.setPage("SafetyPlan")}>
        Open safety plan <ChevronRight size={18} aria-hidden="true" />
      </Button>
    </GoldCard>
  );
}

function SharedPlansCard({ owners }: { owners: { ownerUid: string; ownerName: string }[] | null }) {
  const session = useSession();
  return (
    <GoldCard as="section" className="home-plan" aria-labelledby="home-plan-heading" style={order(0)}>
      <h2 id="home-plan-heading">Shared safety plans</h2>
      <div className="home-plan-main">
        {Boolean(owners?.length) && <strong className="home-plan-count">{owners!.length}</strong>}
        <p>{owners && !owners.length ? "No plans shared yet." : "Plans people have shared with you."}</p>
      </div>
      {Boolean(owners?.length) && (
        <ul className="home-plan-sections" aria-label="People sharing a plan">
          {owners!.map((owner) => (
            <li key={owner.ownerUid}><UserRound size={16} aria-hidden="true" /> <span>{owner.ownerName}</span></li>
          ))}
        </ul>
      )}
      <Button onClick={() => session.setPage("SafetyPlan")}>
        View shared plans <ChevronRight size={18} aria-hidden="true" />
      </Button>
    </GoldCard>
  );
}

/** Staff, 911 and hotlines, always in the first view. */
function SupportCard({ isUser }: { isUser: boolean }) {
  const session = useSession();
  return (
    <section className="home-card home-support" aria-labelledby="home-support-heading" style={order(1)}>
      <h2 id="home-support-heading">{isUser ? "Talk to someone" : "If they are in danger"}</h2>
      {isUser && (
        <Button variant="home-staff" onClick={() => session.setPage("StaffHelp")}>
          <HeartHandshake size={20} aria-hidden="true" /> Staff help
        </Button>
      )}
      <a className="button home-topic" data-topic="danger" href="tel:911"><Phone size={20} aria-hidden="true" /> Call 911</a>
      {isUser ? (
        <Button variant="home-topic" onClick={() => session.setPage("Hotlines")}>
          <LifeBuoy size={20} aria-hidden="true" /> Hotlines
        </Button>
      ) : (
        <a className="button home-topic" href="tel:211"><LifeBuoy size={20} aria-hidden="true" /> 211 Canada</a>
      )}
    </section>
  );
}

/** Up to three lines from the person's own province, or 211 when none are known. */
function LinesCard() {
  const session = useSession();
  const [lines, setLines] = useState<HelpLine[]>([]);
  useEffect(() => {
    let active = true;
    void import("../../../domain/hotline-resources.json").then((file) => {
      if (active) setLines(nearbyLines(file.default, session.profile, 3));
    }).catch(() => undefined);
    return () => { active = false; };
  }, [session.profile]);
  const shown = lines.length ? lines : [{ name: "211 Canada", phone: "211", hours: "Local help and shelters" }];
  return (
    <section className="home-card home-lines" aria-labelledby="home-lines-heading" style={order(5)}>
      <h2 id="home-lines-heading">Phone lines</h2>
      <ul className="home-rows">
        {shown.map((line) => (
          <li key={line.name + line.phone}>
            <a href={`tel:${line.phone.replace(/[^\d+]/g, "")}`}>
              <ShapeMark shape="flower" tint="sky" solid><Phone size={20} /></ShapeMark>
              <span><strong>{line.name}</strong><small>{line.phone} · {line.hours}</small></span>
            </a>
          </li>
        ))}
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
    <section className="home-card home-chats" aria-labelledby="home-chats-heading" style={order(4)}>
      <h2 id="home-chats-heading">Recent chats</h2>
      {identity && recent.length > 0 ? (
        <ul className="home-rows">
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
    { shape: "square", tint: "lilac" }, { shape: "cookie", tint: "sun" }, { shape: "clover", tint: "rose" },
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
  // A tile shows a line only when there is something to count.
  const details: Partial<Record<Page, string>> = {
    Notes: [
      entries.length > incidents && count(entries.length - incidents, "note"),
      incidents > 0 && count(incidents, "incident"),
    ].filter(Boolean).join(", "),
    Documents: files ? count(files, "file") : "",
    Messages: chats?.length ? count(chats.length, "chat") : "",
    Contacts: people ? count(people, "person", "people") : "",
  };
  const hour = new Date().getHours();
  const greeting = hour >= 5 && hour < 12 ? "Good morning" : hour >= 12 && hour < 17 ? "Good afternoon" : "Good evening";
  // The person's own first name only. The username is never used to greet them.
  const name = session.profile?.fullName.trim().split(/\s+/)[0];
  return (
    <div className="safe-dashboard home-page">
      <p className="home-greeting">{name ? `${greeting}, ${name}` : greeting}</p>
      <div className="home-top">
        {isUser ? <PlanCard sections={sections} /> : <SharedPlansCard owners={owners} />}
        <SupportCard isUser={isUser} />
      </div>
      <Tiles details={details} />
      <div className="home-bottom">
        <section className="home-card home-note" aria-labelledby="home-note-heading" style={order(3)}>
          <h2 id="home-note-heading">Quick note</h2>
          <NoteQuickAdd />
        </section>
        <ChatsCard chats={chats} />
        {isUser && <LinesCard />}
      </div>
      {isUser ? (
        <Tips title="Good to know" items={[
          ["Quick Exit does not clear your browser history.", History],
          ["Use a device only you can check.", MonitorSmartphone],
          ["Emergency alerts Olive Branch. It does not call 911.", Siren],
        ]} />
      ) : (
        <Tips title="How to help" items={[
          ["Listen, and believe them.", Ear],
          ["Let them choose what happens next.", UserCheck],
          ["Ask before you call or visit.", PhoneCall],
        ]} />
      )}
    </div>
  );
}
