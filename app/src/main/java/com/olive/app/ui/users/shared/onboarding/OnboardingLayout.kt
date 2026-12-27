// Shared title and grouped field layout for sign in, PIN and profile setup.
package com.olive.app.ui.users.shared.onboarding

import com.olive.app.ui.shared.oliveWash
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.Ink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.requestFocusSafely

/**
 * Large left aligned page title for account steps. TalkBack focus moves to it when the step changes.
 *
 * @param title Question or task of this step.
 * @param subtitle Short supporting line, hidden when blank.
 * @param eyebrow Small app or flow name above the title.
 * @param focusKey Value that retriggers accessibility focus.
 * @param icon Optional picture beside the words. Left out at large text sizes, where the words need the width.
 */
@Composable
internal fun OnboardingTitle(
    title: String,
    subtitle: String,
    eyebrow: String,
    focusKey: Any? = title,
    icon: ImageVector? = null,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusKey) {
        if (focusKey != null) {
            withFrameNanos { }
            focusRequester.requestFocusSafely()
        }
    }
    val shownIcon = icon.takeIf { LocalDensity.current.fontScale < LARGE_TEXT_SCALE }
    // The title sits on a soft green card at the top of the entry pages.
    Surface(
        Modifier.padding(end = LocalTopEndReserve.current).fillMaxWidth().oliveLayer(OliveLevel.Card, oliveBlockShape()),
        shape = oliveBlockShape(),
        color = OliveTint.Olive.soft,
        contentColor = Ink,
    ) {
        Row(
            Modifier.fillMaxWidth().oliveWash(OliveTint.Olive).padding(OliveSpace.lg),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(eyebrow, style = MaterialTheme.typography.labelMedium, color = OliveTint.Olive.solid)
                Text(
                    title,
                    modifier = Modifier.focusRequester(focusRequester).focusable().semantics { heading() }
                        .oliveFreshen(focusKey),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Muted)
            }
            if (shownIcon != null) OliveShapeIcon(shownIcon, OliveTint.Olive, size = OliveSpace.chapter + OliveSpace.sm, solid = true)
        }
    }
}

/**
 * One group of related inputs on a white card, padded for text fields.
 *
 * @param title Optional small header above the card.
 * @param footer Optional explanation below the card.
 * @param content Fields of this group.
 */
@Composable
internal fun OnboardingGroup(
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OliveSection(title = title, footer = footer) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            content = content,
        )
    }
}
