// The full win screen of the game covers: the board dims, a card springs in, stars land and paper flies.
package com.olive.app.ui.covers

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.rememberOliveMotion
import kotlinx.coroutines.launch

/** The gold of freshly won stars, the same on light and dark cards. */
private val WinGold = Color(0xFFFFB31A)

/**
 * @param stars Earned stars. With none, for a lost game, the panel is calm: no stars and no confetti.
 * @param starsSpoken The stars in words.
 * @param celebrate Whether the win just happened. A win seen again later is shown without the show.
 * @param top Picture along the top edge of the card.
 * @param content Everything under the stars.
 */
@Composable
internal fun CoverWinPanel(
    title: String,
    stars: Int,
    starsSpoken: String,
    confetti: List<Color>,
    celebrate: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    top: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = rememberOliveMotion() && celebrate
    val haptic = LocalHapticFeedback.current
    val dim = remember { Animatable(if (motion) 0f else 1f) }
    val rise = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) {
            launch { dim.animateTo(1f, tween(260)) }
            rise.animateTo(1f, spring(dampingRatio = .68f, stiffness = 320f))
        }
    }
    // Takes every touch, so nothing under the panel can be moved by accident.
    Box(modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.testTag(tag), Alignment.Center) {
        // The dark reaches up over the page name and the status bar too.
        Box(Modifier.fillMaxSize().drawBehind {
            val above = 240.dp.toPx()
            drawRect(Color(0xFF081420), Offset(0f, -above), Size(size.width, size.height + above), alpha = .62f * dim.value)
        })
        Surface(
            Modifier.padding(OliveSpace.xl).navigationBarsPadding().widthIn(max = 420.dp).fillMaxWidth().graphicsLayer {
                alpha = (rise.value * 1.6f).coerceIn(0f, 1f)
                translationY = (1f - rise.value) * 120.dp.toPx()
                scaleX = .86f + .14f * rise.value
                scaleY = scaleX
            }.semantics { paneTitle = title },
            RoundedCornerShape(32.dp), MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                top()
                Column(
                    Modifier.fillMaxWidth().padding(OliveSpace.xl),
                    Arrangement.spacedBy(OliveSpace.lg), Alignment.CenterHorizontally,
                ) {
                    Text(
                        title,
                        Modifier.semantics {
                            heading()
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = if (stars > 0) "$title $starsSpoken" else title
                        },
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                    )
                    if (stars > 0) CoverStarsReveal(stars, WinGold, MaterialTheme.colorScheme.primaryContainer, celebrate = celebrate) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    content()
                }
            }
        }
        if (motion && stars > 0) CoverConfetti(confetti, Modifier.fillMaxSize())
    }
}

/** A number that counts up over its label. */
@Composable
internal fun RowScope.CoverFigure(value: Int?, label: String, play: Boolean = false, format: (Int) -> String = { "$it" }) {
    val shown = rememberCountUp(value ?: 0, play)
    Column(
        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$label: ${value?.let(format) ?: "–"}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (value == null) "–" else format(shown), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** A short piece of good news, such as "New best". */
@Composable
internal fun CoverWinNote(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(50), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Row(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)) {
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}
