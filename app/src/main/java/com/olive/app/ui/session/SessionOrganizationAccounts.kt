// Loads staff and admin account details.
package com.olive.app.ui.session

import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.errors.errorReasonRes
import android.os.SystemClock
import androidx.compose.runtime.*
import com.olive.app.R
import com.olive.app.data.account.AccountCounts
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountDraft
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.account.AdminRepository
import com.olive.app.security.*
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.CancellationException

// Owns staff and administrator account workflows.
internal class OrganizationAccounts(private val runtime: SessionRuntime) {
    /**
     * Checks and saves the staff or admin organization profile.
     */
    fun saveOrganizationProfile(fullName: String, dob: String, email: String, phone: String) {
        with(runtime) {
            with(state) {
                val identity = pendingIdentity ?: return
                val repository = adminRepository ?: return
                if (fullName.isBlank() || !InputPolicy.validDob(dob) ||
                    !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
                ) {
                    failInput(runtime.application.getString(R.string.ui_full_name_a_valid_date_of_birth_and_a_real_email_are_required))
                    return
                }
                operations.runOperation(
                    runtime.application.getString(R.string.err_org_profile_finish),
                    failureFor = { runtime.application.errorWithReason(R.string.err_org_profile_finish, it) },
                ) { token ->
                    val updated = repository.completeOrganizationProfile(fullName.trim(), dob.trim(), email.trim(), phone.trim())
                    val saved = withContext(Dispatchers.IO) { store.enrollWithoutPin(identity, updated) }
                    if (epoch == token) {
                        enrollment = saved
                        appLock.allowSetup(saved.uid)
                        archivedConversationIds = withContext(Dispatchers.IO) { store.archivedConversationIds(saved.uid) }
                        restoredClosedConversationIds = withContext(Dispatchers.IO) { store.restoredClosedConversationIds(saved.uid) }
                        privateContactNotes = withContext(Dispatchers.IO) { store.privateContactNotes(saved.uid) }
                        profile = updated
                        pendingProfile = updated
                        accountRole = updated.role
                        coverUsername = updated.username
                        coverDob = updated.dob
                        coverFullName = updated.fullName
                        language = updated.language
                        screenHistory.clear()
                        screen = SessionScreen.Portal
                        if (updated.role == AccountRole.ADMIN) queueAdminRefresh()
                    }
                }
            }
        }
    }

    /**
     * Updates organization profile.
     */
    fun updateOrganizationProfile(fullName: String, dob: String, email: String, phone: String) {
        with(runtime) {
            with(state) {
                val device = enrollment ?: return
                val repository = adminRepository ?: return
                if (screen != SessionScreen.Portal || accountRole !in setOf(AccountRole.STAFF, AccountRole.ADMIN) || busy) return
                if (fullName.isBlank() || !InputPolicy.validDob(dob) ||
                    !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
                ) {
                    failInput(runtime.application.getString(R.string.ui_full_name_a_valid_date_of_birth_and_a_real_email_are_required))
                    return
                }
                operations.runOperation(
                    runtime.application.getString(R.string.err_org_profile_save),
                    failureFor = { runtime.application.errorWithReason(R.string.err_org_profile_save, it) },
                ) { token ->
                    val updated = repository.completeOrganizationProfile(fullName.trim(), dob.trim(), email.trim(), phone.trim())
                    withContext(Dispatchers.IO) { store.cacheProfile(device.uid, updated) }
                    if (epoch == token && screen == SessionScreen.Portal) {
                        profile = updated
                        pendingProfile = updated
                        coverDob = updated.dob
                        coverFullName = updated.fullName
                        message = runtime.application.getString(R.string.ui_profile_updated)
                    }
                }
            }
        }
    }

    /**
     * Refreshes admin summary.
     */
    fun refreshAdminSummary() = runtime.adminPreloader.summary(force = true)
    /**
     * Refreshes admin accounts.
     */
    fun refreshAdminAccounts() = runtime.adminPreloader.accounts(force = true, showLoading = true)
    /**
     * Refreshes admin staff.
     */
    fun refreshAdminStaff() = runtime.adminPreloader.staff(force = true, showLoading = true)

    /**
     * Start small independent reads after authentication. None of them lock the portal UI.
     */
    fun queueAdminRefresh() {
        val owner = runtime.coverAccountId ?: return
        val token = runtime.epoch
        runtime.scope.launch {
            while (runtime.state.busy && runtime.coverAccountId == owner && runtime.epoch == token) delay(50.milliseconds)
            if (runtime.coverAccountId == owner && runtime.epoch == token &&
                runtime.state.screen == SessionScreen.Portal && runtime.state.accountRole == AccountRole.ADMIN) {
                runtime.adminPreloader.preload()
                runtime.safety.observeAccess()
                runtime.safety.refreshConsultations(force = false)
            }
        }
    }

