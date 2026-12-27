// Cover users: flat drawn artwork for each Little Grove game, plus the landscape behind the board.
import { StillPicture } from "./StillPicture";
import type { ReactNode } from "react";
import type { GroveGameId } from "./grove-games";

const each = <T,>(items: T[], draw: (item: T, i: number) => ReactNode) => items.map((item, i) => <g key={i}>{draw(item, i)}</g>);

function Sprig({ x, y, s = 1, turn = 0, color = "#4f8a3f" }: { x: number; y: number; s?: number; turn?: number; color?: string }) {
  return (
    <g transform={`translate(${x} ${y}) rotate(${turn}) scale(${s})`} fill={color}>
      <path d="M-1.5 0h3v-34h-3z" />
      <path d="M0-8c-4-14-16-16-24-14 2 12 12 18 24 14Z" />
      <path d="M0-20c4-14 16-16 24-14-2 12-12 18-24 14Z" />
    </g>
  );
}

function Letter({ x, y, size = 24, fill = "#fff", children }: { x: number; y: number; size?: number; fill?: string; children: ReactNode }) {
  return <text x={x} y={y + size * 0.36} fontSize={size} fill={fill} textAnchor="middle" fontFamily="system-ui, sans-serif" fontWeight="800">{children}</text>;
}

/** A rounded piece centred on x, y with one solid darker edge below it, and optional text. */
function Piece({ x, y, w, h = w, r = 9, fill, shade, drop = 5, turn = 0, ink = "#fff", size = w * 0.62, children }: {
  x: number; y: number; w: number; h?: number; r?: number; fill: string; shade?: string; drop?: number; turn?: number; ink?: string; size?: number; children?: ReactNode;
}) {
  return (
    <g transform={`translate(${x} ${y}) rotate(${turn})`}>
      {shade && <rect x={-w / 2} y={-h / 2 + drop} width={w} height={h} rx={r} fill={shade} />}
      <rect x={-w / 2} y={-h / 2} width={w} height={h} rx={r} fill={fill} />
      {typeof children === "string" ? <Letter x={0} y={0} size={size} fill={ink}>{children}</Letter> : children}
    </g>
  );
}

function Blossom({ s = 1 }: { s?: number }) {
  return (
    <g transform={`scale(${s})`}>
      {each([0, 72, 144, 216, 288], (a) => <ellipse cy="-17" rx="11" ry="15" fill="#e0573f" transform={`rotate(${a})`} />)}
      {each([36, 108, 180, 252, 324], (a) => <ellipse cy="-13" rx="4" ry="9" fill="#a93528" transform={`rotate(${a})`} />)}
      <circle r="10" fill="#f6c445" />
    </g>
  );
}

/** A car seen from above, driving to the right. */
function TopCar({ x, y, length = 110, turn = 0, fill, shade, roof, truck = false }: { x: number; y: number; length?: number; turn?: number; fill: string; shade: string; roof: string; truck?: boolean }) {
  const h = length / 2;
  const cabin = truck ? 40 : length - 40;
  const inset = length < 90 ? 15 : 22;
  return (
    <g>
      <rect x={-h} y="-25" width={length} height="50" rx="14" fill="#38435a" transform={`translate(${x} ${y + 7}) rotate(${turn})`} />
      <g transform={`translate(${x} ${y}) rotate(${turn})`}>
        <g fill="#1f2738"><rect x={-h + 14} y="-28" width="20" height="56" rx="4" /><rect x={h - 36} y="-28" width="20" height="56" rx="4" /></g>
        <rect x={-h} y="-25" width={length} height="50" rx="14" fill={shade} />
        <rect x={-h + 3} y="-22" width={length - 6} height="44" rx="11" fill={fill} />
        <g fill="#fff3b8"><rect x={h - 8} y="-19" width="6" height="11" rx="3" /><rect x={h - 8} y="8" width="6" height="11" rx="3" /></g>
        {truck && <><rect x={-h + 6} y="-19" width={length - 60} height="38" rx="5" fill={roof} />{each([0.25, 0.5, 0.75], (p) => <rect x={-h + 6 + (length - 60) * p} y="-19" width="3" height="38" fill={fill} />)}</>}
        <rect x={h - 24 - cabin + (truck ? 6 : 8)} y="-19" width={cabin} height="38" rx="9" fill="#26364a" />
        <rect x={h - 24 - cabin + (truck ? 12 : inset)} y="-16" width={cabin - (truck ? 20 : inset + 14)} height="32" rx="6" fill={roof} />
      </g>
    </g>
  );
}

type Vec = [number, number, number];
type Faces = [top: string, left: string, right: string];

/** Isometric ground: x runs down to the right, y down to the left, z up. */
const iso = (points: Vec[]) => points.map(([x, y, z]) => `${(160 + (x - y) * 45).toFixed(1)},${(134 + (x + y) * 26 - z * 44).toFixed(1)}`).join(" ");

