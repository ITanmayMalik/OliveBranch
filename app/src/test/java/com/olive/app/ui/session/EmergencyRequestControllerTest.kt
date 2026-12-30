package com.olive.app.ui.session

import android.app.Application
import com.google.firebase.functions.FirebaseFunctionsException.Code
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.emergency.EmergencyAlertFixture
import com.olive.app.data.emergency.EmergencyAlertWorker
import com.olive.app.data.emergency.EmergencySendResult
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.security.DeviceStore
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.covers.text
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.user.dashboard.titleRes
import com.olive.app.ui.users.user.documents.MediaTransferOperations
import com.olive.app.ui.users.user.documents.SafetyDocumentsController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EmergencyRequestControllerTest {
    private fun withController(
        media: MediaTransferOperations? = null,
        block: suspend (SessionRuntimeFixture, EmergencyAlertFixture, EmergencyRequestController) -> Unit,
    ) = runBlocking {
        SessionRuntimeFixture().use { session ->
            val server = EmergencyAlertFixture(session.application)
            server.clock = System.currentTimeMillis()
            val documents = SafetyDocumentsController(session.application, session.scope, null, media)
            val controller = EmergencyRequestController(session.runtime, documents, server.sender, { server.clock })
            try {
                block(session, server, controller)
            } finally {
                controller.clear()
            }
        }
    }

    @Test
    fun theHoldIsConfirmedOnlyAfterSavingAndBeforeTheNetwork() = withController { session, server, controller ->
        val order = mutableListOf<String>()
        server.duringCall = { order += "network" }
        val result = AtomicReference<EmergencySendResult>()
        controller.send(location = { null }, onSaved = {
            assertEquals(1, server.store.all("owner").size)
            order += "saved"
        }) { result.set(it) }
        session.await { result.get() != null }
        assertEquals("saved", order.first())
        assertTrue(order.size > 1)
        assertTrue(result.get() is EmergencySendResult.Confirmed)
    }

    @Test
    fun aSentAlertStaysSentWhenItsPdfFails() = withController { session, server, controller ->
        // This controller has no media store, so the report cannot be saved.
        controller.send(location = { null }) {}
        session.await { controller.status?.report == EmergencyReportState.FAILED }
        val status = controller.status!!
        assertTrue(status.alert!!.confirmed)
        assertEquals(R.string.emergency_status_title_sent, status.titleRes())
        assertEquals(1, server.sentIds.distinct().size)
        controller.acknowledge()
        session.await { controller.status == null }
        // Closing the status keeps the report owed for the next start.
        assertTrue(server.store.all("owner").single().needsReport(server.clock))
    }

    @Test
    fun aSecondHoldRetriesTheSameAlertAndTheStatusFollowsIt() = withController { session, server, controller ->
        server.answer = { EmergencyAlertFixture.failure(Code.UNAVAILABLE) }
        val results = java.util.Collections.synchronizedList(mutableListOf<EmergencySendResult>())
        controller.send(location = { null }) { controller.followOnCover(it); results += it }
        session.await { results.size == 1 }
        assertEquals("owner" to CoverSendNotice.WAITING, controller.coverNotice)
        assertTrue(controller.status!!.waiting)
        controller.send(location = { null }) { results += it }
        session.await { results.size == 2 }
        assertEquals(1, server.sentIds.distinct().size)
        // The background worker gets through while the cover is still open.
        server.answer = { EmergencyAlertFixture.success(mapOf("adminCount" to 0)) }
        server.sender.send(server.store.all("owner").single(), refresh = false)
        session.await { controller.coverNotice?.second == CoverSendNotice.NOBODY }
        session.await { controller.status?.titleRes() == R.string.emergency_status_title_nobody }
    }

    @Test
    fun askingAgainAfterTheOldAlertWasResolvedStartsANewOne() = withController { session, server, controller ->
        server.answer = { EmergencyAlertFixture.failure(Code.DEADLINE_EXCEEDED) }
        controller.send(location = { null }) {}
        session.await { controller.status?.waiting == true }
        val old = server.store.all("owner").single()
        server.answer = {
            EmergencyAlertFixture.success(
                if (server.sentIds.last() == old.id) mapOf("recipients" to emptyList<Any>(), "closed" to true)
                else mapOf("adminCount" to 1),
            )
        }
        val result = AtomicReference<EmergencySendResult>()
        controller.send(location = { null }) { result.set(it) }
        session.await { result.get() != null }
        val confirmed = result.get() as EmergencySendResult.Confirmed
        assertNotEquals(old.id, confirmed.alert.id)
        assertEquals(1, server.sentIds.distinct().count { it != old.id })
        assertNull(server.store.get(old.id))
    }

    @Test
    fun discardingAndSigningOutLeaveNothingBehind() = withController { session, server, controller ->
        server.answer = { EmergencyAlertFixture.failure(Code.UNAVAILABLE) }
        controller.send(location = { null }) {}
        session.await { controller.status?.waiting == true }
        controller.discard()
        session.await { server.store.all("owner").isEmpty() }
        assertNull(controller.status)
        controller.send(location = { null }) {}
        session.await { controller.status?.waiting == true }
        EmergencyAlertWorker.forget(session.application)
        controller.clear()
        assertTrue(server.store.all("owner").isEmpty())
    }

    @Test
    fun otherRolesCannotSend() = withController { session, server, controller ->
        session.runtime.state.accountRole = AccountRole.ADMIN
        val result = AtomicReference<EmergencySendResult>()
        controller.send(location = { null }) { result.set(it) }
        assertEquals(EmergencySendResult.Stopped(null), result.get())
        assertTrue(server.sentIds.isEmpty())
    }

    @Test
    fun doneNeedsAConfirmationAndAnAdministrator() {
        val alert = PendingEmergency("id", "owner", 1L, confirmed = true)
        fun confirmed(count: Int?) = EmergencySendResult.Confirmed(alert.copy(adminCount = count), null)
        assertEquals(CoverSendNotice.DONE, coverSendNotice(confirmed(1)))
        assertEquals(CoverSendNotice.DONE, coverSendNotice(confirmed(null)))
        assertEquals(CoverSendNotice.NOBODY, coverSendNotice(confirmed(0)))
        assertEquals(CoverSendNotice.WAITING, coverSendNotice(EmergencySendResult.Waiting(alert)))
        assertEquals(CoverSendNotice.NOT_SENT, coverSendNotice(EmergencySendResult.Stopped(null)))
    }

    @Test
    fun titlesNeverClaimMoreThanIsKnown() {
        val alert = PendingEmergency("id", "owner", 1L)
        assertEquals(R.string.emergency_status_title_not_sent, EmergencyStatus(null).titleRes())
        assertEquals(R.string.emergency_status_title_not_sent, EmergencyStatus(alert).titleRes())
        assertEquals(R.string.emergency_status_title_waiting, EmergencyStatus(alert, waiting = true).titleRes())
        val lost = alert.copy(maybeArrived = true)
        assertEquals(R.string.emergency_status_title_unconfirmed, EmergencyStatus(lost).titleRes())
        assertEquals(R.string.emergency_status_title_unconfirmed_yet, EmergencyStatus(lost, waiting = true).titleRes())
    }

    @Test
    fun coverLinesRevealNothingInAnyLanguage() {
        val app = RuntimeEnvironment.getApplication()
        val revealing = Regex(
            "emergenc|sos|alert|admin|report|help|safe|olive|police|danger|urgenc|alerte|rapport|aide|secours|sécur|" +
                "informe|ayuda|segur|peligro|طوارئ|تنبيه|مسؤول|تقرير|مساعدة|أمان|خطر|紧急|警报|管理员|报告|帮助|安全|危险",
            RegexOption.IGNORE_CASE,
        )
        val seen = mutableSetOf<String>()
        for (tag in listOf("en", "fr", "es", "ar", "zh-CN")) {
            val configuration = android.content.res.Configuration(app.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(tag))
            val localized = app.createConfigurationContext(configuration)
            CoverSendNotice.entries.forEach {
                val line = localized.getString(it.text)
                assertFalse("$tag: $line", revealing.containsMatchIn(line))
                seen += line
            }
        }
        // Every language has its own words for each line.
        assertEquals(20, seen.size)
    }
}
