// Captures every phone screen for each user type in light and dark, using synthetic offline data only.
package com.olive.app.ui

import com.olive.app.ui.users.user.account.SettingsCategory
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.account.CoverType
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.FieldChange
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryEdit
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.ProfilePhotoStore
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.FriendInvite
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipCallStatus
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipant
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipRemoteParticipant
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.VoipVideoFeed
import com.olive.app.data.messaging.VoipVideoState
import com.olive.app.data.messaging.VoipVideoView
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.security.DeviceEnrollment
import com.olive.app.ui.covers.fitness.FitnessGallerySample
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onNodeWithTag
import com.olive.app.ui.covers.games.GameId
import com.olive.app.ui.covers.games.GameResult
import com.olive.app.ui.covers.games.GamesStore
import com.olive.app.ui.covers.games.forDay
import com.olive.app.ui.covers.games.gameLines
import com.olive.app.ui.covers.games.parseWheel
import com.olive.app.ui.covers.park.PARK_EXIT
import com.olive.app.ui.covers.park.ParkResult
import com.olive.app.ui.covers.park.ParkStore
import com.olive.app.ui.covers.park.parkDailyId
import com.olive.app.ui.covers.park.parkLevels
import java.time.LocalDate
import com.olive.app.ui.shared.OliveTheme
import com.olive.app.ui.users.admin.EmergencyAlertDialog
import com.olive.app.ui.users.admin.EmergencyResponseScreen
import com.olive.app.ui.users.shared.messaging.ActiveCallDialog
import com.olive.app.ui.users.shared.messaging.CallOutcomeDialog
import com.olive.app.ui.users.shared.messaging.FriendInviteDialog
import com.olive.app.ui.users.shared.messaging.IncomingCallDialog
import com.olive.app.ui.users.shared.messaging.LocalInboxQuickExit
import com.olive.app.ui.users.shared.navigation.IdleLockWarningDialog
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.LocalSafeUpdatePreview
import com.olive.app.ui.users.shared.navigation.SafeAppUpdateUi
import com.olive.app.ui.users.shared.navigation.OliveRoot
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.onboarding.ProfileSetup
import com.olive.app.ui.users.shared.safetyplan.SharedSafetyPlanList
import com.olive.app.ui.users.shared.walkthrough.WalkthroughVisits
import com.olive.app.ui.users.shared.walkthrough.walkthroughTopicsForRole
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import com.olive.app.ui.users.user.documents.SafetyDocumentUploadFlow
import com.olive.app.ui.users.user.documents.SafetyDocumentsState
import com.olive.app.ui.users.user.location.ShareDurationDialog
import com.olive.app.ui.users.user.notes.NoteSharingDialog
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test


