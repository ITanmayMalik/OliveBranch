// The game's first page: today's puzzle, the next level, the level packs and a search field.
package com.olive.app.ui.covers.park

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.covers.CoverFigure
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.rememberOliveMotion

/**
 * @param results Best result of every solved puzzle, by its ID.
 * @param endlessDone How many Unlimited levels are solved.
 * @param onSearch Runs once for each submitted search, never while typing.
 */
@Composable
internal fun ParkHomePage(
    daily: ParkLevel,
    results: Map<String, ParkResult>,
    streak: Int,
    endlessDone: Int,
    query: String,
    enabled: Boolean,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onPack: (ParkPack) -> Unit,
    onPlay: (ParkLevel) -> Unit,
    onEndless: () -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().oliveScrollbar(scroll).verticalScroll(scroll)
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp).navigationBarsPadding().testTag("park_home"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DailyCard(daily, results[daily.id], enabled, Modifier.oliveAppear(0)) { onPlay(daily) }
        OutlinedTextField(
            query, { onQuery(it.take(64)) },
            Modifier.fillMaxWidth().testTag("park_search").keepVisibleWhileTyping(),
            enabled = enabled,
            placeholder = { Text(stringResource(R.string.park_find)) },
            leadingIcon = { IconButton(onSearch, enabled = enabled) { Icon(Icons.Outlined.Search, stringResource(R.string.search)) } },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton({ onQuery("") }) { Icon(Icons.Outlined.Close, stringResource(R.string.clear_search)) }
            }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            singleLine = true,
            shape = ParkTileShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )
        if (query.isNotBlank()) SearchResults(query, results, enabled, onPlay)
        else {
            val next = parkLevels.firstOrNull { it.id !in results }
            if (next != null) ContinueCard(next, enabled) { onPlay(next) }
            ParkPack.entries.forEachIndexed { order, pack -> Box(Modifier.oliveAppear(order + 1)) { PackCard(pack, results, enabled) { onPack(pack) } } }
            Box(Modifier.oliveAppear(ParkPack.entries.size + 1)) { EndlessCard(endlessDone + 1, enabled, onEndless) }
            val played = parkLevels.map { it.id } + (1..endlessDone).map(::parkEndlessId)
            ParkCard {
                Row(Modifier.fillMaxWidth()) {
                    CoverFigure(streak, stringResource(R.string.park_streak), play = true)
                    CoverFigure(played.count { it in results }, stringResource(R.string.park_solved_count), play = true)
                    CoverFigure(played.sumOf { results[it]?.stars ?: 0 }, stringResource(R.string.park_stars), play = true)
                }
            }
        }
    }
}

@Composable
private fun DailyCard(level: ParkLevel, result: ParkResult?, enabled: Boolean, modifier: Modifier, onPlay: () -> Unit) {
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    ParkCard(modifier.fillMaxWidth().testTag("park_daily"), enabled, onPlay) {
        val words: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.park_daily), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                if (result == null) Text(
                    "${stringResource(R.string.park_goal)}: ${stringResource(R.string.park_solved_moves, level.goal)}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) else {
                    ParkStars(result.stars, 24.dp)
                    Text(
                        stringResource(R.string.park_done_today),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OliveButton(onPlay, enabled = enabled) {
                    Text(stringResource(if (result == null) R.string.park_play else R.string.park_play_again), fontWeight = FontWeight.Bold)
                }
            }
        }
        if (large) {
            ParkPreview(level.board, Modifier.fillMaxWidth())
            words(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ParkPreview(level.board, Modifier.size(150.dp))
            words(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ContinueCard(level: ParkLevel, enabled: Boolean, onPlay: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onPlay, Modifier.fillMaxWidth().testTag("park_continue"), enabled, ParkCardShape, colors.primary, colors.onPrimary) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.park_resume), style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(R.string.park_level, level.number),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
            }
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(36.dp))
        }
    }
}

