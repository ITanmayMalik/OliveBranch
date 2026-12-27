// Cover users: flat drawn card pictures and the card back for the Nature Pairs memory game.
import type { ReactNode } from "react";

const INK = "#26304a";

const each = <T,>(items: T[], draw: (item: T, i: number) => ReactNode) => items.map((item, i) => <g key={i}>{draw(item, i)}</g>);

/** Draws one shape n times around x, y. */
const ring = (n: number, shape: ReactNode, x = 50, y = 50, from = 0) => (
  <g transform={`translate(${x} ${y})`}>{each(Array.from({ length: n }, (_, i) => from + (i * 360) / n), (a) => <g transform={`rotate(${a})`}>{shape}</g>)}</g>
);

/** Draws a left half and its mirror image. */
const both = (half: ReactNode) => <>{half}<g transform="translate(100 0) scale(-1 1)">{half}</g></>;

const dots = (spots: number[][], fill: string, r = 3) => <g fill={fill}>{each(spots, ([x, y, own]) => <circle cx={x} cy={y} r={own ?? r} />)}</g>;

const line = (d: string, color: string, width: number) => <path d={d} fill="none" stroke={color} strokeWidth={width} strokeLinecap="round" strokeLinejoin="round" />;

/** A two-tone leaf growing from x, y; turn 0 points up. */
function Leaf({ x, y, turn = 0, l = 30, w = l * 0.36, fill = "#4f9a55", shade = "#2f7244" }: { x: number; y: number; turn?: number; l?: number; w?: number; fill?: string; shade?: string }) {
  const side = (s: number) => `M0 0C${s * w * 1.35} ${-l * 0.25} ${s * w * 1.2} ${-l * 0.7} 0 ${-l}Z`;
  return <g transform={`translate(${x} ${y}) rotate(${turn})`}><path d={side(-1)} fill={fill} /><path d={side(1)} fill={shade} /></g>;
}

/** The slice of an ellipse between two x positions, for stripes. */
function band(cx: number, cy: number, rx: number, ry: number, from: number, to: number) {
  const h = (x: number) => ry * Math.sqrt(Math.max(0, 1 - ((x - cx) / rx) ** 2));
  return `M${from} ${cy - h(from)}A${rx} ${ry} 0 0 1 ${to} ${cy - h(to)}V${cy + h(to)}A${rx} ${ry} 0 0 1 ${from} ${cy + h(from)}Z`;
}

const CLOUD = "M27 60a16 16 0 0 1-1-32 24 24 0 0 1 45-5 19 19 0 0 1 3 37Z";