/** Saves one picture per screen. It never opens the camera, a call, or a real account. */
class UiScreenGalleryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Shot(
        val name: String,
        val role: AccountRole = AccountRole.USER,
        val screen: SessionScreen = SessionScreen.Safe,
        val page: SafePage = SafePage.Home,
        val cover: CoverType = CoverType.FITNESS,
        val settleMs: Long = 700L,
        val parts: Int = 4,
        val seed: (SessionViewModel) -> Unit = {},
        /** Runs before the screen is first drawn, for values the screen reads only once. */
        val prepare: (SessionViewModel) -> Unit = {},
        val cleanup: () -> Unit = {},
        val content: (@Composable (SessionViewModel) -> Unit)? = null,
        /** A pretend release, so update states can be pictured without any download. */
        val update: SafeAppUpdateUi? = null,
        val steps: Steps.() -> Unit = {},
    )

    private inner class Steps(val session: SessionViewModel) {
        fun text(id: Int) = compose.activity.getString(id)
        fun settle(ms: Long = 300) {
            compose.waitForIdle()
            android.os.SystemClock.sleep(ms)
            compose.waitForIdle()
        }
        fun tap(tag: String) = tap(hasTestTag(tag))
        fun tapText(id: Int) = tap(hasText(text(id)) and hasClickAction())
        fun tapLabel(id: Int) = tap(hasContentDescription(text(id)))
        fun tap(matcher: SemanticsMatcher) {
            compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            val node = compose.onAllNodes(matcher).onFirst()
            runCatching { node.performScrollTo() }
            node.performClick()
            settle()
        }
        fun scrollTo(list: String, id: Int) {
            compose.onNodeWithTag(list).performScrollToNode(hasText(text(id)))
            settle()
        }
        /** Drags the cars the way a finger does, along a shortest way out, for up to [count] moves. */
        fun playPark(number: Int, count: Int = Int.MAX_VALUE) {
            val board = parkLevels[number - 1].board
            val places = board.start.toMutableList()
            checkNotNull(board.solve(places)).take(count).forEach { move ->
                // The red car drives out by itself once its way is clear.
                if (board.range(places, 0).last == PARK_EXIT) return
                val steps = move.to - places[move.piece]
                compose.onNodeWithTag("park_piece_${move.piece}").performTouchInput {
                    val cell = minOf(width, height).toFloat()
                    val far = cell * steps + viewConfiguration.touchSlop * (if (steps > 0) 1 else -1)
                    val way = if (board.pieces[move.piece].horizontal) Offset(far, 0f) else Offset(0f, far)
                    swipe(center, center + way, 300)
                }
                places[move.piece] = move.to
                settle(500)
            }
        }
        /** Opens a daily game from its card. */
        fun openGame(key: String) {
            compose.onNodeWithTag("games_card_$key").performScrollTo()
            tap("games_card_$key")
            settle(1_800)
        }

        fun puzzleToday(key: String) = gameLines(InstrumentationRegistry.getInstrumentation().targetContext, key).forDay(LocalDate.now())
        /** Fills in the first [count] letters of a crossword. */
        fun fillCross(key: String, count: Int) {
            puzzleToday(key).substringBefore('|').replace("/", "").withIndex().filter { it.value != '#' }.take(count).forEach { (cell, letter) ->
                compose.onNodeWithTag("games_${key}_cell_$cell").performScrollTo().performClick()
                compose.onNodeWithTag("games_key_${letter.uppercaseChar()}").performScrollTo().performClick()
            }
        }

        /** A common word from today's wheel. */
        fun wheelWord() = checkNotNull(parseWheel(puzzleToday("wheel"))).common.first()

        /** Types the hidden word of the five letter game on the keyboard. */
        fun solveFive() {
            val word = puzzleToday("five").take(5).uppercase()
            word.forEach { tap("games_key_$it") }
            tap("games_key_enter")
            settle(3_500)
        }
        fun ui(block: () -> Unit) {
            compose.runOnUiThread(block)
            settle()
        }
    }

    private var active by mutableStateOf<Pair<Shot, SessionViewModel>?>(null)
    private val stores = mutableListOf<ViewModelStore>()

    @Test fun signInAndSetupLight() = capture("1-sign-in-and-setup", setupShots(), false)
    @Test fun signInAndSetupDark() = capture("1-sign-in-and-setup", setupShots(), true)
    @Test fun coverAppsLight() = capture("2-cover-apps", coverShots(), false)
    @Test fun coverAppsDark() = capture("2-cover-apps", coverShots(), true)
    @Test fun userLight() = capture("3-user", userShots(), false)
    @Test fun userDark() = capture("3-user", userShots(), true)
    @Test fun safeContactLight() = capture("4-safe-contact", safeContactShots(), false)
    @Test fun safeContactDark() = capture("4-safe-contact", safeContactShots(), true)
    @Test fun staffLight() = capture("5-staff", staffShots(), false)
    @Test fun staffDark() = capture("5-staff", staffShots(), true)
    @Test fun adminLight() = capture("6-admin", adminShots(), false)
    @Test fun adminDark() = capture("6-admin", adminShots(), true)

    private fun setupShots(): List<Shot> {
        fun entry(name: String, screen: SessionScreen, role: AccountRole = AccountRole.USER, steps: Steps.() -> Unit = {}) =
            Shot(name, role = role, screen = screen, steps = steps)
        return listOf(
            entry("welcome", SessionScreen.Welcome),
            entry("create-account", SessionScreen.NewCredentials),
            entry("sign-in", SessionScreen.ReturningCredentials),
            onboardingPhoto("profile-setup-user", "snapshot-photo-letters", picture = false),
            onboardingPhoto("profile-setup-user-picture", "snapshot-photo-picture", picture = true),
            entry("profile-setup-safe-contact", SessionScreen.ProfileSetup, AccountRole.SAFE_CONTACT),
            entry("profile-setup-staff", SessionScreen.OrganizationProfileSetup, AccountRole.STAFF),
            entry("private-entry-phrase", SessionScreen.TriggerSetup),
            entry("choose-lock", SessionScreen.DevicePin),
            entry("choose-lock-new-pin", SessionScreen.DevicePin) { tap("entry_knows_pin_no"); tap("entry_choose_pin") },
            entry("unlock-pin", SessionScreen.Pin),
            entry("storage-error", SessionScreen.StorageError),
        )
    }

    /** The first setup page with its optional picture group, showing initials or a drawn sample picture. */
    private fun onboardingPhoto(name: String, uid: String, picture: Boolean) = Shot(
        name, screen = SessionScreen.ProfileSetup,
        prepare = {
            it.runtime.pendingIdentity = AccountIdentity(uid, "sample_user")
            if (picture) savePhoto(uid) else removePhoto(uid)
        },
        cleanup = { removePhoto(uid) },
        steps = { if (picture) awaitTag("profile_photo_image") },
    )

    private fun coverShots(): List<Shot> {
        fun news(name: String, steps: Steps.() -> Unit = {}) =
            Shot(name, screen = SessionScreen.Cover, cover = CoverType.NEWS, settleMs = 9_000, parts = 2, steps = steps)
        val sample = FitnessGallerySample(InstrumentationRegistry.getInstrumentation().targetContext)
        fun fit(name: String, parts: Int = 4, running: Boolean = false, steps: Steps.() -> Unit = {}) = Shot(
            name, screen = SessionScreen.Cover, settleMs = 1_200, parts = parts,
            prepare = { sample.fill("snapshot-user", running) }, cleanup = { sample.restore() }, steps = steps,
        )
        val parkContext = InstrumentationRegistry.getInstrumentation().targetContext
        fun clearPark() = parkContext.deleteSharedPreferences("park_cover_" + com.olive.app.data.network.sha256Hex("snapshot-user"))
        fun park(name: String, steps: Steps.() -> Unit = {}) = Shot(
            name, screen = SessionScreen.Cover, cover = CoverType.PUZZLE, settleMs = 900,
            prepare = {
                clearPark()
                val store = ParkStore(parkContext, "snapshot-user")
                (1..6).forEach { store.save("$it", ParkResult(1 + it % 3, 5)) }
                (21..23).forEach { store.save("$it", ParkResult(2, 14)) }
                (1L..4L).forEach { store.save(parkDailyId(LocalDate.now().minusDays(it)), ParkResult(3, 12)) }
            },
            cleanup = { clearPark() }, steps = steps,
        )
        fun clearGames() = parkContext.deleteSharedPreferences("games_cover_" + com.olive.app.data.network.sha256Hex("snapshot-user"))
        fun games(name: String, played: Boolean = false, steps: Steps.() -> Unit = {}) = Shot(
            name, screen = SessionScreen.Cover, cover = CoverType.GAMES, settleMs = 900,
            prepare = {
                clearGames()
                val store = GamesStore(parkContext, "snapshot-user")
                GameId.entries.forEach(store::saveKnowsRules)
                if (played) {
                    listOf(GameId.FIVE to 3, GameId.QUICK to 2, GameId.SUDOKU to 3).forEach { (game, stars) ->
                        store.saveResult(game, LocalDate.now(), GameResult(stars, 3, 184))
                    }
                    (1L..5L).forEach { back ->
                        GameId.entries.take((3 * back % 11).toInt()).forEach { store.saveResult(it, LocalDate.now().minusDays(back), GameResult(2, 4, 200)) }
                    }
                }
            },
            cleanup = { clearGames() }, steps = steps,
        )
        fun zen(name: String, steps: Steps.() -> Unit = {}) =
            Shot(name, screen = SessionScreen.Cover, cover = CoverType.ZEN, settleMs = 900, steps = steps)
        return listOf(
            news("news-today") {
                // Headlines come from the network; without them the loading placeholders are pictured.
                runCatching {
                    compose.waitUntil(45_000) {
                        compose.onAllNodesWithTag("news_article_card", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                    }
                }
                settle(4_000)
            },
            news("news-location") { tap("change_news_location") },
            news("news-saved") { tapText(R.string.saved) },
            news("news-settings") { tapText(R.string.account) },
            fit("fitness-home"),
            fit("fitness-activity") { tapLabel(R.string.activity) },
            fit("fitness-workout-paused", running = true) { tapLabel(R.string.activity) },
            fit("fitness-history") { tap("fitness_history_open") },
            fit("fitness-vitals") { tapLabel(R.string.fitness_vitals) },
            fit("fitness-nutrition") { tapLabel(R.string.fitring_food) },
            fit("fitness-find-food") { tapLabel(R.string.fitring_food); tapText(R.string.add_food) },
            fit("fitness-add-own-food") {
                tapLabel(R.string.fitring_food); tapText(R.string.add_food); tap("nutrition_food_more"); tap("nutrition_manual_entry")
            },
            fit("fitness-goals") {
                scrollTo("fitness_home", R.string.edit_fitness_goals); tapText(R.string.edit_fitness_goals)
            },
            fit("fitness-questionnaire") {
                scrollTo("fitness_home", R.string.edit_fitness_goals); tapText(R.string.edit_fitness_goals)
                tap("open_goal_questionnaire")
            },
            fit("fitness-settings") { tap("fitness_account_settings") },
            park("park-home"),
            park("park-search") { compose.onNodeWithTag("park_search").performTextReplacement("4"); settle() },
            park("park-levels") { tap("park_pack_easy") },
            park("park-game") { tap("park_pack_medium"); tap("park_level_24"); playPark(24, 3) },
            park("park-hint") { tap("park_pack_expert"); tap("park_level_65"); tap("park_hint"); settle(2_500) },
            park("park-solved") { tap("park_pack_easy"); tap("park_level_7"); playPark(7); settle(3_200) },
            park("park-endless-card") { compose.onNodeWithTag("park_endless").performScrollTo(); settle() },
            park("park-endless") { compose.onNodeWithTag("park_endless").performScrollTo(); tap("park_endless"); settle(4_000) },
            park("park-settings") { tap("park_account_settings") },
            games("games-home", played = true),
            games("games-search") { compose.onNodeWithTag("games_search").performTextReplacement("cross"); settle() },
            games("games-five") { openGame("five"); "HOUSETRAIN".chunked(5).forEach { word -> word.forEach { tap("games_key_$it") }; tap("games_key_enter"); settle(1_600) } },
            games("games-groups") { openGame("groups"); puzzleToday("groups").substringBefore('|').substringAfter(':').split(',').forEach { tap("games_groups_tile_$it") }; tap("games_groups_submit"); settle(2_500) },
            games("games-quick") { openGame("quick"); fillCross("quick", 9); tap("games_quick_check"); settle(1_400) },
            games("games-quick-win") { openGame("quick"); fillCross("quick", 99); settle(3_800) },
            games("games-trail") { openGame("trail") },
            games("games-wheel") { openGame("wheel"); wheelWord().forEach { tap("games_wheel_letter_${it.uppercaseChar()}") }; tapText(R.string.games_submit); settle(1_500) },
            games("games-sudoku") { openGame("sudoku"); repeat(3) { tap("games_sudoku_hint") }; settle(900) },
            games("games-loop") { openGame("loop"); (0..11 step 3).forEach { tap("games_loop_letter_$it") }; settle(600) },
            games("games-tiles") { openGame("tiles"); (0..5).forEach { tap("games_tiles_tile_$it") }; settle(900) },
            games("games-dots") { openGame("dots"); repeat(2) { tap("games_dots_hint") }; settle(1_200) },
            games("games-cross") { openGame("cross"); fillCross("cross", 14); settle(700) },
            games("games-rules") { openGame("five"); tap("games_rules") },
            games("games-win") { openGame("five"); solveFive(); settle(2_600) },
            zen("zen-today"),
            zen("zen-breathe") { tap("zen_tab_breathe") },
            zen("zen-breathe-running") { 
                tap("zen_tab_breathe"); compose.mainClock.autoAdvance = false
                compose.onNodeWithTag("zen_breathing_toggle").performClick(); compose.mainClock.advanceTimeBy(2_500)
            },
            zen("zen-timer") { tap("zen_tab_timer"); tap("zen_scene_ripples") },
            zen("zen-timer-dusk") { tap("zen_tab_timer"); tap("zen_scene_dusk") },
            zen("zen-timer-leaves") { tap("zen_tab_timer"); tap("zen_scene_leaves") },
            zen("zen-progress") { tap("zen_tab_progress") },
            zen("zen-grounding") { tap("zen_practice_grounding") },
            zen("zen-settings") { tap("zen_account_settings") },
        )
    }

    private fun userShots(): List<Shot> {
        fun safe(name: String, page: SafePage, settleMs: Long = 800, parts: Int = 4,
            seed: (SessionViewModel) -> Unit = {}, steps: Steps.() -> Unit = {}) =
            Shot(name, page = page, settleMs = settleMs, parts = parts, seed = seed, steps = steps)
        fun settings(name: String, category: SettingsCategory) = safe(name, SafePage.Settings) { tap(category.tag) }
        val tour = walkthroughTourStepsForRole(AccountRole.USER)
        val topics = walkthroughTopicsForRole(AccountRole.USER).map { it.id }.toSet()
        val guideShots = tour.mapIndexed { index, step ->
            // A step without a contents row continues from the preceding topic.
            val topic = tour.subList(0, index + 1).last { it.topicId in topics }.topicId
            val start = tour.indexOfFirst { it.topicId == topic }
            val number = (index + 1).toString().padStart(2, '0')
            safe("guide-$number-${step.id}", SafePage.Walkthrough, parts = 1) {
                tap("walkthrough_toc_$topic")
                settle(if (topic == "location_map") 4_000 else 1_200)
                repeat(index - start) {
                    tap("walkthrough_tour_next")
                    settle(1_200)
                }
            }
        }
        return listOf(
            safe("home", SafePage.Home, parts = 10),
            safe("home-end", SafePage.Home, parts = 1) {
                compose.onNodeWithTag("sign_out").performScrollTo()
                settle()
            },
            safe("quick-menu-home", SafePage.Home, parts = 1) { tap("support_menu_toggle") },
            safe("emergency-not-saved", SafePage.Home, parts = 1) { tap("support_emergency"); awaitTag("emergency_result_ok"); settle(800) },
            Shot("emergency-saved", content = { session ->
                com.olive.app.ui.users.user.dashboard.EmergencyStatusSheet(
                    session,
                    com.olive.app.ui.session.EmergencyStatus(
                        com.olive.app.data.emergency.PendingEmergency(
                            "sample", "owner", System.currentTimeMillis(), confirmed = true, adminCount = 2, reportQueued = true,
                        ),
                        report = com.olive.app.ui.session.EmergencyReportState.QUEUED,
                    ),
                    sending = false, onSend = {}, dismiss = {},
                )
            }),
            safe("quick-menu-settings", SafePage.Settings, parts = 1) { tap("settings_quick_menu"); settle(800) },
            *guideShots.toTypedArray(),
            safe("safety-plan-questionnaire", SafePage.SafetyPlan, 1_500, parts = 1) {
                compose.onNodeWithTag("safety_plan_page").performScrollToNode(hasTestTag("safety_tailor_questionnaire"))
                tap("safety_tailor_questionnaire")
                awaitTag("safety_questionnaire_page")
            },
            safe("safety-plan", SafePage.SafetyPlan, 1_500, parts = 6),
            // Ticks real steps, then returns to Home, which must show the same progress.
            safe("home-plan-progress", SafePage.SafetyPlan, 1_500, parts = 1) {
                repeat(3) { tap("safety_check_primary_documents_$it") }
                tap("safety_back")
                settle(2_000)
            },
            safe("safety-plan-backup", SafePage.SafetyPlan, 1_500, parts = 1) { tap("safety_backup") },
            safe("live-location", SafePage.Location, 7_000),
            safe("live-location-place-list", SafePage.Location, 7_000, parts = 1) {
                tap("nearby_support_list")
                awaitTag("map_directory_filter_all")
                settle(1_200)
            },
            safe("live-location-full-map", SafePage.Location, 7_000, parts = 1) { tap("location_expand_map"); settle(1_500) },
            Shot("live-location-share-time", page = SafePage.Location, settleMs = 4_000, parts = 1, content = { session ->
                OliveRoot(session)
                ShareDurationDialog(onDismiss = {}, onSelected = {})
            }),
            safe("hotlines", SafePage.Hotlines, 1_200),
            safe("talk-to-staff", SafePage.StaffHelp),
            safe("notes", SafePage.Notes, seed = ::seedNotes),
            safe("notes-new-note", SafePage.Notes) { tap("new_private_entry") },
            safe("notes-new-incident", SafePage.Notes) { tap("new_private_entry"); tap("private_kind_incident") },
            safe("notes-attach", SafePage.Notes, parts = 1) {
                tap("new_private_entry")
                tap("private_kind_incident")
                tap("private_add_attachment")
                awaitTag("documents_choose_olive_storage")
                settle(1_200)
            },
            safe("notes-open-note", SafePage.Notes, seed = ::seedNotes) { tap(hasText("Emergency folder checklist")) },
            safe("notes-list-view", SafePage.Notes, seed = ::seedNotes) { tap("private_view_toggle") },
            safe("notes-checklist", SafePage.Notes, seed = ::seedNotes) { tap(hasText("Things to pack")) },
            safe("notes-trash", SafePage.Notes, seed = ::seedNotes) { tap("open_scratchpad") },
            Shot("notes-share", content = { session ->
                NoteSharingDialog(notes().first(), emptyList(), friends(), session.profile?.contacts.orEmpty(), {}, {})
            }),
            safe("files-empty", SafePage.Documents),
            safe("files", SafePage.Documents) { seedDocuments(session); settle() },
            // The offline gallery cannot open the disabled upload button.
            Shot("files-add", page = SafePage.Documents, settleMs = 1_500, parts = 1, content = { session ->
                OliveRoot(session)
                SafetyDocumentUploadFlow(session, visible = true, onDismiss = {})
            }),
            safe("camera-permission", SafePage.Camera, parts = 1),
            safe("messages", SafePage.Messages, seed = ::seedChats),
            safe("messages-requests", SafePage.Messages, seed = ::seedChats) { tap("messages_requests_tab") },
            safe("messages-support-tickets", SafePage.Messages, seed = ::seedChats) { tap("messages_tickets_tab") },
            safe("messages-add-someone", SafePage.Messages, seed = ::seedChats) { tap("messages_add_someone") },
            Shot("messages-invite-code", page = SafePage.Messages, settleMs = 1_500, parts = 1, content = { session ->
                OliveRoot(session)
                CompositionLocalProvider(LocalInboxQuickExit provides LocalQuickExit.current) {
                    FriendInviteDialog(
                        "snapshot-user",
                        { FriendInvite("SAMPLE22", "https://example.test/invite", System.currentTimeMillis() + 600_000) },
                        { _, _ -> com.olive.app.data.messaging.ChatSubscription {} }, {},
                    )
                }
            }),
            safe("chat", SafePage.Messages, seed = ::seedChats) { openChat("snapshot-user", support = false) },
            safe("chat-quick-exit", SafePage.Messages, parts = 1, seed = ::seedChats) {
                openChat("snapshot-user", support = false); awaitTag("quick_exit")
            },
            safe("chat-search", SafePage.Messages, seed = ::seedChats) {
                openChat("snapshot-user", support = false); tap("chat_search_toggle")
            },
            safe("chat-info", SafePage.Messages, seed = ::seedChats) {
                openChat("snapshot-user", support = false); tap("open_chat_info")
            },
            safe("chat-with-staff", SafePage.Messages, seed = ::seedChats) { openChat("snapshot-user", support = true) },
            *callShots().toTypedArray(),
            safe("profile", SafePage.Profile),
            Shot("profile-picture", page = SafePage.Profile, settleMs = 800,
                prepare = { savePhoto("snapshot-user") }, cleanup = { removePhoto("snapshot-user") },
                steps = { awaitTag("profile_photo_image") }),
            safe("activity", SafePage.Activity),
            safe("contacts", SafePage.Contacts),
            safe("settings", SafePage.Settings),
            safe("home-cover-picker", SafePage.Settings, parts = 1) { tap("settings_tab_profile"); compose.onNodeWithTag("cover_choice_puzzle").performScrollTo(); settle() },
            settings("settings-profile", SettingsCategory.Profile),
            settings("settings-password", SettingsCategory.Password),
            settings("settings-privacy", SettingsCategory.Privacy),
            settings("settings-permissions", SettingsCategory.Permissions),
            safe("walkthrough", SafePage.Walkthrough),
            Shot("idle-lock-warning", content = { IdleLockWarningDialog(20, true, 120, {}, {}, {}) }),
            Shot("home-update-available", parts = 1, update = SafeAppUpdateUi(false, false) {},
                steps = { awaitTag("safe_update_reminder") }),
            Shot("home-update-downloading", parts = 1, update = SafeAppUpdateUi(false, false, .45f) {},
                steps = { awaitTag("safe_update_progress") }),
            safe("sign-out-confirm", SafePage.Home, parts = 1) { tap("sign_out") },
        )
    }

    /** Every call screen from synthetic state. No call is placed and no camera is opened. */
    private fun callShots(): List<Shot> {
        fun call(name: String, content: @Composable () -> Unit) =
            Shot(name, parts = 1, content = { content() })
        val voice = syntheticCall(VoipMedia.AUDIO)
        val ringing = voice.copy(participants = listOf(
            VoipParticipant("caller-1", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("user-2", VoipParticipantStatus.PENDING),
        ))
        val declined = voice.copy(participants = listOf(
            VoipParticipant("caller-1", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("user-2", VoipParticipantStatus.DECLINED),
        ))
        val people = mapOf("user-2" to "Alex Sample", "user-3" to "Maya Sample", "user-4" to "Jordan Sample")
        val group = voice.copy(name = "Sample group", participants = (listOf("caller-1") + people.keys)
            .map { VoipParticipant(it, VoipParticipantStatus.ACCEPTED) })
        fun outcome(name: String, status: VoipCallStatus) = Shot(name, parts = 1,
            prepare = { outcomeState = VoipSessionState.Connecting(ringing) },
            content = { CallOutcomeDialog(outcomeState, listOf(ringing.copy(status = status)), "caller-1", false, {}) },
            steps = {
                // The page closes itself after a few seconds, so the clock is moved by hand.
                compose.mainClock.autoAdvance = false
                compose.mainClock.advanceTimeBy(500)
                compose.runOnUiThread { outcomeState = VoipSessionState.Idle }
                compose.waitForIdle()
                // Short steps let the page open before its words fade in.
                repeat(10) { compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
            })
        return listOf(
            call("call-incoming-voice") { IncomingCall(VoipMedia.AUDIO) },
            call("call-incoming-video") { IncomingCall(VoipMedia.VIDEO) },
            call("call-outgoing-calling") { LiveCall(VoipSessionState.Connecting(ringing)) },
            call("call-connecting") { LiveCall(VoipSessionState.Connecting(voice.copy(acceptedAt = now))) },
            call("call-voice") { LiveCall(connectedState(voice, 1)) },
            call("call-video") { VideoCall() },
            call("call-group-voice") {
                LiveCall(
                    connectedState(group, people.size, VoipVideoState(remote = people.keys.map { VoipRemoteParticipant(it) })),
                    names = people,
                )
            },
            call("call-declined") {
                LiveCall(VoipSessionState.Active(declined, microphoneMuted = false), latest = declined)
            },
            outcome("call-no-answer", VoipCallStatus.MISSED),
            outcome("call-ended", VoipCallStatus.ENDED),
        )
    }

    private fun safeContactShots(): List<Shot> {
        fun page(name: String, page: SafePage, settleMs: Long = 800, parts: Int = 4,
            seed: (SessionViewModel) -> Unit = ::seedContact, steps: Steps.() -> Unit = {}) =
            Shot(name, AccountRole.SAFE_CONTACT, page = page, settleMs = settleMs, parts = parts, seed = seed, steps = steps)
        return listOf(
            page("home", SafePage.Home),
            page("plus-menu", SafePage.SafetyPlan, parts = 1) { tap("sc_quick_menu_toggle") },
            page("people", SafePage.SafetyPlan),
            Shot("shared-safety-plans", AccountRole.SAFE_CONTACT, content = {
                SharedSafetyPlanList(
                    listOf(com.olive.app.data.safety.SharedSafetyPlan("owner-1", "Sample Person")), false, false, null, {},
                ) {}
            }),
            page("messages", SafePage.Messages),
            page("chat", SafePage.Messages) { openChat("snapshot-safe_contact", support = false) },
            page("more", SafePage.Profile),
            page("live-location", SafePage.Location, 7_000),
            page("files", SafePage.Documents) { seedDocuments(session); settle() },
            page("notes", SafePage.Notes),
            Shot("shared-note", AccountRole.SAFE_CONTACT, seed = {
                seedContact(it); it.runtime.state.viewedSharedEntry = notes().last()
            }),
            page("settings-profile", SafePage.Settings),
            page("settings-password", SafePage.Settings) { tap("settings_tab_password") },
            page("settings-permissions", SafePage.Settings) { tap("settings_tab_permissions") },
            page("walkthrough", SafePage.Walkthrough),
            page("camera-permission", SafePage.Camera, parts = 1),
        )
    }

    private fun staffShots(): List<Shot> {
        fun portal(name: String, settleMs: Long = 900, parts: Int = 4, onShift: Boolean = true, steps: Steps.() -> Unit = {}) =
            Shot(name, AccountRole.STAFF, SessionScreen.Portal, settleMs = settleMs, parts = parts, seed = {
                if (onShift) it.staffShift.startShift(System.currentTimeMillis() + 8 * 3_600_000L)
                seedTickets(it)
            }, steps = steps)
        fun menu(name: String, tag: String, steps: Steps.() -> Unit = {}) =
            portal(name) { tap("staff_tab_plans"); tap("staff_quick_menu_toggle"); tap(tag); settle(1_200); steps() }
        return listOf(
            portal("queue-off-shift", onShift = false),
            portal("queue-on-shift"),
            portal("plus-menu", parts = 1) { tap("staff_tab_plans"); tap("staff_quick_menu_toggle") },
            portal("safety-plans") { tap("staff_tab_plans") },
            portal("messages") { tap("staff_tab_messages") },
            portal("chat") { tap("staff_tab_messages"); openChat("snapshot-staff", support = true) },
            portal("chat-info") { tap("staff_tab_messages"); openChat("snapshot-staff", support = true); tap("open_chat_info") },
            portal("map") { tap("staff_tab_map"); settle(6_000) },
            portal("resources") { tap("staff_tab_resources"); settle(800) },
            menu("settings-profile", "staff_menu_settings"),
            menu("settings-password", "staff_menu_settings") { tap("settings_tab_password") },
            menu("settings-permissions", "staff_menu_settings") { tap("settings_tab_permissions") },
        )
    }

    private fun adminShots(): List<Shot> {
        fun portal(name: String, parts: Int = 4, steps: Steps.() -> Unit = {}) =
            Shot(name, AccountRole.ADMIN, SessionScreen.Portal, settleMs = 900, parts = parts, seed = ::seedAdmin, steps = steps)
        fun menu(name: String, tag: String, steps: Steps.() -> Unit = {}) =
            portal(name) { tap("admin_tab_manage"); tap("admin_quick_menu_toggle"); tap(tag); settle(1_200); steps() }
        fun response(name: String, steps: Steps.() -> Unit = {}) = Shot(name, AccountRole.ADMIN, SessionScreen.Portal,
            content = { EmergencyResponseScreen(it, syntheticAlerts, null, {}, {}) }, steps = steps)
        return listOf(
            portal("emergencies"),
            portal("plus-menu", parts = 1) { tap("admin_tab_manage"); tap("admin_quick_menu_toggle") },
            Shot("new-emergency-alert", AccountRole.ADMIN, SessionScreen.Portal, content = {
                EmergencyAlertDialog(it, syntheticAlerts.first(), {}, {}, {})
            }),
            response("emergency-response-open"),
            response("emergency-response-resolved") { tapText(R.string.emergency_response_resolved) },
            portal("messages") { tap("admin_tab_messages") },
            portal("chat") { tap("admin_tab_messages"); openChat("snapshot-admin", support = true) },
            portal("map") { tap("admin_tab_map"); settle(6_000) },
            portal("accounts") { tap("admin_tab_manage"); settle(800) },
            portal("create-account") {
                tap("admin_tab_manage"); settle(800)
                tap(hasText(text(R.string.create_account)) and hasClickAction())
            },
            portal("staff-management") { tap("admin_menu_staff"); settle(1_200) },
            portal("safety-plan-inbox") { tap("admin_menu_plans"); settle(1_200) },
            menu("settings-profile", "admin_menu_settings"),
            menu("settings-password", "admin_menu_settings") { tap("settings_tab_password") },
            menu("settings-permissions", "admin_menu_settings") { tap("settings_tab_permissions") },
        )
    }

    private val now = System.currentTimeMillis()
    private val contacts = listOf(
        SafeContact(id = "safe-1", name = "Alex Sample", details = "555-0142", safeToStay = true, relationship = "Friend"),
        SafeContact(id = "safe-2", name = "Maya Sample", details = "Sister, home after six", safeToStay = true, relationship = "Family"),
        SafeContact(id = "safe-3", name = "Jordan Sample", details = "Works nearby", relationship = "Coworker"),
    )

    private fun notes() = listOf(
        PrivateEntry(id = "note-1", timestamp = now - 3_600_000, updatedAt = now - 1_800_000, kind = PrivateEntryKind.Note,
            title = "Emergency folder checklist", body = "Sample note text for the picture.", pinned = true,
            edits = listOf(PrivateEntryEdit(changes = listOf(FieldChange("Title", "Folder", "Emergency folder checklist"))))),
        PrivateEntry(id = "incident-1", timestamp = now - 86_400_000, updatedAt = now - 86_400_000,
            kind = PrivateEntryKind.Incident, title = "Evening check-in record", body = "Sample incident text for the picture.",
            incidentDate = "2026-12-22", incidentTime = "19:30", incidentLocation = "Toronto, ON"),
        PrivateEntry(id = "note-2", timestamp = now - 7_200_000, updatedAt = now - 7_200_000, kind = PrivateEntryKind.Note,
            title = "Things to pack", body = "[x] Passport\n[ ] Spare keys\n[ ] Phone charger\n[ ] Medication"),
        PrivateEntry(id = "note-3", timestamp = now - 172_800_000, updatedAt = now - 172_800_000, kind = PrivateEntryKind.Note,
            title = "Questions for staff", body = "Sample note text."),
        PrivateEntry(id = "note-4", timestamp = now - 259_200_000, updatedAt = now - 259_200_000, kind = PrivateEntryKind.Note,
            title = "Appointment on Friday", body = "Sample note text that runs a little longer than the others in this picture."),
    )

    private fun friends() = listOf(Friend("friend-1", "contact-1", "alex_safe"), Friend("friend-2", "contact-2", "maya_friend"))

    private fun seedNotes(session: SessionViewModel) { session.runtime.state.privateEntries = notes() }

    private fun chat(uid: String, support: Boolean): ChatConversation {
        val userOwns = uid == "snapshot-user"
        val other = if (support && userOwns) "staff-1" else "contact-1"
        val name = if (!support) "alex_safe" else if (userOwns) "support_staff" else "case_user"
        return ChatConversation(
            id = if (support) "chat-support" else "chat-direct",
            friendshipId = if (support) "" else "friend-1",
            participantIds = listOf(uid, other),
            participantUsernames = mapOf(uid to "sample_user", other to name),
            lastMessage = if (support) "I am here to help" else "Checking in safely",
            updatedAt = now - 600_000, lastSenderUid = other,
            type = if (support) "SUPPORT" else "DIRECT",
            ownerUid = if (!support) "" else if (userOwns) uid else other,
            staffUid = if (!support) "" else if (userOwns) other else uid,
            ticketSequence = if (support) 14L else 0L,
        )
    }

    private fun seedChats(session: SessionViewModel) {
        val more = listOf("jordan_k", "sam_rivera", "priya_n", "taylor_b")
        fun direct(index: Int, text: String, minutes: Long, mine: Boolean = false) = chat("snapshot-user", false).copy(
            id = "chat-more-$index", friendshipId = "friend-more-$index",
            participantIds = listOf("snapshot-user", "more-$index"),
            participantUsernames = mapOf("snapshot-user" to "sample_user", "more-$index" to more[index]),
            lastMessage = text, updatedAt = now - minutes * 60_000, lastMessageId = "last-$index",
            lastSenderUid = if (mine) "snapshot-user" else "more-$index",
        )
        session.runtime.state.friends = friends() + more.mapIndexed { index, name -> Friend("friend-more-$index", "more-$index", name) }
        session.runtime.state.conversations = listOf(
            chat("snapshot-user", false), chat("snapshot-user", true), direct(0, "Call me when you can", 25),
            direct(1, "See you tomorrow", 190, mine = true), direct(2, "Thank you for today", 1_500),
        )
    }

    private fun seedContact(session: SessionViewModel) {
        session.runtime.state.friends = friends()
        session.runtime.state.conversations = listOf(chat("snapshot-safe_contact", false))
    }

    private fun seedTickets(session: SessionViewModel) {
        val uid = "snapshot-${session.accountRole.name.lowercase()}"
        session.runtime.state.conversations = listOf(chat(uid, true))
    }

    private fun seedAdmin(session: SessionViewModel) {
        seedTickets(session)
        session.runtime.state.adminAccounts = listOf(
            account("account-1", "sample_user", AccountRole.USER, "Sample Person"),
            account("account-2", "sample_contact", AccountRole.SAFE_CONTACT, "Sample Contact"),
            account("account-3", "sample_staff", AccountRole.STAFF, "Sample Staff"),
            account("account-4", "sample_admin", AccountRole.ADMIN, "Sample Admin"),
        )
    }

    private fun account(uid: String, username: String, role: AccountRole, fullName: String) = AdminAccountSummary(
        uid = uid, username = username, role = role, fullName = fullName, email = "$username@example.test",
        phone = "", profileComplete = true, protected = false,
    )

    private fun Steps.openChat(uid: String, support: Boolean) {
        val conversation = chat(uid, support)
        val other = conversation.participantIds.last()
        val name = conversation.participantUsernames.getValue(other)
        ui { session.messages.openConversation(conversation) }
        ui {
            session.runtime.state.chatMessages = listOf(
                ChatMessage("m1", other, name, "Hi, how are you doing today?", now - 1_500_000),
                ChatMessage("m2", uid, "sample_user", "Better, thank you. Can we go over the plan?", now - 1_200_000),
                ChatMessage("m3", other, name, "Of course. I have time now.", now - 900_000),
            )
        }
    }

    /** Offline accounts have no stored files, so sample rows are placed in the page state directly. */
    private fun seedDocuments(session: SessionViewModel) {
        val uid = session.coverAccountId.orEmpty()
        fun file(id: String, name: String, type: String, evidence: Boolean = false) =
            SafetyDocument(id, uid, "", name, type, listOf(uid), createdAt = now - 7_200_000, evidence = evidence)
        val setter = session.documents.javaClass.getDeclaredMethod("setState", SafetyDocumentsState::class.java)
        setter.isAccessible = true
        compose.runOnUiThread {
            setter.invoke(session.documents, SafetyDocumentsState(files = listOf(
                file("doc-1", "Lease agreement.pdf", "application/pdf"),
                file("doc-2", "Front door.jpg", "image/jpeg", evidence = true),
                file("doc-3", "Voicemail clip.mp4", "video/mp4"),
                file("doc-4", "emergency-report-1f0c.pdf", "application/pdf"),
            )))
        }
    }

    private fun Steps.awaitTag(tag: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        settle()
    }

    /** Stores a drawn sample picture for a made-up account, never a real photo. */
    private fun savePhoto(uid: String) {
        val picture = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(picture)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(android.graphics.Color.rgb(46, 92, 70))
        paint.color = android.graphics.Color.rgb(198, 224, 150)
        canvas.drawCircle(192f, 148f, 76f, paint)
        canvas.drawCircle(192f, 390f, 150f, paint)
        val bytes = java.io.ByteArrayOutputStream().use {
            picture.compress(Bitmap.CompressFormat.JPEG, 90, it)
            it.toByteArray()
        }
        ProfilePhotoStore(compose.activity).save(uid, bytes)
    }

    private fun removePhoto(uid: String) = ProfilePhotoStore(compose.activity).remove(uid)

    private class Feed(private val color: Int) : VoipVideoFeed {
        override fun open(context: Context): VoipVideoView = object : VoipVideoView {
            override val view: View = View(context).apply { setBackgroundColor(color) }
            override fun setMirrored(mirrored: Boolean) = Unit
            override fun close() = Unit
        }
    }
    private val selfFeed = Feed(android.graphics.Color.rgb(96, 116, 104))
    private val remoteFeed = Feed(android.graphics.Color.rgb(58, 72, 84))

    private var outcomeState by mutableStateOf<VoipSessionState>(VoipSessionState.Idle)

    private fun connectedState(call: VoipCall, others: Int, video: VoipVideoState = VoipVideoState()) =
        VoipSessionState.Active(
            call, microphoneMuted = false, speakerEnabled = false, remoteParticipantCount = others,
            connectedAtElapsedRealtime = android.os.SystemClock.elapsedRealtime() - 83_000, video = video,
        )

    @Composable private fun LiveCall(
        state: VoipSessionState,
        latest: VoipCall? = null,
        names: Map<String, String> = emptyMap(),
    ) = ActiveCallDialog(
        state = state, currentUid = "caller-1", onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {},
        onQuickExit = {}, onCamera = {}, participantName = { names[it] }, latestCall = latest,
    )
    @Composable private fun VideoCall() = LiveCall(
        connectedState(
            syntheticCall(VoipMedia.VIDEO), 1,
            VoipVideoState(cameraEnabled = true, canFlip = true, local = selfFeed,
                remote = listOf(VoipRemoteParticipant("user-2", remoteFeed))),
        ).copy(speakerEnabled = true),
    )
    @Composable private fun IncomingCall(media: VoipMedia) = IncomingCallDialog(
        invitation = VoipInvitation(callId = "call-2", callerId = "caller-1", name = "Safe Contact",
            status = VoipParticipantStatus.PENDING, media = media),
        onAccept = {}, onDecline = {}, onQuickExit = {}, onAcceptAudioOnly = {},
    )

    /** Captures each screen and its scrolled parts. A failing screen is reported after the rest have run. */
    private fun capture(folder: String, shots: List<Shot>, dark: Boolean) {
        val only = InstrumentationRegistry.getArguments().getString("only")?.toRegex()
        val base = compose.activity
        // The real app resizes for the keyboard; the plain test activity would pan the page instead.
        @Suppress("DEPRECATION")
        compose.runOnUiThread { base.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
        val appearance = base.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE)
        val previous = appearance.getString("appearance", null)
        val previousConfiguration = Configuration(base.resources.configuration)
        val config = Configuration(previousConfiguration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            fontScale = 1f
        }
        val output = File(base.getExternalFilesDir(null), "gallery/$folder/${if (dark) "dark" else "light"}").apply { mkdirs() }
        val seen = AccountRole.entries.map { WalkthroughVisits(base, "snapshot-${it.name.lowercase()}") }
        seen.forEach { it.markInitialTourSeen() }
        val failures = mutableListOf<String>()
        compose.setContent {
            val (shot, session) = active ?: return@setContent
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalConfiguration provides config,
                LocalContext provides ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) },
                LocalDensity provides Density(density.density, 1f),
            ) {
                key(shot.name) {
                    OliveTheme {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            val content = shot.content
                            if (content == null) CompositionLocalProvider(LocalSafeUpdatePreview provides shot.update) {
                                OliveRoot(session)
                            }
                            else CompositionLocalProvider(LocalQuickExit provides {}) { content(session) }
                        }
                    }
                }
            }
        }
        try {
            shots.forEachIndexed { index, shot ->
                if (only != null && !only.containsMatchIn(shot.name)) return@forEachIndexed
                val name = "%02d-%s".format(index + 1, shot.name)
                try {
                    @Suppress("DEPRECATION") // Dialog windows read the activity resources for dark mode.
                    compose.runOnUiThread { base.resources.updateConfiguration(config, base.resources.displayMetrics) }
                    captureShot(shot, dark, name, output)
                } catch (failure: Throwable) {
                    Log.e("UiScreenGallery", "$folder/$name", failure)
                    failures += "$name (${failure.message?.lineSequence()?.firstOrNull()?.take(160)})"
                } finally {
                    compose.mainClock.autoAdvance = true
                    runCatching { compose.runOnUiThread { active = null }; compose.waitForIdle() }
                    runCatching { compose.runOnUiThread { stores.forEach { it.clear() }; stores.clear() } }
                    runCatching { shot.cleanup() }
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            compose.runOnUiThread {
                base.resources.updateConfiguration(previousConfiguration, base.resources.displayMetrics)
                appearance.edit().apply {
                    if (previous == null) remove("appearance") else putString("appearance", previous)
                }.commit()
            }
        }
        assertTrue("Screens not captured: ${failures.joinToString("; ")}", failures.isEmpty())
    }

    private fun captureShot(shot: Shot, dark: Boolean, name: String, output: File) {
        val session = offlineSession(dark)
        shot.prepare(session)
        compose.runOnUiThread {
            val uid = "snapshot-${shot.role.name.lowercase()}"
            session.runtime.enrollment = DeviceEnrollment(uid, "", shot.role)
            session.runtime.pinAuthorizedUid = uid
            session.runtime.pinAuthorizedEpoch = session.runtime.epoch
            with(session.runtime.state) {
                accountRole = shot.role
                coverUsername = "sample_user"
                coverType = shot.cover
                deliveryAddress = DeliveryAddress(city = "Toronto", province = "ON")
                profile = UserProfile(username = "sample_user", fullName = "Sample Person", role = shot.role,
                    dob = "1998-04-12", address = DeliveryAddress(city = "Toronto", province = "ON"), contacts = contacts)
                screen = shot.screen
                page = shot.page
            }
            active = shot to session
        }
        val steps = Steps(session)
        steps.settle(shot.settleMs)
        compose.runOnUiThread { shot.seed(session) }
        steps.settle()
        shot.steps(steps)
        steps.settle(350)
        var previous = screenshot()
        save(previous, File(output, "$name.png"))
        for (part in 2..shot.parts) {
            if (!scrollDown()) break
            steps.settle(150)
            val next = screenshot()
            if (next.sameAs(previous)) break
            save(next, File(output, "$name-part$part.png"))
            previous = next
        }
    }

    private fun save(bitmap: Bitmap, file: File) =
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** Scrolls the largest vertical area of the front window by most of its height. */
    private fun scrollDown(): Boolean {
        val vertical = SemanticsMatcher("scrolls down") { node: SemanticsNode ->
            node.config.getOrElseNullable(SemanticsProperties.VerticalScrollAxisRange) { null }
                ?.let { it.value() < it.maxValue() } == true && SemanticsActions.ScrollBy in node.config
        }
        val nodes = compose.onAllNodes(vertical)
        val found = nodes.fetchSemanticsNodes()
        if (found.isEmpty()) return false
        val front = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().root
        // The page behind an open dialog stays still.
        if (found.none { it.root === front }) return false
        val index = found.indices.filter { found[it].root === front }.maxBy { found[it].size.height * found[it].size.width }
        if (found[index].size.height < 500) return false
        nodes[index].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, found[index].size.height * .8f) }
        return true
    }

    /** Draws the page and then each open dialog where it appears on screen. */
    private fun screenshot(): Bitmap {
        val roots = compose.onAllNodes(isRoot())
        val nodes = roots.fetchSemanticsNodes()
        val windows = nodes.map(::dialogWindow)
        val pageIndex = windows.indexOfFirst { it == null }.coerceAtLeast(0)
        val page = roots[pageIndex].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(page)
        for (index in nodes.indices.filter { it != pageIndex }) {
            val window = windows[index]
            if (window == null) {
                // A pop-up has no window to copy, so its part is cut out of the whole screen.
                val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                    ?.copy(Bitmap.Config.ARGB_8888, false) ?: continue
                val left = nodes[index].positionOnScreen.x.toInt().coerceIn(0, screen.width - 1)
                val top = nodes[index].positionOnScreen.y.toInt().coerceIn(0, screen.height - 1)
                val width = nodes[index].size.width.coerceIn(1, screen.width - left)
                val height = nodes[index].size.height.coerceIn(1, screen.height - top)
                canvas.drawBitmap(Bitmap.createBitmap(screen, left, top, width, height), left.toFloat(), top.toFloat(), null)
                continue
            }
            val attributes = window.attributes
            if (attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
                canvas.drawColor(android.graphics.Color.argb((attributes.dimAmount * 255).toInt(), 0, 0, 0))
            val place = IntArray(2)
            compose.runOnUiThread { window.decorView.getLocationOnScreen(place) }
            canvas.drawBitmap(copyWindow(window), place[0].toFloat(), place[1].toFloat(), null)
        }
        return page
    }

    /** captureToImage reads the activity window even for a dialog, so a dialog's own window is copied instead. */
    private fun dialogWindow(node: SemanticsNode): Window? {
        var view: Any? = (node.root as? ViewRootForTest)?.view
        while (view is View) {
            if (view is DialogWindowProvider) return view.window
            view = view.parent
        }
        return null
    }

    private fun copyWindow(window: Window): Bitmap {
        val decor = window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val done = java.util.concurrent.CountDownLatch(1)
        var result = -1
        android.view.PixelCopy.request(window, bitmap, { result = it; done.countDown() },
            android.os.Handler(android.os.Looper.getMainLooper()))
        check(done.await(5, java.util.concurrent.TimeUnit.SECONDS) && result == android.view.PixelCopy.SUCCESS) {
            "Dialog window was not copied: $result"
        }
        return bitmap
    }

    private fun offlineSession(dark: Boolean): SessionViewModel {
        lateinit var session: SessionViewModel
        val base = compose.activity
        compose.runOnUiThread {
            base.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE)
                .edit().putString("appearance", if (dark) "DARK" else "LIGHT").commit()
            val store = ViewModelStore().also { stores += it }
            session = ViewModelProvider(store, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SessionViewModel(base.application, localMode = true) as T
            })[SessionViewModel::class.java]
        }
        compose.waitUntil(15_000) {
            var ready = false
            compose.runOnUiThread { ready = !session.busy }
            ready
        }
        return session
    }
}
