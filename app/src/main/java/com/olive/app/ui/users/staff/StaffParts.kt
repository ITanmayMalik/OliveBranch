// Small pieces the staff pages share: rolling numbers, arriving rows and the arrow that marks a row's action.
package com.olive.app.ui.users.staff

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** False when the phone has animations turned off. */
@Composable
internal fun staffMotion(): Boolean = rememberOliveMotion()

/** A number or short time that rolls up to its new value when it changes. */
@Composable
internal fun StaffNumber(value: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val motion = staffMotion()
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        transitionSpec = {
            if (motion) {
                (slideInVertically(tween(300, easing = OliveArrive)) { it / 2 } + fadeIn(tween(220)))
                    .togetherWith(slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(150)))
            } else OliveNoMove
        },
        label = "Staff number",
    ) { Text(it, style = style, color = color) }
}

/** Fades and lifts a row into place when it joins a list. */
@Composable
internal fun Modifier.staffArrive(): Modifier {
    val motion = staffMotion()
    if (!motion) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(300, easing = OliveArrive)) }
    return graphicsLayer {
        alpha = progress.value
        translationY = 16.dp.toPx() * (1f - progress.value)
    }
}

/** Lets a list grow and shrink smoothly as tickets come and go. */
@Composable
internal fun Modifier.staffSmoothSize(): Modifier =
    if (staffMotion()) animateContentSize(tween(300, easing = OliveArrive)) else this

/** Filled arrow that marks what tapping a row does. Decorative: the whole row is the button. */
@Composable
internal fun StaffGoDisc(tint: OliveTint) {
    Box(Modifier.size(36.dp).background(tint.solid, OliveShapes.Circle), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(22.dp), tint = tint.onSolid)
    }
}
