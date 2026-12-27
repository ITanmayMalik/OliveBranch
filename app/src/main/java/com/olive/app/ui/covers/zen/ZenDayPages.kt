// The home page of the Zen cover: a scene for the hour, search, a mood check-in and ways to practise.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Thunderstorm
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import java.time.LocalDate
import java.time.LocalTime

internal val ZenMood.icon: ImageVector
    get() = when (this) {
        ZenMood.STORMY -> Icons.Outlined.Thunderstorm
        ZenMood.LOW -> Icons.Outlined.Umbrella
        ZenMood.OKAY -> Icons.Outlined.Cloud
        ZenMood.GOOD -> Icons.Outlined.WbTwilight
        ZenMood.BRIGHT -> Icons.Outlined.WbSunny
    }

internal val ZenMood.hue: ZenHue
    get() = when (this) {
        ZenMood.STORMY -> ZenHue.VIOLET
        ZenMood.LOW -> ZenHue.BLUE
        ZenMood.OKAY -> ZenHue.ROSE
        ZenMood.GOOD -> ZenHue.CORAL
        ZenMood.BRIGHT -> ZenHue.GOLD
    }

/** Visible name of a practice. */
internal fun ResourceText.title(practice: ZenPractice): String = when (practice) {
    is ZenPractice.Breathe -> this(practice.pattern.title)
    is ZenPractice.Timer -> this(R.string.zen_timer_practice, practice.minutes)
    is ZenPractice.Guide -> this(practice.kind.title)
    ZenPractice.Grounding -> this(R.string.zen_grounding)
    ZenPractice.WindDown -> this(R.string.zen_wind_down)
}

/** One line about a practice. */
internal fun ResourceText.detail(practice: ZenPractice): String = when (practice) {
    is ZenPractice.Breathe -> this(practice.pattern.detail)
    is ZenPractice.Timer -> this(R.string.zen_timer_detail)
    is ZenPractice.Guide -> this(practice.kind.detail)
    ZenPractice.Grounding -> this(R.string.zen_grounding_detail)
    ZenPractice.WindDown -> this(R.string.zen_wind_down_detail)
}

/**
 * Shows the thought of the day and finds practices.
 *
 * @param today Day whose thought is shown.
 * @param query Text in the search field. The cover owns it and never saves it.
 * @param mood Mood already chosen today, or null.
 * @param favourites IDs of favourite practices.
 * @param done IDs of the practices finished today.
 * @param active Whether the cover is in front.
 * @param onSearch Runs when Enter or the search button is pressed.
 */
