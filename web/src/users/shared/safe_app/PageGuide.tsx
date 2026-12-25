// Safe-app users: short ideas under a page that would otherwise be mostly empty.
import {
  Camera, CalendarClock, Eye, FileHeart, Gavel, HandHelping, House, IdCard, KeyRound, Landmark, Link2, LockKeyhole,
  MapPin, MessagesSquare, Scale, ShieldCheck, Stethoscope, Users, type LucideIcon,
} from "lucide-react";
import type { Page } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import { Button } from "../../../components/SharedComponents";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";

type Idea = { text: string; icon: LucideIcon };
type Guide = { title: string; ideas: [Idea, Idea, Idea] | [Idea, Idea, Idea, Idea]; open?: { page: Page; label: string } };

const looks: { shape: Shape; tint: Tint }[] = [
  { shape: "flower", tint: "sun" }, { shape: "square", tint: "rose" },
  { shape: "burst", tint: "sky" }, { shape: "clover", tint: "mint" },
];

const guides: Partial<Record<Page, Guide>> = {
  Notes: { title: "Worth writing down", ideas: [
    { text: "The date and time", icon: CalendarClock },
    { text: "What was said or done", icon: MessagesSquare },
    { text: "Who saw or heard it", icon: Eye },
    { text: "Photos of damage or injuries", icon: Camera },
  ] },
  Documents: { title: "Worth keeping a copy of", ideas: [
    { text: "ID and passports", icon: IdCard },
    { text: "Bank and benefit papers", icon: Landmark },
    { text: "Medical records", icon: FileHeart },
    { text: "Court or police papers", icon: Gavel },
  ] },
  Contacts: { title: "Good people to add", ideas: [
    { text: "Someone close by", icon: MapPin },
    { text: "Someone you could stay with", icon: House },
    { text: "Your doctor or clinic", icon: Stethoscope },
    { text: "Your lawyer or support worker", icon: Scale },
  ], open: { page: "SafetyPlan", label: "Add them to your plan" } },
  StaffHelp: { title: "Things you can ask about", ideas: [
    { text: "Building your safety plan", icon: ShieldCheck },
    { text: "Finding a place to stay", icon: House },
    { text: "Talking through next steps", icon: HandHelping },
    { text: "Who else can help", icon: Users },
  ], open: { page: "Hotlines", label: "Call someone now" } },
  Activity: { title: "See something that wasn’t you?", ideas: [
    { text: "Change your password", icon: KeyRound },
    { text: "Change your PIN", icon: LockKeyhole },
    { text: "Replace your private link", icon: Link2 },
  ], open: { page: "Settings", label: "Secure my account" } },
};

export function PageGuide({ page }: { page: Page }) {
  const session = useSession();
  const guide = guides[page];
  if (!guide) return null;
  const open = guide.open;
  return (
    <section className="page-guide" aria-labelledby="page-guide-title">
      <div className="page-guide-head">
        <h2 id="page-guide-title">{guide.title}</h2>
        {open && <Button variant="outline" onClick={() => session.setPage(open.page)}>{open.label}</Button>}
      </div>
      <ul>
        {guide.ideas.map(({ text, icon: Icon }, index) => (
          <li key={text} data-tint={looks[index].tint}>
            <ShapeMark {...looks[index]} solid><Icon size={26} /></ShapeMark>
            {text}
          </li>
        ))}
      </ul>
    </section>
  );
}
