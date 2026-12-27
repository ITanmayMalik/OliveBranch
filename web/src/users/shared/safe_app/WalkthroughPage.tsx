// All safe-app roles: Walkthrough Table of Contents launching live multi-step coachmark tours.
import {
  ArrowRight,
  BookOpen,
  FileLock2,
  HeartHandshake,
  History as HistoryIcon,
  Lock,
  LogOut,
  MapPinned,
  MessageCircle,
  NotebookPen,
  PhoneCall,
  Play,
  ShieldCheck,
} from "lucide-react";
import { useSession } from "../../../session/SessionProvider";
import { Button } from "../../../components/SharedComponents";
import { ShapeMark, type Shape, type Tint } from "./ShapeMark";
import {
  clampWalkthroughStep,
  nextWalkthroughTopicIndex,
  nextWalkthroughTourStepId,
  nextWalkthroughTourTopicId,
  walkthroughStepCountForTopic,
  walkthroughTopicGroups,
  walkthroughTopicsForRole,
  walkthroughTourStepsForRole,
  type WebWalkthroughTopic,
} from "./WalkthroughCatalog";

export {
  clampWalkthroughStep,
  nextWalkthroughTopicIndex,
  nextWalkthroughTourStepId,
  nextWalkthroughTourTopicId,
  walkthroughTopicGroups,
  walkthroughTopicsForRole,
  type WebWalkthroughTopic,
};

// Each topic keeps the icon, colour and badge shape it has elsewhere.
const TOPIC_MARKS: Record<string, [typeof ShieldCheck, Tint, Shape]> = {
  cover_entry: [Lock, "mint", "cookie"],
  quick_exit: [LogOut, "mint", "cookie"],
  safety_plan: [ShieldCheck, "mint", "cookie"],
  notes_incidents: [NotebookPen, "sun", "cookie"],
  documents: [FileLock2, "rose", "clover"],
  messaging_voice: [MessageCircle, "sky", "flower"],
  location: [MapPinned, "teal", "circle"],
  staff_help: [HeartHandshake, "sky", "flower"],
  hotlines_contacts: [PhoneCall, "sky", "flower"],
  activity_settings: [HistoryIcon, "sun", "cookie"],
};

export default function WalkthroughPage({
  onStartTour,
}: {
  onStartTour?: (targetId: string) => void;
}) {
  const session = useSession();
  const role = session.profile?.role;
  const topics = walkthroughTopicsForRole(role);
  const steps = walkthroughTourStepsForRole(role);
  const groups = walkthroughTopicGroups(topics);

  const launchTarget = (targetId: string, fallbackPage: WebWalkthroughTopic["tourPage"]) => {
    if (onStartTour) {
      onStartTour(targetId);
    } else {
      session.setPage(fallbackPage);
    }
  };

  return (
    <div className="safe-dashboard walkthrough-page" data-testid="walkthrough-page">
      <section className="panel walkthrough-toc-header" aria-labelledby="walkthrough-toc-heading">
        <div>
          <h2 id="walkthrough-toc-heading">How it works</h2>
          <p>Pick a feature, or see them all.</p>
        </div>
        <div className="walkthrough-toc-actions">
          <span className="tag">{steps.length} steps</span>
          <Button
            data-testid="walkthrough-start-tour"
            onClick={() => steps[0] && launchTarget(steps[0].id, steps[0].tourPage)}
          >
            <Play size={16} aria-hidden="true" /> Start walkthrough
          </Button>
        </div>
      </section>

      <section
        className="safe-dashboard-section"
        aria-label="Walkthrough table of contents"
        data-testid="walkthrough-toc"
      >
        {groups.map((group) => (
          <div className="walkthrough-toc-group" key={group.category.id}>
            <h3>{group.category.label}</h3>
            <div className="safe-shortcuts">
              {group.topics.map((topic) => {
                const [TopicIcon, tint, shape] = TOPIC_MARKS[topic.id] ?? [BookOpen, "teal", "circle"];
                const stepCount = walkthroughStepCountForTopic(role, topic.id);
                return (
                  <button
                    key={topic.id}
                    type="button"
                    className="safe-task"
                    data-testid={`walkthrough-toc-${topic.id}`}
                    onClick={() => launchTarget(topic.id, topic.tourPage)}
                  >
                    <ShapeMark shape={shape} tint={tint} solid>
                      <TopicIcon size={21} />
                    </ShapeMark>
                    <span className="safe-task-copy">
                      <strong className="walkthrough-toc-title">
                        <span>{topic.title}</span>
                        <span className="tag">{stepCount} steps</span>
                      </strong>
                      <span>{topic.summary}</span>
                    </span>
                    <ArrowRight className="safe-task-arrow" size={18} aria-hidden="true" />
                  </button>
                );
              })}
            </div>
          </div>
        ))}
      </section>
    </div>
  );
}
