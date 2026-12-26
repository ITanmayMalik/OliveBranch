// The one always-dark call look: full screen shell, avatar and status, and the row of round controls.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFloatingActionButton as FloatingActionButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olive.app.R
import com.olive.app.ui.shared.*

/** Dark neutral colours with one green, used by every call surface, in light and dark mode alike. */
internal object CallPalette {
    /** Stage gradient from top to bottom. White text stays easy to read on every one of them. */
    val Stage = listOf(OliveDepth.callTop, CallBackground, OliveDepth.callBottom)
    /** Soft light that drifts over the stage. White text is readable on it even at full strength. */
    val Glow = OliveDepth.chatSentDark
    val Bottom = OliveDepth.callBottom
    val Accent = OliveDepth.mint
    val Alert = Color(0xFFF2B8B5)
    val Hairline = Color.White.copy(alpha = .16f)
    val Scrim = OliveDepth.callBottom.copy(alpha = .88f)
    val Glass = listOf(OliveDepth.callTop.copy(alpha = .90f), OliveDepth.callBottom.copy(alpha = .90f))
}

/** Size of the buttons that answer, decline, and end a call. */
internal val CallMainButton = 72.dp

/** Size of Quick Exit, which always sits in the top end corner. */
internal val CallQuickExitSize = 56.dp

/**
 * Room the call page keeps clear of Quick Exit, beside it and below it. The top bar, the stage, and the
 * self preview start past this room, so no control or picture is ever drawn under Quick Exit.
 */
internal val CallQuickExitRoom = CallQuickExitSize + OliveSpace.md

/** Whether this is a phone on its side, where controls sit beside each other instead of stacked. */
@Composable
internal fun isWideCallScreen(): Boolean = LocalConfiguration.current.let {
    it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 600
}

/** Whether animations are allowed on this phone. */
@Composable
private fun rememberCallMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { isMotionEnabled(context) }
}

/**
 * Paints the stage gradient and two soft lights.
 *
 * @param drift Position of the lights from 0 to 1, or null while they rest.
 * @param strength How bright the lights are.
 */
private fun Modifier.callStageBackground(drift: State<Float>?, strength: Float): Modifier = drawBehind {
    if (size.minDimension <= 0f) return@drawBehind
    drawRect(Brush.verticalGradient(CallPalette.Stage))
    val move = drift?.value ?: .5f
    val radius = size.maxDimension * .55f
    drawRect(
        Brush.radialGradient(
            listOf(CallPalette.Glow.copy(alpha = strength), CallPalette.Glow.copy(alpha = 0f)),
            center = Offset(size.width * (.2f + .6f * move), size.height * (.2f + .12f * move)),
            radius = radius,
        ),
    )
    drawRect(
        Brush.radialGradient(
            listOf(CallPalette.Glow.copy(alpha = strength * .6f), CallPalette.Glow.copy(alpha = 0f)),
            center = Offset(size.width * (.95f - .7f * move), size.height * .82f),
            radius = radius,
        ),
    )
}

/**
 * Displays the full screen call dialog overlay. Quick Exit sits in the top end corner, drawn over everything.
 *
 * @param onBack Callback invoked when the user navigates back.
 * @param onQuickExit Called when the user quick-exits from the full-screen call. Null hides Quick Exit.
 * @param living Whether the green stage moves gently, used while a call is ringing or connecting.
 * @param content Composable content lambda rendered inside this container.
 */
@Composable
internal fun FullScreenCallDialog(
    onBack: () -> Unit,
    onQuickExit: (() -> Unit)?,
    living: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(enabled = true, onBack = onBack)
        val view = LocalView.current
        DisposableEffect(view) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = previous }
        }
        MaterialTheme(colorScheme = oliveDarkColors) {
            Surface(Modifier.fillMaxSize(), color = CallBackground, contentColor = Color.White) {
                val drift = if (living && rememberCallMotion()) {
                    rememberInfiniteTransition(label = "call_stage").animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(7_000), RepeatMode.Reverse),
                        label = "call_stage_drift",
                    )
                } else null
                Box(Modifier.fillMaxSize().callStageBackground(drift, strength = if (living) .42f else .22f)) {
                    content()
                    // Red like everywhere else. The dark ring keeps it visible over bright video.
                    // It is drawn last, in the top end corner, far from the controls that end a call.
                    if (onQuickExit != null) FloatingActionButton(
                        onClick = onQuickExit,
                        shape = CircleShape,
                        containerColor = com.olive.app.ui.shared.QuickExitRed,
                        contentColor = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding()
                            .padding(OliveSpace.lg)
                            .background(CallPalette.Bottom, CircleShape)
                            .padding(3.dp)
                            .size(CallQuickExitSize - 6.dp)
                            .testTag("call_quick_exit"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ExitToApp, stringResource(R.string.a11y_quick_exit))
                    }
                }
            }
        }
    }
}

