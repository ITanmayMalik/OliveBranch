// A calm, offline breathing and mindfulness app.
package com.olive.app.ui.covers.zen

import com.olive.app.ui.covers.coverSosTaps
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.covers.CoverSettingsPage
import com.olive.app.ui.covers.rememberCoverSearchSubmit
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.delay
import java.time.LocalDate

/** Pages in the bottom bar, each with its own colour. */
private enum class ZenTab(val label: Int, val icon: ImageVector, val tag: String, val hue: ZenHue) {
    TODAY(R.string.zen_home, Icons.Outlined.Spa, "zen_tab_today", ZenHue.VIOLET),
    BREATHE(R.string.zen_breathe, Icons.Outlined.Air, "zen_tab_breathe", ZenHue.BLUE),
    TIMER(R.string.zen_timer, Icons.Outlined.Timer, "zen_tab_timer", ZenHue.CORAL),
    JOURNAL(R.string.zen_journal, Icons.Outlined.EditNote, "zen_tab_journal", ZenHue.ROSE),
    PROGRESS(R.string.zen_progress, Icons.Outlined.BarChart, "zen_tab_progress", ZenHue.PLUM),
}

/**
 * Shows the Zen cover. It works without an account and never uses the network.
 *
 * @param session Shared session view model owning application state and actions.
 * @param interactive Whether the cover is in front. Sessions pause and taps are ignored when it is not.
 */