export const MEMORY_PICTURES: { name: string; tint: string; art: ReactNode }[] = [
  {
    name: "flower", tint: "#fde3ec",
    art: <>
      {ring(6, <ellipse cy="-24" rx="13" ry="16.5" fill="#dc4a83" />)}
      {ring(6, <ellipse cy="-19" rx="4" ry="10" fill="#a42a5e" />)}
      <circle cx="50" cy="50" r="12" fill="#f7c244" /><circle cx="50" cy="50" r="5.5" fill="#dd8f24" />
    </>,
  },
  {
    name: "moon", tint: "#dfe3f8",
    art: <>
      <circle cx="50" cy="50" r="40" fill="#35427f" />
      <path d="M57 20A31 31 0 1 0 80 59 25 25 0 0 1 57 20Z" fill="#fbe6a6" />
      {each([[73, 36, 1], [82, 53, 0.5]], ([x, y, s]) => <path d="M0-9 2.4-2.4 9 0 2.4 2.4 0 9-2.4 2.4-9 0-2.4-2.4Z" fill="#fff" transform={`translate(${x} ${y}) scale(${s})`} />)}
    </>,
  },
  {
    name: "sun", tint: "#fff1c9",
    art: <>
      {ring(12, <path d="M-6.5-27 0-42 6.5-27Z" fill="#ee8a25" />)}
      <circle cx="50" cy="50" r="24" fill="#f0a02b" />
      <path d="M50 26a24 24 0 0 0-15 42.7a27 27 0 0 0 35.5-29.7A24 24 0 0 0 50 26Z" fill="#fbc33c" />
    </>,
  },
  {
    name: "olive", tint: "#e6f0d3",
    art: <>
      {line("M22 88Q50 62 68 16", "#6d5a34", 4)}
      <Leaf x={68} y={20} turn={14} l={16} />
      <Leaf x={62} y={36} turn={62} l={31} /><Leaf x={59} y={41} turn={-52} l={36} />
      <Leaf x={48} y={60} turn={-74} l={39} />
      <Leaf x={34} y={77} turn={82} l={30} />
      {each([[69, 58, 1], [43, 82, 0]], ([x, y, big]) => big ? <g transform={`translate(${x} ${y}) rotate(-24)`}><ellipse rx="13" ry="17" fill="#6f8427" /><path d="M-13 0C-13-10-7-17 0-17S10-10 10-3 4 12-4 12-13 6-13 0Z" fill="#9db53c" /></g> : null)}
    </>,
  },
  {
    name: "butterfly", tint: "#eadffa",
    art: <>
      {both(<>
        <path d="M50 54C38 53 21 58 21 71 21 84 36 90 43 81 49 73 50 64 50 54Z" fill="#5b36a0" />
        <path d="M50 54C47 28 27 10 14 17 4 24 9 52 27 57 38 60 46 58 50 54Z" fill="#8a5bd6" />
        <path d="M42 48C38 34 27 24 19 26 14 31 19 45 29 49 35 51 39 50 42 48Z" fill="#f6b84a" />
        <circle cx="33" cy="73" r="5.5" fill="#f2a3c7" />
        {line("M50 32Q47 20 40 15", INK, 2.6)}
      </>)}
      <rect x="46.5" y="30" width="7" height="48" rx="3.5" fill={INK} />
    </>,
  },
  {
    name: "fish", tint: "#d3f0f0",
    art: <>
      <path d="M36 32C42 18 56 16 64 22L62 38ZM40 68C44 80 54 82 60 78L58 64Z" fill="#c4500f" />
      <path d="M70 50 91 28C86 42 86 58 91 72Z" fill="#c4500f" />
      <ellipse cx="43" cy="50" rx="35" ry="23" fill="#f0792b" />
      <path d={band(43, 50, 35, 23, 29, 38)} fill="#fff" /><path d={band(43, 50, 35, 23, 57, 65)} fill="#fff" />
      <circle cx="20" cy="45" r="3.6" fill={INK} />
    </>,
  },
  {
    name: "cactus", tint: "#fbe9d3",
    art: <g transform="translate(50 50) scale(1.04) translate(-50 -49.5)">
      {line("M50 54H31a6 6 0 0 1-6-6V38", "#2f9277", 12)}
      {line("M50 46H69a6 6 0 0 0 6-6V29", "#1e6f5a", 12)}
      <path d="M37 70V30a13 13 0 0 1 26 0V70Z" fill="#2f9277" /><path d="M52 17a13 13 0 0 1 11 13V70H52Z" fill="#1e6f5a" />
      {ring(5, <ellipse cy="-6" rx="4.4" ry="6" fill="#ee5f8f" />, 50, 19)}<circle cx="50" cy="19" r="3.4" fill="#f9cf57" />
      <path d="M31 72H69L64 90H36Z" fill="#b4532c" /><rect x="27" y="65" width="46" height="10" rx="3" fill="#d9713f" />
    </g>
  },
  {
    name: "mushroom", tint: "#fbe2da",
    art: <>
      <path d="M39 52H61C60 66 63 76 67 84 68 89 65 90 61 90H39C35 90 32 89 33 84 37 76 40 66 39 52Z" fill="#fff6e2" />
      <path d="M53 52H61C60 66 63 76 67 84 68 89 65 90 61 90H52C56 78 55 66 53 52Z" fill="#e2c9a0" />
      <path d="M10 52C10 28 28 11 50 11S90 28 90 52C90 60 74 63 50 63S10 60 10 52Z" fill="#a92523" />
      <path d="M10 52C10 28 28 11 50 11S90 28 90 52C76 56 24 56 10 52Z" fill="#d93a33" />
      {dots([[48, 28, 8], [27, 42, 6], [70, 40, 7]], "#fff6e2")}
    </>,
  },
  {
    name: "rain", tint: "#dcecf9",
    art: <>
      <path d={CLOUD} fill="#4583bd" /><path d="M13.3 53A16 16 0 0 1 26 28 24 24 0 0 1 71 23 19 19 0 0 1 83.8 53Z" fill="#70abdd" />
      {each([[28, 68], [50, 74], [72, 68]], ([x, y]) => <path d={`M${x} ${y - 2}c4 6 6 9 6 12a6 6 0 0 1-12 0c0-3 2-6 6-12Z`} fill="#235f9c" />)}
    </>,
  },
  {
    name: "owl", tint: "#f1e4d2",
    art: <>
      <path d="M20 10Q34 18 50 18T80 10C84 24 84 38 84 54 84 76 70 90 50 90S16 76 16 54C16 38 16 24 20 10Z" fill="#8a5730" />
      <ellipse cx="50" cy="67" rx="21" ry="23" fill="#e9c592" />
      {both(<path d="M16 46C30 54 34 70 30 83 20 77 15 66 16 46Z" fill="#5f3819" />)}
      {each([[41, 65], [50, 65], [59, 65], [45.5, 75], [54.5, 75]], ([x, y]) => line(`M${x - 3} ${y}q3 4 6 0`, "#8a5730", 2.4))}
      {both(<><circle cx="34" cy="38" r="15.5" fill="#fff4df" /><circle cx="35" cy="38" r="8" fill={INK} /><circle cx="37.5" cy="35.5" r="2.4" fill="#fff" /></>)}
      <path d="M43 44H57L50 57Z" fill="#f0982b" />
    </>,
  },
  {
    name: "rainbow", tint: "#cfe3f8",
    art: <>
      {each(["#d9484a", "#f3a93a", "#4aa564", "#3b7cc4", "#7a4fb0"], (c, i) => { const r = 38 - i * 6.5; return <path d={`M${50 - r} 72V55a${r} ${r} 0 0 1 ${r * 2} 0V72`} fill="none" stroke={c} strokeWidth="6.7" />; })}
      {both(<><path d="M17 84a10 10 0 0 1-1-20 12 12 0 0 1 22 0 10 10 0 0 1-1 20Z" fill="#8fabd6" /><path d="M7 78a10 10 0 0 1 9-14 12 12 0 0 1 22 0 10 10 0 0 1 8 14Z" fill="#fff" /></>)}
    </>,
  },
  {
    name: "shell", tint: "#d8eef0",
    art: <g transform="translate(50 77) scale(.75 .9)">
      <path d="M-20-12H20L13 6H-13Z" fill="#b6523f" />
      {each([[-56, 0], [56, 0], [-28, 0], [28, 0], [0, 0]], ([a], i) => <g transform={`rotate(${a})`}><path d="M0 0-14-53A14 14 0 0 1 14-53Z" fill={i < 2 ? "#e0765c" : i < 4 ? "#f29a7c" : "#fbbd9d"} />{line("M0-22V-52", i < 2 ? "#b6523f" : "#d56a50", 3)}</g>)}
      <path d="M-9-8a9 9 0 0 1 18 0L6 6H-6Z" fill="#b6523f" />
    </g>,
  },
  {
    name: "strawberry", tint: "#fde4e1",
    art: <>
      <path d="M50 91C30 84 13 60 15 42 17 26 36 24 50 30 64 24 83 26 85 42 87 60 70 84 50 91Z" fill="#b81f33" />
      <path d="M50 91C30 84 13 60 15 42 17 26 36 24 50 30 60 26 70 26 75 30 78 54 68 76 50 91Z" fill="#e23b48" />
      {each([[30, 48], [50, 52], [69, 48], [40, 64], [60, 64], [50, 77]], ([x, y]) => <ellipse cx={x} cy={y} rx="2.4" ry="3.6" fill="#fbd98a" />)}
      {each([-100, -55, 55, 100, 0], (a) => <Leaf x={50} y={30} turn={a} l={a ? 27 : 21} w={7} />)}
    </>,
  },
  {
    name: "bee", tint: "#fff3c4",
    art: <g transform="rotate(-12 50 50)">
      <ellipse cx="38" cy="29" rx="12" ry="20" fill="#8fc4df" transform="rotate(-24 38 29)" /><ellipse cx="59" cy="28" rx="12" ry="21" fill="#bfe2f2" transform="rotate(16 59 28)" />
      <path d="M12 60 24 52V68Z" fill={INK} />
      <ellipse cx="52" cy="60" rx="34" ry="23" fill="#f6b926" />
      {each([[28, 37], [46, 55]], ([a, b]) => <path d={band(52, 60, 34, 23, a, b)} fill={INK} />)}
      <path d={band(52, 60, 34, 23, 66, 86)} fill={INK} /><circle cx="76" cy="55" r="3.4" fill="#fff" />
      {line("M76 42Q78 32 87 31", INK, 3)}
    </g>,
  },
  {
    name: "pine", tint: "#dcefe0",
    art: <>
      <rect x="43" y="76" width="14" height="15" rx="2" fill="#7a4a28" />
      {each([[50, 80, 36], [34, 60, 29], [9, 38, 21]], ([top, base, half]) => <><path d={`M50 ${top}L${50 + half} ${base}H${50 - half}Z`} fill="#2d7d50" stroke="#2d7d50" strokeWidth="3" strokeLinejoin="round" /><path d={`M50 ${top}L${50 + half} ${base}H50Z`} fill="#1b5a3b" stroke="#1b5a3b" strokeWidth="3" strokeLinejoin="round" /></>)}
    </>,
  },
  {
    name: "whale", tint: "#d5e9fb",
    art: <g transform="translate(-1.5 -1)">
      {line("M36 32V22M36 22Q34 12 25 14M36 22Q38 12 47 14", "#4fa3de", 5)}
      <path d="M70 58C79 53 80 45 78 38 69 38 63 32 63 24 73 23 80 27 83 33 85 26 90 22 97 23 97 33 92 38 87 41 94 66 78 88 48 88 24 88 9 78 9 62 9 47 20 38 36 38 55 38 58 62 70 58Z" fill="#2c6fb5" />
      <path d="M9 64C26 60 44 70 58 87 55 88 52 88 48 88 24 88 9 79 9 64Z" fill="#f7fbff" />
      {line("M19 68Q33 72 42 85M14 74Q24 78 29 84", "#9cc3e4", 2.6)}
      <path d="M50 66C62 62 71 67 72 76 61 80 53 76 50 66Z" fill="#1c4d86" /><circle cx="28" cy="54" r="3.8" fill={INK} />
    </g>
  },
  {
    name: "maple", tint: "#fbe5d0",
    art: <>
      <path d="M50 8 41 24 33 19 36 40 23 28 20 36 8 34 13 48 8 53 29 69 27 76 48 73V92H50Z" fill="#e2602a" />
      <path d="M50 8 59 24 67 19 64 40 77 28 80 36 92 34 87 48 92 53 71 69 73 76 52 73V92H50Z" fill="#b83f17" />
      {line("M50 74V34M50 66 28 46M50 66 72 46", "#f9c08c", 2.6)}
    </>,
  },
  {
    name: "frog", tint: "#ebf6cc",
    art: <>
      {both(<circle cx="29" cy="30" r="17" fill="#7cb930" />)}
      <path d="M10 56C10 36 28 28 50 28S90 36 90 56C90 76 72 86 50 86S10 76 10 56Z" fill="#7cb930" />
      <path d="M10 58C22 74 78 74 90 58 89 77 72 86 50 86S11 77 10 58Z" fill="#c9e37b" />
      {line("M10.5 58C24 73 76 73 89.5 58", "#44751a", 4)}
      {both(<><circle cx="29" cy="29" r="11" fill="#fff" /><circle cx="31" cy="29" r="6" fill={INK} /><circle cx="45" cy="47" r="1.8" fill="#44751a" /></>)}
    </>,
  },
  {
    name: "tulip", tint: "#f3e2f6",
    art: <>
      {line("M50 50V90", "#2f7244", 5)}
      <Leaf x={50} y={91} turn={-42} l={44} w={9} /><Leaf x={50} y={91} turn={42} l={44} w={9} />
      <path d="M50 10C64 22 66 44 50 58 34 44 36 22 50 10Z" fill="#7d2f98" />
      {both(<path d="M27 15C42 22 52 38 50 60 32 61 22 50 23 36 23 28 24 21 27 15Z" fill="#b45acb" />)}
      <path d="M73 15C58 22 48 38 50 60 68 61 78 50 77 36 77 28 76 21 73 15Z" fill="#9a41b3" />
    </>,
  },
  {
    name: "pear", tint: "#f4f5cd",
    art: <>
      {line("M50 24Q50 14 56 9", "#6d4a28", 4.5)}<Leaf x={51} y={21} turn={-72} l={25} />
      <path d="M50 21C62 21 64 32 66 43 69 53 79 57 79 70 79 84 66 91 50 91S21 84 21 70C21 57 31 53 34 43 36 32 38 21 50 21Z" fill="#9aa428" />
      <path d="M50 21C57 21 58 32 60 44 63 54 70 58 70 68 70 80 58 87 44 87 30 87 21 80 21 70 21 57 31 53 34 43 36 32 38 21 50 21Z" fill="#c9d043" />
    </>,
  },
  {
    name: "ladybird", tint: "#e3f1e0",
    art: <>
      {both(<>{line("M44 20Q40 11 32 10", INK, 3)}{line("M24 42 13 35M21 58H9M25 72 14 80", INK, 4)}</>)}
      <circle cx="50" cy="28" r="17" fill={INK} />
      <path d="M50 26C70 26 82 40 82 58S68 91 50 91Z" fill="#b8211f" /><path d="M50 26C30 26 18 40 18 58S32 91 50 91Z" fill="#e0372f" />
      {line("M50 28V90", INK, 3.5)}
      {both(dots([[34, 45, 6], [30, 64, 5.5], [41, 77, 5]], INK))}
    </>,
  },
  {
    name: "mountain", tint: "#e2e8f2",
    art: <>
      <circle cx="76" cy="27" r="11" fill="#f5b13d" />
      <path d="M68 38 94 84H42Z" fill="#8296b8" />
      <path d="M40 14 80 84H6Z" fill="#5a6d92" /><path d="M40 14 80 84H46L38 60 46 44Z" fill="#3f4f72" />
      <path d="M40 14 54 38.5 47 44 41 36 34 44 27 38.5Z" fill="#fff" />
      <rect x="6" y="80" width="88" height="8" rx="4" fill="#4f9a67" />
    </>,
  },
  {
    name: "sunflower", tint: "#dff0f5",
    art: <>
      {line("M50 60V91", "#2f7244", 5)}<Leaf x={50} y={88} turn={-62} l={32} /><Leaf x={50} y={88} turn={62} l={32} />
      {ring(12, <ellipse cy="-22" rx="5.5" ry="11" fill="#e39a17" />, 50, 40, 15)}
      {ring(12, <ellipse cy="-21" rx="5.5" ry="11" fill="#fbc62f" />, 50, 40)}
      <circle cx="50" cy="40" r="15" fill="#6b3d1c" />{ring(8, <circle cy="-9.5" r="1.7" fill="#c98a45" />, 50, 40)}{ring(4, <circle cy="-4" r="1.7" fill="#c98a45" />, 50, 40)}
    </>,
  },
  {
    name: "turtle", tint: "#d9f0e6",
    art: <>
      <ellipse cx="50" cy="18" rx="9.5" ry="11" fill="#a3c94a" />{dots([[45.5, 14], [54.5, 14]], INK, 1.8)}
      {both(<><ellipse cx="22" cy="35" rx="9" ry="16" fill="#a3c94a" transform="rotate(-48 22 35)" /><ellipse cx="26" cy="78" rx="7" ry="12" fill="#a3c94a" transform="rotate(42 26 78)" /></>)}
      <path d="M46 84H54L50 94Z" fill="#a3c94a" />
      <ellipse cx="50" cy="56" rx="30" ry="33" fill="#12584f" />
      <path d="M50 42 62 49V63L50 70 38 63V49ZM50 38V27C58 27 66 31 71 37L64 45.5ZM50 38V27C42 27 34 31 29 37L36 45.5ZM66 49 74 42C78 51 78 61 74 70L66 63ZM34 49 26 42C22 51 22 61 26 70L34 63ZM64 66.5 71 75C66 81 58 85 52 85V74ZM36 66.5 29 75C34 81 42 85 48 85V74Z" fill="#2b9a86" />
    </>,
  },
  {
    name: "cherry", tint: "#fbe0e4",
    art: <>
      {line("M30 62Q36 36 60 17Q67 40 70 58", "#5c7d33", 4)}<Leaf x={60} y={17} turn={-98} l={38} />
      {each([[30, 70], [71, 66]], ([x, y]) => <g transform={`translate(${x} ${y})`}><circle r="19.5" fill="#8c1230" /><path d="M-19.5 0A19.5 19.5 0 0 1 12-15.4C16 0 4 15-13 14.5A19.5 19.5 0 0 1-19.5 0Z" fill="#c3203f" /><circle cx="-8" cy="-7" r="3.5" fill="#f3a0ae" /></g>)}
    </>,
  },
  {
    name: "wave", tint: "#d4f1ee",
    art: <>
      <path d="M8 86C8 44 30 13 60 13 80 13 92 27 91 45 84 36 72 35 65 43 56 54 66 70 92 72V86Z" fill="#1b929a" />
      <path d="M8 86C12 54 30 30 54 27 43 36 38 48 42 60 47 74 68 80 92 80V86Z" fill="#0d5b68" />
      <path d="M47 15C52 8 63 7 68 12 75 9 84 13 85 20 93 23 95 32 92 37 96 43 92 51 87 50 85 44 83 41 79 40 76 42 72 40 72 36 66 37 62 32 65 28 58 29 54 25 56 21 51 22 47 19 47 15Z" fill="#fff" />
      {dots([[80, 57, 3.6], [71, 52, 2.4]], "#fff")}
      {line("M21 80Q24 62 32 52M34 82Q33 74 34 69", "#5cc0c0", 4)}
      <rect x="5" y="80" width="90" height="9" rx="4.5" fill="#0d5b68" />
    </>
  },
  {
    name: "lemon", tint: "#fdf6bf",
    art: <>
      <Leaf x={68} y={31} turn={-62} l={37} />
      <g transform="rotate(-38 50 54)">
        <path d="M5 54C5 49 10 50 15 45 23 33 35 28 50 28S77 33 85 45C90 50 95 49 95 54S90 58 85 63C77 75 65 80 50 80S23 75 15 63C10 58 5 59 5 54Z" fill="#e0a712" />
        <path d="M5 54C5 49 10 50 15 45 23 33 35 28 50 28S77 33 85 45C90 50 95 49 95 54 86 56 80 70 52 71 26 71 14 57 5 54Z" fill="#fbd82c" />
        {dots([[34, 42], [46, 38], [44, 50], [60, 44]], "#e0a712", 1.8)}
      </g>
    </>
  },
  {
    name: "hedgehog", tint: "#f0e6da",
    art: <>
      <path d="M30 82 22 86 21 77 11 76 16 67 7 62 15 55 9 46 19 43 17 32 28 33 31 22 41 27 48 17 55 26 65 20 67 31 77 31 75 44Z" fill="#4e382c" />
      <path d="M32 80 26 74 28 64 21 57 29 51 28 41 38 41 43 32 51 38 60 33 66 44 70 60Z" fill="#7d5b45" />
      <path d="M62 38C70 40 80 52 92 62 94 66 92 69 88 70 82 78 72 83 60 83H34C40 78 46 74 48 66 50 54 54 42 62 38Z" fill="#eebf8d" />
      <circle cx="92" cy="64" r="4.5" fill={INK} /><circle cx="74" cy="57" r="3.2" fill={INK} /><circle cx="59" cy="54" r="6" fill="#c98a5a" />
      <rect x="38" y="80" width="13" height="7" rx="3.5" fill="#c98a5a" /><rect x="62" y="80" width="13" height="7" rx="3.5" fill="#c98a5a" />
    </>,
  },
  {
    name: "watermelon", tint: "#e2f5dc",
    art: <g transform="rotate(8 50 50)">
      <path d="M50 8 91 74C80 90 20 90 9 74Z" fill="#1f7a45" /><path d="M50 8 87.3 68C76 82 24 82 12.7 68Z" fill="#dcf2b8" />
      <path d="M50 8 84 62.5C74 75 26 75 16 62.5Z" fill="#f2566b" /><path d="M50 8 84 62.5C78 70 66 72 54 72 60 52 58 28 50 8Z" fill="#d23a54" />
      {each([[49, 32], [40, 46], [58, 46], [31, 60], [49, 61], [67, 60]], ([x, y]) => <ellipse cx={x} cy={y} rx="2.6" ry="4.2" fill={INK} />)}
    </g>
  },
  {
    name: "bird", tint: "#e0eefc",
    art: <>
      {line("M44 78V90M56 78V90", "#8a5730", 3.5)}
      <path d="M22 50 4 66 12 74 34 68Z" fill="#1f4f8f" />
      <path d="M90 34 78 26V40Z" fill="#f0a02b" />
      <path d="M62 14C74 14 82 23 82 36 82 62 72 80 50 80 30 80 16 68 16 50 32 54 42 46 44 32 46 20 53 14 62 14Z" fill="#3f86d6" />
      <path d="M81 40C80 64 70 80 50 80 45 80 41 79 37 77 58 74 62 48 81 40Z" fill="#ef7f45" />
      <path d="M20 52C36 58 46 46 58 50 58 66 42 74 28 68 23 64 20 58 20 52Z" fill="#1f4f8f" />
      <circle cx="67" cy="29" r="3.8" fill={INK} />
    </>,
  },
  {
    name: "acorn", tint: "#f7e7c6",
    art: <>
      {line("M50 22Q50 13 57 9", "#5b3516", 5.5)}
      <path d="M22 44H78C78 68 66 82 50 92 34 82 22 68 22 44Z" fill="#b8732a" /><path d="M22 44H64C64 66 58 80 46 89 32 80 22 66 22 44Z" fill="#dc9a43" />
      <path d="M14 46C14 28 30 19 50 19S86 28 86 46C86 52 82 53 78 53H22C18 53 14 52 14 46Z" fill="#744519" />
      {line("M24 44 40 28M42 45 60 27M60 45 75 31M40 45 25 31M58 45 40 27M76 44 60 28", "#a5692f", 2.6)}
    </>,
  },
  {
    name: "snail", tint: "#e4e4f7",
    art: <>
      {line("M80 52 76 32M86 52 91 34", "#c98f4e", 4)}{dots([[76, 31], [91, 33]], INK, 3.6)}
      <path d="M6 84C20 80 30 70 44 70H66C70 70 73 66 73 58 73 48 93 46 93 60 93 76 84 86 70 86H10Q5 86 6 84Z" fill="#edbb74" />
      <circle cx="43" cy="48" r="30" fill="#3f4699" /><circle cx="41" cy="46" r="27" fill="#6169c9" />
      {line("M66 56C58 74 28 70 26 48 25 30 50 24 56 40 60 54 42 60 39 48", "#cfd2f7", 5)}
    </>,
  },
];