/**
 * Lays out the call page from top to bottom inside the safe screen area.
 *
 * @param content Top bar, middle, and controls.
 */
@Composable
internal fun CallColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(OliveSpace.lg),
    horizontalAlignment = Alignment.CenterHorizontally,
    content = content,
)

/**
 * Centers the middle of the call page, scrolls it when large text needs more room, and lets it glide in.
 *
 * @param modifier Modifier that sizes the middle area.
 * @param content Name, status, and hints. Receives how large the avatar may be, or zero when only a
 * small one fits beside the name.
 */
@Composable
internal fun CallStage(modifier: Modifier, content: @Composable ColumnScope.(avatar: Dp) -> Unit) {
    val motion = rememberCallMotion()
    val entrance = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(420)) }
    BoxWithConstraints(
        modifier.fillMaxWidth().graphicsLayer {
            alpha = entrance.value
            translationY = (1f - entrance.value) * 24.dp.toPx()
        },
        contentAlignment = Alignment.Center,
    ) {
        // The rings around the avatar are RING_SCALE times as wide as the avatar itself.
        val spare = maxHeight - 130.dp * LocalDensity.current.fontScale
        val avatar = listOf(136.dp, 104.dp, 80.dp).firstOrNull { spare >= it * RING_SCALE } ?: 0.dp
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = OliveSpace.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content(avatar) }
    }
}

private const val RING_SCALE = 1.75f

/**
 * Draws soft rings around the avatar. They spread outwards while a call is ringing.
 *
 * @param avatar Width of the avatar in the middle.
 * @param connected Whether someone else is on the line.
 * @param progress Position of the first ring from 0 to 1, or null for rings that rest.
 */
private fun Modifier.callRings(avatar: Dp, connected: Boolean, progress: State<Float>?): Modifier = drawBehind {
    val inner = avatar.toPx() / 2
    val outer = size.minDimension / 2 - 1.dp.toPx()
    val line = Stroke(1.5.dp.toPx())
    if (progress == null) listOf(.45f, 1f).forEach { place ->
        val radius = inner + (outer - inner) * place
        drawCircle(CallPalette.Accent.copy(alpha = .08f), radius)
        drawCircle(CallPalette.Accent.copy(alpha = if (connected) .42f else .22f), radius, style = line)
    } else repeat(3) { ring ->
        val place = (progress.value + ring / 3f) % 1f
        val radius = inner + (outer - inner) * place
        drawCircle(CallPalette.Accent.copy(alpha = .16f * (1f - place)), radius)
        drawCircle(CallPalette.Accent.copy(alpha = .60f * (1f - place)), radius, style = line)
    }
}

/**
 * Shows the avatar, the name, and what the call is doing.
 *
 * @param name Person or group on the call.
 * @param status What the call is doing right now. TalkBack reads it aloud when it changes.
 * @param avatar Width of the avatar, or zero to place a small one beside the name.
 * @param detail Timer or explanation under the status. It is never read aloud by itself.
 * @param isError Whether the status reports a problem.
 * @param isGroup Whether to show a group symbol instead of initials.
 * @param connected Whether someone else is on the line.
 * @param pulsing Whether the call is still ringing or connecting.
 */
@Composable
internal fun CallIdentity(
    name: String,
    status: String,
    avatar: Dp,
    detail: String? = null,
    isError: Boolean = false,
    isGroup: Boolean = false,
    connected: Boolean = false,
    pulsing: Boolean = false,
) {
    val symbol = if (isGroup) Icons.Outlined.Group else null
    if (avatar == 0.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            // With very large text the words need the whole width.
            if (LocalDensity.current.fontScale < 1.5f) OliveAvatar(name, size = 56.dp, symbol = symbol)
            Column(Modifier.weight(1f, fill = false)) {
                CallWords(name, status, detail, isError, connected, small = true, align = TextAlign.Start)
            }
        }
        return
    }
    val progress = if (pulsing && rememberCallMotion()) {
        rememberInfiniteTransition(label = "call_rings").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3_000, easing = LinearEasing), RepeatMode.Restart),
            label = "call_rings_progress",
        )
    } else null
    Box(
        Modifier.size(avatar * RING_SCALE).callRings(avatar, connected, progress),
        contentAlignment = Alignment.Center,
    ) {
        // A bold playful shape behind the avatar, filled with a colour block that matches the call state.
        Box(
            Modifier.size(avatar * 1.18f)
                .background(if (connected) OliveTint.Mint.solid else OliveTint.Lilac.solid, OliveShapes.Cookie),
            contentAlignment = Alignment.Center,
        ) {
            OliveAvatar(name, size = avatar, symbol = symbol)
        }
    }
    Spacer(Modifier.height(OliveSpace.md))
    CallWords(name, status, detail, isError, connected, small = false, align = TextAlign.Center)
}

