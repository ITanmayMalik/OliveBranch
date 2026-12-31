package com.olive.app.ui.shared

import android.app.Application
import android.content.res.Configuration
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.olive.app.data.location.LIVE_POSITION_MILLIS
import com.olive.app.data.location.MapLocationPoint
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocationFreshnessUiTest {
    @get:Rule
    val compose = createComposeRule()
    private val start = 1_800_000_000_000L

    @Test
    fun aMapLeftOpenStopsSayingLiveWithoutNewData() {
        var clock = start
        val points = listOf(MapLocationPoint("person", "Person", 53.5, -113.5, start, live = true))
        compose.setContent {
            val now = rememberFreshnessClock(points) { clock }
            Text(if (rememberFreshPoints(points, now).single().live) "live" else "old", Modifier.testTag("state"))
        }
        compose.onNodeWithTag("state").assertTextEquals("live")
        clock = start + LIVE_POSITION_MILLIS + 1
        compose.mainClock.advanceTimeBy(FRESHNESS_CHECK_MILLIS + 100)
        compose.onNodeWithTag("state").assertTextEquals("old")
    }

    @Test
    fun anOldPositionShowsItsAgeAndTimeInEveryLanguage() {
        val app = RuntimeEnvironment.getApplication()
        val english = localized(app, "en")
        fun age(millis: Long) = lastKnownText(english, start, start + millis).split(" · ")
        assertEquals("less than a minute ago", age(59_000)[1])
        assertEquals("1 minute ago", age(60_000)[1])
        assertEquals("59 minutes ago", age(59 * 60_000L)[1])
        assertEquals("1 hour ago", age(60 * 60_000L)[1])
        assertEquals("2 days ago", age(48 * 3_600_000L)[1])
        assertEquals(localizedDateTime(english, start), age(60_000)[2])
        // A time in the future has no age.
        assertEquals(2, age(-180_000).size)
        assertEquals(1, lastKnownText(english, 0, start).split(" · ").size)
        val seen = mutableSetOf<String>()
        for (tag in listOf("en", "fr", "es", "ar", "zh-CN")) for (minutes in listOf(1, 2, 3, 11, 100, 2_000, 5_000)) {
            val text = lastKnownText(localized(app, tag), start, start + minutes * 60_000L)
            assertFalse("$tag: $text", text.contains('%'))
            assertEquals("$tag: $text", 3, text.split(" · ").size)
            if (minutes == 3) seen += text.split(" · ")[1]
        }
        assertEquals(5, seen.size)
        assertTrue(FRESHNESS_CHECK_MILLIS < LIVE_POSITION_MILLIS)
    }

    private fun localized(app: Application, tag: String) = app.createConfigurationContext(
        Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) },
    )
}
