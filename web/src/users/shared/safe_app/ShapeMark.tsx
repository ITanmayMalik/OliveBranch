// Safe-app users: the coloured shapes behind icons on Home and the page guides.
import type { ReactNode } from "react";

const point = (radius: number, step: number, total: number) => {
  const angle = (step / total) * Math.PI * 2 - Math.PI / 2;
  return `${(50 + radius * Math.cos(angle)).toFixed(2)} ${(50 + radius * Math.sin(angle)).toFixed(2)}`;
};
// Curves through a ring of points that swing between two radii.
const ring = (bumps: number, outer: number, inner: number) => {
  const total = bumps * 4;
  const radii = [outer, (outer + inner) / 2, inner, (outer + inner) / 2];
  const at = (step: number) => point(radii[step % 4], step, total);
  let path = `M${at(1)}`;
  for (let step = 2; step <= total; step += 2) path += `Q${at(step)} ${at(step + 1)}`;
  return `${path}Z`;
};

const paths = {
  flower: ring(8, 52, 38),
  cookie: ring(6, 51, 42),
  burst: ring(12, 51, 42),
  clover: ring(4, 56, 34),
  circle: "M50 2a48 48 0 1 0 0 96 48 48 0 0 0 0-96Z",
  square: "M50 2C86 2 98 14 98 50S86 98 50 98 2 86 2 50 14 2 50 2Z",
};
export type Shape = keyof typeof paths;
export type Tint = "mint" | "sun" | "rose" | "sky" | "lilac" | "teal";

/** Each topic colour has its own outline, the same as in the phone app. */
export const shapeOf: Record<Tint, Shape> = {
  mint: "cookie", sun: "cookie", rose: "clover", sky: "flower", lilac: "square", teal: "circle",
};

export function ShapeMark({ shape, tint, solid = false, size, children }: {
  shape?: Shape;
  tint: Tint;
  /** Small 36, medium 44, large 88 pixels. The icon then fills half of it. */
  size?: "sm" | "md" | "lg";
  /** Fills with the strong colour instead of the soft one. */
  solid?: boolean;
  children: ReactNode;
}) {
  return (
    <span className="shape-mark" data-tint={tint} data-solid={solid || undefined} data-size={size} aria-hidden="true">
      <svg viewBox="0 0 100 100" focusable="false"><path d={paths[shape ?? shapeOf[tint]]} /></svg>
      <span>{children}</span>
    </span>
  );
}
