// Small moving parts of the admin control centre: counting numbers, popping badges, workload bars and the red alert look.
package com.olive.app.ui.users.admin

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** Red is kept for emergencies only. */
internal val AdminEmergencyBrush: Brush
    get() = androidx.compose.ui.graphics.SolidColor(OliveDepth.emergencyStart)

/** A number that counts from its old value to the new one. */
@Composable
internal fun adminCount(count: Int): Int {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val shown by animateIntAsState(count, if (motion) tween(450) else snap(), label = "admin count")
    return shown
}

/** Gives a badge a small bounce when its number changes, but not when it first appears. */
@Composable
internal fun Modifier.adminPop(count: Int): Modifier {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val scale = remember { Animatable(1f) }
    var last by remember { mutableIntStateOf(count) }
    LaunchedEffect(count) {
        if (count == last) return@LaunchedEffect
        last = count
        if (!motion) return@LaunchedEffect
        scale.snapTo(1.25f)
        scale.animateTo(1f, spring(dampingRatio = .45f, stiffness = 500f))
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Rounded bar that grows to its share. Decorative: the numbers beside it say the same. */
@Composable
internal fun AdminBar(share: Float, color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val target = share.coerceIn(0f, 1f)
    val grown = remember { Animatable(if (motion) 0f else target) }
    LaunchedEffect(target) {
        if (motion) grown.animateTo(target, tween(450, easing = OliveArrive)) else grown.snapTo(target)
    }
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(color.copy(alpha = .22f), cornerRadius = round)
        val width = size.width * grown.value
        if (width > 0f) drawRoundRect(
            color,
            topLeft = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f, 0f),
            size = Size(width, size.height),
            cornerRadius = round,
        )
    }
}

/** White label for use on the red alert colour. */
@Composable
internal fun AdminAlertPill(text: String, icon: ImageVector) {
    Row(
        Modifier.background(Color.White, OlivePill).padding(horizontal = 10.dp, vertical = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = OliveDepth.emergencyStart)
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = OliveDepth.emergencyStart)
    }
}
