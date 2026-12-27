// All safe-app roles: neutral coachmark card with red target highlight and step action context.
import "./walkthrough-demo.css";
import { createContext, useContext, useLayoutEffect, useRef, useState } from "react";
import { ArrowRight } from "lucide-react";
import type { Role } from "../../../domain/DomainModels";
import {
  computeWebCoachmarkPlacement,
  nextWalkthroughTourStepId,
  walkthroughTourStepsForRole,
  type WebCoachmarkRect,
} from "./WalkthroughCatalog";

export interface WalkthroughActionState {
  stepId: string | null;
  action: string | null;
}

export const WalkthroughActionContext = createContext<WalkthroughActionState>({
  stepId: null,
  action: null,
});

export function useWalkthroughAction(): WalkthroughActionState {
  return useContext(WalkthroughActionContext);
}

// White on the one green in light mode; the dark theme supplies its own action pair.
const primaryColors: React.CSSProperties = {
  background: "var(--walkthrough-action, var(--olive, #175438))",
  color: "var(--walkthrough-on-action, var(--walkthrough-content, #ffffff))",
};

export function WalkthroughCoachmark({
  role,
  activeStepId,
  onAdvance,
  onOpenContents,
  onSkip,
}: {
  role: Role | undefined;
  activeStepId: string | null;
  onAdvance: (nextStepId: string | null) => void;
  onOpenContents: () => void;
  onSkip: () => void;
}) {
  const skip = useRef(onSkip);
  skip.current = onSkip;
  const cardRef = useRef<HTMLElement>(null);
  const [layout, setLayout] = useState<{
    highlight: WebCoachmarkRect | null;
    style: React.CSSProperties;
  }>({ highlight: null, style: { visibility: "hidden" } });

  const steps = walkthroughTourStepsForRole(role);
  const activeIndex = activeStepId
    ? steps.findIndex((step) => step.id === activeStepId)
    : -1;
  const step = activeIndex >= 0 ? steps[activeIndex] : undefined;

  useLayoutEffect(() => {
    const card = cardRef.current;
    if (!step || !card) return;
    card.scrollTop = 0;
    const main = document.getElementById("main");
    const endForEmergency = (event: Event) => {
      if (event.target instanceof Element && event.target.closest(".safe-header .button.emergency")) skip.current();
    };
    document.addEventListener("click", endForEmergency, true);
    const locked = new Set<HTMLElement>();
    const protectControls = () => {
      main?.querySelectorAll<HTMLElement>("button, input, select, textarea, a, [contenteditable], [tabindex]").forEach(el => {
        if (el.closest("[inert], .modal-exit, .map-quick-exit, #main > .status-banner") || el.querySelector(".modal-exit")) return;
        el.setAttribute("inert", "");
        locked.add(el);
      });
    };
    const preventAction = (event: Event) => {
      if (!(event.target instanceof Element) || event.target.closest(".modal-exit, .map-quick-exit, #main > .status-banner")) return;
      event.preventDefault();
      event.stopPropagation();
    };
    const events = ["click", "submit", "change", "drop"];
    events.forEach(type => main?.addEventListener(type, preventAction, true));

    let current: Element | undefined;
    const measure = () => {
      const viewportWidth = window.innerWidth;
      const viewportHeight = window.innerHeight;
      const rect = card.getBoundingClientRect();
      const cardHeight = Math.max(rect.height, card.scrollHeight + 2, 1);
      const cardWidth = rect.width || Math.min(368, viewportWidth - 32);
      let safeTop = 10;
      let safeBottom = viewportHeight - 10;
      for (const exit of document.querySelectorAll(".floating-quick-exit, .modal-exit, .map-quick-exit")) {
        const box = exit.getBoundingClientRect();
        if (!box.width || box.bottom <= 0 || box.top >= viewportHeight) continue;
        if (box.top + box.bottom < viewportHeight) safeTop = Math.max(safeTop, box.bottom + 10);
        else safeBottom = Math.min(safeBottom, box.top - 10);
      }
      const target = step.targetSelector?.split(",").map(selector => document.querySelector(selector.trim()))
        .find(el => el && el.getBoundingClientRect().width > 0 && getComputedStyle(el).visibility !== "hidden") ?? undefined;
      if (target !== current) {
        if (current) resize?.unobserve(current);
        current = target;
        if (target) {
          resize?.observe(target);
          const box = target.getBoundingClientRect();
          if (box.top < safeTop || box.bottom > safeBottom || target.closest(".modal")) {
            target.scrollIntoView?.({ block: box.height > safeBottom - safeTop ? "start" : "center", behavior: "instant" });
          }
        }
      }
      const box = target?.getBoundingClientRect();
      const top = Math.max(0, box?.top ?? 0);
      const bottom = Math.min(viewportHeight, box?.bottom ?? 0);
      const left = Math.max(6, box?.left ?? 0);
      const right = Math.min(viewportWidth - 6, box?.right ?? 0);
      const headerBottom = target?.querySelector(".modal-top")?.getBoundingClientRect().bottom;
      const position = box && bottom > top && right > left ? computeWebCoachmarkPlacement({
        targetRect: { left, right, top, bottom, height: bottom - top, width: right - left },
        viewportWidth, viewportHeight, cardWidth, cardHeight, safeTop, safeBottom, headerBottom,
      }) : null;
      const maxHeight = position?.maxHeight ?? Math.min(cardHeight, viewportHeight);
      const exit = target?.querySelector(".modal-exit")?.getBoundingClientRect();
      let cardLeft = position?.left ?? (viewportWidth - cardWidth) / 2;
      if (exit && position && position.top + maxHeight > exit.top && position.top < exit.bottom) {
        if (exit.left >= cardWidth + 28) cardLeft = Math.min(cardLeft, exit.left - cardWidth - 12);
        else if (exit.right + cardWidth + 28 <= viewportWidth) cardLeft = Math.max(cardLeft, exit.right + 12);
      }
      setLayout({
        highlight: position?.highlight ?? null,
        style: {
          position: "fixed",
          left: cardLeft,
          top: position?.top ?? Math.max(0, safeBottom - maxHeight),
          maxHeight,
        },
      });
    };
    const resize = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(measure);
    resize?.observe(card);
    document.querySelectorAll(".floating-quick-exit").forEach(exit => resize?.observe(exit));
    const observer = new MutationObserver(() => { protectControls(); measure(); });
    if (main) observer.observe(main, { childList: true, subtree: true, attributes: true, attributeFilter: ["class", "hidden"] });
    protectControls();
    measure();
    window.addEventListener("resize", measure);
    window.addEventListener("scroll", measure, true);
    document.addEventListener("transitionend", measure);
    document.addEventListener("animationend", measure);
    return () => {
      document.removeEventListener("click", endForEmergency, true);
      observer.disconnect();
      resize?.disconnect();
      events.forEach(type => main?.removeEventListener(type, preventAction, true));
      locked.forEach(el => el.removeAttribute("inert"));
      window.removeEventListener("resize", measure);
      window.removeEventListener("scroll", measure, true);
      document.removeEventListener("transitionend", measure);
      document.removeEventListener("animationend", measure);
    };
  }, [step]);

  if (!step) return null;
  const prevId = nextWalkthroughTourStepId(steps, step.id, -1);
  const nextId = nextWalkthroughTourStepId(steps, step.id, 1);

  const { highlight: targetRect, style: placementStyle } = layout;

  return (
    <>
      {targetRect && (
        <div
          aria-hidden="true"
          data-testid="walkthrough-target-highlight"
          className="walkthrough-highlight"
          style={{
            position: "fixed",
            left: `${Math.max(2, targetRect.left - 4)}px`,
            top: `${Math.max(2, targetRect.top - 4)}px`,
            width: `${targetRect.width + 8}px`,
            height: `${targetRect.height + 8}px`,
            border: "3px solid var(--walkthrough-highlight, #c62828)",
            background: "transparent",
            borderRadius: "1.25rem",
            pointerEvents: "none",
            zIndex: 1199,
          }}
        />
      )}
      <aside
        ref={cardRef}
        role="dialog"
        aria-modal="false"
        aria-label={step.title}
        data-testid="walkthrough-active-feature"
        className="walkthrough-card"
        style={placementStyle}
      >
        <div className="walkthrough-card-head">
          <span className="walkthrough-count" style={primaryColors}>
            Step {activeIndex + 1} of {steps.length}
          </span>
          <button type="button" className="walkthrough-link" data-testid="walkthrough-tour-skip" onClick={onSkip}>
            Skip
          </button>
        </div>
        <strong className="walkthrough-card-title">{step.title}</strong>
        <p>{step.body}</p>
        <div className="walkthrough-card-actions">
          <button type="button" className="walkthrough-link" data-testid="walkthrough-tour-toc" onClick={onOpenContents}>
            Contents
          </button>
          {prevId && (
            <button type="button" className="walkthrough-button" data-testid="walkthrough-tour-prev"
              onClick={() => onAdvance(prevId)}>
              Back
            </button>
          )}
          <button type="button" className="walkthrough-button primary" data-testid="walkthrough-tour-next"
            style={primaryColors} onClick={() => onAdvance(nextId)}>
            {nextId ? (
              <>
                Next <ArrowRight size={16} aria-hidden="true" />
              </>
            ) : (
              "Done"
            )}
          </button>
        </div>
      </aside>
    </>
  );
}
