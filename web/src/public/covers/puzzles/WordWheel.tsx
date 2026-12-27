// Cover users: make words from seven letters. Every word uses the centre letter.
import { useEffect, useRef, useState } from "react";
import { Shuffle } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { shuffled } from "./grid-rules";
import { PuzzleFrame, useMessage, useTyping } from "./PuzzleFrame";
import { WordBox } from "./WordBox";
import { useLetterSlide } from "./touch";
import { usePuzzle } from "./usePuzzle";
import { WHEEL_MARKS, parseWheel, wheelPoints, wheelProblem, type WheelPuzzle } from "./word-rules";

export default function WordWheel() {
  const game = usePuzzle<WheelPuzzle, { found: string[] }>({ id: "wheel", file: "wheel", parse: parseWheel, start: () => ({ found: [] }) });
  const { puzzle, state } = game;
  const [typing, setTyping] = useState("");
  const [wrong, setWrong] = useState(0);
  const [outer, setOuter] = useState<string[]>([]);
  const [message, say] = useMessage("Four letters or more, with the centre letter.");
  useEffect(() => { setOuter(puzzle?.outer ?? []); setTyping(""); say(""); }, [puzzle]); // eslint-disable-line react-hooks/exhaustive-deps

  const letters = puzzle ? puzzle.centre + puzzle.outer.join("") : "";
  const found = state?.found ?? [];
  const points = found.reduce((sum, word) => sum + wheelPoints(word, letters), 0);
  const total = puzzle?.total ?? 1;
  const goal = Math.ceil(total * WHEEL_MARKS[2] / 100);
  const stars = WHEEL_MARKS.filter((mark) => points * 100 >= total * mark).length;
  const done = game.round?.done ?? false;

  function key(name: string): boolean {
    if (!puzzle || done) return false;
    if (name === "Backspace") { setTyping((text) => text.slice(0, -1)); return true; }
    if (/^[a-z]$/.test(name)) {
      if (!letters.includes(name)) say("Use only these letters");
      else if (typing.length < 18) { setTyping(typing + name); gameSfx.tap(); }
      return true;
    }
    if (name !== "Enter") return false;
    send(typing);
    return true;
  }
  useTyping(key);

  function send(typing: string) {
    if (!puzzle) return;
    const problem = wheelProblem(typing, puzzle, found);
    if (problem) {
      say(problem);
      gameSfx.miss();
      setWrong((n) => n + 1);
      // The refused word stays a moment, so it is clear which one it was.
      if (problem !== "Too short") setTimeout(() => setTyping((text) => (text === typing ? "" : text)), 480);
      return;
    }
    const gained = wheelPoints(typing, letters);
    const finished = (points + gained) * 100 >= total * WHEEL_MARKS[2];
    game.update({ found: [...found, typing] }, finished);
    say(`+${gained} point${gained === 1 ? "" : "s"}`);
    setTyping("");
    if (finished) gameSfx.win(); else gameSfx.match();
  }

  // The finger can pass several letters before the page draws again, so the slide keeps its own word.
  const slide = useRef<{ before: string; path: number[]; word: string } | null>(null);
  const spell = (path: number[]) => path.map((spot) => (spot ? outer[spot - 1] : puzzle!.centre)).join("");
  const ring = useLetterSlide({
    onStart: (spot) => {
      if (!puzzle || done || typing.length >= 18) return;
      slide.current = { before: typing, path: [spot], word: typing + spell([spot]) };
      setTyping(slide.current.word);
      gameSfx.tap();
    },
    onEnter: (spot) => {
      const now = slide.current;
      if (!now) return;
      // Letters may repeat, so going back to one writes it again.
      const path = [...now.path, spot];
      if (now.before.length + path.length > 18) return;
      now.path = path;
      now.word = now.before + spell(path);
      setTyping(now.word);
      gameSfx.tap();
    },
    // Lifting the finger sends the word, but a very short one stays for more letters.
    onEnd: (slid) => {
      const now = slide.current;
      slide.current = null;
      if (slid && now && now.path.length > 1 && now.word.length > 3) send(now.word);
    },
    onCancel: () => { if (slide.current) setTyping(slide.current.before); slide.current = null; },
  });

  return (
    <PuzzleFrame id="wheel" label="Word Wheel" steps={GROVE_GAMES.wheel.steps} game={game} message={message}
      scores={[["POINTS", points], ["WORDS", found.length]]}
      result={done ? { stars: Math.max(1, stars), detail: `${points} points from ${found.length} words.` } : null}
      actions={!done && state && <>
        <Button variant="quiet" aria-label="Shuffle letters" onClick={() => setOuter(shuffled(outer, Math.random))}><Shuffle size={16} aria-hidden="true" /> Shuffle</Button>
        {stars > 0 && <Button variant="quiet" onClick={() => { game.update(state, true); gameSfx.win(); }}>Finish</Button>}
      </>}>
      <div className="wheel-layout">
        <WordBox word={typing} wrong={wrong} centre={puzzle?.centre} disabled={done} onKey={key} />
          <div className="wheel-ring" {...ring}>
            {outer.map((letter, i) => (
              <button key={letter} type="button" data-spot={i + 1} aria-label={letter} onClick={(event) => { if (event.detail === 0) key(letter); }}
                style={{ left: `${50 + 36 * Math.sin((i * Math.PI) / 3)}%`, top: `${50 - 36 * Math.cos((i * Math.PI) / 3)}%` }}>{letter}</button>
            ))}
            {puzzle && <button type="button" className="centre" data-spot={0} aria-label={`${puzzle.centre}, centre letter`} onClick={(event) => { if (event.detail === 0) key(puzzle.centre); }}>{puzzle.centre}</button>}
          </div>
        <div className="wheel-found">
          <div className="wheel-bar" role="img" aria-label={`${points} of ${goal} points for three stars`}>
            <i style={{ width: `${Math.min(100, (points / goal) * 100)}%` }} />
            {WHEEL_MARKS.map((mark, i) => <b key={mark} data-on={stars > i} style={{ left: `${(mark / WHEEL_MARKS[2]) * 100}%` }}>★</b>)}
          </div>
          {found.length ? <ul>{[...found].reverse().map((word) => <li key={word}>{word}</li>)}</ul> : <p>Words you find appear here.</p>}
        </div>
      </div>
    </PuzzleFrame>
  );
}
