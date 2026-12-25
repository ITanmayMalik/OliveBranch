// All app roles: draws Olive Branch logos and page decoration.
import { useId, type ReactNode } from "react";
import { ArrowRight, ArrowUpRight, Leaf } from "lucide-react";

// Draws the olive branch used beside the website name.
export function Branch({ className = "" }: { className?: string }) {
  return (
    <svg className={className} viewBox="0 0 320 180" fill="none" aria-hidden="true">
      <path d="M20 154C86 134 139 95 280 33" stroke="currentColor" strokeWidth="2.5" />
      <path
        d="M71 131C42 130 38 99 39 89C64 96 79 111 71 131ZM105 114C78 105 82 75 84 64C107 77 119 96 105 114ZM143 92C117 81 124 50 131 40C148 56 157 75 143 92ZM181 72C161 57 171 30 180 23C195 39 194 57 181 72ZM218 54C209 34 229 12 238 10C243 32 233 46 218 54ZM73 131C82 151 110 153 127 143C112 129 90 124 73 131ZM117 107C129 130 157 128 172 117C153 103 133 100 117 107ZM158 87C172 106 198 103 211 90C191 79 172 80 158 87ZM200 64C217 79 243 73 254 59C234 49 214 53 200 64Z"
        fill="currentColor"
        fillOpacity=".7"
      />
      <ellipse cx="149" cy="114" rx="9" ry="13" transform="rotate(-28 149 114)" fill="currentColor" />
      <ellipse cx="105" cy="85" rx="8" ry="11" transform="rotate(20 105 85)" fill="currentColor" />
    </svg>
  );
}

// Combines the branch mark, site name, and short brand line.
export function Logo({ small = false }: { small?: boolean }) {
  return (
    <a href="/" className={`brand ${small ? "small" : ""}`} aria-label="Olive Branch home">
      <Leaf aria-hidden="true" strokeWidth={1.2} />
      <span>olive<span className="brand-second">branch</span><i>®</i></span>
    </a>
  );
}

// Draws the small arrow used in branded links and buttons.
export function Forward({ children }: { children: ReactNode }) {
  return <>{children}<ArrowRight size={18} aria-hidden="true" /></>;
}

// Marks links that open another website or browser tab.
export function External({ href, children }: { href: string; children: ReactNode }) {
  return (
    <a className="text-link" href={href} target="_blank" rel="noopener noreferrer">
      {children}<ArrowUpRight size={16} aria-hidden="true" />
    </a>
  );
}

/**
 * An olive branch that fills in step by step. Parts not reached yet keep their own colours, only faded.
 * It is decoration: the step is always also said in words.
 */
export function OliveProgress({ reached, total = 3 }: { reached: number; total?: number }) {
  const uid = useId().replace(/:/g, "");
  const width = 320 / total;
  return (
    <svg className="olive-progress" viewBox="0 0 320 76" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id={`branch-${uid}`} gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="320" y2="0">
          <stop offset="0" stopColor="var(--branch-green)" />
          <stop offset="1" stopColor="var(--branch-brown)" />
        </linearGradient>
        <linearGradient id={`stem-${uid}`} gradientUnits="userSpaceOnUse" x1="0" y1="44" x2="0" y2="14">
          <stop offset="0" stopColor="var(--branch-brown)" />
          <stop offset="1" stopColor="var(--branch-green)" />
        </linearGradient>
      </defs>
      {Array.from({ length: total }, (_, index) => {
        const x = width * index;
        const middle = x + width / 2;
        return (
          <g key={index} className="olive-part" data-reached={index < reached}>
            <path d={`M${x + 4} 42 Q${middle} 36 ${x + width - 4} 42`} fill="none" stroke={`url(#branch-${uid})`} strokeWidth="5" strokeLinecap="round" />
            <path d={`M${middle - 16} 40 Q${middle - 14} 28 ${middle - 8} 20 M${middle + 6} 39 Q${middle + 12} 30 ${middle + 20} 24 M${middle + 2} 40 L${middle + 4} 50`}
              fill="none" stroke={`url(#stem-${uid})`} strokeWidth="2.5" strokeLinecap="round" />
            <path className="olive-leaf" d={`M${middle - 8} 20 q-4 -16 14 -18 q4 16 -14 18z M${middle + 20} 24 q4 -13 20 -9 q-5 14 -20 9z M${middle - 16} 40 q-18 2 -20 -13 q17 -2 20 13z`} />
            <ellipse className="olive-fruit" cx={middle + 5} cy="60" rx="8" ry="11" transform={`rotate(-14 ${middle + 5} 60)`} />
          </g>
        );
      })}
    </svg>
  );
}