    /**
     * Shows the directory after an account change that already succeeded. A failed reload keeps that success and
     * says why the list is old.
     *
     * @param token Session epoch captured before the change.
     * @param done Sentence that reports the change.
     */
    private suspend fun showAccountChange(repository: AdminRepository, token: Long, done: String) {
        var reloadFailure: Throwable? = null
        val reloaded = try {
            withTimeout(20_000.milliseconds) {
                coroutineScope {
                    val rows = async { repository.accounts() }
                    val counts = async { repository.summary() }
                    rows.await() to counts.await()
                }
            }
        } catch (slow: TimeoutCancellationException) {
            reloadFailure = slow
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            reloadFailure = failure
            null
        }
        with(runtime) {
            // Apply the result only while the same organization portal is open.
            if (epoch != token || state.screen != SessionScreen.Portal) return
            if (reloaded != null) adminPreloader.adopt(reloaded.first, reloaded.second)
            state.message = if (reloadFailure == null) done else done + " " + application.getString(
                R.string.fb_roles_list_not_refreshed,
                application.getString(errorReasonRes(reloadFailure)),
            )
        }
    }

    /**
     * Creates managed account.
     *
     * @param onCreated Runs once the server has created the account.
     */
    /** Whether the create form must leave out the details only the person's own device may write. */
    suspend fun deviceOnlyProfileFields() = runtime.adminRepository?.deviceOnlyProfileFields() == true

    fun createManagedAccount(value: AdminAccountDraft, onCreated: () -> Unit = {}) {
        with(runtime) {
            with(state) {
                val repository = adminRepository ?: return
                if (accountRole != AccountRole.ADMIN || busy) return
                if (!InputPolicy.validUsername(value.username)) {
                    failInput(
                        runtime.application.getString(R.string.ui_use_8_24_letters_numbers_or_underscores_for_the_username)
                    )
                    return
                }
                val organization = value.role == AccountRole.STAFF || value.role == AccountRole.ADMIN
                if (organization != InputPolicy.reservedUsername(value.username)) {
                    failInput(
                        runtime.application.getString(
                            if (organization) R.string.err_username_prefix_required else R.string.err_username_reserved
                        )
                    )
                    return
                }
                if (!InputPolicy.passwordExcludesUsername(value.password, value.username)) {
                    failInput(runtime.application.getString(R.string.password_excludes_username))
                    return
                }
                if (!InputPolicy.validAccountPassword(value.password, value.username)) {
                    failInput(
                        runtime.application.getString(R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character)
                    )
                    return
                }
                operations.runOperation(
                    runtime.application.getString(R.string.err_account_create),
                    failureFor = { error ->
                        if ((error as? FirebaseFunctionsException)?.code == FirebaseFunctionsException.Code.ALREADY_EXISTS) {
                            runtime.application.getString(R.string.err_username_taken)
                        } else runtime.application.errorWithReason(R.string.err_account_create, error)
                    },
                    timeoutMessage = runtime.application.getString(
                        R.string.the_operation_timed_out_check_your_connection_and_retry_your_account_may_already_exist,
                    ),
                    // Room for the reload, which has its own limit, after the create's usual limit.
                    timeoutMillis = 50_000,
                ) { token ->
                    withTimeout(25_000.milliseconds) { repository.create(value) }
                    if (epoch == token) onCreated()
                    showAccountChange(
                        repository, token,
                        runtime.application.getString(
                            R.string.ui_value_account_created,
                            value.role.localizedTitle(ResourceText(runtime.application.resources))
                        ),
                    )
                }
            }
        }
    }

    /** Unlocks an account that is waiting to be erased. */
    fun restoreManagedAccount(value: AdminAccountSummary) {
        with(runtime) {
            with(state) {
                val repository = adminRepository ?: return
                if (accountRole != AccountRole.ADMIN || busy || value.eraseAt <= 0L) return
                operations.runOperation(
                    runtime.application.getString(R.string.err_account_restore),
                    timeoutMillis = 50_000,
                ) { token ->
                    withTimeout(25_000.milliseconds) { repository.restore(value.uid) }
                    showAccountChange(
                        repository, token,
                        runtime.application.getString(R.string.account_delete_restored, value.username),
                    )
                }
            }
        }
    }

