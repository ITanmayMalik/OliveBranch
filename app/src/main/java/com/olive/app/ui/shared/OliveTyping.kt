// Typing bubble, reply reveal and light reply formatting shared by the chat-style helpers.
package com.olive.app.ui.shared

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Three bouncing dots beside an avatar while a reply is being prepared. The label stays visible so
 * the state never depends on motion, and it is announced once because its text does not change.
 */
@Composable
internal fun OliveTypingBubble(
    label: String,
    modifier: Modifier = Modifier,
    avatar: @Composable () -> Unit = { OliveAvatar(label, size = 32.dp, symbol = Icons.Outlined.AutoAwesome) },
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 4.dp)
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.Bottom,
    ) {
        avatar()
        Column(
            Modifier.weight(1f, fill = false)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .oliveGlass(shape, 4.dp)
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (motion) BouncingDots() else Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) { TypingDot() }
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun BouncingDots() {
    val transition = rememberInfiniteTransition(label = "Typing dots")
    Row(
        Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        repeat(3) { index ->
            val lift by transition.animateFloat(
                initialValue = 0f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    keyframes {
                        durationMillis = 900
                        0f at 0
                        1f at 220
                        0f at 440
                    },
                    RepeatMode.Restart,
                    StartOffset(index * 150),
                ),
                label = "Typing dot",
            )
            // Read inside the layer so each frame only redraws.
            TypingDot(Modifier.graphicsLayer { translationY = -6.dp.toPx() * lift })
        }
    }
}

@Composable
private fun TypingDot(modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
}

/** A short natural wait before showing a reply, longer for longer replies. */
internal suspend fun oliveTypingPause(replyLength: Int, motion: Boolean) {
    delay(if (motion) (700L + replyLength.coerceIn(0, 2_000) * 3L).coerceAtMost(1_800L) else 250L)
}

/**
 * Shows a new reply word by word. The full text is laid out from the start, which keeps the size
 * steady and lets screen readers have all of it; the partial copy on top is only visual.
 */
@Composable
internal fun OliveReplyReveal(text: String, animate: Boolean, content: @Composable (String) -> Unit) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    // Saved so scrolling a message out of a lazy list and back never replays it.
    var played by rememberSaveable(text) { mutableStateOf(false) }
    var shown by remember(text) { mutableStateOf(if (animate && motion && !played) "" else text) }
    LaunchedEffect(text) {
        if (shown == text) return@LaunchedEffect
        played = true
        val ends = Regex("\\S+").findAll(text).map { it.range.last + 1 }.toList()
        val steps = ends.size.coerceIn(1, 30)
        for (step in 1..steps) {
            delay(40L)
            val count = ends.size * step / steps
            if (count > 0) shown = text.substring(0, ends[count - 1])
        }
        shown = text
    }
    val revealing = shown != text
    Box {
        Box(if (revealing) Modifier.drawWithContent { } else Modifier) { content(text) }
        if (revealing) Box(Modifier.matchParentSize().clearAndSetSemantics { }) { content(shown) }
    }
}

private enum class ReplyBlockKind { Heading, Bullet, Numbered, Paragraph }

private data class ReplyBlock(val kind: ReplyBlockKind, val text: String, val number: String = "")

private val headingMark = Regex("^#{1,4}\\s+")
private val bulletMark = Regex("^[-*•]\\s+")
private val numberMark = Regex("^(\\d{1,2})[.)]\\s+")

private fun replyBlocks(text: String): List<ReplyBlock> = text.lines().map { it.trim() }
    .filter { it.isNotEmpty() }
    .map { line ->
        val number = numberMark.find(line)
        when {
            headingMark.containsMatchIn(line) -> ReplyBlock(ReplyBlockKind.Heading, line.replace(headingMark, ""))
            bulletMark.containsMatchIn(line) -> ReplyBlock(ReplyBlockKind.Bullet, line.replace(bulletMark, ""))
            number != null -> ReplyBlock(ReplyBlockKind.Numbered, line.substring(number.value.length), number.groupValues[1])
            line.length <= 40 && line.endsWith(":") -> ReplyBlock(ReplyBlockKind.Heading, line)
            else -> ReplyBlock(ReplyBlockKind.Paragraph, line)
        }
    }

/** Bold only between paired markers; a stray marker is dropped instead of shown. */
private fun boldText(line: String): AnnotatedString = buildAnnotatedString {
    val parts = line.split("**")
    parts.forEachIndexed { index, part ->
        if (index % 2 == 1 && index < parts.lastIndex) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        } else {
            append(part)
        }
    }
}

/**
 * Renders headings, bold, bullets and numbered lines as spaced text. Nothing is linked or run.
 *
 * @param highlightLabel When set, a closing paragraph is shown as a highlighted card with this label.
 * @param finalText The complete reply, so a partly revealed one highlights the same paragraph.
 */
@Composable
internal fun OliveRichReply(
    text: String,
    modifier: Modifier = Modifier,
    highlightLabel: String? = null,
    finalText: String = text,
) {
    val colors = MaterialTheme.colorScheme
    val blocks = remember(text) { replyBlocks(text) }
    val highlight = remember(finalText, highlightLabel) {
        val all = replyBlocks(finalText)
        if (highlightLabel != null && all.size > 1 && all.last().kind == ReplyBlockKind.Paragraph) all.lastIndex else -1
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        blocks.forEachIndexed { index, block ->
            when {
                index == highlight -> {
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier.background(colors.primaryContainer, shape)
                            .border(1.dp, colors.primary, shape)
                            .padding(OliveSpace.md),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Star, null, Modifier.size(16.dp), tint = colors.onPrimaryContainer)
                            Text(
                                highlightLabel.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onPrimaryContainer,
                            )
                        }
                        Text(boldText(block.text), color = colors.onPrimaryContainer)
                    }
                }
                block.kind == ReplyBlockKind.Heading -> Text(
                    boldText(block.text),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                )
                block.kind == ReplyBlockKind.Paragraph -> Text(boldText(block.text))
                else -> Row(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    Text(
                        if (block.kind == ReplyBlockKind.Numbered) "${block.number}." else "•",
                        fontWeight = FontWeight.Bold,
                        color = colors.primary,
                    )
                    Text(boldText(block.text), Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}
