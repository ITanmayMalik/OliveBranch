// Cover users: clear a board of layered tiles, one matching layer at a time.
import { useState, type ReactNode } from "react";
import { RotateCcw } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { parseTiles, tilesTap, type TileShape, type TilesPlay, type TilesPuzzle } from "./grid-rules";
import { PuzzleFrame, useMessage } from "./PuzzleFrame";
import { quickPress } from "./touch";
import { usePuzzle } from "./usePuzzle";

const HUES: Record<string, [string, string]> = {
  // [strong, soft]. The back layer uses the soft colour so the shapes in front stay clear.
  red: ["#d5473a", "#f7c3bc"], orange: ["#e07b28", "#fbd6b0"], gold: ["#d69a12", "#fae3a1"], green: ["#3f8f4d", "#c3e3b9"],
  teal: ["#168a86", "#b0e0dc"], blue: ["#2f72c4", "#bcd8f6"], indigo: ["#4a4fb0", "#cbcdf3"], purple: ["#8550b8", "#decbf2"],
  pink: ["#cf4b87", "#f8c6db"], brown: ["#8f5f3b", "#e4cbb5"],
};

const SHAPES: Record<TileShape, ReactNode> = {
  circle: <circle r="30" />,
  square: <rect x="-27" y="-27" width="54" height="54" rx="8" />,
  triangle: <path d="M0-31 32 25H-32Z" strokeLinejoin="round" />,
  diamond: <path d="M0-35 35 0 0 35-35 0Z" />,
  half: <path d="M-32 8a32 32 0 0 1 64 0Z" transform="translate(0 8)" />,
  ring: <path fillRule="evenodd" d="M0-32a32 32 0 1 1 0 64 32 32 0 0 1 0-64Zm0 17a15 15 0 1 0 0 30 15 15 0 0 0 0-30Z" />,
  petal: <g>{[0, 90, 180, 270].map((a) => <ellipse key={a} cy="-18" rx="12" ry="16" transform={`rotate(${a})`} />)}</g>,
  leaf: <path d="M-28 28C-32-10-6-32 30-30 32 8 8 32-28 28Z" />,
  wave: <path d="M-34-6q17-22 34 0t34 0v16q-17 22-34 0t-34 0Z" />,
  star: <path d="M0-34 9-11 34-10 14 6 21 30 0 16-21 30-14 6-34-10-9-11Z" />,
};
const SCALE = [1.42, 0.86, 0.42];

export default function TilePairs() {
  const game = usePuzzle<TilesPuzzle, TilesPlay>({
    id: "tiles-36", file: "tiles", parse: parseTiles,
    start: (puzzle) => ({ gone: puzzle.tiles.map(() => [false, false, false]), selected: -1, run: 0, best: 0 }),
  });
  const { puzzle, state } = game;
  const [missed, setMissed] = useState({ tile: -1, n: 0 });
  const [message, say] = useMessage("Pick a tile, then one that shares a layer.");
  const done = game.round?.done ?? false;

  function pick(index: number) {
    if (!puzzle || !state || done) return;
    const turn = tilesTap(puzzle, state, index);
    const over = turn.play.gone.every((layers) => layers.every(Boolean));
    game.update(turn.play, over);
    if (over) gameSfx.win(); else if (turn.cleared) gameSfx.match(); else if (turn.missed) gameSfx.miss(); else gameSfx.tap();
    if (turn.missed) setMissed((old) => ({ tile: index, n: old.n + 1 }));
    say(turn.missed ? "Nothing in common. A new run starts here." : turn.cleared && turn.play.selected < 0 ? "Pick any tile to go on." : "");
  }

  const best = state?.best ?? 0;
  return (
    <PuzzleFrame id="tiles" label="Tile Pairs" steps={GROVE_GAMES.tiles.steps} game={game} message={message}
      scores={[["RUN", state?.run ?? 0], ["BEST RUN", best]]}
      result={done ? { stars: best >= 25 ? 3 : best >= 17 ? 2 : 1, detail: `Longest run: ${best}.` } : null}
      actions={!done && <Button variant="quiet" aria-label="Start again" onClick={game.restart}><RotateCcw size={18} aria-hidden="true" /></Button>}>
      {puzzle && state && (
        <div className="tiles-grid">
          {puzzle.tiles.map((layers, i) => {
            const gone = state.gone[i];
            const empty = gone.every(Boolean);
            const names = layers.filter((_, layer) => !gone[layer]).map((layer) => `${layer.hue} ${layer.shape}`).join(", ");
            return (
              <button key={i} type="button" disabled={empty} aria-pressed={state.selected === i} aria-label={`Tile ${i + 1}: ${names || "empty"}`}
                className={missed.tile === i && missed.n && state.run === 0 ? "shake" : ""} {...quickPress(() => pick(i))}>
                <svg viewBox="-50 -50 100 100" aria-hidden="true">
                  {layers.map((layer, r) => (
                    <g key={r} className="tile-layer" data-gone={gone[r]}>
                      <g transform={`scale(${SCALE[r]})`} fill={HUES[layer.hue][r === 0 ? 1 : 0]} stroke={r === 2 ? "#fff" : "none"} strokeWidth="9" paintOrder="stroke">{SHAPES[layer.shape]}</g>
                    </g>
                  ))}
                </svg>
              </button>
            );
          })}
        </div>
      )}
    </PuzzleFrame>
  );
}
