// Small building blocks shared by the Zen pages.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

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
            verticalArrangement = Arrangement.spacedBy(OliveSpace.section),
            content = content,
        )
    }
}

/** Heading of a part of a page. */
@Composable
internal fun ZenHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
}

/** Lets the person pick one short option. The options wrap when text is enlarged. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ZenChoices(
    title: String,
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: @Composable (T) -> String,
    tag: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(title)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            options.forEach { option ->
                val chosen = option == selected
                Box(
                    Modifier.clip(ZenPetalSmall)
                        .background(if (chosen) colors.primary else colors.primaryContainer)
                        .selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(option) })
                        .testTag(tag(option)).heightIn(min = 52.dp).widthIn(min = 60.dp)
                        .padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(option),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (chosen) colors.onPrimary else colors.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

/** Icon and colour that stand for a practice everywhere in the app. */
internal val ZenPractice.icon: ImageVector
    get() = when (this) {
        is ZenPractice.Breathe -> Icons.Outlined.Air
        is ZenPractice.Timer -> Icons.Outlined.Timer
        is ZenPractice.Guide -> Icons.Outlined.SelfImprovement
        ZenPractice.Grounding -> Icons.Outlined.Spa
        ZenPractice.WindDown -> Icons.Outlined.Bedtime
    }

internal val ZenPractice.hue: ZenHue
    get() = when (this) {
        is ZenPractice.Breathe -> ZenHue.BLUE
        is ZenPractice.Timer -> ZenHue.CORAL
        is ZenPractice.Guide -> ZenHue.VIOLET
        ZenPractice.Grounding -> ZenHue.ROSE
        ZenPractice.WindDown -> ZenHue.GOLD
    }

/** Open row, without a card, for one practice. The heart keeps it at the top of the home page. */
@Composable
internal fun ZenPracticeRow(
    practice: ZenPractice,
    title: String,
    detail: String,
    favourite: Boolean,
    enabled: Boolean,
    onFavourite: () -> Unit,
    onClick: () -> Unit,
) {
    val dark = LocalOliveDark.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(ZenPetalSmall)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .testTag("zen_practice_${practice.id}").heightIn(min = 64.dp).padding(vertical = OliveSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(46.dp).clip(ZenPetalSmall)
                    .background(if (dark) practice.hue.darkSoft else practice.hue.lightSoft),
                contentAlignment = Alignment.Center,
            ) { Icon(practice.icon, null, Modifier.size(24.dp), tint = practice.hue.accent(dark)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ZenHeart(favourite, title, enabled, "zen_favourite_${practice.id}", onFavourite)
    }
}

/** Heart that marks or unmarks a favourite. */
@Composable
internal fun ZenHeart(on: Boolean, name: String, enabled: Boolean, tag: String, onToggle: () -> Unit) {
    IconButton(onToggle, Modifier.size(48.dp).testTag(tag), enabled) {
        Icon(
            if (on) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            stringResource(if (on) R.string.zen_favourite_remove else R.string.zen_favourite_add, name),
            Modifier.size(24.dp),
            tint = if (on) ZenHue.ROSE.accent(LocalOliveDark.current) else MaterialTheme.colorScheme.onSurfaceVariant,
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
