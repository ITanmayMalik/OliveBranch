package com.olive.app.data.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLocationFreshnessTest {
    private val now = 1_800_000_000_000L
    private fun point(age: Long, live: Boolean = true) =
        MapLocationPoint("person", "Person", 53.5, -113.5, now - age, live, lastKnown = !live)

    @Test
    fun aPositionIsLiveForTwoMinutesInBothDirections() {
        assertEquals(2 * 60_000L, LIVE_POSITION_MILLIS)
        for (age in listOf(0L, LIVE_POSITION_MILLIS, -LIVE_POSITION_MILLIS)) assertTrue("$age", isPositionLive(true, now - age, now))
        for (age in listOf(LIVE_POSITION_MILLIS + 1, -LIVE_POSITION_MILLIS - 1)) assertFalse("$age", isPositionLive(true, now - age, now))
        assertFalse(isPositionLive(false, now, now))
        assertFalse(isPositionLive(true, 0, now))
    }

    @Test
    fun timeAloneTurnsALivePointIntoALastKnownOneAndNeverBack() {
        val points = listOf(point(0))
        assertSame(points, points.withFreshness(now + LIVE_POSITION_MILLIS))
        val old = points.withFreshness(now + LIVE_POSITION_MILLIS + 1)
        assertTrue(old.single().lastKnown)
        assertFalse(old.single().live)
        assertSame(old, old.withFreshness(now))
        val stopped = point(0, live = false)
        assertSame(stopped, stopped.withFreshness(now))
        assertTrue(points.single().asLastKnown().lastKnown)
    }
}
