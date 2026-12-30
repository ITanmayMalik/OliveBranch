package com.olive.app.data.checkin

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.notification.CoverNotificationIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CheckInRemindersTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val now = 1_800_000_000_000L
    private val due = now + 10 * 60_000L

    @Before
    fun allowNotifications() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun shown() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private fun reminder(id: String = "timer", dueAt: Long = due, uid: String = "owner") = mapOf(
        "type" to "check_in_reminder", "recipientId" to uid, "checkInId" to id, "dueAt" to "$dueAt",
    )

    @Test
    fun reminderUsesOnlyTheCoversWordsAndNeedsAnUnlockedPhone() {
        for ((cover, text) in listOf(
            CoverType.FITNESS to R.string.fb_checkin_cover_fitness, CoverType.NEWS to R.string.fb_checkin_cover_news,
            CoverType.ZEN to R.string.fb_checkin_cover_zen,
        )) {
            CoverNotificationIdentity.save(app, cover, AccountRole.USER)
            CheckInReminders.forget(app)
            assertTrue(CheckInReminders.onPush(app, "owner", reminder("timer-$cover"), now))
            val notification = shown().single()
            assertEquals(CoverNotificationIdentity.title(app), notification.extras.getString(Notification.EXTRA_TITLE))
            assertEquals(app.getString(text), notification.extras.getString(Notification.EXTRA_TEXT))
            assertEquals(
                listOf(app.getString(R.string.fb_checkin_cover_done), app.getString(R.string.fb_checkin_cover_later)),
                notification.actions.map { it.title.toString() },
            )
            assertTrue(notification.actions.all { it.isAuthenticationRequired })
        }
    }

    @Test
    fun coverWordsNeverMentionSafetyOrOtherPeople() {
        listOf(
            R.string.fb_checkin_cover_fitness, R.string.fb_checkin_cover_news, R.string.fb_checkin_cover_zen,
            R.string.fb_checkin_cover_done, R.string.fb_checkin_cover_later, R.string.fb_checkin_cover_saving,
            R.string.fb_checkin_cover_saved, R.string.fb_checkin_cover_offline, R.string.fb_checkin_cover_late,
            R.string.fb_checkin_cover_not_saved,
        ).forEach {
            assertFalse(Regex("safe|alert|check-in|timer|OK|olive|contact", RegexOption.IGNORE_CASE).containsMatchIn(app.getString(it)))
        }
    }

    @Test
    fun aReminderThatArrivesAfterTheTimerEndedStaysSilent() {
        CheckInReminders.settle(app, "owner", CheckIn("timer", CheckInState.ACTIVE, due))
        CheckInReminders.settle(app, "owner", CheckIn("timer", CheckInState.OK, due))
        CheckInReminders.onPush(app, "owner", reminder(), now)
        assertTrue(shown().isEmpty())
        assertNull(CheckInStore.saved(app))
        // A late copy of the running state does not bring it back either.
        CheckInReminders.settle(app, "owner", CheckIn("timer", CheckInState.ACTIVE, due))
        assertNull(CheckInStore.saved(app))
    }

    @Test
    fun aTimerWithNobodyLeftIsSaidInCoverWordsAndForgotten() {
        CheckInReminders.settle(app, "owner", CheckIn("timer", CheckInState.ACTIVE, due))
        val push = mapOf("type" to "check_in_nobody", "checkInId" to "timer")
        CheckInReminders.onPush(app, "owner", push + ("recipientId" to "someone-else"), now)
        assertTrue(shown().isEmpty())
        assertTrue(CheckInReminders.onPush(app, "owner", push + ("recipientId" to "owner"), now))
        assertEquals(
            app.getString(R.string.fb_checkin_cover_not_saved), shown().single().extras.getString(Notification.EXTRA_TEXT),
        )
        assertNull(CheckInStore.saved(app))
    }

    @Test
    fun outdatedOrForeignRemindersAreIgnored() {
        CheckInReminders.settle(app, "owner", CheckIn("timer", CheckInState.ACTIVE, due + 60_000L))
        CheckInReminders.onPush(app, "owner", reminder(), now)
        CheckInReminders.onPush(app, "owner", reminder(uid = "someone-else"), now)
        assertTrue(shown().isEmpty())
        assertFalse(CheckInReminders.onPush(app, "owner", mapOf("type" to "safe_update"), now))
    }

    @Test
    fun phoneAndServerDoNotRemindTwiceForTheSameMoment() {
        assertTrue(CheckInStore.claimReminder(app, now))
        assertFalse(CheckInStore.claimReminder(app, now + 60_000L))
        assertTrue(CheckInStore.claimReminder(app, now + 7 * 60_000L))
    }

    @Test
    fun anAnswerAboutAnOlderTimerLeavesTheRunningOneAlone() {
        CheckInReminders.settle(app, "owner", CheckIn("new", CheckInState.ACTIVE, due))
        CheckInReminders.settle(app, "owner", CheckIn("old", CheckInState.CANCELLED, 0L))
        assertEquals("new", CheckInStore.saved(app)?.id)
    }

    @Test
    fun anAlertTellsASupporterPlainlyButStaysNeutralBehindACover() {
        val alert = mapOf("type" to "check_in_alert", "recipientId" to "owner", "conversationId" to "chat")
        CoverNotificationIdentity.save(app, CoverType.FITNESS, AccountRole.SAFE_CONTACT)
        CheckInReminders.onPush(app, "owner", alert, now)
        assertEquals(app.getString(R.string.fb_checkin_alert_notification), shown().single().extras.getString(Notification.EXTRA_TEXT))
        CoverNotificationIdentity.save(app, CoverType.FITNESS, AccountRole.USER)
        CheckInReminders.onPush(app, "owner", alert, now)
        assertEquals(app.getString(R.string.notification_neutral_update), shown().single().extras.getString(Notification.EXTRA_TEXT))
    }
}