@Composable
internal fun ZenTodayPage(
    today: LocalDate,
    query: String,
    mood: ZenMood?,
    favourites: Set<String>,
    done: Set<String>,
    active: Boolean,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onMood: (ZenMood) -> Unit,
    onFavourite: (ZenPractice) -> Unit,
    onOpen: (ZenPractice) -> Unit,
) {
    val text = rememberResourceText()
    val searching = query.isNotBlank()
    val results = if (searching) filterZenPractices(query) { "${text.title(it)} ${text.detail(it)}" } else zenForYou(favourites)
    ZenPage("zen_today") {
        ZenReflection(stringResource(zenReflections[zenReflectionIndex(today)]), active)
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
            shape = ZenPetalSmall,
            modifier = Modifier.fillMaxWidth().testTag("zen_search").keepVisibleWhileTyping(),
            colors = zenFieldColors(),
        )
        if (!searching) {
            Box(Modifier.zenArrive(1)) { ZenMoodCheckIn(mood, active, onMood, onOpen) }
            Box(Modifier.zenArrive(2)) { ZenDayPlan(today, done, active, onOpen) }
            Box(Modifier.zenArrive(3)) { ZenDaily(zenDailySession(today), active, onOpen) }
            Box(Modifier.zenArrive(4)) { ZenLibrary(done, active, onOpen) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            ZenHeading(stringResource(if (searching) R.string.zen_practices else R.string.zen_for_you))
            if (results.isEmpty()) Text(
                stringResource(R.string.zen_search_empty),
                Modifier.testTag("zen_search_empty"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            results.forEach { practice ->
                ZenPracticeRow(
                    practice, text.title(practice), text.detail(practice), practice.id in favourites, active,
                    onFavourite = { onFavourite(practice) },
                    onClick = { onOpen(practice) },
                )
            }
        }
        if (!searching) ZenSleepBand(active) { onOpen(ZenPractice.WindDown) }
    }
}

/** A greeting and the thought for the day over a scene that changes with the hour. Touching it makes ripples. */
@Composable
private fun ZenReflection(reflection: String, active: Boolean) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val drift = rememberZenDrift(motion && active)
    val ripples = remember { ZenRipples() }
    val (greeting, scene) = remember(active) {
        when (LocalTime.now().hour) {
            in 5..11 -> R.string.zen_morning to ZenScene.SUNRISE
            in 12..17 -> R.string.zen_afternoon to ZenScene.SHORE
            else -> R.string.zen_evening to ZenScene.DUSK
        }
    }
    Box(Modifier.zenArrive().fillMaxWidth().zenLift().clip(ZenPetal).zenTouchRipples(ripples, drift, motion && active)) {
        ZenScenePicture(scene, drift, Modifier.matchParentSize())
        ZenTouchLayer(ripples, drift, Modifier.matchParentSize())
        ZenScrim(Modifier.matchParentSize())
        Column(
            Modifier.fillMaxWidth().heightIn(min = 236.dp).padding(OliveSpace.xxl)
                .semantics(mergeDescendants = true) {}.testTag("zen_reflection"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.Bottom),
        ) {
            Text(stringResource(greeting), style = MaterialTheme.typography.titleMedium, color = ZenColor.petal)
            Text(
                reflection,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
    }
}

/** Darkens the lower part of a picture so white text on it stays readable. */
@Composable
internal fun ZenScrim(modifier: Modifier) {
    Box(modifier.background(Brush.verticalGradient(
        0f to Color.Transparent, .45f to ZenColor.night.copy(alpha = .45f), 1f to ZenColor.night.copy(alpha = .82f),
    )))
}

/** Five kinds of inner weather. Choosing one saves it for today and suggests something that fits. */
@Composable
private fun ZenMoodCheckIn(mood: ZenMood?, active: Boolean, onMood: (ZenMood) -> Unit, onOpen: (ZenPractice) -> Unit) {
    val dark = LocalOliveDark.current
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_mood_question))
        Row(
            Modifier.fillMaxWidth().then(if (largeText) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                .selectableGroup().testTag("zen_mood"),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            ZenMood.entries.forEach { option ->
                val chosen = option == mood
                val hue = option.hue
                val source = remember { MutableInteractionSource() }
                Column(
                    (if (largeText) Modifier.width(112.dp) else Modifier.weight(1f)).olivePress(source, active).clip(ZenPetalSmall)
                        .selectable(chosen, source, LocalIndication.current, active, Role.RadioButton) { onMood(option) }
                        .testTag("zen_mood_${option.name.lowercase()}").padding(vertical = OliveSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    val fill by animateColorAsState(if (chosen) hue.accent(dark) else hue.soft(dark), tween(220), label = "Zen mood")
                    Box(Modifier.size(54.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
                        Icon(option.icon, null, Modifier.size(28.dp), tint = if (chosen) colors.onPrimary else hue.accent(dark))
                    }
                    Text(
                        stringResource(option.title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
        if (mood != null) {
            val practice = mood.practice
            Row(
                Modifier.zenArrive().fillMaxWidth().zenTap(active, ZenPetalSmall) { onOpen(practice) }
                    .background(colors.primaryContainer)
                    .testTag("zen_mood_suggestion").heightIn(min = 56.dp)
                    .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.zen_mood_try, rememberResourceText().title(practice)),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onPrimaryContainer,
                )
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.onPrimaryContainer)
            }
        }
    }
}

/** Three quiet steps for the day. A finished one gets a check mark, and the current part of the day stands out. */
@Composable
private fun ZenDayPlan(today: LocalDate, done: Set<String>, active: Boolean, onOpen: (ZenPractice) -> Unit) {
    val text = rememberResourceText()
    val colors = MaterialTheme.colorScheme
    val now = remember(today, active) { ZenDayPart.at(LocalTime.now().hour) }
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_plan))
        ZenCard(Modifier.testTag("zen_plan"), padding = OliveSpace.sm) {
            Column {
                ZenDayPart.entries.forEach { part ->
                    val practice = part.practice(today)
                    val finished = practice.id in done
                    Row(
                        Modifier.fillMaxWidth().zenTap(active, ZenPetalSmall) { onOpen(practice) }
                            .background(if (part == now && !finished) colors.primaryContainer else Color.Transparent)
                            .testTag("zen_plan_${part.name.lowercase()}").heightIn(min = 80.dp).padding(OliveSpace.sm),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ZenPracticeArt(practice, Modifier.size(58.dp).clip(ZenPetalSmall))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(part.title),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (part == now) colors.primary else colors.onSurfaceVariant,
                            )
                            Text(text.title(practice), style = MaterialTheme.typography.titleMedium)
                        }
                        if (finished) Icon(
                            Icons.Outlined.CheckCircle, stringResource(R.string.zen_done), Modifier.size(28.dp),
                            tint = ZenHue.SEA.accent(LocalOliveDark.current),
                        ) else Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(26.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** One large session that changes every day. */
@Composable
private fun ZenDaily(kind: ZenGuideKind, active: Boolean, onOpen: (ZenPractice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_daily))
        ZenSceneCard(
            kind.scene, stringResource(kind.title), kind.minutes?.let { stringResource(R.string.zen_minutes_short, it) },
            "zen_daily", active, { onOpen(ZenPractice.Guide(kind)) }, Modifier.fillMaxWidth(), minHeight = 200.dp,
        )
    }
}

/** Every kind of practice as picture cards that slide sideways, sorted by what the person needs. */
@Composable
private fun ZenLibrary(done: Set<String>, active: Boolean, onOpen: (ZenPractice) -> Unit) {
    var need by rememberSaveable { mutableStateOf(ZenNeed.ALL) }
    val practices = if (need == ZenNeed.ALL) zenPosters.map { ZenPractice.Guide(it) } else need.practices
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_library))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().testTag("zen_needs"),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            ZenNeed.entries.forEach { option ->
                ZenChip(
                    stringResource(option.title), option == need, "zen_need_${option.name.lowercase()}", active,
                    { need = option },
                )
            }
        }
        // A new choice starts its shelf from the beginning.
        key(need) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("zen_posters"),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                practices.forEachIndexed { index, practice ->
                    ZenLibraryCard(practice, practice.id in done, active, Modifier.zenArrive(index)) { onOpen(practice) }
                }
            }
        }
    }
}

