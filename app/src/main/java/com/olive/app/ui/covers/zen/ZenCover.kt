// A calm, offline breathing and mindfulness app.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.olive.app.R
import com.olive.app.ui.covers.CoverSettingsPage
import com.olive.app.ui.covers.rememberCoverSearchSubmit
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.LocalDate
import kotlinx.coroutines.delay

/** Pages in the bottom bar. */
private enum class ZenTab(val label: Int, val icon: ImageVector, val tag: String) {
    TODAY(R.string.today, Icons.Outlined.Spa, "zen_tab_today"),
    BREATHE(R.string.zen_breathe, Icons.Outlined.Air, "zen_tab_breathe"),
    TIMER(R.string.zen_timer, Icons.Outlined.Timer, "zen_tab_timer"),
    PROGRESS(R.string.zen_progress, Icons.Outlined.BarChart, "zen_tab_progress"),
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
    val credit = remember(store) {
        ZenCredit { seconds ->
            store.addSeconds(seconds)
            saved++
        }
    }
    var tab by rememberSaveable(accountId) { mutableStateOf(ZenTab.TODAY) }
    var settingsOpen by remember(accountId) { mutableStateOf(false) }
    var groundingOpen by remember(accountId) { mutableStateOf(false) }
    // Search text stays in memory only. It is never saved, logged or restored.
    var query by remember(accountId) { mutableStateOf("") }
    var pattern by remember(store) { mutableStateOf(store.pattern) }
    var scene by remember(store) { mutableStateOf(store.scene) }
    var rounds by rememberSaveable(accountId) { mutableIntStateOf(zenRoundChoices[1]) }
    var minutes by rememberSaveable(accountId) { mutableIntStateOf(zenMinuteChoices[1]) }
    var sessionVersion by remember { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now()) }

    val submitSearch = rememberCoverSearchSubmit(session, interactive) { query = "" }
    LaunchedEffect(interactive) {
        // Checking once a minute also covers a new day, a clock change and a phone that slept.
        while (interactive) {
            today = LocalDate.now()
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
            groundingOpen = false
            // Rebuilds the page, which ends any breathing or timer session.
            sessionVersion++
        }
    }
    val back = rememberOliveBack(interactive && !settingsOpen && (tab != ZenTab.TODAY || groundingOpen)) {
        if (groundingOpen) {
            groundingOpen = false
        } else {
            tab = ZenTab.TODAY
        }
    }
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(interactive, settingsOpen, tab, session.coverReset) {
        if (interactive && !settingsOpen) {
            withFrameNanos { }
            pageFocus.requestFocusSafely()
        }
    }

    if (settingsOpen) {
        CoverSettingsPage(session) { settingsOpen = false }
        return
    }

    val base = MaterialTheme.colorScheme.background
    Surface(Modifier.fillMaxSize(), color = base, contentColor = Ink) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            ZenHeader(stringResource(tab.label), pageFocus, interactive) { settingsOpen = true }
            Box(Modifier.weight(1f).fillMaxWidth().oliveBackPreview(back)) {
                key(sessionVersion, tab) {
                    val minutesToday = remember(store, saved, today) { zenMinutes(store.secondsOn(today)) }
                    when (tab) {
                        ZenTab.TODAY -> if (groundingOpen) {
                            ZenGroundingPage(interactive) { groundingOpen = false }
                        } else {
                            ZenTodayPage(today, query, interactive, { query = it }, { submitSearch(query) }) { practice ->
                                query = ""
                                when (practice) {
                                    is ZenPractice.Breathe -> {
                                        pattern = practice.pattern
                                        store.pattern = practice.pattern
                                        tab = ZenTab.BREATHE
                                    }
                                    is ZenPractice.Timer -> {
                                        minutes = practice.minutes
                                        tab = ZenTab.TIMER
                                    }
                                    ZenPractice.Grounding -> groundingOpen = true
                                }
                            }
                        }
                        ZenTab.BREATHE -> ZenBreathePage(
                            pattern, rounds, interactive, credit, minutesToday,
                            onPattern = {
                                pattern = it
                                store.pattern = it
                            },
                            onRounds = { rounds = it },
                        )
                        ZenTab.TIMER -> ZenTimerPage(
                            minutes, scene, interactive, credit, minutesToday,
                            onMinutes = { minutes = it },
                            onScene = {
                                scene = it
                                store.scene = it
                            },
                        )
                        ZenTab.PROGRESS -> {
                            val days = remember(store, saved, today) { store.days(today) }
                            val streak = remember(store, saved, today) { store.streak(today) }
                            ZenProgressPage(days, streak)
                        }
                    }
                }
            }
            ZenTabBar(tab, interactive) {
                groundingOpen = false
                tab = it
            }
        }
    }
}

/**
 * App name and settings button.
 *
 * @param pageLabel Name of the open page, read out when the page changes.
 */
@Composable
private fun ZenHeader(pageLabel: String, focus: FocusRequester, enabled: Boolean, onSettings: () -> Unit) {
    val appLabel = stringResource(R.string.zen_app_name)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            appLabel,
            Modifier.testTag("zen_page_title").focusRequester(focus).focusable(enabled).semantics {
                heading()
                paneTitle = pageLabel
                contentDescription = "$pageLabel, $appLabel"
            },
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Ink,
        )
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(ElevatedPaper).border(1.dp, OliveHairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(onSettings, Modifier.testTag("zen_account_settings"), enabled) {
                Icon(Icons.Outlined.Settings, stringResource(R.string.settings), Modifier.size(26.dp))
            }
        }
    }
}

/** Floating bar with a solid selected page. It scrolls sideways when enlarged labels would not fit. */
@Composable
private fun ZenTabBar(selected: ZenTab, enabled: Boolean, onSelect: (ZenTab) -> Unit) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val colors = MaterialTheme.colorScheme
    val shape = oliveCorners(28.dp)
    Row(
        Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm).fillMaxWidth()
            .oliveGlass(shape, 14.dp)
            .then(if (largeText) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(OliveSpace.xs).selectableGroup().testTag("zen_navigation"),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        ZenTab.entries.forEach { tab ->
            val chosen = tab == selected
            val tabShape = oliveCorners(24.dp)
            val fill = if (chosen) Modifier.clip(tabShape).background(colors.primary) else Modifier
            Column(
                (if (largeText) Modifier.widthIn(min = 80.dp) else Modifier.weight(1f)).then(fill)
                    .selectable(chosen, enabled = enabled, role = Role.Tab, onClick = { onSelect(tab) })
                    .testTag(tab.tag).heightIn(min = 56.dp).padding(horizontal = OliveSpace.xs, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val tint = if (chosen) colors.onPrimary else colors.onSurfaceVariant
                Icon(tab.icon, null, Modifier.size(26.dp), tint = tint)
                Text(
                    stringResource(tab.label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    color = tint,
                    maxLines = 1,
                )
            }
        }
    }
}
