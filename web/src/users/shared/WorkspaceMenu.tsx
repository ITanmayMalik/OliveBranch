// All signed-in roles: the shared pieces of the side menu.
import { useEffect, useId, useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { ChevronLeft, type LucideIcon } from "lucide-react";
import { Button } from "../../components/SharedComponents";
import { ShapeMark, type Shape, type Tint } from "./safe_app/ShapeMark";
import oliveLogo from "../../assets/welcome_olive_logo.png";

// Each topic colour has one shape, as on the phone.
const shapes: Record<Tint, Shape> = {
  mint: "cookie", sun: "cookie", rose: "clover", sky: "flower", lilac: "square", teal: "circle",
};

/** A small filled badge with the topic's colour and icon. */
export function TopicMark({ tint, danger = false, icon: Icon }: { tint: Tint; danger?: boolean; icon: LucideIcon }) {
  return (
    <span className="topic-mark" data-danger={danger || undefined}>
      <ShapeMark shape={danger ? "circle" : shapes[tint]} tint={tint} solid><Icon aria-hidden="true" /></ShapeMark>
    </span>
  );
}

/** The olive on its soft shape, as on the phone's welcome page. */
export function BrandMark() {
  return (
    <span className="workspace-logo">
      <ShapeMark shape="cookie" tint="mint"><img src={oliveLogo} alt="" /></ShapeMark>
    </span>
  );
}

// Says only how wide the menu is, and is absent while the menu is open. It names no page, role or account.
const storageKey = "olive-layout";
const wideScreen = "(min-width: 60.01rem)";
const readFold = () => {
  try { return localStorage.getItem(storageKey) === "slim"; } catch { return false; }
};

/** Wide screens can fold the menu to its badges. The choice stays in this browser. `keepOpen` opens it for a while. */
export function useMenuFold(keepOpen = false) {
  const [saved, setSaved] = useState(readFold);
  const [wide, setWide] = useState(() => window.matchMedia?.(wideScreen)?.matches ?? true);
  // A press while the menu is held open wins over holding it open.
  const [released, setReleased] = useState(false);
  const folded = wide && saved && (!keepOpen || released);

  useEffect(() => {
    const media = window.matchMedia?.(wideScreen);
    if (!media) return;
    const follow = () => setWide(media.matches);
    follow();
    media.addEventListener("change", follow);
    return () => media.removeEventListener("change", follow);
  }, []);
  useEffect(() => setReleased(false), [keepOpen]);

  // Parts that measure the page, such as the walkthrough card, look again once the menu has settled.
  const settled = useRef(folded);
  useEffect(() => {
    if (settled.current === folded) return;
    settled.current = folded;
    const timer = window.setTimeout(() => window.dispatchEvent(new Event("resize")), 340);
    return () => window.clearTimeout(timer);
  }, [folded]);

  const toggle = () => {
    const next = !folded;
    setSaved(next);
    setReleased(true);
    try {
      if (next) localStorage.setItem(storageKey, "slim");
      else localStorage.removeItem(storageKey);
    } catch { /* Keep the choice for this visit. */ }
  };
  return { wide, folded, toggle };
}

/** The round button on the menu's edge that folds and opens it. */
export function MenuToggle({ fold, controls }: { fold: ReturnType<typeof useMenuFold>; controls: string }) {
  if (!fold.wide) return null;
  return (
    <button type="button" className="menu-toggle" aria-label="Side menu" aria-expanded={!fold.folded}
      aria-controls={controls} onClick={fold.toggle}>
      <ChevronLeft size={18} aria-hidden="true" />
    </button>
  );
}

/** Shows the name of a badge in the folded menu. Entries carry it in data-tip; screen readers already have it. */
export function MenuTip({ folded }: { folded: boolean }) {
  const tip = useRef<HTMLSpanElement>(null);
  const [shown, setShown] = useState<{ text: string; middle: number } | null>(null);
  useEffect(() => {
    const menu = tip.current?.parentElement;
    if (!menu || !folded) return;
    const show = (event: Event) => {
      const entry = (event.target as Element).closest<HTMLElement>("[data-tip]");
      if (!entry) return setShown(null);
      const box = entry.getBoundingClientRect();
      setShown({ text: entry.dataset.tip!, middle: box.top + box.height / 2 });
    };
    const onOver = (event: PointerEvent) => { if (event.pointerType !== "touch") show(event); };
    const onFocus = (event: FocusEvent) => { if ((event.target as Element).matches(":focus-visible")) show(event); };
    const hide = () => setShown(null);
    menu.addEventListener("pointerover", onOver);
    menu.addEventListener("focusin", onFocus);
    const ends = ["pointerleave", "pointerdown", "focusout"];
    ends.forEach((name) => menu.addEventListener(name, hide));
    menu.addEventListener("scroll", hide, true);
    return () => {
      menu.removeEventListener("pointerover", onOver);
      menu.removeEventListener("focusin", onFocus);
      ends.forEach((name) => menu.removeEventListener(name, hide));
      menu.removeEventListener("scroll", hide, true);
      hide();
    };
  }, [folded]);
  return (
    <span ref={tip} key={shown?.text} className="menu-tip" aria-hidden="true" hidden={!shown}
      style={shown ? { transform: `translateY(calc(${shown.middle}px - 50%))` } : undefined}>{shown?.text}</span>
  );
}

/** The account at the foot of the menu. Folded, its picture opens a small card with the name and Sign out. */
export function MenuAccount({ className, folded, avatar, name, detail, onSignOut }: {
  className: string;
  folded: boolean;
  avatar: ReactNode;
  name: string;
  detail?: string;
  onSignOut: () => void;
}) {
  const root = useRef<HTMLDivElement>(null);
  const opener = useRef<HTMLButtonElement>(null);
  const cardId = useId();
  const [open, setOpen] = useState(false);
  const shown = folded && open;
  useEffect(() => { if (!folded) setOpen(false); }, [folded]);
  useEffect(() => {
    if (!shown) return;
    const onPointer = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    // Escape still does Quick Exit where that is its meaning.
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      setOpen(false);
      opener.current?.focus({ preventScroll: true });
    };
    document.addEventListener("pointerdown", onPointer);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", onPointer);
      document.removeEventListener("keydown", onKey);
    };
  }, [shown]);
  const words = <><strong>{name}</strong>{detail && <small>{detail}</small>}</>;
  return (
    <div ref={root} className={className}
      onBlur={(event) => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}>
      <span className="menu-account-picture">
        {avatar}
        {folded && (
          <button ref={opener} type="button" className="menu-account-open" aria-label={`Account, ${name}`}
            aria-expanded={open} aria-controls={open ? cardId : undefined} data-tip={open ? undefined : "Account"}
            onClick={() => setOpen((value) => !value)} />
        )}
      </span>
      <div className="menu-account-name" inert={folded} aria-hidden={folded || undefined}>{words}</div>
      <button type="button" className="workspace-sign-out" inert={folded} aria-hidden={folded || undefined}
        onClick={onSignOut}>Sign out</button>
      {shown && (
        <div id={cardId} className="menu-account-card" role="group" aria-label="Account">
          {words}
          <Button variant="outline" onClick={onSignOut}>Sign out</Button>
        </div>
      )}
    </div>
  );
}

