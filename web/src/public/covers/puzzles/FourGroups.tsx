// Cover users: sort sixteen words into four hidden groups.
import { useEffect, useState } from "react";
import { Shuffle } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { seededRandom, shuffled } from "./grid-rules";
import { PuzzleFrame, useMessage } from "./PuzzleFrame";
import { quickPress } from "./touch";
import { usePuzzle } from "./usePuzzle";
import { guessGroups, parseGroups, type GroupsPuzzle } from "./word-rules";

interface Play { order: number[]; mistakes: number; solved: number[]; tried: string[] }

export default function FourGroups() {
  const game = usePuzzle<GroupsPuzzle, Play>({
    id: "groups", file: "groups", parse: parseGroups,
    start: (_, seed) => ({ order: shuffled(Array.from({ length: 16 }, (_unused, i) => i), seededRandom(seed)), mistakes: 0, solved: [], tried: [] }),
  });
  const [picked, setPicked] = useState<number[]>([]);
  const [shake, setShake] = useState(0);
  const [message, say] = useMessage("Pick four words that belong together.");
  const { puzzle, state } = game;
  const lost = (state?.mistakes ?? 0) >= 4;
  const over = lost || state?.solved.length === 4;
  const open = state?.order.filter((word) => !state.solved.includes(Math.floor(word / 4))) ?? [];
  // Picks from an earlier puzzle never carry over.
  useEffect(() => { setPicked([]); setShake(0); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps
  const chosen = picked.filter((word) => open.includes(word));
  const bands = state ? [...state.solved, ...(lost ? [0, 1, 2, 3].filter((group) => !state.solved.includes(group)) : [])] : [];

  function submit() {
    if (!state || chosen.length !== 4) return;
    const key = [...chosen].sort((a, b) => a - b).join();
    if (state.tried.includes(key)) { say("You tried those four."); return; }
    const found = guessGroups(chosen);
    if (typeof found === "number") {
      const solved = [...state.solved, found];
      game.update({ ...state, solved }, solved.length === 4);
      setPicked([]);
      say("");
      if (solved.length === 4) gameSfx.win(); else gameSfx.match();
      return;
    }
    const mistakes = state.mistakes + 1;
    game.update({ ...state, mistakes, tried: [...state.tried, key] }, mistakes >= 4, false);
    say(found === "near" ? "One away" : "Not a group");
    setShake((n) => n + 1);
    gameSfx.miss();
  }

  const stars = lost ? 0 : [3, 2, 1, 1][state?.mistakes ?? 0];
  return (
    <PuzzleFrame id="groups" label="Four Groups" steps={GROVE_GAMES.groups.steps} game={game} message={message}
      scores={[["TRIES", <span className="tries" key="tries">{[0, 1, 2, 3].map((i) => <i key={i} data-used={i >= 4 - (state?.mistakes ?? 0)} />)}<span className="sr-only">{4 - (state?.mistakes ?? 0)}</span></span>], ["SOLVED", game.round?.solved ?? 0]]}
      result={over ? { stars } : null}
      actions={!over && <>
        <Button variant="quiet" onClick={() => state && game.update({ ...state, order: shuffled(state.order, Math.random) })}><Shuffle size={16} aria-hidden="true" /> Shuffle</Button>
        <Button disabled={chosen.length !== 4} onClick={submit}>Submit</Button>
      </>}>
      <div className={`groups-board ${shake ? "shake" : ""}`} key={shake}>
        {bands.map((group) => (
          <div key={group} className="groups-band" data-level={group}>
            <strong>{puzzle?.groups[group].name}</strong><span>{puzzle?.groups[group].words.join(", ")}</span>
          </div>
        ))}
        {!lost && open.map((word) => (
          <button key={word} type="button" aria-pressed={chosen.includes(word)} data-long={(puzzle?.words[word].length ?? 0) > 7}
            {...quickPress(() => {
              gameSfx.tap();
              if (chosen.includes(word)) setPicked(chosen.filter((item) => item !== word));
              else if (chosen.length < 4) setPicked([...chosen, word]);
            })}>
            {puzzle?.words[word]}
          </button>
        ))}
      </div>
    </PuzzleFrame>
  );
}