    /**
     * Deletes managed account.
     *
     * @param typedUsername What the admin typed to confirm. The server checks it too.
     */
    fun deleteManagedAccount(value: AdminAccountSummary, typedUsername: String) {
        with(runtime) {
            with(state) {
                val repository = adminRepository ?: return
                if (accountRole != AccountRole.ADMIN || busy || value.protected || !confirmsUsername(typedUsername, value.username)) return
                operations.runOperation(
                    runtime.application.getString(R.string.err_account_delete),
                    failureFor = { accountDeletionError(runtime.application, it) },
                    // The server may work for nine minutes when the account has many files.
                    timeoutMillis = 545_000,
                    timeoutMessage = runtime.application.getString(R.string.account_delete_still_running),
                ) { token ->
                    val scheduled = repository.delete(value.uid, typedUsername)
                    showAccountChange(
                        repository, token,
                        runtime.application.getString(
                            if (scheduled) R.string.account_delete_scheduled else R.string.ui_value_was_deleted,
                            value.username,
                        ),
                    )
                }
            }
        }
    }
}

internal data class AdminPreloaderUiState(
    val foregroundLoads: Set<String> = emptySet(),
    val accountsCache: List<AdminAccountSummary>? = null,
    val staffCache: List<AdminAccountSummary>? = null,
    val loadingAccounts: Boolean = false,
    val loadingStaff: Boolean = false,
    val accountsError: Int? = null,
    val staffError: Int? = null,
    val accountsErrorReason: Int? = null,
    val staffErrorReason: Int? = null,
)

// In memory admin data belongs to one authenticated session, including legitimately empty results.
internal class AdminDataPreloader(private val runtime: SessionRuntime) {
    private enum class Dataset { Summary, Accounts, Staff }
    private val jobs = ConcurrentHashMap<Dataset, Job>()
    private val refreshedAt = ConcurrentHashMap<Dataset, Long>()
    private var owner: Pair<String, Long>? = null
    private val uiStateFlow = MutableStateFlow(AdminPreloaderUiState())
    val uiState: StateFlow<AdminPreloaderUiState> = uiStateFlow.asStateFlow()
    private var uiStateSnapshot by mutableStateOf(uiStateFlow.value)

    /**
     * Replaces the UI state flow value and the local state snapshot together.
     *
     * @param transform Function that computes the new state from the current one.
     */
    private inline fun updateUiState(transform: (AdminPreloaderUiState) -> AdminPreloaderUiState) {
        uiStateSnapshot = uiStateFlow.updateAndGet(transform)
    }

    private var foregroundLoads: Set<String>
        get() = uiStateSnapshot.foregroundLoads
        set(value) = updateUiState { it.copy(foregroundLoads = value) }
    private var accountsCache: List<AdminAccountSummary>?
        get() = uiStateSnapshot.accountsCache
        set(value) = updateUiState { it.copy(accountsCache = value) }
    private var staffCache: List<AdminAccountSummary>?
        get() = uiStateSnapshot.staffCache
        set(value) = updateUiState { it.copy(staffCache = value) }
    var loadingAccounts: Boolean
        get() = uiStateSnapshot.loadingAccounts
        private set(value) = updateUiState { it.copy(loadingAccounts = value) }
    var loadingStaff: Boolean
        get() = uiStateSnapshot.loadingStaff
        private set(value) = updateUiState { it.copy(loadingStaff = value) }
    var accountsError: Int?
        get() = uiStateSnapshot.accountsError
        private set(value) = updateUiState { it.copy(accountsError = value, accountsErrorReason = null) }
    var staffError: Int?
        get() = uiStateSnapshot.staffError
        private set(value) = updateUiState { it.copy(staffError = value, staffErrorReason = null) }
    val accountsErrorReason: Int? get() = uiStateSnapshot.accountsErrorReason
    val staffErrorReason: Int? get() = uiStateSnapshot.staffErrorReason
    /**
     * Returns the session.
     */
    private fun session() = runtime.coverAccountId?.let { it to runtime.epoch }
    /**
     * Computes authorized.
     *
     * @param token Session identity and epoch pair that must still match.
     */
    private fun authorized(token: Pair<String, Long>) = session() == token &&
        runtime.state.accountRole == AccountRole.ADMIN && runtime.state.screen == SessionScreen.Portal
    /**
     * Returns the owns cache.
     */
    private fun ownsCache() = owner == session() && runtime.state.accountRole == AccountRole.ADMIN
    val accounts get() = if (ownsCache() || owner == null && runtime.state.accountRole == AccountRole.ADMIN) accountsCache ?: runtime.state.adminAccounts else emptyList()
    val staff get() = if (ownsCache() || owner == null && runtime.state.accountRole == AccountRole.ADMIN) staffCache ?: runtime.state.adminAccounts.filter { it.role == AccountRole.STAFF } else emptyList()
    val accountsReady get() = ownsCache() && accountsCache != null
    val staffReady get() = ownsCache() && staffCache != null
    val showAccountsSkeleton get() = loadingAccounts && (!accountsReady || Dataset.Accounts.name in foregroundLoads)
    val showStaffSkeleton get() = loadingStaff && (!staffReady || Dataset.Staff.name in foregroundLoads)