/** The soft piece behind the open page's entry. It glides to the next entry when the page changes. */
export function MenuGlide({ active }: { active: string }) {
  const piece = useRef<HTMLSpanElement>(null);
  const [place, setPlace] = useState<{ y: number; x: number; width: number; height: number } | null>(null);
  useLayoutEffect(() => {
    const nav = piece.current?.parentElement;
    if (!nav) return;
    const measure = () => {
      const entry = nav.querySelector<HTMLElement>('[aria-current="page"]');
      const next = entry && entry.offsetWidth > 0
        ? { y: entry.offsetTop, x: entry.offsetLeft, width: entry.offsetWidth, height: entry.offsetHeight }
        : null;
      // On wide screens the style sheet sets the width, so only a new height or place counts while the menu moves.
      setPlace((last) => last && next && last.y === next.y && last.height === next.height
        && (window.matchMedia?.(wideScreen)?.matches || (last.x === next.x && last.width === next.width)) ? last : next);
    };
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(measure);
    observer.observe(nav);
    return () => observer.disconnect();
  }, [active]);
  // Folded entries are wider than the strip, so focusing one would scroll the icons out of sight.
  useLayoutEffect(() => {
    const nav = piece.current?.parentElement;
    if (!nav) return;
    const stay = () => { if (nav.scrollLeft !== 0) nav.scrollLeft = 0; };
    nav.addEventListener("scroll", stay);
    return () => nav.removeEventListener("scroll", stay);
  }, []);
  return (
    <span ref={piece} className="menu-glide" aria-hidden="true" hidden={!place}
      style={place ? {
        "--glide-x": `${place.x}px`, "--glide-y": `${place.y}px`, "--glide-width": `${place.width}px`, height: place.height,
      } as CSSProperties : undefined} />
  );
}