@Composable
internal fun ZenCover(session: SessionViewModel, interactive: Boolean = true) {
    val context = LocalContext.current
    val accountId = session.coverAccountId ?: "guest"
    val store = remember(context, accountId) { ZenStore(context, accountId) }
    var saved by remember(store) { mutableIntStateOf(0) }
    val tracker = remember(store) { ZenDoneTracker { store.markDone(it) } }
    val credit = remember(store) {
        ZenCredit { seconds ->
            store.addSeconds(seconds)
            tracker.add(seconds)
            saved++
        }
    }
    var tab by rememberSaveable(accountId) { mutableStateOf(ZenTab.TODAY) }
    var settingsOpen by remember(accountId) { mutableStateOf(false) }
    var guide by remember(accountId) { mutableStateOf<ZenGuideKind?>(null) }
    var sleepOpen by remember(accountId) { mutableStateOf(false) }
    // Search text stays in memory only. It is never saved, logged or restored.
    var query by remember(accountId) { mutableStateOf("") }
    var pattern by remember(store) { mutableStateOf(store.pattern) }
    var scene by remember(store) { mutableStateOf(store.scene) }
    var favourites by remember(store) { mutableStateOf(store.favourites) }
    var rounds by rememberSaveable(accountId) { mutableIntStateOf(zenRoundChoices[1]) }
    var minutes by rememberSaveable(accountId) { mutableIntStateOf(zenMinuteChoices[1]) }
    var sessionVersion by remember { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    // A running session takes the whole screen, so the header and tabs step aside.
    var immersive by remember { mutableStateOf(false) }

    val submitSearch = rememberCoverSearchSubmit(session, interactive) { query = "" }
    LaunchedEffect(interactive) {
        // Checking once a minute also covers a new day, a clock change and a phone that slept.
        while (interactive) {
            val now = LocalDate.now()
            if (now != today) tracker.clear()
            today = now
            delay(60_000)
        }
    }
    var handledCoverReset by remember { mutableIntStateOf(session.coverReset) }
    LaunchedEffect(interactive, session.coverReset) {
        val resetChanged = session.coverReset != handledCoverReset
        handledCoverReset = session.coverReset
        if (!interactive || resetChanged) {
            settingsOpen = false
            query = ""
        }
        if (resetChanged) {
            guide = null
            sleepOpen = false
            // Rebuilds the page, which ends any session and forgets an unsaved journal draft.
            sessionVersion++
        }
    }
    // Full-screen sessions handle Back themselves.
    val back = rememberOliveBack(interactive && !settingsOpen && !immersive && tab != ZenTab.TODAY) { tab = ZenTab.TODAY }
    val toggleFavourite: (ZenPractice) -> Unit = { practice ->
        favourites = if (practice.id in favourites) favourites - practice.id else favourites + practice.id
        store.favourites = favourites
    }
    val open: (ZenPractice) -> Unit = { practice ->
        query = ""
        when (practice) {
            is ZenPractice.Breathe -> {
                pattern = practice.pattern
                store.pattern = practice.pattern
                sleepOpen = false
                tab = ZenTab.BREATHE
            }
            is ZenPractice.Timer -> {
                minutes = practice.minutes
                sleepOpen = false
                tab = ZenTab.TIMER
            }
            is ZenPractice.Guide -> guide = practice.kind
            ZenPractice.Grounding -> guide = ZenGuideKind.GROUNDING
            ZenPractice.WindDown -> sleepOpen = true
        }
    }
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(interactive, settingsOpen, tab, session.coverReset) {
        if (interactive && !settingsOpen) {
            withFrameNanos { }
            pageFocus.requestFocusSafely()
        }
    }

    // The practice on the screen receives the time saved for it.
    val current = when {
        tab == ZenTab.BREATHE -> ZenPractice.Breathe(pattern)
        tab == ZenTab.TIMER -> ZenPractice.Timer(minutes)
        tab != ZenTab.TODAY -> null
        else -> guide?.let { if (it == ZenGuideKind.GROUNDING) ZenPractice.Grounding else ZenPractice.Guide(it) }
    }
    SideEffect { if (current != null) tracker.current = current }
    val streak = remember(store, saved, today) { store.streak(today) }

    if (settingsOpen) {
        ZenTheme { CoverSettingsPage(session) { settingsOpen = false } }
        return
    }

    ZenTheme(tab.hue) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(
                Modifier.fillMaxSize().then(
                    if (immersive) Modifier
                    else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                ),
            ) {
                if (!immersive) ZenHeader(tab, pageFocus, interactive, Modifier.coverSosTaps(session)) { settingsOpen = true }
                Box(Modifier.weight(1f).fillMaxWidth().oliveBackPreview(back)) {
                    CompositionLocalProvider(LocalZenStreak provides streak) { key(sessionVersion, tab) {
                        val minutesToday = remember(store, saved, today) { zenMinutes(store.secondsOn(today)) }
                        val openGuide = guide
                        when (tab) {
                            ZenTab.TODAY -> if (openGuide != null) {
                                val practice = if (openGuide == ZenGuideKind.GROUNDING) ZenPractice.Grounding else ZenPractice.Guide(openGuide)
                                ZenGuidePage(
                                    openGuide, interactive, practice.id in favourites, credit, minutesToday,
                                    onFavourite = { toggleFavourite(practice) },
                                    onImmersive = { immersive = it },
                                    onClose = { guide = null },
                                )
                            } else if (sleepOpen) {
                                val ticked = remember(store, saved, today) { store.habitsOn(today) }
                                ZenSleepPage(
                                    ticked, interactive,
                                    onHabit = { habit, on ->
                                        store.setHabits(if (on) ticked + habit else ticked - habit, today)
                                        if (on) store.markDone(ZenPractice.WindDown.id, today)
                                        saved++
                                    },
                                    onOpen = open,
                                    onImmersive = { immersive = it },
                                    onClose = { sleepOpen = false },
                                )
                            } else {
                                val mood = remember(store, saved, today) { store.moodOn(today) }
                                val done = remember(store, saved, today) { store.doneOn(today) }
                                ZenTodayPage(
                                    today, query, mood, favourites, done, interactive,
                                    onQuery = { query = it },
                                    onSearch = { submitSearch(query) },
                                    onMood = {
                                        store.setMood(it, today)
                                        saved++
                                    },
                                    onFavourite = toggleFavourite,
                                    onOpen = open,
                                )
                            }
                            ZenTab.BREATHE -> ZenBreathePage(
                                pattern, scene, rounds, interactive, credit, minutesToday,
                                onPattern = {
                                    pattern = it
                                    store.pattern = it
                                },
                                onRounds = { rounds = it },
                                onImmersive = { immersive = it },
                            )
                            ZenTab.TIMER -> ZenTimerPage(
                                minutes, scene, interactive, credit, minutesToday,
                                onMinutes = { minutes = it },
                                onScene = {
                                    scene = it
                                    store.scene = it
                                },
                                onImmersive = { immersive = it },
                            )
                            ZenTab.JOURNAL -> {
                                val notes = remember(store, saved) { store.notes() }
                                ZenJournalPage(
                                    today, notes, interactive,
                                    onSave = {
                                        store.addNote(it)
                                        saved++
                                    },
                                    onDelete = {
                                        store.removeNote(it.id)
                                        saved++
                                    },
                                    onRestore = {
                                        store.addNote(it.text, it.id)
                                        saved++
                                    },
                                )
                            }
                            ZenTab.PROGRESS -> {
                                val days = remember(store, saved, today) { store.days(today) }
                                val moods = remember(store, saved, today) { store.moods(today) }
                                val month = remember(store, saved, today) { store.days(today, 30) }
                                ZenProgressPage(days, streak, moods, month)
                            }
                        }
                    } }
                }
                if (!immersive) ZenTabBar(tab, interactive) { tab = it }
            }
        }
    }
}

