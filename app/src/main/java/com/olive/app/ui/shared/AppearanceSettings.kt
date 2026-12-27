package com.olive.app.ui.shared

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.olive.app.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.launch

/**
 * Observes the stored [AppearanceMode] preference and recomposes when it changes.
 *
 * @return Currently active [AppearanceMode].
 */
@Composable
internal fun rememberAppearanceMode(): AppearanceMode {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE) }
    var mode by remember(preferences) { mutableStateOf(AppearanceMode.fromStored(preferences.getString(APPEARANCE_KEY, null))) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == APPEARANCE_KEY) mode = AppearanceMode.fromStored(prefs.getString(key, null))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return mode
}

/**
 * Interactive lamp pull chain control hanging from the top end corner to toggle light/dark mode.
 * Place it at the very top of the settings bar. It is drawn over the page without reserving layout space and is the same length on every screen.
 * Only the dangling fob carries the interactive hitbox so touches over the upper cord pass through.
 *
 * @param modifier Modifier applied to the lamp control.
 */
@Composable
internal fun AppearancePullChain(
    modifier: Modifier = Modifier,
) {
    val chainLength = PULL_CHAIN_LENGTH_DP
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dark = LocalOliveDark.current
    val currentDark by rememberUpdatedState(dark)
    val motionEnabled = remember(context) { isPullChainMotionEnabled(context) }

    val pullPx = remember { Animatable(0f) }
    val slackPx = remember { Animatable(0f) }
    val swayDeg = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }

    val darkness by animateFloatAsState(
        targetValue = if (dark) 1f else 0f,
        animationSpec = if (motionEnabled) tween(260) else snap(),
        label = "pull chain darkness",
    )

    val chainLengthPx = with(density) { chainLength.toPx() }
    val pivotYPx = with(density) { 3.5.dp.toPx() }
    val restLengthPx = (chainLengthPx - pivotYPx).coerceAtLeast(1f)
    val beadCount = ((chainLength.value - 7f) / 6.2f).toInt().coerceIn(7, 22)
    val thresholdPx = with(density) { PULL_CHAIN_THRESHOLD_DP.dp.toPx() }
    val maxPullPx = with(density) { minOf(PULL_CHAIN_MAX_DP, 42f).dp.toPx() }
    val tapOvershootPx = with(density) { 3.dp.toPx() }
    val maxDragSlopPx = with(density) { 10.dp.toPx() }

    /**
     * Performs haptic feedback and toggles the persisted appearance mode between light and dark.
     */
    fun performToggle(fromDark: Boolean = currentDark) {
        val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(haptic)
        saveAppearanceMode(context, nextAppearanceModeForToggle(fromDark))
    }

    /**
     * Triggers an accessibility/tap toggle with a simulated spring pull animation along the chain.
     */
    fun triggerTapToggle() {
        performToggle()
        scope.launch {
            if (!motionEnabled) {
                pullPx.snapTo(0f)
                slackPx.snapTo(0f)
                swayDeg.snapTo(0f)
                return@launch
            }
            slackPx.snapTo(0f)
            pullPx.animateTo(
                targetValue = thresholdPx + tapOvershootPx,
                animationSpec = tween(durationMillis = 105, easing = FastOutSlowInEasing),
            )
            launch {
                pullPx.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
            launch {
                swayDeg.snapTo(6.5f)
                swayDeg.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.35f,
                        stiffness = 170f,
                    ),
                )
            }
        }
    }

    val actionLabel = stringResource(
        if (dark) R.string.appearance_pull_chain_to_light else R.string.appearance_pull_chain_to_dark,
    )
    val stateLabel = stringResource(if (dark) R.string.appearance_dark else R.string.appearance_light)

    Box(
        modifier = modifier.size(width = 48.dp, height = chainLength + 44.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawPullChain(
                chainLengthPx = chainLengthPx,
                beadCount = beadCount,
                pullOffsetPx = pullPx.value,
                slackOffsetPx = slackPx.value,
                swayDegrees = swayDeg.value,
                darkness = darkness,
                armed = armed,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (chainLength - 4.dp).coerceAtLeast(0.dp))
                .size(48.dp)
                .testTag("appearance_pull_chain")
                .focusable()
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp &&
                        (event.key == Key.Enter || event.key == Key.Spacebar || event.key == Key.NumPadEnter)
                    ) {
                        triggerTapToggle()
                        true
                    } else {
                        false
                    }
                }
                .semantics(mergeDescendants = true) {
                    role = Role.Switch
                    toggleableState = ToggleableState(dark)
                    contentDescription = actionLabel
                    stateDescription = stateLabel
                    onClick(label = actionLabel) {
                        triggerTapToggle()
                        true
                    }
                }
                .pointerInput(restLengthPx, thresholdPx, maxPullPx, maxDragSlopPx, motionEnabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val dragSlopPx = minOf(viewConfiguration.touchSlop, maxDragSlopPx)
                        var dragging = false
                        var toggledInGesture = false
                        // The screen may not have redrawn between two fast pulls, so the gesture keeps its own count.
                        var gestureDark = currentDark
                        val latch = PullChainLatch(thresholdPx)
                        var grip = down.position
                        var releasedCleanly = false
                        var prevAngle = swayDeg.value
                        var prevTimeMs = down.uptimeMillis
                        var smoothedAngVel = 0f
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null) break
                                if (!change.pressed) {
                                    releasedCleanly = true
                                    break
                                }
                                if (change.isConsumed && !dragging) {
                                    break
                                }
                                var totalDx = change.position.x - grip.x
                                var totalDy = change.position.y - grip.y
                                if (!dragging && hypot(totalDx, totalDy) > dragSlopPx) {
                                    dragging = true
                                }
                                if (dragging) {
                                    change.consume()
                                    // A finger far below the chain takes the grip along, so the chain answers at
                                    // once when the finger turns back.
                                    val length = hypot(totalDx, restLengthPx + totalDy)
                                    val extra = (length - restLengthPx - thresholdPx * 2.5f).coerceAtLeast(0f)
                                    if (extra > 0f) {
                                        grip += Offset(
                                            x = totalDx / length * extra,
                                            y = (restLengthPx + totalDy) / length * extra,
                                        )
                                        totalDx = change.position.x - grip.x
                                        totalDy = change.position.y - grip.y
                                    }
                                    val vec = resolvePullChainVector(
                                        dx = totalDx,
                                        dy = totalDy,
                                        restLengthPx = restLengthPx,
                                        thresholdPx = thresholdPx,
                                        maxPullPx = maxPullPx,
                                    )
                                    val dtSec = ((change.uptimeMillis - prevTimeMs).coerceAtLeast(1L)) / 1000f
                                    if (change.uptimeMillis > prevTimeMs) {
                                        val instantVel = ((vec.angleDeg - prevAngle) / dtSec).coerceIn(-900f, 900f)
                                        smoothedAngVel = smoothedAngVel * 0.55f + instantVel * 0.45f
                                        prevTimeMs = change.uptimeMillis
                                    }
                                    prevAngle = vec.angleDeg
                                    scope.launch {
                                        pullPx.snapTo(vec.stretchPx)
                                        slackPx.snapTo(vec.slackCompressionPx)
                                        swayDeg.snapTo(vec.angleDeg)
                                    }
                                    if (latch.move(length - extra - restLengthPx)) {
                                        toggledInGesture = true
                                        armed = true
                                        performToggle(gestureDark)
                                        gestureDark = !gestureDark
                                    }
                                }
                            }
                        } finally {
                            armed = false
                            if (!dragging && releasedCleanly) {
                                triggerTapToggle()
                            } else {
                                val releaseVel = smoothedAngVel.coerceIn(-900f, 900f)
                                val shouldKickSway = toggledInGesture && abs(swayDeg.value) < 3f && abs(releaseVel) < 40f
                                scope.launch {
                                    if (!motionEnabled) {
                                        pullPx.snapTo(0f)
                                        slackPx.snapTo(0f)
                                        swayDeg.snapTo(0f)
                                    } else {
                                        launch {
                                            pullPx.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                        launch {
                                            slackPx.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                        launch {
                                            if (shouldKickSway) swayDeg.snapTo(6f)
                                            swayDeg.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = 0.28f,
                                                    stiffness = 130f,
                                                ),
                                                initialVelocity = releaseVel,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
        )
    }
}

/**
 * Draws the animated beaded pull chain fixture, dynamic bead curve, and lamp glow in Compose [DrawScope].
 *
 * @receiver Canvas drawing scope for the pull chain widget.
 * @param chainLengthPx Rest length of the chain fixture in pixels.
 * @param beadCount Number of spherical beads rendered along the chain.
 * @param pullOffsetPx Vertical extension distance pulled in pixels.
 * @param slackOffsetPx Post-release upward recoil slack offset in pixels.
 * @param swayDegrees Horizontal pendulum sway deflection in degrees.
 * @param darkness Normalized transition factor between light (`0f`) and dark (`1f`) mode.
 * @param armed Whether the current drag distance has crossed the toggle threshold.
 */
private fun DrawScope.drawPullChain(
    chainLengthPx: Float,
    beadCount: Int,
    pullOffsetPx: Float,
    slackOffsetPx: Float,
    swayDegrees: Float,
    darkness: Float,
    armed: Boolean,
) {
    val centerX = size.width / 2f
    val pivotY = 3.5.dp.toPx()

    // Fixed ceiling fixture glow (warm sun aura in light mode, subtle cool sage aura in dark mode).
    val glowRadius = 17.dp.toPx()
    val glowColor = lerp(Color(0x55FFD77A), Color(0x2EC9D2DA), darkness)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(glowColor, glowColor.copy(alpha = 0f)),
            center = Offset(centerX, 5.dp.toPx()),
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = Offset(centerX, 5.dp.toPx()),
    )

    // Ceiling mount collar.
    val mountColor = lerp(Color(0xFF6B7681), Color(0xFF8C959D), darkness)
    val mountHighlight = lerp(Color(0xFFC5CDD4), Color(0xFFC5CDD4), darkness)
    drawRoundRect(
        color = mountColor,
        topLeft = Offset(centerX - 8.dp.toPx(), 0f),
        size = Size(16.dp.toPx(), 4.2.dp.toPx()),
        cornerRadius = CornerRadius(2.1.dp.toPx(), 2.1.dp.toPx()),
    )
    drawRoundRect(
        color = mountHighlight.copy(alpha = 0.7f),
        topLeft = Offset(centerX - 5.dp.toPx(), 2.5.dp.toPx()),
        size = Size(10.dp.toPx(), 2.4.dp.toPx()),
        cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
    )

    val chainTopY = 6.5.dp.toPx()
    val fobTopY = chainLengthPx + pullOffsetPx + slackOffsetPx
    val chainColor = lerp(Color(0xFFB08A3C), Color(0xFF8E979F), darkness)
    val beadBase = lerp(Color(0xFFD9AE52), Color(0xFFA5AEB6), darkness)
    val beadSpec = lerp(Color(0xFFFFF3D0), Color(0xFFE6EAEE), darkness)

    withTransform({
        rotate(degrees = swayDegrees, pivot = Offset(centerX, pivotY))
    }) {
        val slackBow = slackOffsetPx < -0.5f
        val bowX = if (slackBow) -slackOffsetPx * 0.55f * (if (swayDegrees >= 0f) 1f else -1f) else 0f
        val ctrlX = centerX + bowX
        val ctrlY = (chainTopY + fobTopY) / 2f

        // Fine chain cord connecting mount to fob clasp (bows gently when pushed upward).
        if (slackBow) {
            val cordPath = Path().apply {
                moveTo(centerX, chainTopY)
                quadraticTo(ctrlX, ctrlY, centerX, fobTopY)
            }
            drawPath(
                path = cordPath,
                color = chainColor,
                style = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round),
            )
        } else {
            drawLine(
                color = chainColor,
                start = Offset(centerX, chainTopY),
                end = Offset(centerX, fobTopY),
                strokeWidth = 1.35.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Evenly spaced metallic chain beads along the cord (following Bezier bow when slack).
        val beadStartY = chainTopY + 2.5.dp.toPx()
        val beadEndY = (fobTopY - 3.5.dp.toPx()).coerceAtLeast(beadStartY + 1f)
        val beadRadius = 1.65.dp.toPx()
        for (i in 0 until beadCount) {
            val t = if (beadCount > 1) i.toFloat() / (beadCount - 1) else 0f
            val omt = 1f - t
            val cx = if (slackBow) omt * omt * centerX + 2f * omt * t * ctrlX + t * t * centerX else centerX
            val cy = if (slackBow) {
                omt * omt * beadStartY + 2f * omt * t * ((beadStartY + beadEndY) / 2f) + t * t * beadEndY
            } else {
                beadStartY + (beadEndY - beadStartY) * t
            }
            drawCircle(
                color = beadBase,
                radius = beadRadius,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = beadSpec,
                radius = beadRadius * 0.42f,
                center = Offset(cx - beadRadius * 0.28f, cy - beadRadius * 0.28f),
            )
        }

        // Clasp ring above the lantern fob.
        drawCircle(
            color = chainColor,
            radius = 2.1.dp.toPx(),
            center = Offset(centerX, fobTopY),
            style = Stroke(width = 1.2.dp.toPx()),
        )

        // Teardrop / olive-lantern pull fob.
        val fobHeight = 18.dp.toPx()
        val fobWidth = 14.dp.toPx()
        val fobCenterY = fobTopY + fobHeight * 0.56f
        val fobScale = if (armed) 1.06f else 1f

        scale(scale = fobScale, pivot = Offset(centerX, fobTopY)) {
            val fobPath = Path().apply {
                val top = fobTopY + 1.2.dp.toPx()
                val bottom = fobTopY + fobHeight
                val halfW = fobWidth / 2f
                moveTo(centerX, top)
                cubicTo(
                    centerX + halfW * 0.72f, top + fobHeight * 0.16f,
                    centerX + halfW, top + fobHeight * 0.46f,
                    centerX + halfW * 0.88f, top + fobHeight * 0.74f,
                )
                cubicTo(
                    centerX + halfW * 0.76f, bottom - 1.dp.toPx(),
                    centerX + halfW * 0.34f, bottom,
                    centerX, bottom,
                )
                cubicTo(
                    centerX - halfW * 0.34f, bottom,
                    centerX - halfW * 0.76f, bottom - 1.dp.toPx(),
                    centerX - halfW * 0.88f, top + fobHeight * 0.74f,
                )
                cubicTo(
                    centerX - halfW, top + fobHeight * 0.46f,
                    centerX - halfW * 0.72f, top + fobHeight * 0.16f,
                    centerX, top,
                )
                close()
            }

            // Soft drop shadow beneath the fob.
            val shadowOffsetPx = 1.4.dp.toPx()
            withTransform({ translate(left = 0f, top = shadowOffsetPx) }) {
                drawPath(path = fobPath, color = Color.Black.copy(alpha = 0.18f))
            }

            val fobTopColor = lerp(Color(0xFFFFDF85), Color(0xFF2B3036), darkness)
            val fobBottomColor = lerp(Color(0xFFE5A52B), Color(0xFF1A1D21), darkness)
            val rimColor = lerp(Color(0xFF9A6A10), Color(0xFFC5CDD4), darkness)

            drawPath(
                path = fobPath,
                brush = Brush.verticalGradient(
                    colors = listOf(fobTopColor, fobBottomColor),
                    startY = fobTopY,
                    endY = fobTopY + fobHeight,
                ),
            )
            drawPath(
                path = fobPath,
                color = rimColor,
                style = Stroke(width = 1.2.dp.toPx()),
            )

            // Sun core (light mode) blending to crescent moon (dark mode).
            val sunAlpha = (1f - darkness).coerceIn(0f, 1f)
            if (sunAlpha > 0.02f) {
                drawCircle(
                    color = Color(0xFFFFFADC).copy(alpha = 0.9f * sunAlpha),
                    radius = 2.6.dp.toPx(),
                    center = Offset(centerX, fobCenterY),
                )
            }
            if (darkness > 0.02f) {
                val moonCenter = Offset(centerX + 0.35.dp.toPx(), fobCenterY + 0.4.dp.toPx())
                val moonRadius = 3.1.dp.toPx()
                val moonPath = Path().apply {
                    addOval(Rect(moonCenter - Offset(moonRadius, moonRadius), Size(moonRadius * 2f, moonRadius * 2f)))
                }
                val cutout = Path().apply {
                    val offset = Offset(moonRadius * 0.45f, -moonRadius * 0.25f)
                    addOval(Rect(moonCenter + offset - Offset(moonRadius * 0.85f, moonRadius * 0.85f), Size(moonRadius * 1.7f, moonRadius * 1.7f)))
                }
                val crescent = Path().apply {
                    op(moonPath, cutout, androidx.compose.ui.graphics.PathOperation.Difference)
                }
                drawPath(
                    path = crescent,
                    color = Color(0xFFE6EAEE).copy(alpha = darkness),
                )
            }
        }
    }
}
