package com.olive.app.notification

import android.Manifest
import android.app.NotificationManager
import android.content.ContextWrapper
import androidx.work.ListenableWorker.Result as WorkResult
import androidx.work.WorkerParameters
import androidx.work.impl.WorkManagerImpl
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import androidx.core.app.NotificationCompat
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OliveNotificationManagerTest {
    @Test
    fun notificationCategoriesHaveSeparateChannelIds() {
        val channels = with(OliveNotificationManager) {
            setOf(
                CHANNEL_CALL_INVITES,
                CHANNEL_ACTIVE_CALLS,
                CHANNEL_SAFE_UPDATES,
                CHANNEL_LOCATION,
                CHANNEL_APP_UPDATES,
                CHANNEL_PRIORITY_UPDATES,
            )
        }
        assertEquals(6, channels.size)
    }

    @Test
    fun emergencyPushesRingOnTheirOwnChannelAndRevealNothingOnTheLockScreen() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        fun channel() = manager.getNotificationChannel(OliveNotificationManager.CHANNEL_PRIORITY_UPDATES)
        CoverNotificationIdentity.save(app, CoverType.ZEN, AccountRole.USER)
        OliveNotificationManager.createNotificationChannels(app)
        assertNull(channel())

        CoverNotificationIdentity.save(app, CoverType.ZEN, AccountRole.ADMIN)
        OliveNotificationManager.createNotificationChannels(app)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel().importance)
        assertTrue(channel().shouldVibrate())
        assertNotNull(channel().sound)
        val revealing = Regex("emergenc|sos|alert|admin|report|map", RegexOption.IGNORE_CASE)
        assertFalse(revealing.containsMatchIn(channel().name))

        OliveNotificationManager.showPriorityUpdate(app, "emergency:owner:one")
        OliveNotificationManager.showPriorityUpdate(app, "emergency:owner:two")
        val shown = shadowOf(manager).allNotifications
        assertEquals(2, shown.size)
        shown.forEach {
            assertEquals(NotificationCompat.CATEGORY_ALARM, it.category)
            assertEquals(android.app.Notification.VISIBILITY_PRIVATE, it.visibility)
            assertEquals(0, it.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE)
            val public = it.publicVersion.extras
            for (key in listOf(NotificationCompat.EXTRA_TITLE, NotificationCompat.EXTRA_TEXT)) {
                assertFalse(revealing.containsMatchIn(public.getCharSequence(key).toString()))
            }
        }

        // On a phone that still has a cover, even the private text stays neutral.
        CoverNotificationIdentity.save(app, CoverType.ZEN, AccountRole.USER)
        OliveNotificationManager.showPriorityUpdate(app, "emergency:owner:three")
        val covered = shadowOf(manager).allNotifications.last()
        assertFalse(revealing.containsMatchIn(covered.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString()))
    }

    @Test
    fun incomingCallsSafeUpdatesAndScheduledWorkerNotifyWithPermissionOnly() {
        val baseApp = RuntimeEnvironment.getApplication()
        val resources = spy(baseApp.resources)
        doReturn("Synthetic").`when`(resources).getString(anyInt())
        val app = object : ContextWrapper(baseApp) {
            override fun getResources() = resources
            override fun getApplicationContext() = this
        }
        val manager = baseApp.getSystemService(NotificationManager::class.java)
        val notifications = shadowOf(manager)

        OliveNotificationManager.showIncomingCall(app, "call-no-perm", "caller-1", "Caller")
        OliveNotificationManager.showSafeUpdate(app)
        assertTrue(notifications.allNotifications.isEmpty())

        shadowOf(baseApp).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        OliveNotificationManager.showIncomingCall(app, "call-perm", "caller-1", "Caller")
        OliveNotificationManager.showSafeUpdate(app, R.string.notification_safe_app_activity, "custom-tag")
        assertEquals(2, notifications.allNotifications.size)

        val auth = mock(FirebaseAuth::class.java)
        val user = mock(FirebaseUser::class.java)
        `when`(user.uid).thenReturn("owner")
        `when`(auth.currentUser).thenReturn(user)
        val params = mock(WorkerParameters::class.java).apply {
            `when`(backgroundExecutor).thenReturn(Executor(Runnable::run))
            `when`(taskExecutor).thenReturn(mock(TaskExecutor::class.java))
            `when`(inputData).thenReturn(workDataOf(), workDataOf("uid" to "other"), workDataOf("uid" to "owner"))
        }
        val worker = SafeUpdateNotificationWorker(app, params)
        val work = mock(WorkManagerImpl::class.java)
        WorkManagerImpl.setDelegate(work)
        mockStatic(FirebaseAuth::class.java).use { authStatic ->
            authStatic.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
            try {
                assertEquals(WorkResult.success(), worker.doWork())
                assertEquals(WorkResult.success(), worker.doWork())
                assertEquals(WorkResult.success(), worker.doWork())
                assertEquals(3, notifications.allNotifications.size)
                SafeUpdateNotificationScheduler.schedule(app)
                SafeUpdateNotificationScheduler.cancel(app)
                assertTrue(SafeUpdateNotificationScheduler.randomDelaySeconds() in SafeUpdateNotificationScheduler.MIN_DELAY_SECONDS..SafeUpdateNotificationScheduler.MAX_DELAY_SECONDS)
                assertEquals(1, mockingDetails(work).invocations.count { it.method.name == "enqueueUniqueWork" })
                verify(work).cancelUniqueWork("olive_pending_safe_update_notification")
            } finally {
                WorkManagerImpl.setDelegate(null)
            }
        }
    }
}