/** One solid block with three flat faces. */
function Block({ at: [x, y, z], size: [w, d, h], fill: [top, left, right] }: { at: Vec; size: Vec; fill: Faces }) {
  const X = x + w, Y = y + d, Z = z + h;
  return (
    <>
      <polygon points={iso([[x, Y, z], [X, Y, z], [X, Y, Z], [x, Y, Z]])} fill={left} />
      <polygon points={iso([[X, y, z], [X, Y, z], [X, Y, Z], [X, y, Z]])} fill={right} />
      <polygon points={iso([[x, y, Z], [X, y, Z], [X, Y, Z], [x, Y, Z]])} fill={top} />
    </>
  );
}

function BlockCar({ x, y, fill }: { x: number; y: number; fill: Faces }) {
  const glass: Faces = [fill[0], "#bfe3f2", "#8fc0d6"];
  return (
    <>
      <polygon points={iso([[x - 0.08, y + 0.1, 0], [x + 1.75, y + 0.1, 0], [x + 1.75, y + 1.02, 0], [x - 0.08, y + 1.02, 0]])} fill="#3d4354" />
      {each([0.2, 1.1], (w) => <Block at={[x + w, y + 0.08, 0]} size={[0.36, 0.76, 0.3]} fill={["#232735", "#232735", "#171a25"]} />)}
      <Block at={[x, y, 0.14]} size={[1.7, 0.8, 0.36]} fill={fill} />
      <Block at={[x + 0.25, y + 0.08, 0.5]} size={[0.95, 0.64, 0.3]} fill={glass} />
      <Block at={[x + 0.25, y + 0.08, 0.8]} size={[0.95, 0.64, 0.07]} fill={fill} />
      {each([0.06, 0.56], (o) => <polygon points={iso([[x + 1.7, y + o, 0.26], [x + 1.7, y + o + 0.18, 0.26], [x + 1.7, y + o + 0.18, 0.4], [x + 1.7, y + o, 0.4]])} fill="#ffe9a3" />)}
    </>
  );
}

function BlockTree({ x, y, z = 0.22, s = 1 }: { x: number; y: number; z?: number; s?: number }) {
  return (
    <>
      <Block at={[x + 0.25 * s, y + 0.25 * s, z]} size={[0.3 * s, 0.3 * s, 0.4 * s]} fill={["#8a5c36", "#8a5c36", "#64401f"]} />
      <Block at={[x, y, z + 0.4 * s]} size={[0.8 * s, 0.8 * s, 0.6 * s]} fill={["#5aa84f", "#3d8a41", "#2b6b35"]} />
      <Block at={[x + 0.15 * s, y + 0.15 * s, z + s]} size={[0.5 * s, 0.5 * s, 0.35 * s]} fill={["#74bd5c", "#4b9a4a", "#357a3b"]} />
    </>
  );
}
function Leaf({ x, y, turn, s = 1, fill = "#5da552", shade = "#37793f" }: { x: number; y: number; turn: number; s?: number; fill?: string; shade?: string }) {
  return (
    <g transform={`translate(${x} ${y}) rotate(${turn}) scale(${s})`}>
      <path d="M0 0C12-15 36-15 54 0 36 15 12 15 0 0Z" fill={shade} /><path d="M0 0C12-15 36-15 54 0Z" fill={fill} />
    </g>
  );
}

/** The gliding olive: pointing right, one leaf for a wing. */
function Glider() {
  return (
    <>
      <path d="M-34-4Q-46-8-52-18" fill="none" stroke="#68421f" strokeWidth="5" strokeLinecap="round" /><Leaf x={-46} y={-11} turn={176} s={0.55} />
      <ellipse rx="40" ry="31" fill="#4d6f27" />
      <path d="M-40-2C-39-20-22-31 0-31S40-18 40-2 22 19-2 19-40 14-40-2Z" fill="#84ab41" />
      <ellipse cx="33" cy="-4" rx="6" ry="11" fill="#e45242" transform="rotate(-8 33 -4)" />
      <path d="M8-21Q19-19 25-10" fill="none" stroke="#c0da84" strokeWidth="5" strokeLinecap="round" />
      <g transform="translate(6 2) rotate(-128) scale(1.35 1.25)"><path d="M0 0C12-15 36-15 54 0 36 15 12 15 0 0Z" fill="#fff" /><path d="M0 0C12-15 36-15 54 0Z" fill="#dbe7c2" /></g>
    </>
  );
}

/** Domino pips for one half, centred on x, y. */
function Pips({ x, y, n }: { x: number; y: number; n: 1 | 3 | 4 | 5 }) {
  const d = 16;
  const corners = [[-d, -d], [d, d], [d, -d], [-d, d]];
  const spots = [...(n % 2 ? [[0, 0]] : []), ...corners.slice(0, n - (n % 2))];
  return <g fill="#26364a">{each(spots, ([a, b]) => <circle cx={x + a} cy={y + b} r="7" />)}</g>;
}

