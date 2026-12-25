package com.olive.app.ui.users.user.location

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.olive.app.data.location.DestinationSuggestion
import com.olive.app.data.location.DestinationSuggestionKind
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.RouteCoordinate
import com.olive.app.data.location.drivingHeading
import com.olive.app.data.location.routeBearingAt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocationMapSearchTest {
    private fun place(title: String, latitude: Double = 53.5) =
        DestinationSuggestion(title, title, "", latitude, -113.5, DestinationSuggestionKind.Address)

    private fun MapSearch.type(text: String) {
        edit(text)
        Snapshot.sendApplyNotifications()
    }

    private suspend fun waitFor(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(10) }

    @Test
    fun aLookupInFlightFinishesAndTheNewestTextFollows() = runBlocking<Unit> {
        val search = MapSearch(mutableStateOf(""), this)
        val asked = mutableListOf<String>()
        val first = CompletableDeferred<Unit>()
        val watcher = launch {
            search.watch { text ->
                asked += text
                if (text == "ja") first.await()
                listOf(place(text))
            }
        }
        search.type("ja")
        waitFor { asked == listOf("ja") }
        search.type("jas")
        search.type("jasp")
        first.complete(Unit)
        waitFor { search.online.firstOrNull()?.title == "jasp" && !search.loading }
        assertEquals(listOf("ja", "jasp"), asked.distinct())
        watcher.cancel()
    }

    @Test
    fun clearingTheTextDropsResultsAndLateAnswers() = runBlocking<Unit> {
        val search = MapSearch(mutableStateOf(""), this)
        val late = CompletableDeferred<Unit>()
        var asked = 0
        val watcher = launch { search.watch { text -> asked++; if (text == "jasper") late.await(); listOf(place(text)) } }
        search.type("ja")
        waitFor { search.online.isNotEmpty() && !search.loading }
        val before = asked
        search.type("jasper")
        waitFor { asked > before }
        assertTrue("older results stay while newer ones load", search.online.isNotEmpty())
        search.type("")
        assertTrue(search.online.isEmpty())
        assertFalse(search.loading)
        late.complete(Unit)
        delay(200)
        assertTrue(search.online.isEmpty())
        watcher.cancel()
    }

    @Test
    fun choosingAPlaceClosesTheResultsAndEditingReopensThem() = runBlocking<Unit> {
        val search = MapSearch(mutableStateOf("ja"), this)
        assertTrue(search.searching)
        search.choose(place("Jasper Ave"))
        assertFalse(search.searching)
        assertEquals("Jasper Ave", search.query)
        search.edit("Jasper")
        assertNull(search.chosen)
        assertTrue(search.searching)
    }

    @Test
    fun resultsForTheSameSpotAreListedOnce() {
        val merged = mergeMapResults(listOf(place("Shelter")), listOf(place("Same spot"), place("Elsewhere", 53.6)))
        assertEquals(listOf("Shelter", "Elsewhere"), merged.map { it.title })
    }

    @Test
    fun sheetRestsInOrderAndFollowsTheDrag() {
        val heights = mapSheetHeights(wantedPeek = 200f, available = 1_000f, topReserve = 100f)
        assertEquals(MapSheetHeights(200f, 550f, 900f), heights)
        assertEquals(MapSheetStop.Half, mapSheetStopAfterDrag(500f, 0f, heights, 400f))
        assertEquals(MapSheetStop.Half, mapSheetStopAfterDrag(250f, 900f, heights, 400f))
        assertEquals(MapSheetStop.Full, mapSheetStopAfterDrag(600f, 900f, heights, 400f))
        assertEquals(MapSheetStop.Peek, mapSheetStopAfterDrag(500f, -900f, heights, 400f))
        // A tall peek or an open keyboard must not push the stops past each other.
        val tight = mapSheetHeights(wantedPeek = 900f, available = 120f, topReserve = 100f)
        assertTrue(tight.peek <= tight.half && tight.half <= tight.full)
    }

    @Test
    fun drivingFacesTheRoadUnlessTheCarIsMoving() {
        val route = LocationRoute(
            listOf(RouteCoordinate(53.50, -113.5), RouteCoordinate(53.51, -113.5), RouteCoordinate(53.51, -113.4)),
            1_000.0, 100.0, emptyList(),
        )
        assertEquals(0f, routeBearingAt(route, 53.505, -113.5)!!, 0.5f)
        assertEquals(90f, routeBearingAt(route, 53.51, -113.45)!!, 0.5f)
        assertEquals(200f, drivingHeading(route, 53.505, -113.5, 200f, 12f, 45f)!!, 0.01f)
        assertEquals(0f, drivingHeading(route, 53.505, -113.5, 200f, 0f, 45f)!!, 0.5f)
        assertEquals(45f, drivingHeading(null, 53.505, -113.5, null, null, 45f)!!, 0.01f)
        assertNull(drivingHeading(null, null, null, null, null, null))
    }

    @Test
    fun sharingTimeLeftNeverGoesBelowZero() {
        assertEquals(1 to 30, shareTimeLeft(5_400_000L, 0L))
        assertEquals(0 to 0, shareTimeLeft(1_000L, 5_000L))
    }
}
