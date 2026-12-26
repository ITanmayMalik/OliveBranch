// Park Out, a sliding car puzzle that works fully offline.
package com.olive.app.ui.covers.park

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import com.olive.app.ui.covers.CoverGameHeader
import com.olive.app.ui.covers.CoverSettingsPage
import com.olive.app.ui.covers.rememberCoverSearchSubmit
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveBackPreview
import com.olive.app.ui.shared.rememberOliveBack
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.delay
import java.time.LocalDate

/**
 * Shows the Park Out cover. It works without an account and never uses the network.
 *
 * The PIN is asked for after a search for the person's own phrase, a two second hold on the name of an open level,
 * or a double tap on the olive in Settings.
 *
 * @param interactive Whether the cover is in front. Taps are ignored when it is not.
 */
@Composable
internal fun ParkCover(session: SessionViewModel, interactive: Boolean = true) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val accountId = session.coverAccountId ?: "guest"
    val store = remember(context, accountId) { ParkStore(context, accountId) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var saved by remember(store) { mutableIntStateOf(0) }
    var settingsOpen by remember(accountId) { mutableStateOf(false) }
    // Search text stays in memory only. It is never saved, logged or restored.
    var query by remember(accountId) { mutableStateOf("") }
    // The open level, by its ID, and the open pack under it. Both empty is the first page.
    var levelId by rememberSaveable(accountId) { mutableStateOf("") }
    var packName by rememberSaveable(accountId) { mutableStateOf("") }

    val daily = remember(today) { parkDaily(today) }
    // Kept as one object while it is open, so the board is never rebuilt under a finger.
    val level = remember(levelId) { parkLevelById(levelId) }
    val results = remember(store, saved, today, level) {
        (parkLevels + daily + listOfNotNull(level)).mapNotNull { item -> store.result(item.id)?.let { item.id to it } }.toMap()
    }
    val streak = remember(store, saved, today) { store.streak(today) }
    val submitSearch = rememberCoverSearchSubmit(session, interactive) { query = "" }

    LaunchedEffect(interactive) {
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
    }

    val page = when {
        levelId.isNotEmpty() -> "level_$levelId"
        packName.isNotEmpty() -> "pack_$packName"
        else -> ""
    }
    val goBack = { if (levelId.isNotEmpty()) levelId = "" else packName = "" }
    val back = rememberOliveBack(interactive && !settingsOpen && page.isNotEmpty(), onBack = goBack)
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(interactive, settingsOpen, page, session.coverReset) {
        if (interactive && !settingsOpen) {
            withFrameNanos { }
            pageFocus.requestFocusSafely()
        }
    }
    // Keeps the moves of a level that is left half finished, also while Settings is open.
    val kept = rememberSaveableStateHolder()
    if (settingsOpen) {
        ParkTheme { CoverSettingsPage(session) { settingsOpen = false } }
        return
    }

    val open: (ParkLevel) -> Unit = {
        query = ""
        levelId = it.id
    }
    ParkTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                CoverGameHeader(
                    title = when {
                        level == null && packName.isEmpty() -> stringResource(R.string.park_app_name)
                        level == null -> stringResource(ParkPack.valueOf(packName).label)
                        level.number == 0 -> stringResource(R.string.park_daily)
                        else -> stringResource(R.string.park_level, level.number)
                    },
                    tag = "park", focus = pageFocus, enabled = interactive,
                    onBack = if (page.isEmpty()) null else goBack,
                    onHold = if (level == null) null else ({ session.account.beginDiscreetEntry("Park Out level") }),
                    onSettings = { settingsOpen = true },
                )
                AnimatedContent(
                    page, Modifier.weight(1f).fillMaxWidth().oliveBackPreview(back),
                    transitionSpec = {
                        if (!motion) fadeIn(snap()) togetherWith fadeOut(snap())
                        else {
                            val forward = if (depth(targetState) >= depth(initialState)) 1 else -1
                            (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { forward * it / 8 }) togetherWith fadeOut(tween(120))
                        }
                    },
                    label = "park page",
                ) { shown ->
                    val live = interactive && shown == page
                    val shownLevel = remember(shown) { if (shown.startsWith("level_")) parkLevelById(shown.removePrefix("level_")) else null }
                    when {
                        shownLevel != null -> kept.SaveableStateProvider(shown) {
                            val next = parkLevels.getOrNull(shownLevel.number).takeIf { shownLevel.number > 0 }
                            val pack = shownLevel.pack
                            ParkGamePage(
                                shownLevel, results[shownLevel.id], live,
                                packDone = pack?.takeIf { done -> done.levels.all { it.id in results } }?.let { stringResource(it.label) },
                                onSolved = {
                                    store.save(shownLevel.id, it)
                                    saved++
                                },
                                onNext = next?.let { { levelId = it.id } },
                            )
                        }
                        shown.startsWith("pack_") -> ParkPackPage(ParkPack.valueOf(shown.removePrefix("pack_")), results, live, open)
                        else -> ParkHomePage(
                            daily, results, streak, query, live,
                            onQuery = { query = it },
                            onSearch = { if (query.isNotBlank()) submitSearch(query) },
                            onPack = {
                                query = ""
                                packName = it.name
                            },
                            onPlay = open,
                        )
                    }
                }
            }
        }
    }
}

/** How far a page is from the first one, so moving in and moving back slide opposite ways. */
private fun depth(page: String): Int = if (page.isEmpty()) 0 else if (page.startsWith("pack_")) 1 else 2

/** The level with [id]. A daily puzzle left open past midnight keeps its own day. */
private fun parkLevelById(id: String): ParkLevel? = when {
    id.isEmpty() -> null
    id.startsWith("day_") -> runCatching { parkDaily(LocalDate.parse(id.removePrefix("day_"))) }.getOrNull()
    else -> parkLevels.firstOrNull { it.id == id }
}
