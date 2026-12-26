// Rules and parsing for Tile Pairs: a board of layered tiles, cleared pair by pair.
package com.olive.app.ui.covers.games

/** Columns and rows of the board. */
internal const val TILES_COLUMNS = 5
internal const val TILES_ROWS = 6
internal const val TILES_LAYERS = 3

/** One layer of a tile: indices into the shapes and colours of its [TilePattern]. */
internal data class TileLayer(val shape: Int, val colour: Int)

internal enum class TileShape { CIRCLE, SQUARE, TRIANGLE, DIAMOND, HALF, RING, PETAL, LEAF, WAVE, STAR }

internal enum class TileHue { RED, ORANGE, GOLD, GREEN, TEAL, BLUE, INDIGO, PURPLE, PINK, BROWN }

/** A set of shapes and colours that go together, such as the plant set. */
internal class TilePattern(val shapes: List<TileShape>, val hues: List<TileHue>)

internal val tilePatterns = listOf(
    TilePattern(listOf(TileShape.CIRCLE, TileShape.SQUARE, TileShape.TRIANGLE, TileShape.DIAMOND, TileShape.RING),
        listOf(TileHue.RED, TileHue.BLUE, TileHue.TEAL, TileHue.GOLD, TileHue.PURPLE, TileHue.BROWN)),
    TilePattern(listOf(TileShape.PETAL, TileShape.LEAF, TileShape.CIRCLE, TileShape.HALF, TileShape.STAR),
        listOf(TileHue.PINK, TileHue.GREEN, TileHue.ORANGE, TileHue.PURPLE, TileHue.GOLD, TileHue.TEAL)),
    TilePattern(listOf(TileShape.WAVE, TileShape.CIRCLE, TileShape.RING, TileShape.HALF, TileShape.TRIANGLE),
        listOf(TileHue.BLUE, TileHue.TEAL, TileHue.INDIGO, TileHue.PINK, TileHue.GOLD, TileHue.GREEN)),
    TilePattern(listOf(TileShape.SQUARE, TileShape.TRIANGLE, TileShape.DIAMOND, TileShape.RING, TileShape.STAR),
        listOf(TileHue.RED, TileHue.ORANGE, TileHue.GOLD, TileHue.GREEN, TileHue.BLUE, TileHue.PURPLE)),
    TilePattern(listOf(TileShape.LEAF, TileShape.PETAL, TileShape.WAVE, TileShape.CIRCLE, TileShape.DIAMOND),
        listOf(TileHue.GREEN, TileHue.TEAL, TileHue.GOLD, TileHue.BROWN, TileHue.PINK, TileHue.RED)),
    TilePattern(listOf(TileShape.HALF, TileShape.STAR, TileShape.WAVE, TileShape.RING, TileShape.SQUARE),
        listOf(TileHue.INDIGO, TileHue.PURPLE, TileHue.PINK, TileHue.ORANGE, TileHue.GOLD, TileHue.BLUE)),
)

/** A board: the pattern it uses and the layers of each tile, background first. Null layers are gone. */
internal class TilesBoard(val pattern: TilePattern, val tiles: List<List<TileLayer>>) {
    /** Pairs of identical layers on the board: every one is cleared by one match. */
    val matches: Int get() = tiles.sumOf { it.size } / 2
}

