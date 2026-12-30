// Sends the emergency alert first, then adds its report. Screens only read the state kept here.
package com.olive.app.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.emergency.EMERGENCY_RETRY_LIMIT_MILLIS
import com.olive.app.data.emergency.EmergencyAlertSender
import com.olive.app.data.emergency.EmergencyAlertStore
import com.olive.app.data.emergency.EmergencyAlertWorker
import com.olive.app.data.emergency.EmergencySendResult
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.data.location.DeviceLocation
import com.olive.app.ui.users.user.documents.EmergencyReportLocation
import com.olive.app.ui.users.user.documents.SafetyDocumentsController
import com.olive.app.ui.users.user.documents.parseEmergencyRecipients
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class EmergencyReportState { NOT_STARTED, WORKING, QUEUED, FAILED }

/**
 * What the private area may say about the newest alert.
 *
 * @property alert Null when nothing could be saved or sent.
 * @property waiting True while this phone still tries by itself.
 */
internal data class EmergencyStatus(
    val alert: PendingEmergency?,
    val waiting: Boolean = false,
    val report: EmergencyReportState = EmergencyReportState.NOT_STARTED,
)

/** The only four things a cover may show after a hold. None of them says what was sent. */
internal enum class CoverSendNotice(val millis: Long) {
    DONE(3_500), WAITING(6_000), NOBODY(6_000), NOT_SENT(6_000)
}

/** "Done" needs the server's confirmation, and is never shown when the server counted no administrator. */
internal fun coverSendNotice(result: EmergencySendResult): CoverSendNotice = when (result) {
    is EmergencySendResult.Confirmed ->
        if (result.alert.adminCount == 0) CoverSendNotice.NOBODY else CoverSendNotice.DONE
    is EmergencySendResult.Waiting -> CoverSendNotice.WAITING
    is EmergencySendResult.Stopped, EmergencySendResult.Closed -> CoverSendNotice.NOT_SENT
}