@Composable
private fun PackCard(pack: ParkPack, results: Map<String, ParkResult>, enabled: Boolean, onOpen: () -> Unit) {
    val levels = pack.levels
    val solved = levels.count { it.id in results }
    val name = stringResource(pack.label)
    val count = stringResource(R.string.park_progress, solved, levels.size)
    val track = MaterialTheme.colorScheme.primaryContainer
    // The bar grows to its place each time the page opens.
    val motion = rememberOliveMotion()
    val fill = remember { Animatable(if (motion) 0f else solved.toFloat() / levels.size) }
    LaunchedEffect(solved) { fill.animateTo(solved.toFloat() / levels.size, if (motion) tween(800, 150, LinearOutSlowInEasing) else snap()) }
    ParkCard(
        Modifier.fillMaxWidth().testTag("park_pack_${pack.name.lowercase()}").semantics(mergeDescendants = true) { role = Role.Button },
        enabled, onOpen,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(ParkColor.asphalt, ParkTileShape), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(40.dp, 20.dp)) { drawPackCar(pack.car) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(count, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 8.dp).clearAndSetSemantics { }.drawBehind {
                        val round = CornerRadius(size.height / 2)
                        drawRoundRect(track, cornerRadius = round)
                        val filled = size.width * fill.value
                        val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - filled
                        if (solved > 0) drawRoundRect(pack.car, Offset(start, 0f), Size(filled.coerceAtLeast(size.height), size.height), round)
                    },
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Unlimited, below the last pack. It opens on the first level that is not solved yet. */
@Composable
private fun EndlessCard(number: Int, enabled: Boolean, onOpen: () -> Unit) {
    ParkCard(
        Modifier.fillMaxWidth().testTag("park_endless").semantics(mergeDescendants = true) { role = Role.Button },
        enabled, onOpen,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(ParkColor.asphalt, ParkTileShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AllInclusive, null, Modifier.size(32.dp), tint = ParkColor.line)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.park_endless), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${stringResource(R.string.park_hard)} · ${stringResource(R.string.park_level, number)}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A small car in one colour, used as the sign of a pack. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPackCar(color: Color) {
    val w = size.width
    val h = size.height
    fun block(paint: Color, x: Float, y: Float, wide: Float, high: Float, round: Float) =
        drawRoundRect(paint, Offset(x * w, y * h), Size(wide * w, high * h), CornerRadius(round * h))
    block(color, 0f, 0f, 1f, 1f, .3f)
    block(ParkColor.glass, .22f, .12f, .56f, .76f, .22f)
    block(color, .34f, .18f, .28f, .64f, .12f)
    block(ParkColor.lamp, .93f, .12f, .05f, .22f, .06f)
    block(ParkColor.lamp, .93f, .66f, .05f, .22f, .06f)
}

@Composable
private fun SearchResults(query: String, results: Map<String, ParkResult>, enabled: Boolean, onPlay: (ParkLevel) -> Unit) {
    val names = ParkPack.entries.associateWith { stringResource(it.label) }
    val found = parkSearch(query, names)
    if (found.isEmpty()) Text(
        stringResource(R.string.park_find_empty), Modifier.testTag("park_search_empty").padding(8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    found.forEach { level ->
        ParkCard(Modifier.fillMaxWidth().testTag("park_result_${level.id}"), enabled, { onPlay(level) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.park_level, level.number), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(level.pack?.let(names::get).orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val result = results[level.id]
                if (result != null) Icon(Icons.Outlined.CheckCircle, stringResource(R.string.park_solved_count), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Levels whose number starts with the digits typed, or whose pack is named. */
internal fun parkSearch(query: String, names: Map<ParkPack, String>): List<ParkLevel> {
    val text = query.trim()
    val digits = text.filter(Char::isDigit)
    return when {
        text.isEmpty() -> emptyList()
        digits.isNotEmpty() -> parkLevels.filter { "${it.number}".startsWith(digits) }
        else -> parkLevels.filter { names[it.pack].orEmpty().startsWith(text, ignoreCase = true) }
    }.take(20)
}
