// Colours, shapes and small parts of Morning Puzzles: a cool light page, ink text and one solid colour for each game.
package com.olive.app.ui.covers.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.rememberOliveMotion
import kotlinx.coroutines.delay

internal object GamesColor {
    /** Answers: in the right place, somewhere else, not there. Always used together with a shape, mark or words. */
    val right @Composable get() = if (LocalOliveDark.current) Color(0xFF2BA79A) else Color(0xFF0F766E)
    val near @Composable get() = if (LocalOliveDark.current) Color(0xFFE08A3C) else Color(0xFFB4540A)
    val miss @Composable get() = if (LocalOliveDark.current) Color(0xFF4A5068) else Color(0xFF6A7087)
    val star @Composable get() = if (LocalOliveDark.current) Color(0xFFFFC857) else Color(0xFFE39A12)
    val wrong @Composable get() = if (LocalOliveDark.current) Color(0xFFFF8A80) else Color(0xFFB3261E)
    val confetti = listOf(Color(0xFF2BA79A), Color(0xFF8B6BE0), Color(0xFFE9574F), Color(0xFFFFB938), Color(0xFF4C86F0), Color(0xFFE05FA5))
}

internal val GameCardShape = RoundedCornerShape(24.dp)
internal val GameTileShape = RoundedCornerShape(12.dp)
internal val GamePillShape = RoundedCornerShape(50)

/** A game's colour, a little lighter at night so it stays lively on the dark page. */
@Composable
internal fun GameId.tone(): Color = if (LocalOliveDark.current) lighter(color) else color

private fun lighter(color: Color) = Color(
    color.red + (1f - color.red) * .16f, color.green + (1f - color.green) * .16f, color.blue + (1f - color.blue) * .16f,
)

/** A game's colour for letters and thin lines: bright enough to read on the dark page. */
@Composable
internal fun Color.asInk(): Color = if (LocalOliveDark.current) lerp(this, Color.White, .45f) else this

/** Applies the app's colours. [accent] becomes the main colour, so buttons on a game's page match the game. */
@Composable
internal fun GamesTheme(accent: Color? = null, content: @Composable () -> Unit) {
    val dark = LocalOliveDark.current
    fun pick(light: Long, night: Long) = Color(if (dark) night else light)
    val ink = pick(0xFF1B2033, 0xFFF1F3FC)
    val page = pick(0xFFF4F6FB, 0xFF12162A)
    val card = pick(0xFFFFFFFF, 0xFF1D2340)
    val primary = accent?.let { if (dark) lighter(it) else it } ?: pick(0xFFC2413B, 0xFFCB5F59)
    val soft = pick(0xFFE4E8F4, 0xFF2D3558)
    val colors = MaterialTheme.colorScheme.copy(
        primary = primary, onPrimary = Color.White, primaryContainer = soft, onPrimaryContainer = ink,
        secondary = primary, onSecondary = Color.White, secondaryContainer = soft, onSecondaryContainer = ink,
        tertiary = primary, onTertiary = Color.White, tertiaryContainer = soft, onTertiaryContainer = ink,
        background = page, onBackground = ink, surface = page, onSurface = ink,
        surfaceVariant = soft, onSurfaceVariant = pick(0xFF565D76, 0xFFB9C0DC),
        surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
        surfaceContainerHigh = soft, surfaceContainerHighest = soft, surfaceTint = primary,
        outline = pick(0xFF737A94, 0xFF8E96B8), outlineVariant = pick(0xFFD5DAE9, 0xFF363F66),
    )
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}

/** A pill button. [strong] fills it with the game's colour; otherwise it is quiet. */
@Composable
internal fun GameButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    strong: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && rememberOliveMotion()) .95f else 1f, spring(.5f, 900f), label = "game button")
    Surface(
        onClick, modifier.scale(press), enabled, GamePillShape,
        if (strong && enabled) colors.primary else if (strong) colors.primaryContainer else colors.surfaceContainer,
        if (strong && enabled) colors.onPrimary else if (enabled) colors.onSurface else colors.onSurfaceVariant,
        border = if (strong && enabled) null else BorderStroke(1.dp, if (enabled) colors.outline else colors.outlineVariant),
        interactionSource = source,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

/** A short message over the board, such as "Not in the word list". Show it with [show]; it leaves by itself. */
internal class GameMessage {
    var text by mutableStateOf("")
        private set
    var turn by mutableStateOf(0)
        private set

    fun show(message: String) {
        text = message
        turn++
    }

    internal fun clear() {
        text = ""
    }
}

@Composable
internal fun rememberGameMessage(): GameMessage = remember { GameMessage() }

/** Place for a [GameMessage]. It keeps its height, so the board never jumps. */
@Composable
internal fun GameMessageLine(message: GameMessage, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf("") }
    if (message.text.isNotEmpty()) last = message.text
    LaunchedEffect(message.turn) {
        if (message.text.isNotEmpty()) {
            delay(2_200)
            message.clear()
        }
    }
    Box(modifier.fillMaxWidth().heightIn(min = 40.dp), Alignment.Center) {
        AnimatedVisibility(message.text.isNotEmpty(), enter = fadeIn() + scaleIn(spring(.55f, 600f), initialScale = .8f), exit = fadeOut()) {
            Surface(shape = GamePillShape, color = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface) {
                Text(
                    last, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Colours of one key, with words for what they mean. */
internal data class KeyLook(val back: Color, val ink: Color, val meaning: String = "")

/**
 * An English keyboard. It always runs left to right.
 *
 * @param look Colours for a letter, or null for a plain key.
 * @param onEnter Shows an Enter key when given.
 */
@Composable
internal fun GameKeyboard(
    enabled: Boolean,
    onLetter: (Char) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onEnter: (() -> Unit)? = null,
    look: @Composable (Char) -> KeyLook? = { null },
) {
    val haptic = LocalHapticFeedback.current
    fun tap(action: () -> Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        action()
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier.widthIn(max = 560.dp).fillMaxWidth().testTag("games_keyboard"), Arrangement.spacedBy(6.dp)) {
            listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM").forEachIndexed { row, letters ->
                Row(Modifier.fillMaxWidth().padding(horizontal = if (row == 1) 14.dp else 0.dp), Arrangement.spacedBy(5.dp)) {
                    if (row == 2 && onEnter != null) Key(1.7f, stringResource(R.string.games_enter), "games_key_enter", enabled, null, { tap(onEnter) }) {
                        Text(stringResource(R.string.games_enter), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    letters.forEach { letter ->
                        val colours = look(letter)
                        Key(1f, "$letter", "games_key_$letter", enabled, colours, { tap { onLetter(letter) } }) {
                            Text("$letter", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (row == 2) Key(1.7f, stringResource(R.string.games_delete), "games_key_delete", enabled, null, { tap(onDelete) }) {
                        Icon(Icons.AutoMirrored.Outlined.Backspace, null, Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Key(
    weight: Float, label: String, tag: String, enabled: Boolean, look: KeyLook?, onClick: () -> Unit, content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .88f else 1f, spring(.5f, 1200f), label = "key")
    Surface(
        onClick,
        Modifier.weight(weight).scale(press).testTag(tag).semantics {
            contentDescription = label
            if (!look?.meaning.isNullOrEmpty()) stateDescription = look.meaning
        },
        enabled, GameTileShape, look?.back ?: colors.primaryContainer, look?.ink ?: colors.onPrimaryContainer, interactionSource = source,
    ) { Box(Modifier.heightIn(min = 52.dp), Alignment.Center) { content() } }
}

/** Minutes and seconds, such as 3:07. */
internal fun gameClock(seconds: Int): String = "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
