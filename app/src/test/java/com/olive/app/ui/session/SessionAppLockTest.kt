// Checks the app lock of Safe Contacts, Staff and Admins: opening, time away, first setup, wrong PINs and sign-out.
package com.olive.app.ui.session

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.notification.OliveNotificationManager
import com.olive.app.security.hasAppLock
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionAppLockTest {
    private val identity = AccountIdentity("owner", "fixture_owner")

    private fun profile(role: AccountRole) =
        UserProfile(username = "fixture_owner", fullName = "Synthetic name", dob = "2000-01-01", role = role)

    private fun privateScreen(role: AccountRole) =
        if (role == AccountRole.SAFE_CONTACT) SessionScreen.Safe else SessionScreen.Portal

    /** An account on this phone as it is after the app starts: signed in, but nobody has unlocked it. */
    private fun started(role: AccountRole, pin: String? = null, check: suspend (SessionRuntimeFixture) -> Unit) = runBlocking<Unit> {
        SessionRuntimeFixture(role).use { fixture ->
            with(fixture.runtime) {
                store.enrollWithoutPin(identity, profile(role))
                if (pin != null) store.saveAppLock("owner", pin, null)
                enrollment = store.current()
                pinAuthorizedUid = null
                state.screen = privateScreen(role)
            }
            check(fixture)
        }
    }

    private suspend fun SessionRuntimeFixture.lockIdle() = await { !runtime.appLock.busy }

    @Test
    fun safeContactStartsLockedAndOpensWithThePin() = startsLocked(AccountRole.SAFE_CONTACT)

    @Test
    fun staffStartsLockedAndOpensWithThePin() = startsLocked(AccountRole.STAFF)

    @Test
    fun adminStartsLockedAndOpensWithThePin() = startsLocked(AccountRole.ADMIN)

    private fun startsLocked(role: AccountRole) = started(role, "4826") { fixture ->
        val runtime = fixture.runtime
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        assertEquals(AppLockStage.Unlock, runtime.appLock.stage)
        // Neither Back nor another private page can pass the lock.
        runtime.navigation.back()
        runtime.state.screen = SessionScreen.Safe
        runtime.state.screen = SessionScreen.Portal
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        runtime.appLock.submitPin("1111")
        fixture.lockIdle()
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        assertNotNull(runtime.appLock.message)
        runtime.appLock.submitPin("4826")
        fixture.await { runtime.state.screen == privateScreen(role) }
        assertNull(runtime.appLock.message)
    }

    @Test
    fun anAccountWithNoLockCannotChooseOneBeforeThePasswordIsChecked() {
        val role = AccountRole.STAFF
        started(role) { fixture ->
            val runtime = fixture.runtime
            val lock = runtime.appLock
            assertEquals(AppLockStage.Confirm, lock.stage)
            lock.savePin("4826", "4826")
            lock.submitPin("4826")
            assertFalse(checkNotNull(runtime.store.current()).hasAppLock())

            // Without a connection the app stays locked.
            `when`(fixture.accounts.authenticate("fixture_owner", "offline", role)).thenAnswer { throw IOException("offline") }
            lock.confirmPassword("offline")
            fixture.lockIdle()
            assertEquals(AppLockStage.Confirm, lock.stage)
            assertNotNull(lock.message)

            // The password of another account proves nothing.
            `when`(fixture.accounts.authenticate("fixture_owner", "other", role)).thenReturn(AccountIdentity("other", "other"))
            lock.confirmPassword("other")
            fixture.lockIdle()
            assertEquals(AppLockStage.Confirm, lock.stage)

            `when`(fixture.accounts.authenticate("fixture_owner", "right", role)).thenReturn(identity)
            lock.confirmPassword("right")
            fixture.await { lock.stage == AppLockStage.Setup }
            assertEquals(SessionScreen.Locked, runtime.state.screen)
            lock.savePin("4826", "4827")
            assertFalse(checkNotNull(runtime.store.current()).hasAppLock())
            lock.savePin("4826", "4826")
            fixture.await { runtime.state.screen == SessionScreen.Portal }
            assertTrue(checkNotNull(runtime.store.current()).hasAppLock())
        }
    }

    @Test
    fun aConfirmedPasswordIsForgottenWhenTheAppLocksAgain() = started(AccountRole.ADMIN) { fixture ->
        val runtime = fixture.runtime
        runtime.appLock.allowSetup("owner")
        assertEquals(AppLockStage.Setup, runtime.appLock.stage)
        runtime.appLock.lock()
        assertEquals(AppLockStage.Confirm, runtime.appLock.stage)
    }

    @Test
    fun fiveWrongPinsBlockTheRightOneAndOpenNoCover() = started(AccountRole.STAFF, "4826") { fixture ->
        val runtime = fixture.runtime
        repeat(5) {
            runtime.appLock.submitPin("1111")
            fixture.lockIdle()
        }
        assertEquals("app_lock_wait", runtime.appLock.message)
        assertTrue(runtime.store.pinWait("owner") in 1..30_000L)
        runtime.appLock.submitPin("4826")
        fixture.lockIdle()
        assertEquals(SessionScreen.Locked, runtime.state.screen)
    }

    @Test
    fun aMinuteInTheBackgroundLocksEachRole() {
        for (role in listOf(AccountRole.SAFE_CONTACT, AccountRole.STAFF, AccountRole.ADMIN)) {
            SessionRuntimeFixture(role, dispatcher = Dispatchers.Main.immediate).use { fixture ->
                val runtime = fixture.runtime
                val looper = shadowOf(Looper.getMainLooper())
                var hangUps = 0
                runtime.endUserCall = { hangUps++ }
                runtime.appLock.left(systemHandoff = false)
                looper.idleFor(Duration.ofSeconds(59))
                runtime.appLock.returned()
                assertEquals(privateScreen(role), runtime.state.screen)
                looper.idleFor(Duration.ofSeconds(120))
                assertEquals("Being open does not count", privateScreen(role), runtime.state.screen)

                val epoch = runtime.epoch
                runtime.appLock.left(systemHandoff = false)
                looper.idleFor(Duration.ofSeconds(60))
                assertEquals(SessionScreen.Locked, runtime.state.screen)
                assertEquals("Work being sent goes on", epoch, runtime.epoch)
                assertEquals("A call goes on", 0, hangUps)
            }
        }
    }

    @Test
    fun theTimeAwayIsCheckedAgainWhenAndroidPausedTheTimer() = SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
        var now = 0L
        val lock = SessionAppLock(fixture.runtime) { now }
        lock.left(systemHandoff = false)
        now = APP_LOCK_AFTER_MS - 1
        lock.returned()
        assertEquals(SessionScreen.Portal, fixture.runtime.state.screen)
        lock.left(systemHandoff = false)
        now += APP_LOCK_AFTER_MS
        lock.returned()
        assertEquals(SessionScreen.Locked, fixture.runtime.state.screen)
    }

    @Test
    fun aCameraOrFilePickerDelaysTheLockButDoesNotStopIt() = SessionRuntimeFixture(AccountRole.SAFE_CONTACT).use { fixture ->
        var now = 0L
        val lock = SessionAppLock(fixture.runtime) { now }
        lock.left(systemHandoff = true)
        now = APP_LOCK_AFTER_MS * 2
        lock.returned()
        assertEquals(SessionScreen.Safe, fixture.runtime.state.screen)
        lock.left(systemHandoff = true)
        now += APP_LOCK_AFTER_HANDOFF_MS
        lock.returned()
        assertEquals(SessionScreen.Locked, fixture.runtime.state.screen)
    }

    @Test
    fun aUserKeepsTheCoverAndNeverGetsTheAppLock() = SessionRuntimeFixture(AccountRole.USER).use { fixture ->
        val runtime = fixture.runtime
        runtime.appLock.lock()
        assertEquals(SessionScreen.Safe, runtime.state.screen)
        `when`(fixture.accounts.authenticatedUid()).thenReturn(null)
        runtime.navigation.background()
        assertEquals(SessionScreen.Cover, runtime.state.screen)
        runtime.state.screen = SessionScreen.Safe
        assertEquals(SessionScreen.Cover, runtime.state.screen)
    }

    @Test
    fun thePhonesOwnLockSetsUpAndOpensTheAppWithoutAPassword() = started(AccountRole.SAFE_CONTACT) { fixture ->
        val runtime = fixture.runtime
        val lock = runtime.appLock
        lock.usePhoneLock()
        assertEquals("A phone without a lock proves nothing", "app_lock_phone_missing", lock.message)
        shadowOf(fixture.application.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)

        suspend fun answer(accepted: Boolean) {
            lock.usePhoneLock()
            fixture.await { runtime.state.deviceLockRequest != null }
            val request = checkNotNull(runtime.state.deviceLockRequest)
            request.result.complete(request.challenge.promptCipher.takeIf { accepted })
            fixture.lockIdle()
            assertNull(runtime.state.deviceLockRequest)
        }
        answer(accepted = false)
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        assertFalse(checkNotNull(runtime.store.current()).hasAppLock())
        answer(accepted = true)
        assertEquals(SessionScreen.Safe, runtime.state.screen)

        lock.lock()
        assertEquals(AppLockStage.Unlock, lock.stage)
        lock.submitPin("4826")
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        answer(accepted = false)
        assertEquals(SessionScreen.Locked, runtime.state.screen)
        answer(accepted = true)
        assertEquals(SessionScreen.Safe, runtime.state.screen)
    }

    @Test
    fun changingTheLockNeedsTheCurrentOneAndCanBeCancelled() = started(AccountRole.STAFF, "4826") { fixture ->
        val runtime = fixture.runtime
        val lock = runtime.appLock
        lock.submitPin("4826")
        fixture.await { runtime.state.screen == SessionScreen.Portal }
        lock.startChange()
        assertEquals(AppLockStage.Unlock, lock.stage)
        lock.cancelChange()
        assertEquals("Cancelling does not unlock", SessionScreen.Locked, runtime.state.screen)
        lock.submitPin("4826")
        fixture.await { runtime.state.screen == SessionScreen.Portal }
        lock.startChange()
        lock.submitPin("4826")
        fixture.await { lock.stage == AppLockStage.Setup }
        lock.savePin("73915", "73915")
        fixture.await { runtime.state.screen == SessionScreen.Portal }
        lock.lock()
        lock.submitPin("4826")
        fixture.lockIdle()
        assertEquals(SessionScreen.Locked, runtime.state.screen)
    }

    @Test
    fun clearingTheLockAtSignOutLeavesNoPin() = started(AccountRole.ADMIN, "4826") { fixture ->
        val runtime = fixture.runtime
        runtime.store.clearAppLock("owner")
        assertFalse(checkNotNull(runtime.store.current()).hasAppLock())
        assertFalse(runtime.vault.read().toString().contains("pinVerifier"))
    }

    @Test
    fun anAlertIsPostedWithSoundAndNoDetailsWhileTheAdminAppIsLocked() = started(AccountRole.ADMIN, "4826") { fixture ->
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        com.olive.app.notification.CoverNotificationIdentity.save(app, com.olive.app.data.account.CoverType.FITNESS, AccountRole.ADMIN)
        assertEquals(SessionScreen.Locked, fixture.runtime.state.screen)
        OliveNotificationManager.showPriorityUpdate(app, "emergency:owner:one")
        val manager = app.getSystemService(NotificationManager::class.java)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        assertNotNull(manager.getNotificationChannel(OliveNotificationManager.CHANNEL_PRIORITY_UPDATES).sound)
        val text = shown.extras.keySet().joinToString { "${shown.extras.getCharSequence(it)}" }
        assertFalse(text.contains("Synthetic name"))
        assertFalse(text.contains("fixture_owner"))
        assertFalse(Regex("\\d+\\.\\d{3,}").containsMatchIn(text))
    }
}
