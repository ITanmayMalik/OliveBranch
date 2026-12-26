// The full-screen view shared by breathing, the timer, guided sessions and the evening page.
package com.olive.app.ui.covers.zen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/** Tells the cover to hide its header and tabs while a session owns the screen. */
@Composable
internal fun ZenImmersion(immersive: Boolean, onImmersive: (Boolean) -> Unit) {
    val report by rememberUpdatedState(onImmersive)
    DisposableEffect(immersive) {
        report(immersive)
        onDispose { report(false) }
    }
}

/**
 * Covers the whole screen with a moving scene. The close button and Back both leave the session.
 *
 * @param active Whether the cover is in front.
 * @param onClose Ends the session and returns to the page before.
 * @param leading Optional control opposite the close button.
 */
@Composable
internal fun ZenSessionScreen(
    tag: String,
    scene: ZenScene,
    active: Boolean,
    onClose: () -> Unit,
    leading: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val drift = rememberZenDrift(motion && active)
    val ripples = remember { ZenRipples() }
    rememberOliveBack(active, preview = false) { onClose() }
    if (active) ZenHideSystemBars()
    ZenNightTheme {
        Box(Modifier.fillMaxSize().testTag(tag).zenTouchRipples(ripples, drift, motion && active)) {
            ZenScenePicture(scene, drift, Modifier.fillMaxSize())
            // Dims the scene a little so white text stays readable on every one.
            Box(Modifier.fillMaxSize().background(ZenColor.night.copy(alpha = .34f)))
            ZenTouchLayer(ripples, drift, Modifier.fillMaxSize())
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Stays in place while the rest scrolls, so there is always a way out.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.size(48.dp)) { leading() }
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = .35f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClose, Modifier.testTag("zen_session_close"), active) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.zen_session_leave), Modifier.size(26.dp))
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth()) {
                    val height = maxHeight
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .heightIn(min = height).padding(horizontal = OliveSpace.xl, vertical = OliveSpace.md),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        content = content,
                    )
                }
            }
        }
    }
}

/** Hides the status and navigation bars while a session is in front. A swipe still shows them. */
@Composable
private fun ZenHideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previous != null) controller.systemBarsBehavior = previous
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Start and end buttons, with a short thank-you once a session is complete. */
@Composable
internal fun ColumnScope.ZenSessionControls(
    state: BreathingState,
    onToggle: () -> Unit,
    onEnd: () -> Unit,
    active: Boolean,
    tagPrefix: String,
    minutesToday: Int,
) {
    if (state == BreathingState.Complete) OliveChip(
        stringResource(
            R.string.zen_done_today,
            pluralStringResource(R.plurals.zen_minutes, minutesToday, minutesToday),
        ),
        Modifier.align(Alignment.CenterHorizontally).testTag("${tagPrefix}_done"),
        tint = ZenColor.violet,
    )
    BreathingToggle(state, onToggle, active, tagPrefix, R.string.zen_again)
    if (state == BreathingState.Running || state == BreathingState.Paused) OliveOutlinedButton(
        onClick = onEnd,
        enabled = active,
        modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_end"),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Black.copy(alpha = .3f), contentColor = Color.White,
        ),
        border = BorderStroke(1.dp, Color.White.copy(alpha = .7f)),
    ) { Text(stringResource(R.string.zen_end_session)) }
}

/** Keeps the screen on, saves practice time when a session rests, and pauses it with the app. */
@Composable
internal fun ZenSessionUpkeep(running: Boolean, credit: ZenCredit, onPause: () -> Unit) {
    ZenKeepAwake(running)
    LaunchedEffect(running) { if (!running) credit.flush() }
    ZenStopWithApp {
        onPause()
        credit.flush()
    }
    DisposableEffect(credit) { onDispose { credit.flush() } }
}
