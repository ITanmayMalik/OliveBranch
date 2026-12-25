// Small glass building blocks shared by the Zen pages.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.ui.covers.CoverSegmented
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** Scrolling page that keeps lines readable on wide screens. */
@Composable
internal fun ZenPage(
    tag: String,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize().testTag(tag).oliveScrollbar(scroll).verticalScroll(scroll)
                .padding(horizontal = OliveSpace.lg).padding(top = OliveSpace.sm, bottom = OliveSpace.xxl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            content = content,
        )
    }
}

/** Raised glass card with an optional small heading. */
@Composable
internal fun ZenCard(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().oliveGlass(oliveCorners(26.dp), 8.dp).padding(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        if (title != null) Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        content()
    }
}

/**
 * Lets the person pick one option. The options wrap when text is enlarged.
 *
 * @param label Visible text of an option.
 * @param tag Test tag of an option.
 * @param segmented Shows a few short options as one sliding switch.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ZenChoices(
    title: String,
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: @Composable (T) -> String,
    tag: (T) -> String,
    segmented: Boolean = false,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (segmented) CoverSegmented(
            options = options.map { label(it) },
            tags = options.map(tag),
            selectedIndex = options.indexOf(selected),
            onSelect = { if (enabled) onSelect(options[it]) },
        ) else FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            options.forEach { option ->
                val chosen = option == selected
                val fill = Modifier.clip(OlivePill).background(if (chosen) colors.primary else ElevatedPaper)
                    .border(1.dp, if (chosen) colors.primary else colors.outline, OlivePill)
                Box(
                    fill.selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(option) })
                        .testTag(tag(option)).heightIn(min = 48.dp).widthIn(min = 56.dp)
                        .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(option),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (chosen) colors.onPrimary else colors.onSurface,
                    )
                }
            }
        }
    }
}

/** Glass row that opens one practice. */
@Composable
internal fun ZenPracticeRow(
    title: String,
    detail: String,
    icon: ImageVector,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = rememberOliveInteraction()
    Row(
        modifier.fillMaxWidth().olivePress(source, enabled).oliveGlass(oliveCorners(22.dp), 6.dp)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OliveIconBadge(icon, tint, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Keeps the screen on only while a session is running. */
@Composable
internal fun ZenKeepAwake(running: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, running) {
        val previous = view.keepScreenOn
        if (running) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
}

/**
 * Runs [onStop] as soon as the app leaves the screen. Compose stops drawing then, so waiting for a
 * recomposition would let time keep counting in the background.
 */
@Composable
internal fun ZenStopWithApp(onStop: () -> Unit) {
    val stop by rememberUpdatedState(onStop)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
