// Cover users: names and short instructions for every Little Grove game.

export type GroveGameId =
  | "pairs" | "park" | "mines" | "five" | "groups" | "quick" | "cross" | "trail"
  | "wheel" | "loop" | "sudoku" | "tiles" | "dots" | "flight" | "crossing";

export const GROVE_GAMES: Record<GroveGameId, { label: string; steps: string[] }> = {
  pairs: { label: "Nature Pairs", steps: [] },
  park: {
    label: "Park Out",
    steps: ["Slide cars and trucks along their own line.", "Clear the way and the red car drives out by itself.", "The fewest moves, with no hints, earns three stars."],
  },
  mines: {
    label: "Minesweeper",
    steps: ["Clear the grass. A number tells how many beetles touch that square.", "Press and hold a square to flag a beetle, or right click it.", "Tap a number that has all its flags to open the squares around it.", "Drag a large board to move it. Pinch to zoom.", "Every board can be solved without guessing. Faster clears earn more stars."],
  },
  five: {
    label: "Word Guess",
    steps: ["Guess the hidden word in six tries. Choose 5 to 8 letters.", "A dot means the right letter in the right place.", "A ring means the letter is in the word, in another place."],
  },
  groups: {
    label: "Four Groups",
    steps: ["Find four groups of four words.", "Pick four words, then press Submit.", "Four mistakes end the puzzle."],
  },
  quick: {
    label: "Quick Cross",
    steps: ["Pick a square and type. Pick it again to switch direction.", "The cursor moves on by itself.", "Check marks wrong letters. Fewer checks earn more stars."],
  },
  cross: {
    label: "Big Cross",
    steps: ["Pick a square and type. Pick it again to switch direction.", "Pick any clue to jump to its word.", "Check marks wrong letters. Fewer checks earn more stars."],
  },
  trail: {
    label: "Word Trail",
    steps: ["Drag across touching letters, diagonals included.", "You can also tap letters, then tap the last one again.", "Find every theme word. Three other words earn a hint."],
  },
  wheel: {
    label: "Word Wheel",
    steps: ["Make words of four letters or more. Letters may repeat.", "Every word must use the centre letter.", "Longer words score more. All seven letters add 7 points."],
  },
  loop: {
    label: "Letter Loop",
    steps: ["Two letters in a row must come from different arcs.", "Each word starts with the last letter of the one before.", "Use all twelve letters in as few words as you can."],
  },
  sudoku: {
    label: "Sudoku",
    steps: ["Every row, column and box holds the numbers 1 to 9 once.", "Notes adds small pencil numbers.", "Fewer mistakes earn more stars."],
  },
  tiles: {
    label: "Tile Pairs",
    steps: ["Pick a tile, then one that shares a layer with it.", "Shared layers clear and your run goes on.", "Clear the board. Longer runs earn more stars."],
  },
  dots: {
    label: "Domino Dots",
    steps: ["Drag every domino onto the board. Tap one to turn it.", "Each coloured area has a rule: a total, equal (=), different (≠), more (>) or less (<).", "Solve it without hints for three stars."],
  },
  flight: { label: "Olive Flight", steps: [] },
  crossing: { label: "Olive Crossing", steps: [] },
};

export const GROVE_GAME_IDS = Object.keys(GROVE_GAMES) as GroveGameId[];