/**
 * Writes the name, the status, and the timer or explanation under each other.
 *
 * @param small Whether to use smaller letters because there is little height.
 * @param align Side the lines start from.
 */
@Composable
private fun CallWords(
    name: String,
    status: String,
    detail: String?,
    isError: Boolean,
    connected: Boolean,
    small: Boolean,
    align: TextAlign,
) {
    val type = MaterialTheme.typography
    Text(
        name,
        color = Color.White,
        style = if (small) type.titleLarge else type.headlineLarge,
        textAlign = align,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(OliveSpace.xs))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        if (isError) Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp), tint = CallPalette.Alert)
        CallStatusText(status, isError, type.titleMedium, Modifier.weight(1f, fill = false), align)
    }
    if (!detail.isNullOrBlank()) {
        Spacer(Modifier.height(OliveSpace.xs))
        Text(
            detail,
            color = Color.White,
            style = if (connected && !small) type.headlineMedium else type.bodyLarge,
            textAlign = align,
            modifier = Modifier.testTag("call_detail"),
        )
    }
}

/**
 * Writes the call status. TalkBack reads it when the words change, which leaves out the timer.
 *
 * @param status Status words without a running clock.
 * @param isError Whether the status reports a problem.
 */
@Composable
internal fun CallStatusText(
    status: String,
    isError: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) = Text(
    status,
    color = if (isError) CallPalette.Alert else Color.White,
    style = style,
    textAlign = align,
    modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("call_status"),
)

/**
 * Holds the round controls on one line, and wraps them when large text needs more room.
 *
 * @param modifier Modifier applied to the row.
 * @param content Call actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CallControlRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) = FlowRow(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
) { content() }

/**
 * One round call control with its caption underneath. A switched on control is filled white.
 *
 * @param label Short visible caption.
 * @param icon Icon shown on the call action button.
 * @param onClick Callback invoked when the control is activated.
 * @param tag Test tag of the button.
 * @param description Spoken name when the caption alone is not clear enough.
 * @param color Fill while the control is off.
 * @param selected Whether the control is switched on.
 * @param enabled Whether the control responds.
 * @param size Width and height of the round button.
 * @param minWidth Smallest width kept for the caption.
 * @param overVideo Whether the caption needs its own dark background to stay readable.
 */
@Composable
internal fun CallAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    description: String = label,
    color: Color = CallControlBackground,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 64.dp,
    minWidth: Dp = size,
    overVideo: Boolean = false,
) {
    // As wide as the longest word, so captions never break inside a word or get cut off.
    Column(
        modifier.padding(horizontal = 3.dp).widthIn(min = minWidth).width(IntrinsicSize.Min),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            border = if (selected) null else BorderStroke(1.dp, Color.White.copy(alpha = .24f)),
            modifier = Modifier.size(size).testTag(tag).semantics { contentDescription = description },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (selected) Color.White else color,
                contentColor = if (selected) CallBackground else Color.White,
                disabledContainerColor = CallControlBackground.copy(alpha = .6f),
                disabledContentColor = Color.White.copy(alpha = .5f),
            ),
            contentPadding = PaddingValues(0.dp),
        ) { Icon(icon, null, Modifier.size(if (size > 60.dp) 30.dp else 24.dp)) }
        Spacer(Modifier.height(OliveSpace.sm))
        Text(
            label,
            modifier = Modifier.clearAndSetSemantics { }.then(
                if (overVideo) Modifier.background(CallPalette.Scrim, OlivePill).padding(horizontal = OliveSpace.sm)
                else Modifier,
            ),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Dark panel that keeps controls and words readable over live video.
 *
 * @param modifier Modifier applied to the panel.
 * @param content Content placed on the panel.
 */
@Composable
internal fun CallPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Surface(
    modifier = modifier,
    shape = RoundedCornerShape(28.dp),
    color = Color.Transparent,
    contentColor = Color.White,
    border = BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .42f), Color.White.copy(alpha = .10f)))),
    shadowElevation = 10.dp,
) {
    Box(Modifier.background(Brush.verticalGradient(CallPalette.Glass)), propagateMinConstraints = true) { content() }
}