/** A domino centred on 0, 0. */
function Domino({ a, b, drop = 5, shade }: { a: 1 | 3 | 4 | 5; b: 1 | 3 | 4 | 5; drop?: number; shade: string }) {
  return <Piece x={0} y={0} w={138} h={64} r={13} fill="#fffaf0" shade={shade} drop={drop}><rect x="-1.5" y="-22" width="3" height="44" rx="1.5" fill="#c3c6cc" /><Pips x={-35} y={0} n={a} /><Pips x={35} y={0} n={b} /></Piece>;
}

const STAR = "M0-30 8.5-11 29-9 13.5 5 18 25 0 14.5-18 25-13.5 5-29-9-8.5-11Z";

/** Layered pictures for the matching tiles. */
function Motif({ kind }: { kind: "star" | "petals" | "ring" | "leaf" }) {
  if (kind === "star") return <><path d="M-33-33H4A29 29 0 0 1 33-4V33H-4A29 29 0 0 1-33 4Z" fill="#9fd4c4" /><path d={STAR} fill="#c93a6b" /><circle r="9" fill="#f6c445" /></>;
  if (kind === "petals") return <><circle r="33" fill="#f8cf6d" />{each([0, 60, 120, 180, 240, 300], (a) => <ellipse cy="-19" rx="8.5" ry="13" fill="#7a4fb0" transform={`rotate(${a})`} />)}<circle r="8" fill="#fff" /></>;
  if (kind === "ring") return <><rect x="-25" y="-25" width="50" height="50" rx="6" fill="#f4a08c" transform="rotate(45)" /><circle r="23" fill="#1f7f86" /><circle r="13" fill="#fff" /><circle r="7" fill="#e07a24" /></>;
  return <><path d="M33-33H-4A29 29 0 0 0-33-4V33H4A29 29 0 0 0 33 4Z" fill="#f7b9cc" /><path d="M-26 26C-30-10-10-30 26-26 30 10 10 30-26 26Z" fill="#3c8a4e" /><path d="M-20 20 16-16" stroke="#cfe7b8" strokeWidth="5" strokeLinecap="round" /></>;
}

const GRASS: Faces = ["#93cc58", "#6da53c", "#578a2e"];

const TEAL = ["#17857a", "#0d5a53"], ORANGE = ["#c4611c", "#8a3f0e"], GREY = ["#71827b", "#4c5a54"];

