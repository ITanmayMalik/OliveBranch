// Small motion for messaging: arrivals, swaps and pops. Everything is still when the phone has animations off.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.isMotionEnabled
import kotlinx.coroutines.delay

/** Whether animations are allowed on this phone. */
@Composable
internal fun rememberMessagingMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { isMotionEnabled(context) }
}

/** More new entries than this at once is history loading, not someone talking. */
private const val MAX_ARRIVALS = 3

/** Tells newly sent or received timeline entries apart from the history already there. */
internal class MessageArrivals {
    private val known = HashSet<String>()
    private val waiting = HashSet<String>()
    private var newest = 0L
    private var ready = false

    /** Records what the chat now holds. The first loaded set never counts as new. */
    fun update(timeline: List<ConversationTimelineItem>, loading: Boolean): Int {
        if (!ready && loading && timeline.isEmpty()) return 0
        val added = timeline.filter { known.add(it.key) && it.timestamp >= newest }
        if (ready && added.size <= MAX_ARRIVALS) added.forEach { waiting.add(it.key) }
        newest = maxOf(newest, timeline.maxOfOrNull { it.timestamp } ?: 0L)
        ready = true
        return waiting.size
    }

    /** True once for each new entry. */
    fun claim(key: String): Boolean = waiting.remove(key)
}

/** Springs a new message in from its sender's side. */
@Composable
internal fun Modifier.oliveMessageArrive(fresh: Boolean, mine: Boolean): Modifier {
    val motion = rememberMessagingMotion()
    val progress = remember { Animatable(if (fresh && motion) 0f else 1f) }
    LaunchedEffect(progress) { progress.animateTo(1f, spring(dampingRatio = .72f, stiffness = 420f)) }
    val fromRight = mine != (LocalLayoutDirection.current == LayoutDirection.Rtl)
    return graphicsLayer {
        val left = 1f - progress.value
        alpha = progress.value.coerceIn(0f, 1f)
        translationX = (if (fromRight) 1f else -1f) * 40.dp.toPx() * left
        translationY = 16.dp.toPx() * left
        scaleX = 1f - .12f * left
        scaleY = scaleX
        transformOrigin = TransformOrigin(if (fromRight) 1f else 0f, 1f)
    }
}

/** Marks that nothing has been shown yet. */
private object Unshown

/**
 * Fades and lifts the content each time [key] changes.
 *
 * @param onEntry Also plays the first time the content is shown.
 */
@Composable
internal fun Modifier.oliveSwap(key: Any?, onEntry: Boolean = false): Modifier {
    val motion = rememberMessagingMotion()
    val shown = remember { arrayOf<Any?>(Unshown) }
    val progress = remember(key) {
        val first = shown[0] === Unshown
        shown[0] = key
        Animatable(if (motion && (onEntry || !first)) 0f else 1f)
    }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(260, easing = OliveArrive)) }
    return graphicsLayer {
        alpha = progress.value
        translationY = 8.dp.toPx() * (1f - progress.value)
    }
}

/**
 * A small springy pop each time [key] changes.
 *
 * @param onEntry Also plays the first time the content is shown.
 * @param delayMillis Lets neighbours pop one after another.
 */
@Composable
internal fun Modifier.olivePop(key: Any?, onEntry: Boolean = false, delayMillis: Int = 0): Modifier {
    val motion = rememberMessagingMotion()
    val shown = remember { arrayOf<Any?>(Unshown) }
    val progress = remember(key) {
        val first = shown[0] === Unshown
        shown[0] = key
        Animatable(if (motion && (onEntry || !first)) 0f else 1f)
    }
    LaunchedEffect(progress) {
        if (progress.value == 1f) return@LaunchedEffect
        delay(delayMillis.toLong())
        progress.animateTo(1f, spring(dampingRatio = .5f, stiffness = 600f))
    }
    return graphicsLayer {
        scaleX = .6f + .4f * progress.value
        scaleY = scaleX
        alpha = progress.value.coerceIn(0f, 1f)
    }
}
