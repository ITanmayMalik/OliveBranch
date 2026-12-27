// Safe-app users: the gold line card, used for the safety plan on Home and on its own page.
import type { HTMLAttributes, ReactNode } from "react";

type Point = [number, number];

/** A point on the stem and the stem's direction there, in radians. */
const stemPoint = (t: number): { at: Point; angle: number } => {
  const u = 1 - t;
  const [a, b, c, d]: Point[] = [[168, 240], [170, 172], [136, 100], [82, 54]];
  const mix = (i: 0 | 1) => a[i] * u ** 3 + b[i] * 3 * u * u * t + c[i] * 3 * u * t * t + d[i] * t ** 3;
  const slope = (i: 0 | 1) => (b[i] - a[i]) * u * u + (c[i] - b[i]) * 2 * u * t + (d[i] - c[i]) * t * t;
  return { at: [mix(0), mix(1)], angle: Math.atan2(slope(1), slope(0)) };
};
const show = (x: number, y: number) => `${x.toFixed(2)} ${y.toFixed(2)}`;

const stem = (() => {
  const left: string[] = [];
  const right: string[] = [];
  for (let step = 0; step <= 24; step += 1) {
    const t = step / 24;
    const { at: [x, y], angle } = stemPoint(t);
    const half = (6.5 * (1 - 0.78 * t)) / 2;
    const across: Point = [Math.sin(angle) * half, -Math.cos(angle) * half];
    left.push(show(x + across[0], y + across[1]));
    right.unshift(show(x - across[0], y - across[1]));
  }
  return `M${[...left, ...right].join("L")}Z`;
})();

/** Each leaf: where it leaves the stem, its angle from the stem, length, width share and bend share. */
const leaves = [
  [0.13, -58, 46, 0.19, -0.1], [0.17, 50, 66, 0.18, 0.13], [0.42, -50, 62, 0.175, -0.12],
  [0.4, 54, 54, 0.2, 0.1], [0.6, -50, 56, 0.18, -0.08], [0.64, 38, 68, 0.165, 0.14],
  [0.82, -42, 46, 0.19, -0.12], [0.86, 44, 40, 0.2, 0.1], [1, -3, 50, 0.18, -0.06],
].map(([share, turn, l, width, bend]) => {
  const { at: [x, y], angle: along } = stemPoint(share);
  const angle = along + (turn * Math.PI) / 180;
  const k = l * width;
  const e = l * bend;
  const curve = (...points: Point[]) => `C${points.map(([px, py]) => show(
    x + px * Math.cos(angle) - py * Math.sin(angle),
    y + px * Math.sin(angle) + py * Math.cos(angle),
  )).join(" ")}`;
  const start = `M${show(x, y)}`;
  return {
    outline: `${start}${curve([0.22 * l, -1.05 * k], [0.68 * l, 0.55 * e - 1.12 * k], [l, e])}${
      curve([0.74 * l, 0.7 * e + 0.9 * k], [0.3 * l, 0.95 * k], [0, 0])}Z`,
    rib: `${start}${curve([0.35 * l, 0.08 * e], [0.6 * l, 0.38 * e], [0.8 * l, 0.68 * e])}`,
  };
});

/** Two olives on short stalks. */
const olives = ([[0.3, -25, -9, 10], [0.735, -21, -3, 7.5]] as const).map(([share, reachX, reachY, radius]) => {
  const [x, y] = stemPoint(share).at;
  const [toX, toY] = [x + reachX, y + reachY];
  return {
    stalk: `M${show(x, y)}Q${show((x + toX) / 2 + 3, (y + toY) / 2 - 3)} ${show(toX, toY)}`,
    body: { cx: toX, cy: toY + 0.85 * radius, rx: 0.8 * radius, ry: radius },
  };
});

export function GoldCard({ as: Tag = "div", onClick, className = "", children, ...props }: {
  as?: "div" | "section" | "header" | "article";
  /** Makes the whole card one button. */
  onClick?: () => void;
  className?: string;
  children: ReactNode;
} & Omit<HTMLAttributes<HTMLElement>, "onClick">) {
  const inside = (
    <>
      <span className="gold-card-branch" aria-hidden="true">
        <svg viewBox="0 0 200 214" focusable="false">
          {leaves.map(({ outline, rib }) => (
            <g key={outline} className="gold-card-leaf">
              <path d={outline} pathLength={1} />
              <path d={rib} pathLength={1} />
            </g>
          ))}
          <g className="gold-card-wood">
            <path d={stem} />
            {olives.map(({ stalk, body }) => (
              <g key={stalk}>
                <path className="gold-card-stalk" d={stalk} />
                <ellipse {...body} />
              </g>
            ))}
          </g>
        </svg>
      </span>
      {children}
    </>
  );
  const name = `gold-card ${className}`.trim();
  return onClick
    ? <button {...props} type="button" className={name} onClick={onClick}>{inside}</button>
    : <Tag {...props} className={name}>{inside}</Tag>;
}
