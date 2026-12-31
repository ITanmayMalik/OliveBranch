// Sends the open safety plan while its screen is shown, without waiting for the background worker.
package com.olive.app.ui.session

import android.os.SystemClock
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.safetyPlanSyncDelayMillis
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Groups fast typing into one upload. [current] says whether the plan is still open for the same account. */
internal class PlanForegroundSync(
    private val scope: CoroutineScope,
    private val current: (actor: String, owner: String, token: Int) -> Boolean,
    private val online: () -> Boolean,
    private val upload: suspend (actor: String, owner: String) -> SafetyPlan?,
    private val syncingChanged: (Boolean) -> Unit,
    private val uploaded: (actor: String, saved: SafetyPlan) -> Unit,
    private val failed: (Throwable) -> Unit,
) {
    private var job: Job? = null
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private var immediateRequested = false

    /** Drops the requests owned by the screen that is closing. */
    fun cancel() {
        job?.cancel()
        while (requests.tryReceive().isSuccess) {
            // Drain the queue.
        }
        immediateRequested = false
        syncingChanged(false)
    }

    /**
     * Asks for the queued edits to be sent.
     *
     * @param token Session epoch captured when the sync was requested.
     */
    fun request(actor: String, owner: String, token: Int, immediate: Boolean = false) {
        if (immediate) immediateRequested = true
        requests.trySend(Unit)
        if (job?.isActive == true) return
        val coordinator = scope.launch(start = CoroutineStart.LAZY) {
            try {
                while (current(actor, owner, token)) {
                    requests.receive()
                    waitForPause()
                    if (!current(actor, owner, token) || !online()) continue
                    syncingChanged(true)
                    val saved = upload(actor, owner)
                    if (current(actor, owner, token) && saved != null) uploaded(actor, saved)
                    syncingChanged(false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (current(actor, owner, token)) failed(failure)
            } finally {
                syncingChanged(false)
                if (job === currentCoroutineContext()[Job]) job = null
            }
        }
        job = coordinator
        coordinator.start()
    }

    private suspend fun waitForPause() {
        val firstEditAt = SystemClock.elapsedRealtime()
        var lastEditAt = firstEditAt
        var immediate = immediateRequested
        immediateRequested = false
        while (!immediate) {
            val waitMillis = safetyPlanSyncDelayMillis(firstEditAt, lastEditAt, SystemClock.elapsedRealtime())
            if (waitMillis == 0L) break
            if (withTimeoutOrNull(waitMillis.milliseconds) { requests.receive() } == null) break
            lastEditAt = SystemClock.elapsedRealtime()
            if (immediateRequested) {
                immediate = true
                immediateRequested = false
            }
        }
    }
}
