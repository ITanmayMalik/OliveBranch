// Staff and administrators open a safety plan one section at a time. Nothing is stored on the phone.
package com.olive.app.ui.session

import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.errors.errorReasonRes
import com.olive.app.data.safety.PlanAccessEntry
import com.olive.app.data.safety.PlanAccessLogRepository
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.SafetyPlanRepository
import com.olive.app.data.safety.SharedSafetyPlan
import com.olive.app.data.safety.mergeSafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal data class SafetyPlansUiState(
    val plan: SafetyPlan? = null,
    /** Ticked and total steps of the user's own primary plan. Home keeps it while the plan itself is closed. */
    val ownProgress: Pair<Int, Int>? = null,
    val error: Int? = null,
    val sharingError: String? = null,
    val errorReason: Int? = null,
    val sharingSaved: Boolean = false,
    val saving: Int = 0,
    val syncing: Boolean = false,
    val loadingPlan: Boolean = true,
    val loadingAccess: Boolean = true,
    val consultations: List<SafetyConsultation> = emptyList(),
    val sharedPlans: List<SharedSafetyPlan> = emptyList(),
    val available: Boolean = true,
    val organization: OrganizationPlanView = OrganizationPlanView(),
)

/** What a staff member or administrator may see of the open plan. */
internal data class OrganizationPlanView(
    /** The section the server returned after it recorded the opening. Only this section is shown. */
    val section: String = "",
    val olderSections: List<String> = emptyList(),
    /** When an emergency read ends. The plan is read only while this is set. */
    val emergencyUntil: Long = 0L,
    /** The administrator is not assigned and must give a reason first. */
    val reasonNeeded: Boolean = false,
)

private const val EDIT_PAUSE_MS = 800L
private const val RETRY_MS = 5_000L
private const val EMERGENCY_READ_MS = 30 * 60_000L
private val requestLimit = 35.seconds