const BackLeaf = ({ turn, l, w, light, dark }: { turn: number; l: number; w: number; light: string; dark: string }) => (
  <g transform={`translate(-6 106) rotate(${turn})`}>
    <path d={`M0 0C${-w} ${-l / 4} ${-w} ${-l * 0.68} 0 ${-l}Z`} fill={light} /><path d={`M0 0C${w} ${-l / 4} ${w} ${-l * 0.68} 0 ${-l}Z`} fill={dark} />
  </g>
);
const BackQuarter = ({ x, y, turn = 0, light, dark }: { x: number; y: number; turn?: number; light: string; dark: string }) => (
  <g transform={`translate(${x} ${y}) rotate(${turn})`}>
    <path d="M-25 25V0A25 25 0 0 1 0-25H25Z" fill={light} /><path d="M-25 25H0A25 25 0 0 0 25 0V-25Z" fill={dark} />
  </g>
);

/** The two card backs: four quarter leaves and one big leaf. They take turns, one for each round. */
export function CardBack({ kind }: { kind: "quarters" | "leaves" }) {
  return (
    <svg viewBox="0 0 100 100" width="100%" height="100%" aria-hidden="true" focusable="false" style={{ display: "block" }}>
      {kind === "quarters" ? <>
        <path d="M0 0H100V100H0Z" fill="#246b48" />
        <BackQuarter x={25} y={25} light="#8fc48a" dark="#5da56c" /><BackQuarter x={75} y={25} turn={90} light="#3f9063" dark="#1a4f38" />
        <BackQuarter x={25} y={75} turn={90} light="#3f9063" dark="#1a4f38" /><BackQuarter x={75} y={75} light="#8fc48a" dark="#5da56c" />
      </> : <>
        <path d="M0 0H100V100H0Z" fill="#2f7d55" />
        <BackLeaf turn={4} l={122} w={44} light="#1f5f40" dark="#19503a" /><BackLeaf turn={86} l={122} w={44} light="#1f5f40" dark="#19503a" />
        <BackLeaf turn={45} l={138} w={42} light="#8fc48a" dark="#5da56c" />
      </>}
    </svg>
  );
}