    /**
     * Clears the admin data preloader.
     */
    fun clear() {
        jobs.values.toList().forEach(Job::cancel)
        jobs.clear()
        refreshedAt.clear()
        owner = null
        foregroundLoads = emptySet()
        accountsCache = null
        staffCache = null
        loadingAccounts = false
        loadingStaff = false
        accountsError = null
        staffError = null
        runtime.state.adminAccounts = emptyList()
        runtime.state.setAdminSummary("", AccountCounts())
    }

    /**
     * Starts loading the organization summary, accounts, and staff roster.
     */
    fun preload() {
        summary()
        accounts()
        staff()
    }
    /**
     * Loads the counts and summary displayed in the admin dashboard.
     */
    fun summary(force: Boolean = false) = load(Dataset.Summary, force)
    /**
     * Loads the organization account list.
     *
     * @param showLoading Whether to show the loading indicator during the load.
     */
    fun accounts(force: Boolean = false, showLoading: Boolean = false) = load(Dataset.Accounts, force, showLoading)
    /**
     * Loads the staff roster for the admin workspace.
     *
     * @param showLoading Whether the roster load shows the loading indicator.
     */
    fun staff(force: Boolean = false, showLoading: Boolean = false) = load(Dataset.Staff, force, showLoading)

    /**
     * A mutation replaces the directory immediately. Workload totals refresh independently.
     */
    fun adopt(rows: List<AdminAccountSummary>, counts: AccountCounts) {
        val token = session() ?: return
        if (!authorized(token)) return
        if (owner != token) clear()
        owner = token
        jobs.remove(Dataset.Accounts)?.cancel()
        jobs.remove(Dataset.Summary)?.cancel()
        accountsCache = rows
        runtime.state.adminAccounts = rows
        runtime.state.setAdminSummary(token.first, counts)
        loadingAccounts = false
        foregroundLoads = foregroundLoads - Dataset.Accounts.name
        accountsError = null
        refreshedAt[Dataset.Accounts] = SystemClock.elapsedRealtime()
        refreshedAt[Dataset.Summary] = SystemClock.elapsedRealtime()
        jobs.remove(Dataset.Staff)?.cancel()
        staff(force = true)
    }

    /**
     * Loads the admin data preloader.
     *
     * @param showLoading Whether the preloader shows the loading indicator.
     */
    private fun load(dataset: Dataset, force: Boolean, showLoading: Boolean = false) {
        val token = session() ?: return
        val repository = runtime.adminRepository ?: return
        if (!authorized(token)) return
        if (owner != token) { clear(); owner = token }
        if (jobs[dataset]?.isActive == true) {
            if (showLoading) foregroundLoads = foregroundLoads + dataset.name
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && refreshedAt[dataset]?.let { now - it < 90_000 } == true) return
        foregroundLoads = if (showLoading) foregroundLoads + dataset.name else foregroundLoads - dataset.name
        when (dataset) {
            Dataset.Accounts -> { loadingAccounts = true; accountsError = null }
            Dataset.Staff -> { loadingStaff = true; staffError = null }
            else -> Unit
        }
        val request = runtime.scope.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeout(25_000) {
                    when (dataset) {
                        Dataset.Summary -> repository.summary().let {
                            if (authorized(token)) runtime.state.setAdminSummary(token.first, it)
                        }
                        Dataset.Accounts -> repository.accounts().let {
                            if (authorized(token)) { accountsCache = it; runtime.state.adminAccounts = it }
                        }
                        Dataset.Staff -> repository.staffAccounts().let {
                            if (authorized(token)) staffCache = it
                        }
                    }
                }
                if (authorized(token)) refreshedAt[dataset] = SystemClock.elapsedRealtime()
            } catch (error: Exception) {
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                if (authorized(token)) when (dataset) {
                    Dataset.Accounts -> updateUiState {
                        it.copy(accountsError = R.string.err_accounts_load, accountsErrorReason = errorReasonRes(error))
                    }
                    Dataset.Staff -> updateUiState {
                        it.copy(staffError = R.string.err_staff_load, staffErrorReason = errorReasonRes(error))
                    }
                    Dataset.Summary -> runtime.state.message =
                        runtime.application.errorWithReason(R.string.err_summary_load, error)
                }
            } finally {
                if (jobs[dataset] === coroutineContext.job) {
                    jobs.remove(dataset)
                    foregroundLoads = foregroundLoads - dataset.name
                    if (dataset == Dataset.Accounts) loadingAccounts = false
                    if (dataset == Dataset.Staff) loadingStaff = false
                }
            }
        }
        jobs[dataset] = request
        request.start()
    }
}
