// The Today and Progress pages of the Zen cover.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Shows the reflection of the day and finds practices.
 *
 * @param today Day whose reflection is shown.
 * @param query Text in the search field. The cover owns it and never saves it.
 * @param active Whether the cover is in front.
 * @param onSearch Runs when Enter or the search button is pressed.
 */
@Composable
internal fun ZenTodayPage(
    today: LocalDate,
    query: String,
    active: Boolean,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onOpen: (ZenPractice) -> Unit,
) {
    val text = rememberResourceText()
    val title: (ZenPractice) -> String = {
        when (it) {
            is ZenPractice.Breathe -> text(it.pattern.title)
            is ZenPractice.Timer -> text(R.string.zen_timer_practice, it.minutes)
            ZenPractice.Grounding -> text(R.string.zen_grounding)
        }
    }
    val detail: (ZenPractice) -> String = {
        when (it) {
            is ZenPractice.Breathe -> text(it.pattern.detail)
            is ZenPractice.Timer -> text(R.string.zen_timer_detail)
            ZenPractice.Grounding -> text(R.string.zen_grounding_detail)
        }
    }
    val results = filterZenPractices(query) { "${title(it)} ${detail(it)}" }
    ZenPage("zen_today") {
        ZenReflection(stringResource(zenReflections[zenReflectionIndex(today)]))
        OutlinedTextField(
            query,
            onQuery,
            enabled = active,
            placeholder = { Text(stringResource(R.string.zen_search)) },
            leadingIcon = {
                IconButton(
                    onClick = onSearch,
                    modifier = Modifier.size(48.dp).testTag("zen_search_submit"),
                    enabled = active,
                ) { Icon(Icons.Outlined.Search, stringResource(R.string.search), Modifier.size(26.dp)) }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            trailingIcon = if (query.isNotBlank()) {
                {
                    IconButton(onClick = { onQuery("") }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.clear_search), Modifier.size(24.dp))
                    }
                }
            } else null,
            singleLine = true,
            shape = OlivePill,
            modifier = Modifier.fillMaxWidth().testTag("zen_search").keepVisibleWhileTyping(),
            colors = oliveTextFieldColors(),
        )
        Text(
            stringResource(R.string.zen_practices),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        if (results.isEmpty()) Text(
            stringResource(R.string.zen_search_empty),
            Modifier.testTag("zen_search_empty"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        results.forEach { practice ->
            ZenPracticeRow(
                title(practice), detail(practice),
                icon = when (practice) {
                    is ZenPractice.Breathe -> Icons.Outlined.Air
                    is ZenPractice.Timer -> Icons.Outlined.Timer
                    ZenPractice.Grounding -> Icons.Outlined.Spa
                },
                tint = when (practice) {
                    is ZenPractice.Breathe -> OliveTileColor.Sky
                    is ZenPractice.Timer -> OliveTileColor.Honey
                    ZenPractice.Grounding -> OliveTileColor.Leaf
                },
                enabled = active,
                onClick = { onOpen(practice) },
                modifier = Modifier.testTag("zen_practice_${practice.id}"),
            )
        }
    }
}

/** Deep blue card with the thought for the day. */
@Composable
private fun ZenReflection(reflection: String) {
    val shape = oliveCorners(30.dp)
    Column(
        Modifier.fillMaxWidth()
            .shadow(if (LocalOliveDark.current) 0.dp else 16.dp, shape, clip = false, spotColor = OliveDepth.mulberry)
            .clip(shape)
            .background(Brush.linearGradient(listOf(OliveDepth.mulberry, OliveDepth.teal)))
            .drawBehind {
                val x = if (layoutDirection == LayoutDirection.Ltr) size.width * .94f else size.width * .06f
                repeat(4) { ring ->
                    drawCircle(
                        Color.White.copy(alpha = .10f - ring * .02f),
                        size.minDimension * (.3f + ring * .24f), Offset(x, size.height * .08f),
                    )
                }
            }
            .heightIn(min = 180.dp).padding(OliveSpace.xxl).semantics(mergeDescendants = true) {}.testTag("zen_reflection"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md, Alignment.Bottom),
    ) {
        Text(
            stringResource(R.string.zen_reflection_title),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = .88f),
        )
        Text(reflection, style = MaterialTheme.typography.headlineSmall, color = Color.White)
    }
}

/** Walks through the five senses, with a clear way back to Today. */
@Composable
internal fun ZenGroundingPage(active: Boolean, onDone: () -> Unit) {
    ZenPage("zen_grounding") {
        OliveLargeTitle(
            stringResource(R.string.zen_grounding),
            subtitle = stringResource(R.string.zen_grounding_detail),
        )
        GroundingSteps(active, tagPrefix = "zen_grounding")
        OliveOutlinedButton(
            onClick = onDone,
            enabled = active,
            modifier = Modifier.fillMaxWidth().testTag("zen_grounding_close"),
        ) { Text(stringResource(R.string.zen_grounding_close)) }
    }
}

/**
 * Shows practice time without judging missed days.
 *
 * @param days Last seven days, oldest first. The last one is today.
 * @param streak Days in a row.
 */
@Composable
internal fun ZenProgressPage(days: List<ZenDay>, streak: Int) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val minutes = days.last().minutes
    ZenPage("zen_progress") {
        ZenCard(Modifier.testTag("zen_minutes_today"), stringResource(R.string.today)) {
            Text(
                pluralStringResource(R.plurals.zen_minutes, minutes, minutes),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(if (minutes == 0) R.string.zen_progress_start else R.string.zen_progress_kind),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ZenCard(title = stringResource(R.string.zen_week)) {
            if (largeText) ZenWeekRows(days) else ZenWeekBars(days)
        }
        ZenCard(Modifier.testTag("zen_streak")) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OliveIconBadge(Icons.Outlined.Spa, OliveTileColor.Leaf, 46.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (streak > 0) pluralStringResource(R.plurals.zen_streak, streak, streak)
                        else stringResource(R.string.zen_streak_none),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.zen_streak_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Seven growing stems. A leaf sits on top of each day that was practised. */
@Composable
private fun ZenWeekBars(days: List<ZenDay>) {
    val locale = LocalConfiguration.current.locales[0]
    Row(
        Modifier.fillMaxWidth().testTag("zen_week"),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        days.forEach { day ->
            val label = zenDayLabel(day, locale)
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Column(
                    Modifier.height(150.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs, Alignment.Bottom),
                ) {
                    if (day.practised) Icon(
                        Icons.Outlined.Spa, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary,
                    )
                    Box(
                        Modifier.widthIn(max = 26.dp).fillMaxWidth().height((8 + 112 * zenShare(day, days)).dp)
                            .clip(OlivePill).background(zenBarBrush(day)),
                    )
                }
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The same week as full-width lines, so enlarged text never has to be cut. */
@Composable
private fun ZenWeekRows(days: List<ZenDay>) {
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxWidth().testTag("zen_week"), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        days.forEach { day ->
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(zenDayLabel(day, locale), style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(OliveTrack)) {
                    Box(
                        Modifier.fillMaxWidth(zenShare(day, days).coerceAtLeast(.03f)).fillMaxHeight()
                            .clip(CircleShape).background(zenBarBrush(day)),
                    )
                }
            }
        }
    }
}

/** Reads a day as its name and minutes, for TalkBack and large text. */
@Composable
private fun zenDayLabel(day: ZenDay, locale: Locale): String = stringResource(
    R.string.zen_day_minutes,
    day.date.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale),
    pluralStringResource(R.plurals.zen_minutes, day.minutes, day.minutes),
)

/** Height of a bar next to the longest day. Five minutes already fills it, so short days still show. */
private fun zenShare(day: ZenDay, days: List<ZenDay>): Float =
    day.seconds.toFloat() / maxOf(300, days.maxOf { it.seconds })

@Composable
private fun zenBarBrush(day: ZenDay): Brush = if (day.seconds == 0) {
    Brush.verticalGradient(listOf(OliveProgressTrack, OliveProgressTrack))
} else {
    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary))
}