/**
 * Page title and settings button. Home carries the name of the app and its lotus.
 *
 * @param tab Open page. Its name is read out when the page changes.
 */
@Composable
private fun ZenHeader(tab: ZenTab, focus: FocusRequester, enabled: Boolean, sos: Modifier, onSettings: () -> Unit) {
    val appLabel = stringResource(R.string.zen_app_name)
    val pageLabel = stringResource(tab.label)
    Row(
        Modifier.fillMaxWidth().padding(start = OliveSpace.lg, end = OliveSpace.sm, top = OliveSpace.sm, bottom = OliveSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab == ZenTab.TODAY) ZenMark(Modifier.height(30.dp))
        Text(
            if (tab == ZenTab.TODAY) appLabel else pageLabel,
            Modifier.weight(1f).then(sos).testTag("zen_page_title").focusRequester(focus).focusable(enabled).semantics {
                heading()
                paneTitle = pageLabel
                contentDescription = "$pageLabel, $appLabel"
            },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )
        IconButton(onSettings, Modifier.size(48.dp).testTag("zen_account_settings"), enabled) {
            Icon(Icons.Outlined.Settings, stringResource(R.string.settings), Modifier.size(26.dp))
        }
    }
}

/** Bar along the bottom edge. The icon of the open page rests on a pill in its own colour. */
@Composable
private fun ZenTabBar(selected: ZenTab, enabled: Boolean, onSelect: (ZenTab) -> Unit) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .then(if (largeText) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.sm).selectableGroup().testTag("zen_navigation"),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ZenTab.entries.forEach { tab ->
            val chosen = tab == selected
            val soft by animateColorAsState(if (chosen) colors.primaryContainer else Color.Transparent, tween(220), label = "Zen tab")
            val tint = if (chosen) colors.primary else colors.onSurfaceVariant
            Column(
                (if (largeText) Modifier.widthIn(min = 80.dp) else Modifier.weight(1f)).clip(ZenPetalSmall)
                    .selectable(chosen, enabled = enabled, role = Role.Tab, onClick = { onSelect(tab) })
                    .testTag(tab.tag).heightIn(min = 64.dp).padding(horizontal = 2.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs, Alignment.CenterVertically),
            ) {
                Box(Modifier.size(56.dp, 32.dp).clip(ZenPill).background(soft), contentAlignment = Alignment.Center) {
                    Icon(tab.icon, null, Modifier.size(25.dp), tint = tint)
                }
                Text(
                    stringResource(tab.label),
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp),
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    color = tint,
                    maxLines = 1,
                )
            }
        }
    }
}