@Composable
private fun ZenLibraryCard(practice: ZenPractice, done: Boolean, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val text = rememberResourceText()
    val minutes = when (practice) {
        is ZenPractice.Guide -> practice.kind.minutes
        is ZenPractice.Timer -> practice.minutes
        else -> null
    }
    val tag = if (practice is ZenPractice.Guide) "zen_poster_${practice.kind.name.lowercase()}" else "zen_library_${practice.id}"
    Column(
        modifier.width(156.dp).zenTap(active, ZenPetalSmall, onClick = onClick).testTag(tag).padding(bottom = OliveSpace.sm),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Box {
            ZenPracticeArt(practice, Modifier.fillMaxWidth().height(156.dp).clip(ZenPetalSmall))
            if (done) Box(
                Modifier.align(Alignment.TopEnd).padding(OliveSpace.sm).size(32.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Check, stringResource(R.string.zen_done), Modifier.size(18.dp), tint = ZenColor.violet) }
        }
        Text(text.title(practice), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleMedium)
        if (minutes != null) Text(
            stringResource(R.string.zen_minutes_short, minutes),
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Way into the evening page. */
@Composable
private fun ZenSleepBand(active: Boolean, onOpen: () -> Unit) {
    ZenSceneCard(
        ZenScene.DUSK, stringResource(R.string.zen_wind_down), stringResource(R.string.zen_wind_down_detail),
        "zen_sleep_open", active, onOpen, Modifier.fillMaxWidth(), minHeight = 148.dp,
    )
}
