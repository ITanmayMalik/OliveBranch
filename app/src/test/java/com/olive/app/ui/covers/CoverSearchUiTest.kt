package com.olive.app.ui.covers

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.data.news.NewsScope
import com.olive.app.security.DeviceEnrollment
import com.olive.app.security.InputPolicy
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.covers.news.NewsFeed
import com.olive.app.ui.covers.news.NewsFeedActions
import com.olive.app.ui.covers.news.NewsFeedState
import com.olive.app.ui.covers.zen.ZenCover
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Checks that a cover search is only submitted by Enter or the search button. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CoverSearchUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun zenOpensThePinOnlyAfterEnterAndTreatsANearMissAsASearch() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.coverType = CoverType.ZEN
            session.runtime.enrollment =
                DeviceEnrollment("owner", InputPolicy.triggerHash("moon garden"), AccountRole.USER)
            compose.setContent { OliveUiTestHost(privateDesign = false) { ZenCover(session) } }

            val field = compose.onNodeWithTag("zen_search")
            field.performScrollTo().performTextReplacement("moon gardens")
            field.performImeAction()
            // The same check run here to its end shows that a miss changes nothing.
            assertFalse(runBlocking { session.account.interceptSearchAsync("moon gardens") })
            compose.waitForIdle()
            assertEquals(SessionScreen.Cover, session.screen)
            field.assertTextContains("moon gardens")
            compose.onNodeWithTag("zen_search_empty").assertExists()

            field.performTextReplacement("moon garden")
            compose.waitForIdle()
            // Long enough for a check started by typing to have finished.
            Thread.sleep(2_000)
            compose.waitForIdle()
            assertEquals(SessionScreen.Cover, session.screen)
            field.assertTextContains("moon garden")

            field.performImeAction()
            compose.waitUntil(30_000) { session.screen == SessionScreen.Pin }
            compose.waitForIdle()
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        }
    }

    @Test
    fun newsSubmitsFromEnterAndTheSearchButtonButNotWhileTyping() {
        var query by mutableStateOf("")
        var submitted = 0
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            compose.setContent {
                OliveUiTestHost(privateDesign = false) {
                    NewsFeed(
                        session = handle.session,
                        feed = NewsFeedState(
                            tab = "Today", scope = NewsScope.GLOBAL, query = query, articles = emptyList(),
                            saved = emptyList(), loading = false, newsError = false, currentPlace = "",
                        ),
                        actions = NewsFeedActions(
                            search = { query = it }, changeScope = {}, editLocation = {}, refresh = {},
                            openArticle = {}, submitSearch = { submitted++ },
                        ),
                    )
                }
            }
            compose.onNodeWithTag("news_search").performTextReplacement("local events")
            compose.waitForIdle()
            assertEquals(0, submitted)
            compose.onNodeWithTag("news_search").performImeAction()
            compose.waitForIdle()
            assertEquals(1, submitted)
            compose.onNodeWithTag("news_search_submit").assertIsDisplayed().performClick()
            compose.waitForIdle()
            assertEquals(2, submitted)
        }
    }

    @Test
    fun segmentedSwitchKeepsATagForEachOption() {
        var selected by mutableStateOf(0)
        compose.setContent {
            OliveUiTestHost(privateDesign = false) {
                CoverSegmented(listOf("One", "Two", "Three"), listOf("a", "b", "c"), selected, { selected = it })
            }
        }
        listOf("c" to 2, "b" to 1, "a" to 0).forEach { (tag, index) ->
            compose.onNodeWithTag(tag).performClick()
            compose.waitForIdle()
            assertEquals(index, selected)
        }
    }
}