// The server records who opens which section before it returns the section, so this class never reads a saved copy.
internal class SessionOrganizationPlan(
    private val runtime: SessionRuntime,
    private val repository: () -> SafetyPlanRepository,
    private val state: () -> SafetyPlansUiState,
    private val update: ((SafetyPlansUiState) -> SafetyPlansUiState) -> Unit,
    private val authorized: () -> Boolean,
) {
    private val loads = Mutex()
    private val sends = Mutex()
    private var owner: String? = null
    private var wanted = ""
    private var visit = 0
    private var expiry: Job? = null
    private var nextSend: Job? = null

    /** Whether the signed in account opens plans through the server. */
    fun handles() = !runtime.localMode && runtime.state.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)

    private fun current(token: Int) = visit == token && owner != null && authorized() && handles()

    /**
     * Opens one section. The previous section is hidden until the server has recorded this opening.
     *
     * @param ownerUid Account that owns the plan.
     * @param key Plan field to open.
     * @param reason Reason typed by an administrator who is not assigned.
     */
    suspend fun show(ownerUid: String, key: String, reason: String?) {
        if (owner != ownerUid) {
            visit++
            owner = ownerUid
        }
        wanted = key
        update { it.copy(error = null, errorReason = null, organization = it.organization.copy(section = "")) }
        load(reason)
    }

    /** Loads the open section again after the server signalled a change. */
    fun refresh() {
        if (owner == null || !handles()) return
        runtime.scope.launch { load() }
        if (state().plan?.pending == true) send()
    }

    /** Sends an edit after a short pause, because each save is one line in the owner's list. */
    fun send(immediate: Boolean = false, pause: Long = EDIT_PAUSE_MS) {
        if (owner == null) return
        nextSend?.cancel()
        nextSend = runtime.scope.launch {
            if (!immediate) delay(pause.milliseconds)
            // A new edit cancels the pause above, but never a request that is already on its way.
            runtime.scope.launch { sendPending() }
        }
    }

    /** Sends the last edits before a consultation is completed. */
    suspend fun flush() {
        sendPending()
        check(state().plan?.pending != true)
    }

    /** Forgets the plan. Edits that were not sent yet are sent once more. */
    fun leave() {
        val unsent = state().plan?.takeIf { owner != null && it.pending && state().organization.emergencyUntil == 0L }
        visit++
        owner = null
        wanted = ""
        expiry?.cancel()
        nextSend?.cancel()
        update { it.copy(organization = OrganizationPlanView()) }
        val actor = runtime.coverAccountId ?: return
        if (unsent != null) runtime.scope.launch {
            try {
                if (runtime.coverAccountId == actor) withContext(Dispatchers.IO) { repository().syncChanges(unsent) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { // The person left, and the plan is not kept on this phone.
            }
        }
    }

    private suspend fun load(reason: String? = null): Boolean {
        val token = visit
        val ownerUid = owner ?: return false
        val key = wanted
        return loads.withLock {
            if (!current(token) || key != wanted) return@withLock false
            try {
                val opened = withTimeout(requestLimit) {
                    withContext(Dispatchers.IO) { repository().openSection(ownerUid, key, reason) }
                }
                if (!current(token)) return@withLock false
                update {
                    // Other sections stay only while they hold an edit that was not sent yet.
                    val base = it.plan?.let { plan ->
                        plan.copy(fields = plan.fields.filter { (name, field) -> name == key || field.mutationId != null })
                    } ?: opened.plan.copy(fields = emptyMap())
                    it.copy(
                        plan = mergeSafetyPlan(base, base, opened.plan, ownerEditing = false),
                        loadingPlan = false, error = null, errorReason = null,
                        organization = OrganizationPlanView(key, opened.olderSections, opened.emergencyUntil),
                    )
                }
                endEmergencyReadAt(opened.emergencyUntil, token)
                true
            } catch (failure: TimeoutCancellationException) {
                if (current(token)) fail(failure)
                false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (current(token) && !refused(failure)) fail(failure)
                false
            }
        }
    }

    /** Hides the plan when an emergency read ends. The server then asks for a reason again. */
    private fun endEmergencyReadAt(until: Long, token: Int) {
        expiry?.cancel()
        if (until == 0L) return
        expiry = runtime.scope.launch {
            // The phone's clock can be wrong, so the wait stays between one minute and the full time.
            delay((until - System.currentTimeMillis()).coerceIn(60_000L, EMERGENCY_READ_MS).milliseconds)
            runtime.scope.launch { if (!load() && current(token)) update { it.copy(plan = null) } }
        }
    }

    private suspend fun sendPending() {
        val token = visit
        sends.withLock {
            val sent = state().plan ?: return
            if (!current(token) || !sent.pending || state().organization.emergencyUntil > 0L) return
            update { it.copy(syncing = true) }
            try {
                val saved = withTimeout(requestLimit) {
                    withContext(Dispatchers.IO) { repository().syncChanges(sent) }
                }
                if (current(token)) update {
                    val visible = it.plan ?: sent
                    it.copy(plan = mergeSafetyPlan(visible, sent, saved, ownerEditing = false), error = null, errorReason = null)
                }
            } catch (failure: TimeoutCancellationException) {
                if (current(token)) retry(failure)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (current(token) && !refused(failure)) retry(failure)
            } finally {
                if (visit == token) update { it.copy(syncing = false) }
            }
        }
    }

    private fun retry(failure: Exception) {
        fail(failure)
        val invalid = (failure as? FirebaseFunctionsException)?.code == FirebaseFunctionsException.Code.INVALID_ARGUMENT
        if (!invalid) send(pause = RETRY_MS)
    }

    private fun fail(failure: Exception) = update {
        it.copy(loadingPlan = false, error = R.string.safety_sync_error, errorReason = errorReasonRes(failure))
    }

    /** Clears the plan when the server refuses it. Returns false for other failures, such as a lost connection. */
    private fun refused(failure: Exception): Boolean {
        if (failure !is FirebaseFunctionsException) return false
        val reason = (failure.details as? Map<*, *>)?.get("reason")
        val message = when {
            reason == "REASON_REQUIRED" -> null
            reason == "NO_OPEN_EMERGENCY" -> R.string.plan_access_no_emergency
            reason == "NO_PLAN" -> R.string.plan_access_no_plan
            failure.code == FirebaseFunctionsException.Code.PERMISSION_DENIED -> R.string.safety_access_revoked
            else -> return false
        }
        expiry?.cancel()
        update {
            it.copy(
                plan = null, loadingPlan = false, error = message, errorReason = null,
                organization = OrganizationPlanView(reasonNeeded = message == null),
            )
        }
        return true
    }
}

// Plan owners read who opened their own plan. The list is loaded when it is opened and is not stored on the phone.
internal class SessionPlanAccessLog(private val runtime: SessionRuntime, factory: () -> PlanAccessLogRepository) {
    private val repository by lazy(factory)

    /**
     * Loads the newest entries.
     *
     * @param count Highest number of entries to load.
     */
    suspend fun load(count: Int): List<PlanAccessEntry> = withContext(Dispatchers.IO) {
        repository.load(checkNotNull(runtime.coverAccountId), count)
    }

    /**
     * Watches for an administrator reading the plan during an emergency.
     *
     * @param onUpdate Called with the newest emergency read.
     * @return Function that stops watching, or null when this account has no list.
     */
    fun observeEmergencyRead(onUpdate: (PlanAccessEntry) -> Unit): (() -> Unit)? {
        val actor = runtime.coverAccountId ?: return null
        if (runtime.localMode || runtime.state.accountRole != AccountRole.USER) return null
        val listener = runCatching { repository.observeEmergencyRead(actor, onUpdate) }.getOrNull() ?: return null
        return { listener.remove() }
    }
}

/** Ticked and total steps of the primary plan. Contacts are people, not steps. */
internal fun SafetyPlan.primaryProgress(): Pair<Int, Int> {
    val steps = SAFETY_CHECKLIST_SECTIONS.filterNot { it == "contacts" }
        .flatMap { section -> fields["primary_$section"]?.let { readSafetyChecklist(it.value) }.orEmpty() }
    return steps.count { it.checked } to steps.size
}