internal class EmergencyRequestController(
    private val runtime: SessionRuntime,
    private val documents: SafetyDocumentsController,
    private val sender: EmergencyAlertSender = EmergencyAlertSender(runtime.application),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val application = runtime.application
    private val store = EmergencyAlertStore(application)
    private val inHand = mutableSetOf<String>()
    private val reports = mutableMapOf<String, EmergencyReportState>()
    private var unsaved: PendingEmergency? = null
    private var coverWaitingId: String? = null
    private var expiry: Job? = null
    private var noticeJob: Job? = null

    /** Newest alert the person has not closed yet, or null. */
    var status by mutableStateOf<EmergencyStatus?>(null)
        private set

    /** Neutral line shown over the cover for the account that held the olive. */
    var coverNotice by mutableStateOf<Pair<String, CoverSendNotice>?>(null)

    init {
        if (!runtime.localMode) runtime.scope.launch {
            snapshotFlow { runtime.coverAccountId?.takeIf { runtime.state.accountRole == AccountRole.USER } }
                .distinctUntilChanged()
                .combine(EmergencyAlertStore.changes) { uid, _ -> uid }
                .collect { uid -> runCatching { refresh(uid) }.onFailure { if (it is CancellationException) throw it } }
        }
    }

    /**
     * Saves the alert, sends it, then adds the report. A waiting alert is retried under its own id.
     *
     * @param location Asked for only after the alert was handled.
     * @param onSaved Called once the phone has stored the alert, before any network use.
     * @param onAlert Called with the outcome of the alert alone.
     */
    fun send(
        location: suspend () -> EmergencyReportLocation? = ::currentLocation,
        onSaved: () -> Unit = {},
        onAlert: (EmergencySendResult) -> Unit,
    ) {
        val uid = runtime.coverAccountId
        if (uid == null || runtime.localMode || runtime.state.accountRole != AccountRole.USER) {
            return onAlert(EmergencySendResult.Stopped(null))
        }
        runtime.scope.launch {
            var (alert, saved) = begin(uid) ?: return@launch onAlert(EmergencySendResult.Stopped(null))
            if (saved) onSaved()
            var result = withContext(Dispatchers.IO) { sender.send(alert, saved) }
            if (result is EmergencySendResult.Closed) {
                // The person is asking now, and the old alert alerts nobody any more, so this is a new one.
                inHand -= alert.id
                val next = begin(uid) ?: return@launch onAlert(EmergencySendResult.Stopped(null))
                alert = next.first
                saved = next.second
                result = withContext(Dispatchers.IO) { sender.send(alert, saved) }
            }
            if (!saved) {
                // Without a saved copy nothing retries, so it must not claim to be waiting.
                (result as? EmergencySendResult.Waiting)?.let {
                    result = EmergencySendResult.Stopped(it.alert.copy(refused = true))
                }
                unsaved = when (val outcome = result) {
                    is EmergencySendResult.Confirmed -> outcome.alert
                    is EmergencySendResult.Stopped -> outcome.alert
                    is EmergencySendResult.Waiting, EmergencySendResult.Closed -> null
                }
            } else unsaved = null
            val confirmed = result as? EmergencySendResult.Confirmed
            // Another press may have finished first, so this is set again for the report.
            if (confirmed == null) inHand -= alert.id else inHand += alert.id
            refreshSafely(uid)
            onAlert(result)
            if (confirmed != null) addReport(confirmed, saved, location)
        }
    }

    /** Saves the alert and plans its retries. The flag is false when the phone could not store it. Null after signing out. */
    private suspend fun begin(uid: String): Pair<PendingEmergency, Boolean>? {
        var saved = true
        val alert = withContext(Dispatchers.IO) {
            try {
                sender.begin(uid)
            } catch (_: Exception) {
                // It can still be sent once.
                saved = false
                PendingEmergency(UUID.randomUUID().toString(), uid, now())
            }
        }
        if (runtime.coverAccountId != uid) {
            if (saved) withContext(Dispatchers.IO) { runCatching { store.remove(alert.id) } }
            return null
        }
        inHand += alert.id
        if (saved) runCatching { EmergencyAlertWorker.enqueue(application, alert.id, restart = true) }
        return alert to saved
    }

    /** Shows one neutral line over the cover. */
    fun showOnCover(notice: CoverSendNotice) {
        val uid = runtime.coverAccountId ?: return
        noticeJob?.cancel()
        coverNotice = uid to notice
        noticeJob = runtime.scope.launch {
            delay(notice.millis)
            coverNotice = null
        }
    }

    /** Remembers that the cover said "waiting", so it can also say how that ended. */
    fun followOnCover(result: EmergencySendResult) {
        coverWaitingId = (result as? EmergencySendResult.Waiting)?.alert?.id
        showOnCover(coverSendNotice(result))
    }

    /** Forgets an alert that was not confirmed and stops its retries. */
    fun discard() {
        val alert = status?.alert ?: return
        if (alert.confirmed) return
        close(alert) {
            runCatching { androidx.work.WorkManager.getInstance(application).cancelUniqueWork(EmergencyAlertWorker.WORK_NAME) }
            store.remove(alert.id)
            com.olive.app.location.StaffLocationSharing.emergencyDiscarded(application, alert.ownerUid)
        }
    }

    /** Closes the status of a sent alert once its report is settled. Anything still open stays visible. */
    fun acknowledge() {
        val current = status ?: return
        val alert = current.alert ?: return
        if (!alert.confirmed || current.report in setOf(EmergencyReportState.NOT_STARTED, EmergencyReportState.WORKING)) return
        close(alert) {
            if (alert.reportQueued) store.remove(alert.id) else store.update(alert.id) { it.copy(seen = true) }
        }
    }

    private fun close(alert: PendingEmergency, change: () -> Unit) {
        if (unsaved?.id == alert.id) unsaved = null
        status = null
        runtime.scope.launch {
            withContext(Dispatchers.IO) { runCatching(change) }
            refreshSafely(alert.ownerUid)
        }
    }

    /** Drops everything held in memory when the account leaves this phone. */
    fun clear() {
        expiry?.cancel()
        noticeJob?.cancel()
        inHand.clear()
        reports.clear()
        unsaved = null
        coverWaitingId = null
        coverNotice = null
        status = null
    }

    private suspend fun refreshSafely(uid: String) {
        try {
            refresh(uid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The status could not be read. The alert itself does not depend on it.
        }
    }

    private suspend fun refresh(uid: String?) {
        if (uid == null) return clear()
        val alerts = withContext(Dispatchers.IO) {
            store.keepOnly(uid)
            store.all(uid)
        }
        if (runtime.coverAccountId != uid) return
        val time = now()
        val newest = unsaved ?: alerts.firstOrNull { !it.seen }
        status = newest?.let {
            val report = if (it.reportQueued) EmergencyReportState.QUEUED
                else reports[it.id] ?: EmergencyReportState.NOT_STARTED
            EmergencyStatus(it, it.isWaiting(time), report)
        }
        alerts.firstOrNull { it.id == coverWaitingId && !it.isWaiting(time) }?.let {
            followOnCover(
                if (it.confirmed) EmergencySendResult.Confirmed(it, null) else EmergencySendResult.Stopped(it),
            )
        }
        expiry?.cancel()
        alerts.firstOrNull { it.isWaiting(time) }?.let { waiting ->
            // Harmless when it is already planned. It covers an app update or a phone that dropped the work.
            if (waiting.id !in inHand) runCatching { EmergencyAlertWorker.enqueue(application, waiting.id, restart = false) }
            expiry = runtime.scope.launch {
                delay((waiting.requestedAt + EMERGENCY_RETRY_LIMIT_MILLIS - time).coerceAtLeast(1L))
                expiry = null
                refreshSafely(uid)
            }
        }
        alerts.filter { it.needsReport(time) && inHand.add(it.id) }.forEach { alert ->
            runtime.scope.launch {
                // The same id returns the administrators' keys and does not raise a second alert.
                val result = withContext(Dispatchers.IO) { sender.send(alert) }
                (result as? EmergencySendResult.Confirmed)?.let { addReport(it, true, ::currentLocation) }
            }
        }
    }

    private suspend fun addReport(
        result: EmergencySendResult.Confirmed, saved: Boolean, location: suspend () -> EmergencyReportLocation?,
    ) {
        val alert = result.alert
        val uid = alert.ownerUid
        if (reports[alert.id] in setOf(EmergencyReportState.WORKING, EmergencyReportState.QUEUED)) return
        setReport(alert, EmergencyReportState.WORKING)
        val outcome = try {
            var response = result.response
            // Without their keys no administrator could open the report, so a missing list is asked for once more.
            if (parseEmergencyRecipients(response).isEmpty() && alert.adminCount != 0) {
                response = (withContext(Dispatchers.IO) { sender.send(alert, saved) } as? EmergencySendResult.Confirmed)
                    ?.response ?: response
            }
            checkNotNull(response) { "The report's recipients are not known yet." }
            val (profile, entries) = withContext(Dispatchers.IO) {
                runtime.store.profile(uid) to runtime.store.privateEntries(uid)
            }
            documents.createEmergencyReport(
                alert.id, AccountIdentity(uid, profile.username), profile, entries, parseEmergencyRecipients(response),
                location, stillWanted = { runtime.coverAccountId == uid && alert.id in inHand },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
        if (outcome.isSuccess) {
            if (saved) withContext(Dispatchers.IO) { runCatching { store.update(alert.id) { it.copy(reportQueued = true) } } }
            else unsaved = unsaved?.takeIf { it.id == alert.id }?.copy(reportQueued = true) ?: unsaved
        }
        if (runtime.coverAccountId == uid && alert.id in inHand) {
            setReport(alert, if (outcome.isSuccess) EmergencyReportState.QUEUED else EmergencyReportState.FAILED)
        }
    }

    private suspend fun setReport(alert: PendingEmergency, value: EmergencyReportState) {
        reports[alert.id] = value
        refreshSafely(alert.ownerUid)
    }

    private suspend fun currentLocation(): EmergencyReportLocation? =
        DeviceLocation.currentCoordinates(application)?.let {
            EmergencyReportLocation(it.latitude, it.longitude, it.accuracy, it.timestamp)
        }
}
