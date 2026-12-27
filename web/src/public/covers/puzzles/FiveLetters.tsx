// Cover users: guess the hidden word of five to eight letters in six tries.
import { useEffect, useRef, useState, type CSSProperties } from "react";
import { readCover, writeCover } from "../../../services/CoverStateStore";
import { GROVE_GAMES } from "../grove-games";
import { gameSfx } from "../game-audio";
import { LetterKeys, PuzzleFrame, useMessage, useTyping } from "./PuzzleFrame";
import { loadLines, usePuzzle } from "./usePuzzle";
import { ChoiceRow } from "./Pickers";
import { FIVE_TRIES, fiveBestMarks, fiveMarks } from "./word-rules";

const MARK_NAMES = { right: "right place", near: "in the word, another place", miss: "not in the word" };

const LENGTHS = [5, 6, 7, 8];

export default function FiveLetters() {
  const [length, setLength] = useState(5);
  useEffect(() => {
    void readCover("word-guess-length", 5).then((saved) => { if (LENGTHS.includes(saved)) setLength(saved); }).catch(() => {});
  }, []);
  return (
    <WordGuess key={length} length={length} onLength={(next) => {
      setLength(next);
      void writeCover("word-guess-length", next).catch(() => {});
    }} />
  );
}

function WordGuess({ length, onLength }: { length: number; onLength: (length: number) => void }) {
  // Every length has its own words and its own round.
  const file = length === 5 ? "five" : `letters${length}`;
  const game = usePuzzle<string, { guesses: string[] }>({ id: file, file, parse: (line) => line.trim(), start: () => ({ guesses: [] }) });
  const [typing, setTyping] = useState("");
  const [shake, setShake] = useState(0);
  const words = useRef<Set<string> | null>(null);
  const [message, say] = useMessage("Guess the hidden word.");
  useEffect(() => { void loadLines(`${file}_words`).then((lines) => { words.current = new Set(lines.join(" ").split(" ")); }).catch(() => {}); }, [file]);
  useEffect(() => { setTyping(""); say(""); }, [game.puzzle, game.round?.seed]); // eslint-disable-line react-hooks/exhaustive-deps

  const answer = game.puzzle ?? "";
  const guesses = game.state?.guesses ?? [];
  const won = guesses.includes(answer) && answer !== "";
  const over = won || guesses.length >= FIVE_TRIES;

  function key(name: string): boolean {
    if (!answer || over) return false;
    if (name === "Backspace") { setTyping((text) => text.slice(0, -1)); return true; }
    if (/^[a-z]$/.test(name)) {
      if (typing.length < length) { setTyping(typing + name); gameSfx.tap(); }
      return true;
    }
    if (name !== "Enter") return false;
    const problem = typing.length < length ? "Too short"
      : words.current && !words.current.has(typing) && typing !== answer ? "Not in the word list"
      : guesses.includes(typing) ? "You tried that one" : "";
    if (problem) { say(problem); setShake((n) => n + 1); gameSfx.miss(); return true; }
    const next = [...guesses, typing];
    const right = typing === answer;
    game.update({ guesses: next }, right || next.length === FIVE_TRIES, right);
    setTyping("");
    say("");
    if (right) gameSfx.win(); else gameSfx.bounce();
    return true;
  }
  useTyping(key);

  const stars = !won ? 0 : guesses.length <= 3 ? 3 : guesses.length <= 5 ? 2 : 1;
  return (
    <PuzzleFrame id="five" label="Word Guess" steps={GROVE_GAMES.five.steps} game={game} message={message}
      scores={[["GUESSES", `${guesses.length}/${FIVE_TRIES}`], ["SOLVED", game.round?.solved ?? 0]]}
      options={<ChoiceRow label="Word length" title="Letters" value={length} onPick={onLength} choices={LENGTHS.map((n) => ({ value: n, label: `${n}`, name: `${n} letters` }))} />}
      result={over ? { stars, detail: `The word was ${answer.toUpperCase()}.` } : null}>
      <div className="five-layout" style={{ "--n": length } as CSSProperties}>
        <div className="five-grid">
          {Array.from({ length: FIVE_TRIES }, (_, row) => {
            const guess = guesses[row];
            const text = guess ?? (row === guesses.length ? typing : "");
            const marks = guess ? fiveMarks(guess, answer) : null;
            return (
              <div key={row === guesses.length ? `typing-${shake}` : row} data-won={guess === answer} className={`five-row ${row === guesses.length && shake ? "shake" : ""}`}>
                {Array.from({ length }, (_unused, i) => (
                  <span key={i} role="img" data-mark={marks?.[i]} data-typed={!guess && Boolean(text[i])} style={{ "--turn": `${i * 240}ms`, animationDelay: marks ? `${i * 240}ms, ${length * 240 + 420 + i * 100}ms` : undefined } as CSSProperties}
                    aria-label={text[i] ? `${text[i]}${marks ? `, ${MARK_NAMES[marks[i]]}` : ""}` : "empty"}>
                    {text[i]}
                  </span>
                ))}
              </div>
            );
          })}
        </div>
        <LetterKeys onKey={key} marks={fiveBestMarks(guesses, answer)} />
      </div>
    </PuzzleFrame>
  );
}
