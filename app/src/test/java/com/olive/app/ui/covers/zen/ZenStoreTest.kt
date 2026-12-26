package com.olive.app.ui.covers.zen

import android.content.Context
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class ZenStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val date = LocalDate.of(2026, 12, 31)
    private fun account() = "fixture-${UUID.randomUUID()}"

    @Test
    fun accountsNeverSeeEachOthersPractice() {
        val owner = account()
        val first = ZenStore(context, owner)
        first.addSeconds(90, date)
        first.pattern = ZenPattern.BOX
        first.scene = ZenScene.DUSK
        val other = ZenStore(context, account())
        assertEquals(0, other.secondsOn(date))
        assertEquals(ZenPattern.UNWIND, other.pattern)
        assertEquals(ZenScene.RIPPLES, other.scene)
        val reopened = ZenStore(context, owner)
        assertEquals(90, reopened.secondsOn(date))
        assertEquals(ZenPattern.BOX, reopened.pattern)
        assertEquals(ZenScene.DUSK, reopened.scene)
    }

    @Test
    fun midnightStartsANewDayAndKeepsTheOldOne() {
        val store = ZenStore(context, account())
        store.addSeconds(60, date)
        store.addSeconds(45, date.plusDays(1))
        store.addSeconds(15, date.plusDays(1))
        val week = store.days(date.plusDays(1))
        assertEquals(7, week.size)
        assertEquals(date.minusDays(5), week.first().date)
        assertEquals(listOf(60, 60), week.takeLast(2).map { it.seconds })
        assertEquals(0, store.days(date.plusDays(2)).last().seconds)
    }

    @Test
    fun streakNeedsEnoughPracticeAndSurvivesTheNewYear() {
        val store = ZenStore(context, account())
        store.addSeconds(ZEN_DAY_SECONDS, date.minusDays(1))
        store.addSeconds(ZEN_DAY_SECONDS, date)
        assertEquals(2, store.streak(date))
        assertEquals(2, store.streak(date.plusDays(1)))
        store.addSeconds(ZEN_DAY_SECONDS - 1, date.plusDays(1))
        assertEquals(2, store.streak(date.plusDays(1)))
        store.addSeconds(1, date.plusDays(1))
        assertEquals(3, store.streak(date.plusDays(1)))
        assertEquals(0, store.streak(date.plusDays(3)))
    }

    @Test
    fun invalidTimeIsIgnoredAndOldDaysAreForgotten() {
        val store = ZenStore(context, account())
        store.addSeconds(0, date)
        store.addSeconds(-5, date)
        assertTrue(store.preferences.all.isEmpty())
        store.addSeconds(200_000, date)
        assertEquals(86_400, store.secondsOn(date))
        store.addSeconds(10, date.plusDays(ZEN_KEEP_DAYS + 1L))
        assertEquals(0, store.secondsOn(date))
    }

    @Test
    fun onlyTimePatternAndSceneAreStoredAndNeverTheSearch() {
        val owner = account()
        val store = ZenStore(context, owner)
        filterZenPractices("moon garden") { it.id }
        store.addSeconds(30, date)
        store.pattern = ZenPattern.DEEP
        store.scene = ZenScene.LEAVES
        assertEquals(setOf("seconds_$date", "pattern", "scene"), store.preferences.all.keys)
        assertFalse(store.preferences.all.values.any { "moon" in it.toString() })
        val files = java.io.File(context.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
        assertFalse("The account ID must not appear in a file name", files.any { owner in it })
    }

    @Test
    fun moodKeepsTheLastChoiceOfADayAndOldOnesAreForgotten() {
        val store = ZenStore(context, account())
        store.setMood(ZenMood.STORMY, date)
        store.setMood(ZenMood.GOOD, date)
        assertEquals(ZenMood.GOOD, store.moodOn(date))
        assertEquals(listOf(ZenMood.GOOD, null), store.moods(date.plusDays(1), 2))
        store.setMood(ZenMood.LOW, date.plusDays(ZEN_KEEP_DAYS + 1L))
        assertEquals(null, store.moodOn(date))
    }

    @Test
    fun journalKeepsNotesNewestFirstAndDeletesForGood() {
        val owner = account()
        val store = ZenStore(context, owner)
        store.addNote("   ", 5)
        assertTrue(store.preferences.all.isEmpty())
        store.addNote(" first ", 10)
        store.addNote("second", 10)
        store.addNote("x".repeat(ZEN_NOTE_LENGTH + 50), 20)
        assertEquals(listOf(20L, 11L, 10L), store.notes().map { it.id })
        assertEquals("first", store.notes().last().text)
        assertEquals(ZEN_NOTE_LENGTH, store.notes().first().text.length)
        assertTrue(ZenStore(context, account()).notes().isEmpty())
        store.removeNote(10)
        assertFalse(store.preferences.all.values.any { "first" in it.toString() })
        assertEquals(2, ZenStore(context, owner).notes().size)
    }

    @Test
    fun habitsBelongToOneEveningAndFavouritesStay() {
        val store = ZenStore(context, account())
        store.setHabits(setOf(0, 2), date)
        assertEquals(setOf(0, 2), store.habitsOn(date))
        assertTrue(store.habitsOn(date.plusDays(1)).isEmpty())
        store.setHabits(setOf(1), date.plusDays(1))
        assertTrue(store.habitsOn(date).isEmpty())
        store.favourites = setOf("grounding")
        assertEquals(setOf("grounding"), store.favourites)
        store.favourites = emptySet()
        assertFalse(store.preferences.contains("favourites"))
    }
}
