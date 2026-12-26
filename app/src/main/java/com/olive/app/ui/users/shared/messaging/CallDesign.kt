// The one always-dark call look: full screen shell, avatar and status, and the row of round controls.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import com.olive.app.ui.shared.OliveButton as Button

/** Dark neutral colours with one green, used by every call surface, in light and dark mode alike. */
internal object CallPalette {
    val Background = CallBackground
    val Surface = CallControlBackground
    val Panel = CallControlBackground.copy(alpha = .92f)
    val Bottom = OliveDepth.callBottom
    val Accent = OliveDepth.mint
    val Alert = Color(0xFFF2B8B5)
    val Hairline = Color.White.copy(alpha = .14f)
    val Scrim = CallBackground.copy(alpha = .90f)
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
 * Displays the full screen call dialog overlay. Quick Exit sits in the top end corner, drawn over everything.
 *
 * @param onBack Callback invoked when the user navigates back.
 * @param onQuickExit Called when the user quick-exits from the full-screen call. Null hides Quick Exit.
 * @param living Kept for callers; the call stage stays a calm solid dark surface.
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
        CompositionLocalProvider(LocalOliveDark provides true) {
            MaterialTheme(colorScheme = oliveDarkColors) {
                Surface(Modifier.fillMaxSize(), color = CallPalette.Background, contentColor = Color.White) {
                    Box(Modifier.fillMaxSize()) {
                        content()
                        // Red like everywhere else. The dark ring keeps it visible over bright video.
                        // Drawn last with fixed elevation and no press animation, in the top end corner.
                        if (onQuickExit != null) FloatingActionButton(
                            onClick = onQuickExit,
                            shape = CircleShape,
                            containerColor = QuickExitRed,
                            contentColor = Color.White,
                            elevation = FloatingActionButtonDefaults.elevation(
                                defaultElevation = 3.dp,
                                pressedElevation = 3.dp,
                                focusedElevation = 3.dp,
                                hoveredElevation = 3.dp,
                            ),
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
    LaunchedEffect(motion) {
        if (motion) entrance.animateTo(1f, tween(320, easing = OliveArrive))
        else entrance.snapTo(1f)
    }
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
        drawCircle(CallPalette.Accent.copy(alpha = if (connected) .38f else .18f), radius, style = line)
    } else repeat(3) { ring ->
        val place = (progress.value + ring / 3f) % 1f
        val radius = inner + (outer - inner) * place
        drawCircle(CallPalette.Accent.copy(alpha = .52f * (1f - place)), radius, style = line)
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
        // A rounded square behind the avatar, in a colour that matches the call state.
        Box(
            Modifier.size(avatar * 1.18f)
                .background(if (connected) OliveTint.Olive.solid else OliveTint.Teal.solid, CircleShape),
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
        fontWeight = FontWeight.Bold,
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
            color = Color.White.copy(alpha = .86f),
            style = if (connected && !small) type.headlineMedium else type.bodyLarge,
            fontWeight = if (connected && !small) FontWeight.SemiBold else FontWeight.Normal,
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
        val change = if (rememberCallMotion()) tween<Color>(220) else snap<Color>()
        val fill by animateColorAsState(if (selected) Color.White else color, change, label = "Call control fill")
        val ink by animateColorAsState(if (selected) CallBackground else Color.White, change, label = "Call control icon")
        Button(
            onClick = onClick,
            enabled = enabled,
            border = if (selected) null else BorderStroke(1.dp, CallPalette.Hairline),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 4.dp,
                pressedElevation = 1.dp,
                disabledElevation = 0.dp,
            ),
            modifier = Modifier.size(size).testTag(tag).semantics { contentDescription = description },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = fill,
                contentColor = ink,
                disabledContainerColor = CallControlBackground.copy(alpha = .55f),
                disabledContentColor = Color.White.copy(alpha = .60f),
            ),
            contentPadding = PaddingValues(0.dp),
        ) { Icon(icon, null, Modifier.size(if (size > 60.dp) 30.dp else 24.dp)) }
        Spacer(Modifier.height(OliveSpace.sm))
        Text(
            label,
            modifier = Modifier.clearAndSetSemantics { }.then(
                if (overVideo) Modifier
                    .background(CallPalette.Scrim, OlivePill)
                    .padding(horizontal = OliveSpace.sm, vertical = 2.dp)
                else Modifier,
            ),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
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
    color = CallPalette.Panel,
    contentColor = Color.White,
    border = BorderStroke(1.dp, CallPalette.Hairline),
    shadowElevation = 6.dp,
    content = content,
)
