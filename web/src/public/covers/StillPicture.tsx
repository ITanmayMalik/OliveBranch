// Cover users: keeps the detailed drawings light, so the page stays smooth when it changes colour or moves.
import { useLayoutEffect, useRef, useState, type ReactNode } from "react";

const pictures = new Map<string, string>();

/** Draws its svg once, then shows it as a single image instead of hundreds of shapes. `id` names the drawing. */
export function StillPicture({ id, children }: { id: string; children: ReactNode }) {
  const holder = useRef<HTMLSpanElement>(null);
  const [src, setSrc] = useState(() => pictures.get(id));
  useLayoutEffect(() => {
    const svg = holder.current?.querySelector("svg");
    if (src || !svg) return;
    const next = `data:image/svg+xml,${encodeURIComponent(new XMLSerializer().serializeToString(svg))}`;
    pictures.set(id, next);
    setSrc(next);
  }, [id, src]);
  if (src) return <img className="still-picture" src={src} alt="" draggable={false} />;
  return <span ref={holder} className="still-picture">{children}</span>;
}