const scenes: Record<GroveGameId, ReactNode> = {
  pairs: (
    <>
      <rect width="320" height="200" fill="#b5e0f2" />
      <circle cx="286" cy="26" r="30" fill="#fbd05f" />
      <path d="M0 96c70-40 130-30 190-8s90 6 130-16v128H0Z" fill="#9bcb74" />
      {each([[14, 22], [87, 22], [160, 22], [233, 22], [14, 112], [87, 112], [160, 112], [233, 112], [306, 112], [14, 202], [87, 202], [160, 202], [233, 202], [306, 202]], ([x, y]) => (
        <Piece x={x} y={y} w={65} h={80} r={11} fill="#2f7d4b" shade="#1c5733"><Sprig x={0} y={19} s={1.1} color="#7dbb7f" /></Piece>
      ))}
      <Piece x={98} y={102} w={98} h={130} r={16} turn={-9} fill="#fffaf0" shade="#174a2b" drop={9}><rect x="-41" y="-57" width="82" height="114" rx="11" fill="#fbdccb" /><Blossom s={1.25} /></Piece>
      <g className="art-float">
        <path d="M197 50 268 27a8 8 0 0 1 10 8V179a8 8 0 0 1-10 8L197 164a10 10 0 0 1-7-10V60a10 10 0 0 1 7-10Z" fill="#174a2b" />
        <path d="M197 40 268 17a8 8 0 0 1 10 8V169a8 8 0 0 1-10 8L197 154a10 10 0 0 1-7-10V50a10 10 0 0 1 7-10Z" fill="#fffaf0" />
        <path d="M203 48 264 28a5 5 0 0 1 6 5V161a5 5 0 0 1-6 5L203 146a7 7 0 0 1-5-7V55a7 7 0 0 1 5-7Z" fill="#fbdccb" />
        <g transform="translate(234 97) scale(.88 1.3)"><Blossom /></g>
      </g>
      <path d="M294 62q14 36 0 72M308 74q8 24 0 48" fill="none" stroke="#fff" strokeWidth="6" strokeLinecap="round" />
    </>
  ),
  park: (
    <>
      <rect width="320" height="200" fill="#566178" />
      <g fill="#64708a">{each([0, 1, 2, 3, 4], (c) => each([0, 1, 2], (r) => <rect x={-34 + c * 64} y={4 + r * 66} width="58" height="60" rx="8" />))}</g>
      <path d="M284 0h36v64h-36ZM284 136h36v64h-36Z" fill="#8dbd70" /><path d="M278 0h12v64h-12ZM278 136h12v64h-12Z" fill="#e9edf3" />
      <path d="M292 76 312 100 292 124" fill="none" stroke="#ffd35c" strokeWidth="11" strokeLinecap="round" strokeLinejoin="round" />
      <g stroke="#fff" strokeWidth="7" strokeLinecap="round"><path d="M22 84H88M-4 101H76M34 118H88" /></g>
      <TopCar x={64} y={32} length={172} fill="#23a094" shade="#14695f" roof="#7fd0c6" truck />
      <TopCar x={228} y={-10} length={140} turn={-90} fill="#ee8f2f" shade="#a95c12" roof="#fac98d" truck />
      <TopCar x={52} y={168} length={122} fill="#8cb63c" shade="#5c7d1f" roof="#c3dd87" />
      <TopCar x={155} y={204} length={124} turn={-90} fill="#3f7fd6" shade="#25529a" roof="#9cc1f0" />
      <TopCar x={234} y={168} length={82} fill="#8a5cc4" shade="#5a3690" roof="#c3a5e6" />
      <g className="art-float"><TopCar x={188} y={101} length={128} fill="#e2433a" shade="#992019" roof="#f58277" /></g>
    </>
  ),
  mines: (
    <>
      <rect width="320" height="200" fill="#8ccb72" />
      {each(["##12F", "#21.1", "F1.12", "#211#", "###2F"], (row, r) => each([...row], (c, i) => {
        const x = 48 + i * 56, y = -12 + r * 56, open = c !== "#" && c !== "F";
        return (
          <g transform={`translate(${x} ${y})`}>
            <rect x="-28" y="-28" width="56" height="56" fill={open ? ((r + i) % 2 ? "#efe1ca" : "#f6ebd8") : "#5a9a48"} />
            {!open && <rect x="-28" y="-28" width="56" height="50" fill={(r + i) % 2 ? "#80c066" : "#8ccb72"} />}
            {(c === "1" || c === "2") && <Letter x={0} y={0} size={38} fill={c === "1" ? "#0b5cad" : "#00695c"}>{c}</Letter>}
            {c === "F" && <><rect x="-13" y="-19" width="5" height="36" rx="2.5" fill="#20402a" /><path d="M-8-18H16L9-8 16 2H-8Z" fill="#b3201a" /></>}
          </g>
        );
      }))}
      <g className="art-float"><g transform="translate(208 104) rotate(14)">
        <path d="M-26-14-44-24M-30 6H-50M-26 24-42 36M26-14 44-24M30 6H50M26 24 42 36M-9-36-18-52M9-36 18-52" fill="none" stroke="#2a1c1a" strokeWidth="6" strokeLinecap="round" />
        <circle cy="-26" r="17" fill="#2a1c1a" /><ellipse cy="13" rx="33" ry="36" fill="#9c1f17" /><ellipse cy="8" rx="33" ry="36" fill="#d63a2f" />
        <path d="M0-28V44" stroke="#2a1c1a" strokeWidth="5" /><g fill="#2a1c1a"><circle cx="-16" cy="-2" r="6" /><circle cx="16" cy="-2" r="6" /><circle cx="-14" cy="22" r="6" /><circle cx="14" cy="22" r="6" /></g>
      </g></g>
    </>
  ),
  five: (
    <>
      <rect width="320" height="200" fill="#bfe8dd" />
      <path d="M0 150 320 96V200H0Z" fill="#9fd8c9" />
      <g transform="rotate(-5 160 100)">
        {each([..."SLOTH"], (c, i) => { const [f, s] = [GREY, ORANGE, GREY, ORANGE, ORANGE][i]; return <Piece x={34 + i * 63} y={26} w={57} fill={f} shade={s} size={38}>{c}</Piece>; })}
        {each([..."PLANT"], (c, i) => { const [f, s] = [GREY, ORANGE, GREY, GREY, TEAL][i]; return <Piece x={34 + i * 63} y={92} w={57} fill={f} shade={s} size={38}>{c}</Piece>; })}
        {each([..."LIGH"], (c, i) => <Piece x={34 + i * 63} y={158} w={57} fill={TEAL[0]} shade={TEAL[1]} size={38}>{c}</Piece>)}
        <rect x="257.5" y="129.5" width="57" height="57" rx="9" fill="#7fc2b1" />
      </g>
      <g className="art-float"><Piece x={287} y={137} w={66} turn={10} r={11} fill={TEAL[0]} shade="#083f3a" drop={11} size={46}>T</Piece></g>
    </>
  ),
  groups: (
    <>
      <rect width="320" height="200" fill="#b7a5e4" />
      {each(["FIG", "PLUM", "PEAR", "LIME"], (w, i) => <Piece x={40 + i * 80} y={27} w={75} h={46} r={10} fill="#dc563f" shade="#96301f" size={20}>{w}</Piece>)}
      {each(["OAK", "ELM", "ASH"], (w, i) => <Piece x={40 + i * 80} y={80} w={75} h={46} r={10} fill="#16857b" shade="#0c5650" size={20}>{w}</Piece>)}
      <rect x="242.5" y="57" width="75" height="46" rx="10" fill="#9480cb" />
      {each(["DRUM", "BLUE", "HARP", "PINK", "GREY", "LUTE", "TEAL", "BELL"], (w, i) => <Piece x={40 + (i % 4) * 80} y={133 + Math.floor(i / 4) * 53} w={75} h={46} r={10} fill="#fffdf8" shade="#7a66b3" ink="#33284f" size={20}>{w}</Piece>)}
      <g className="art-float"><Piece x={277} y={87} w={86} h={52} r={12} turn={-8} fill="#16857b" shade="#0b423e" drop={8} size={27}>FIR</Piece></g>
    </>
  ),
  quick: (
    <>
      <rect width="320" height="200" fill="#f8b552" />
      <path d="M190 0H320V200H250Z" fill="#f0a039" />
      <g transform="rotate(-8 140 100)">
        <rect x="-8" y="-28" width="272" height="272" rx="16" fill="#a9651a" /><rect x="-8" y="-38" width="272" height="272" rx="16" fill="#203a30" />
        {each(["#L.S#", ".E.A.", "SMIL*", ".O.A.", "#N.D#"], (row, r) => each([...row], (c, i) => c !== "#" && (
          <Piece x={24 + i * 52} y={-6 + r * 52} w={48} r={6} fill={c === "*" ? "#ffd257" : r === 2 ? "#bcdcf7" : "#fffdf8"} ink="#203a30" size={33}>{/[A-Z]/.test(c) ? c : null}</Piece>
        )))}
        <path d="M242 85H224V111H238M224 98H239" fill="none" stroke="#203a30" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round" />
      </g>
      <g className="art-float"><g transform="translate(242 105) rotate(40)">
        <path d="M2 10 34-8V32Z" fill="#b87722" /><rect x="34" y="-6" width="130" height="42" fill="#b87722" />
        <path d="M0 0 34-20V20Z" fill="#f8dfb9" /><path d="M0 0 12-7V7Z" fill="#2a2230" />
        <rect x="34" y="-20" width="130" height="14" fill="#f0705a" /><rect x="34" y="-6" width="130" height="13" fill="#d9503c" /><rect x="34" y="7" width="130" height="13" fill="#ad3627" />
      </g></g>
    </>
  ),
  cross: (
    <>
      <rect width="320" height="200" fill="#1f4f9e" />
      {each([".....#.....", "..#...#..#.", "....#......", ".#.......#.", "..#..#..#..", "...#...#...", ".#...#....."], (row, r) => each([...row], (c, i) => c === "." && <rect x={i * 32 - 14.5} y={-20.5 + r * 32} width="29" height="29" rx="4" fill="#eaf2fd" />))}
      <g fill="#1f4f9e"><rect x="109" y="4" width="38" height="200" rx="4" /><rect x="45" y="73" width="230" height="38" rx="4" /></g>
      {each([..."GARDEN"], (c, i) => i !== 2 && <Piece x={128} y={24 + i * 32} w={34} r={5} fill="#7cc4ee" shade="#123468" ink="#123468" size={27} drop={6}>{c}</Piece>)}
      <g className="art-float">{each([..."HARVEST"], (c, i) => <Piece x={64 + i * 32} y={88} w={34} r={5} fill="#ffc94f" shade="#123468" ink="#123468" size={27} drop={8}>{c}</Piece>)}</g>
    </>
  ),
  trail: (
    <>
      <rect width="320" height="200" fill="#a4d9f3" />
      {each(["KLONR", "PEAIE", "SUNTM"], (row, r) => each([...row], (_, i) => <><circle cx={28 + i * 66} cy={39 + r * 66} r="28" fill="#6db5da" /><circle cx={28 + i * 66} cy={34 + r * 66} r="28" fill="#fff" /></>))}
      <g fill="none" strokeLinecap="round" strokeLinejoin="round">
        <path d="M28 172H160" stroke="#b27a12" strokeWidth="50" /><path d="M28 166H160" stroke="#f8bd3f" strokeWidth="50" />
        <path d="M28 107 94 41 160 107 226 41 292 107 226 173" stroke="#123f7c" strokeWidth="24" /><path d="M28 100 94 34 160 100 226 34 292 100 226 166" stroke="#2a72d0" strokeWidth="24" />
      </g>
      {each([[28, 100], [94, 34], [160, 100], [226, 34], [292, 100]], ([x, y]) => <><circle cx={x} cy={y + 6} r="28" fill="#123f7c" /><circle cx={x} cy={y} r="28" fill="#2a72d0" /></>)}
      <g className="art-float"><circle cx="226" cy="170" r="36" fill="#123f7c" /><circle cx="226" cy="163" r="36" fill="#fff" /><circle cx="226" cy="163" r="29" fill="#2a72d0" /><Letter x={226} y={163} size={42}>T</Letter></g>
      {each(["KLONR", "PEAIE", "SUN M"], (row, r) => each([...row], (c, i) => {
        const on = ["0-1", "0-3", "1-0", "1-2", "1-4"].includes(`${r}-${i}`);
        return <Letter x={28 + i * 66} y={34 + r * 66} size={36} fill={on ? "#fff" : "#17355c"}>{c}</Letter>;
      }))}
    </>
  ),
  wheel: (
    <>
      <rect width="320" height="200" fill="#f8c3ab" />
      <circle cx="160" cy="100" r="150" fill="#f3aa8c" /><circle cx="160" cy="100" r="122" fill="#e88f6d" />
      {each([..."RGDENI"], (c, i) => {
        const a = (i * Math.PI) / 3;
        const x = Math.round(160 + Math.cos(a) * 88), y = Math.round(98 + Math.sin(a) * 76);
        const on = i === 0 || i === 4;
        return <><circle cx={x} cy={y + 7} r="37" fill="#a34a29" /><circle cx={x} cy={y} r="37" fill={on ? "#ffd98a" : "#fffaf3"} /><Letter x={x} y={y} size={42} fill="#5b2412">{c}</Letter></>;
      })}
      <g className="art-float"><circle cx="160" cy="109" r="45" fill="#6b230c" /><circle cx="160" cy="98" r="45" fill="#bb481f" /><circle cx="160" cy="98" r="38" fill="none" stroke="#dd7a52" strokeWidth="4" /><Letter x={160} y={98} size={52}>A</Letter></g>
    </>
  ),
  loop: (
    <>
      <rect width="320" height="200" fill="#f3a6c8" />
      <circle cx="160" cy="138" r="150" fill="#ec8bb6" />
      <circle cx="160" cy="123" r="100" fill="#a83f73" /><circle cx="160" cy="116" r="100" fill="#d4588f" /><circle cx="160" cy="116" r="90" fill="#fff6fa" />
      {(() => {
        const at = (k: number) => [Math.round(160 + 96 * Math.sin((k * Math.PI) / 6)), Math.round(116 - 96 * Math.cos((k * Math.PI) / 6))];
        const path = [-3, 2, -2, 3, -1].map(at), end = at(4), from = path[4];
        return (
          <>
            <path d={`M${path.join(" ")}`} fill="none" stroke="#254b3b" strokeWidth="8" strokeLinejoin="round" />
            <path d={`M${from} ${end}`} stroke="#f0a32e" strokeWidth="13" />
            {each([[-5, "M"], [5, "H"], [-4, "K"], [-3, "F"], [-2, "O"], [-1, "E"], [0, "A"], [1, "T"], [2, "L"], [3, "W"]] as [number, string][], ([k, c]) => {
              const [x, y] = at(k), on = ![-5, -4, 0, 1, 5].includes(k);
              return <><circle cx={x} cy={y + 5} r="23" fill={on ? "#10271d" : "#a83f73"} /><circle cx={x} cy={y} r="23" fill={on ? "#254b3b" : "#fff"} /><Letter x={x} y={y} size={29} fill={on ? "#fff" : "#3b1c2c"}>{c}</Letter></>;
            })}
            <g className="art-float"><circle cx={end[0] + 4} cy={end[1] + 12} r="31" fill="#a86508" /><circle cx={end[0] + 4} cy={end[1] + 4} r="31" fill="#f0a32e" /><Letter x={end[0] + 4} y={end[1] + 4} size={39} fill="#3b1c2c">R</Letter></g>
          </>
        );
      })()}
    </>
  ),
  sudoku: (
    <>
      <rect width="320" height="200" fill="#3f479f" />
      {each([" 2 5 1 ", "4 831 6", " 16 29 ", "2 594 3", " 7 6 8 "], (row, r) => each([...row], (c, i) => {
        const x = 160 + (i - 3) * 56 + Math.sign(i - 3) * (Math.abs(i - 3) > 1 ? 6 : 0), y = 100 + (r - 2) * 56 + (r === 0 ? -6 : r === 4 ? 6 : 0);
        const line = r === 2 || i === 3, home = i > 1 && i < 5 && r > 0 && r < 4;
        return <Piece x={x} y={y} w={52} r={5} fill={line ? "#b9cbf7" : home ? "#fff" : "#e0e3fa"} ink="#2c337d" size={38}>{c === " " ? null : c}</Piece>;
      }))}
      <rect x="134" y="74" width="52" height="52" rx="5" fill="#e0a22b" />
      <g className="art-float"><Piece x={170} y={96} w={62} r={11} turn={8} fill="#ffd152" shade="#2c337d" drop={10} ink="#2c337d" size={48}>7</Piece></g>
    </>
  ),
  tiles: (
    <>
      <rect width="320" height="200" fill="#dcae78" />
      {each([[24, 52, "petals"], [208, 52, "leaf"], [300, 52, "ring"], [24, 146, "leaf"], [116, 146, "ring"], [300, 146, "petals"]] as [number, number, "petals"][], ([x, y, kind]) => (
        <Piece x={x} y={y} w={84} r={14} fill="#fff6e2" shade="#a4713a" drop={7}><Motif kind={kind} /></Piece>
      ))}
      <path d="M116 52 208 146" stroke="#7d2146" strokeWidth="9" strokeDasharray="1 17" strokeLinecap="round" />
      <Piece x={208} y={142} w={98} r={17} turn={7} fill="#7d2146" shade="#5f3a16" drop={10}><rect x="-43" y="-43" width="86" height="86" rx="12" fill="#fffaf0" /><g transform="scale(1.12)"><Motif kind="star" /></g></Piece>
      <g className="art-float"><Piece x={114} y={54} w={98} r={17} turn={-7} fill="#7d2146" shade="#5f3a16" drop={10}><rect x="-43" y="-43" width="86" height="86" rx="12" fill="#fffaf0" /><g transform="scale(1.12)"><Motif kind="star" /></g></Piece></g>
    </>
  ),
  dots: (
    <>
      <rect width="320" height="200" fill="#1d7a80" />
      <g strokeWidth="4" strokeDasharray="9 6">
        <path d="M-25-20H123V76H-25Z" fill="#f59a86" stroke="#a53d28" /><path d="M125-20H197V76H125Z" fill="#f9cf62" stroke="#94680a" />
        <path d="M199-20H345V220H273V76H199Z" fill="#c3abec" stroke="#5f3d9e" /><path d="M49 78H271V220H49Z" fill="#7cc8f0" stroke="#1d5f91" /><path d="M-25 78H47V220H-25Z" fill="#a9d889" stroke="#3f7424" />
      </g>
      <g transform="translate(123 39)"><Domino a={3} b={1} shade="#7a5a2e" /></g>
      <g transform="translate(271 39)"><Domino a={5} b={4} shade="#6d4fa6" /></g>
      <g transform="translate(9 150) rotate(90)"><Domino a={4} b={5} drop={0} shade="#4d7d33" /></g>
      <rect x="93" y="118" width="138" height="64" rx="13" fill="#4a9fce" />
      <circle cx="272" cy="78" r="18" fill="#174f7c" /><Letter x={272} y={78} size={25}>8</Letter>
      <circle cx="298" cy="174" r="18" fill="#5f3d9e" /><Letter x={298} y={172} size={28}>=</Letter>
      <g className="art-float"><g transform="translate(166 126) rotate(-13) scale(1.15)"><Domino a={5} b={3} shade="#174f7c" drop={13} /></g></g>
    </>
  ),
  flight: (
    <>
      <rect width="320" height="200" fill="#8fd3f0" />
      <circle cx="262" cy="66" r="38" fill="#a9dff5" /><circle cx="262" cy="66" r="28" fill="#ffd35c" />
      <path d="M0 140c60-34 120-24 180-6s100 0 140-20v86H0Z" fill="#b9e2e4" /><path d="M0 172c70-34 160-22 220-10s70 0 100-8v46H0Z" fill="#93ccc1" />
      <path d="M-8 128C38 160 92 146 138 116" fill="none" stroke="#fff" strokeWidth="7" strokeLinecap="round" />
      {each([[74, 18, 118], [236, 14, 74], [286, 6, 108]], ([x, y, t]) => <Leaf x={x} y={y} turn={t} s={0.95} fill="#4b9048" shade="#2b6336" />)}
      <path d="M-10-10H330V2C270 22 220 10 170 22S60 34-10 14Z" fill="#68421f" /><path d="M-10-10H330V-6C270 14 220 2 170 14S60 26-10 6Z" fill="#93643c" />
      {each([[34, 18, 40], [214, 14, 30], [290, 4, 60]], ([x, y, t]) => <Leaf x={x} y={y} turn={t} s={1.1} />)}
      {each([[44, 186, -118], [100, 186, -62], [230, 190, -112], [290, 180, -70]], ([x, y, t]) => <Leaf x={x} y={y} turn={t} s={0.95} fill="#4b9048" shade="#2b6336" />)}
      <path d="M-10 186C60 172 120 196 180 186S280 168 330 176V210H-10Z" fill="#68421f" /><path d="M-10 182C60 168 120 192 180 182S280 164 330 172V184C280 176 230 196 180 194S60 180-10 194Z" fill="#93643c" />
      {each([[70, 184, -36], [262, 178, -30], [250, 178, -140]], ([x, y, t]) => <Leaf x={x} y={y} turn={t} s={1.1} />)}
      <g className="art-float"><g transform="translate(182 98) rotate(-14) scale(1.3)"><Glider /></g></g>
    </>
  ),
  crossing: (
    <>
      <rect width="320" height="200" fill="#93cc58" />
      <Block at={[-8, -8, 0]} size={[16, 5, 0.22]} fill={GRASS} />
      <polygon points={iso([[-8, -3, 0.22], [8, -3, 0.22], [8, -3.5, 0.22], [-8, -3.5, 0.22]])} fill="#a6d96c" />
      <BlockTree x={-0.4} y={-4.2} s={1.2} /><BlockTree x={2} y={-3.9} />
      <polygon points={iso([[-8, -3, -0.12], [8, -3, -0.12], [8, -1.5, -0.12], [-8, -1.5, -0.12]])} fill="#4fb3dc" />
      {each([[-2.6, -1.9], [0.2, -2.8], [3.2, -1.9]], ([x, y]) => <polygon points={iso([[x, y, -0.12], [x + 0.9, y, -0.12], [x + 0.9, y + 0.1, -0.12], [x, y + 0.1, -0.12]])} fill="#a5e0f5" />)}
      <Block at={[-1.2, -2.6, -0.12]} size={[2.2, 0.7, 0.32]} fill={["#b57c48", "#93602f", "#e3b780"]} />
      <Block at={[-8, -1.5, -0.12]} size={[16, 1.1, 0.34]} fill={GRASS} />
      <BlockTree x={-3.1} y={-1.35} s={0.9} />
      <polygon points={iso([[0.3, -1.1, 0.22], [0.8, -1.1, 0.22], [0.8, -0.75, 0.22], [0.3, -0.75, 0.22]])} fill="#6da53c" />
      <ellipse cx="229" cy="104" rx="12" ry="14" fill="#b97d12" /><ellipse cx="225" cy="103" rx="12" ry="14" fill="#ffd152" /><ellipse cx="225" cy="103" rx="6" ry="8" fill="#eda92a" />
      <polygon points={iso([[-8, -0.4, 0], [8, -0.4, 0], [8, 2.3, 0], [-8, 2.3, 0]])} fill="#596074" />
      {each([-3.4, -2.2, -1, 0.2, 1.4, 2.6], (x) => <polygon points={iso([[x, 0.9, 0], [x + 0.6, 0.9, 0], [x + 0.6, 1, 0], [x, 1, 0]])} fill="#f5eeda" />)}
      <BlockCar x={1.15} y={-0.1} fill={["#f05f4b", "#cf4231", "#a32e20"]} />
      <BlockCar x={-2.3} y={1.2} fill={["#ffcb4a", "#e5a526", "#b97d12"]} />
      <Block at={[-8, 2.3, 0]} size={[16, 6, 0.22]} fill={GRASS} />
      <BlockTree x={0.25} y={2.75} s={1.1} />
      <polygon points={iso([[-0.75, 0.05, 0], [0.25, 0.05, 0], [0.25, 0.85, 0], [-0.75, 0.85, 0]])} fill="#3d4354" />
      <g className="art-float">
       {each([0.1, 0.55], (y) => <Block at={[-0.6, y - 0.05, 0.62]} size={[0.7, 0.26, 0.16]} fill={["#e58c46", "#d67d39", "#a95a20"]} />)}
       <Block at={[-0.7, 0, 0.78]} size={[0.9, 0.85, 1.05]} fill={["#a3c968", "#76a040", "#557a2b"]} />
       {each([-0.52, -0.12], (x) => <polygon points={iso([[x, 0.85, 1.36], [x + 0.16, 0.85, 1.36], [x + 0.16, 0.85, 1.6], [x, 0.85, 1.6]])} fill="#26351a" />)}
       <Block at={[-0.42, 0.24, 1.83]} size={[0.36, 0.36, 0.2]} fill={["#f2705f", "#e45242", "#b33427"]} />
      </g>
    </>
  ),
};

export function GameArt({ id }: { id: GroveGameId }) {
  return (
    <span className="grove-art" aria-hidden="true">
      <StillPicture id={`game-${id}`}><svg viewBox="0 0 320 200" preserveAspectRatio="xMidYMid slice">{scenes[id]}</svg></StillPicture>
    </span>
  );
}