/** Progress on one board. [selected] is -1 when no tile is picked; [miss] is the tile that did not match, or -1. */
internal data class TilesPlay(
    val layers: List<List<TileLayer?>>,
    val selected: Int = -1,
    val run: Int = 0,
    val best: Int = 0,
    val matches: Int = 0,
    val miss: Int = -1,
) {
    val cleared: Boolean get() = layers.all { tile -> tile.all { it == null } }

    /**
     * Picks a tile. A tile sharing identical layers with the selected one clears them from both, and the second tile
     * stays selected so the run goes on. Otherwise the tapped tile becomes the new selection and the run starts again.
     */
    fun tap(index: Int): TilesPlay {
        if (index !in layers.indices || index == selected || layers[index].all { it == null }) return this
        val from = layers.getOrNull(selected)
        if (from == null || from.all { it == null }) return copy(selected = index, run = 0, miss = -1)
        val shared = from.filterNotNull().filter { layers[index].contains(it) }
        if (shared.isEmpty()) return copy(selected = index, run = 0, miss = index)
        val next = layers.mapIndexed { i, tile ->
            if (i == selected || i == index) tile.map { if (it in shared) null else it } else tile
        }
        val run = run + shared.size
        return TilesPlay(
            next, selected = if (next[index].all { it == null }) -1 else index,
            run = run, best = maxOf(best, run), matches = matches + shared.size, miss = -1,
        )
    }

    /** Text form for the store: "selected,run,best,matches|" then the layers of every tile. */
    fun encode(): String {
        val tiles = layers.joinToString(" ") { tile -> tile.joinToString("") { if (it == null) "--" else "${it.shape}${it.colour}" } }
        return "$selected,$run,$best,$matches|$tiles"
    }

    companion object {
        /** A fresh start on [board]. */
        fun fresh(board: TilesBoard): TilesPlay = TilesPlay(board.tiles)

        /** Reads what [encode] wrote for [board], or null when it does not fit that board. */
        fun decode(board: TilesBoard, text: String?): TilesPlay? {
            if (text == null || !text.contains('|')) return null
            val body = text.substringAfter('|')
            val numbers = text.substringBefore('|').split(',').mapNotNull(String::toIntOrNull)
            if (numbers.size != 4 || body.isEmpty()) return null
            val tiles = body.split(' ')
            if (tiles.size != TILES_COLUMNS * TILES_ROWS) return null
            val layers = tiles.map { tile ->
                if (tile.length != TILES_LAYERS * 2) return null
                (0 until TILES_LAYERS).map { r ->
                    val code = tile.substring(r * 2, r * 2 + 2)
                    if (code == "--") null else {
                        val shape = code[0].digitToIntOrNull() ?: return null
                        val colour = code[1].digitToIntOrNull() ?: return null
                        if (shape !in board.pattern.shapes.indices || colour !in board.pattern.hues.indices) return null
                        TileLayer(shape, colour)
                    }
                }
            }
            val (selected, run, best, matches) = numbers
            if (selected !in -1 until layers.size || run < 0 || best < run || matches < 0) return null
            // Layers must be the board's own layers, only some of them cleared.
            val original = board.tiles.flatten().groupingBy { it }.eachCount()
            val now = layers.flatten().filterNotNull().groupingBy { it }.eachCount()
            if (now.any { (layer, n) -> n > (original[layer] ?: 0) }) return null
            return TilesPlay(layers, selected, run, best, matches)
        }
    }
}

/** Stars by the longest run: 3 for about 45% of all matches, 2 for about 30%, otherwise 1. */
internal fun tilesStars(best: Int, matches: Int): Int = when {
    best * 100 >= matches * 45 -> 3
    best * 10 >= matches * 3 -> 2
    else -> 1
}

/** Reads a line of assets/games/tiles.txt: "set|tile tile ...", 30 tiles of three layers, two characters each. */
internal fun parseTilesLine(line: String): TilesBoard? {
    val set = line.substringBefore('|', "").toIntOrNull() ?: return null
    val pattern = tilePatterns.getOrNull(set) ?: return null
    val tiles = line.substringAfter('|', "").trim().split(Regex("\\s+"))
    if (tiles.size != TILES_COLUMNS * TILES_ROWS) return null
    val board = tiles.map { tile ->
        if (tile.length != TILES_LAYERS * 2) return null
        (0 until TILES_LAYERS).map { r ->
            val shape = tile[r * 2].digitToIntOrNull() ?: return null
            val colour = tile[r * 2 + 1].digitToIntOrNull() ?: return null
            if (shape !in pattern.shapes.indices || colour !in pattern.hues.indices) return null
            TileLayer(shape, colour)
        }
    }
    return TilesBoard(pattern, board)
}
