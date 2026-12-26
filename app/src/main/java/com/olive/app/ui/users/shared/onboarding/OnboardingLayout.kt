// Shared title and grouped field layout for sign in, PIN and profile setup.
package com.olive.app.ui.users.shared.onboarding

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
import com.olive.app.ui.shared.OliveBlock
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
 */
@Composable
internal fun OnboardingTitle(title: String, subtitle: String, eyebrow: String, focusKey: Any? = title) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusKey) {
        if (focusKey != null) {
            withFrameNanos { }
            focusRequester.requestFocusSafely()
        }
    }
    // The title sits on a soft colour block, the Expressive look of the entry pages.
    OliveBlock(OliveTint.Mint, Modifier.padding(end = com.olive.app.ui.shared.LocalTopEndReserve.current)) {
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Text(eyebrow, style = MaterialTheme.typography.titleSmall, color = OliveTint.Mint.solid)
            Text(
                title,
                modifier = Modifier.focusRequester(focusRequester).focusable().semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Muted)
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
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            content = content,
        )
    }
}
