// Loads and sends chat messages.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorReasonRes
import com.olive.app.data.errors.errorWithReason
import kotlin.time.Duration.Companion.milliseconds

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.R
import androidx.core.content.edit
import com.olive.app.security.*
import com.olive.app.notification.LocalNotificationEventHandler
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.network.hasValidatedInternetConnection
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountPolicy
import com.olive.app.data.account.AccountRole
import com.olive.app.security.InputPolicy
import com.olive.app.data.account.UserProfile
import com.olive.app.data.account.openedWith
import com.olive.app.data.messaging.MessageSendWorker
import com.olive.app.data.messaging.MessagingRepository
import com.olive.app.ui.shared.ResourceText
import com.olive.app.ui.shared.localizedTitle
import com.olive.app.ui.users.shared.navigation.CredentialFieldError
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen


// Connects account messaging and manages live subscriptions.
private const val OLDER_ACCOUNT = "older account"

internal class SessionMessaging(private val runtime: SessionRuntime) {
    private var identityCheck: Job? = null
    private var listenerGeneration = 0L
    private var rowsOwner: String? = null
    private var preparedSupportUid: String? = null
    var serverConversationIndexLoaded by mutableStateOf(false)
        private set
    var loadingIndex by mutableStateOf(false)
        private set
    private var waitingForSocial = false
    private var waitingForConversations = false
    private var indexLoadTimeout: Job? = null

    /**
     * Updates index loading.
     */
    private fun updateIndexLoading() {
        loadingIndex = waitingForSocial || waitingForConversations
    }
    private var cacheIndexUpdate: Job? = null
    /** The open account's invite, kept in memory only. */
    val friendInvites = FriendInviteCache({ runtime.scope })

    /**
     * Checks whether the current screen can keep messaging listeners active.
     *
     * @return True when the Safe App is open or a staff or admin account is in its portal. Listeners that were
     * already running also stay current behind the app lock, which shows none of their data.
     */
    private fun messagingScreenActive() = with(runtime.state) {
        screen == SessionScreen.Safe || screen == SessionScreen.Locked ||
                (screen == SessionScreen.Portal && accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN))
    }
    /**
     * Starts the account's friend and conversation listeners once the current screen may show messages.
     *
     * @param showFeedback Whether to show feedback.
     */
    fun ensureMessagingObservation(showFeedback: Boolean = false) {
        with(runtime) {
            with(state) {
                if (socialSubscription != null || identityCheck?.isActive == true || messagingBusy) return
                startMessaging(showFeedback)
            }
        }
    }

    /**
     * Starts friend and chat listeners for the signed in account.
     *
     * @param showFeedback Whether to show feedback.
     */
    fun startMessaging(showFeedback: Boolean = true) {
        with(runtime) {
            with(state) {
                val repository = messagingRepository
                val device = enrollment
                stopMessaging(
                    clearRows = device == null || device.uid != rowsOwner,
                    // The invite cache checks its own account, so an early lookup survives the first start.
                    keepInvite = device != null,
                )
                if (repository == null || device == null) {
                    if (showFeedback) message =
                        runtime.application.getString(R.string.messaging_needs_a_firebase_connected_build)
                    return
                }
                rowsOwner = device.uid
                val indexGeneration = listenerGeneration
                // A saved local account can outlive Firebase's login. Reconnect it before touching private friend data.
                val expectedUsername = InputPolicy.username(coverUsername)
                if (accounts.authenticatedUid() != device.uid || accounts.authenticatedUsername() != expectedUsername) {
                    messagingNeedsReconnect = true
                    messagingBusy = false
                    if (showFeedback) message =
                        runtime.application.getString(R.string.ui_enter_your_account_password_to_reconnect_friends_and_messages)
                    return
                }
                val online = hasValidatedInternetConnection(application)
                waitingForSocial = online
                waitingForConversations = online
                updateIndexLoading()
                val token = epoch
                scope.launch {
                    val cached = withContext(Dispatchers.IO) { chatCache.conversations(device.uid) }
                    if (indexGeneration == listenerGeneration && enrollment?.uid == device.uid &&
                        !serverConversationIndexLoaded && conversations.isEmpty()) {
                        conversations = cached
                    }
                }
                /**
                 * Checks whether current listener.
                 *
                 * @return True when is current listener.
                 */
                fun isCurrentListener() = indexGeneration == listenerGeneration && epoch == token &&
                    enrollment?.uid == device.uid && accounts.authenticatedUid() == device.uid
                identityCheck = scope.launch {
                    val role = try {
                        accounts.authenticatedRole()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null // An offline device can still use its own cached chats.
                    }
                    if (!isCurrentListener()) return@launch
                    if (device.role != accountRole || (role != null && role != device.role)) {
                        stopMessaging()
                        messagingNeedsReconnect = true
                        message = application.getString(
                            R.string.ui_this_account_is_registered_as_value_select_that_account_type_to_s,
                            (role ?: device.role).localizedTitle(ResourceText(application.resources)),
                        )
                        return@launch
                    }
                    val identity = AccountIdentity(device.uid, coverUsername)
                    // Organization accounts stay in the portal, so keep their notification listener
                    // active while the message list listener drives unread badges on the dashboard.
                    LocalNotificationEventHandler.start(application)
                    indexLoadTimeout = scope.launch {
                        delay(10_000.milliseconds)
                        if (isCurrentListener() && loadingIndex) {
                            waitingForConversations = false
                            updateIndexLoading()
                        }
                    }
                    if (showFeedback) message = null
                    observeConversations(device.uid, ::isCurrentListener)
                    // The screen's own list can be empty or old, so this one is kept apart. An empty list ends all sharing.
                    var friendsConfirmed = false
                    var latestFriends = emptyList<com.olive.app.data.messaging.Friend>()
                    socialSubscription = repository.observeSocial(device.uid, { social ->
                        latestFriends = social.friends
                        if (isCurrentListener() && friendsConfirmed) connections.friendsChanged(device.uid, social.friends)
                        if (isCurrentListener() && messagingScreenActive()) {
                            friends = social.friends
                            incomingFriendRequests = social.incoming.filter { it.recipientUid == device.uid }
                            outgoingFriendRequests = social.outgoing.filter { it.senderUid == device.uid }
                            waitingForSocial = false
                            updateIndexLoading()
                        }
                    }, { error ->
                        if (isCurrentListener()) {
                            waitingForSocial = false
                            updateIndexLoading()
                        }
                        if (isCurrentListener() && messagingScreenActive() && (showFeedback || page == SafePage.Messages)) {
                            message = application.errorWithReason(R.string.fb_errchat_load_friends, repository.lastListenerError)
                        }
                    }, {
                        friendsConfirmed = true
                        if (isCurrentListener()) {
                            connections.friendsChanged(device.uid, latestFriends)
                            waitingForSocial = false
                            updateIndexLoading()
                        }
                    })
                    scope.launch {
                        try {
                            registerMessagingIdentity(identity)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            android.util.Log.w("OliveMessaging", "Messaging key registration failed", error)
                        }
                    }
                    if (preparedSupportUid != device.uid) scope.launch {
                        try {
                            repository.prepareSupportTickets()
                            if (isCurrentListener()) preparedSupportUid = device.uid
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            android.util.Log.w("OliveMessaging", "Ticket maintenance failed", error)
                        }
                    }
                }
            }
        }
    }

    /**
     * Rebuilds messaging listeners after the account or network connection changes.
     *
     * @param password Password used to reconnect messaging.
     * @param onConnected Runs after messaging reconnects.
     */
    fun reconnectMessaging(password: String, onConnected: () -> Unit = {}) {
        with(runtime) {
            with(state) {
                val device = enrollment ?: return
                if (localMode || messagingBusy || password.isBlank() || !messagingScreenActive()) return
                val token = epoch
                messagingBusy = true
                message = null
                scope.launch {
                    var connected = false
                    // Turn an unexpected reconnect messaging failure into a readable message.
                    try {
                        val identity = accounts.authenticate(coverUsername, password, accountRole)
                        check(identity.uid == device.uid) { OLDER_ACCOUNT }
                        connected = true
                        messagingNeedsReconnect = false
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) { // Keep the social screen open and offer account reconnection when messaging setup fails.
                        if (epoch == token) {
                            messagingNeedsReconnect = true
                            message = when {
                                error is FirebaseAuthInvalidCredentialsException ->
                                    application.getString(R.string.fb_errchat_wrong_password)
                                error.message == OLDER_ACCOUNT ->
                                    application.getString(R.string.fb_errchat_older_account)
                                else -> application.errorWithReason(R.string.fb_errchat_reconnect, error)
                            }
                        }
                    } finally {
                        if (epoch == token) messagingBusy = false
                    }
                    if (connected && epoch == token && messagingScreenActive()) {
                        onConnected()
                        startMessaging(showFeedback = true)
                    }
                }
            }
        }
    }

    /**
     * Watches all conversations, including tickets for accounts without friends.
     *
     * @param ownerUid UID of the account that owns the conversation list.
     * @param isCurrent Returns whether this listener is still the current one.
     */
    private fun observeConversations(ownerUid: String, isCurrent: () -> Boolean) {
        with(runtime) {
            with(state) {
                conversationSubscription?.close()
                conversationSubscription =
                    messagingRepository?.observeConversations(ownerUid, { rows ->
                        // Update the list only while the same messaging screen is still open.
                        if (isCurrent() && messagingScreenActive()) {
                            if (conversationLoadFailed) message = null
                            conversationLoadFailed = false
                            conversations = rows
                            conversationActions.flushHeld(rows)
                            activeConversation?.let { active ->
                                rows.firstOrNull { it.id == active.id }?.let { updated ->
                                    if (active.closedAt == 0L && updated.closedAt > 0L) {
                                        conversationActions.closeConversation()
                                    } else if (active.participantIds != updated.participantIds) {
                                        messageSubscription?.close()
                                        messageSubscription = null
                                        activeConversation = updated
                                        conversationActions.openConversation(updated, preserveMessages = true)
                                    } else {
                                        activeConversation = updated
                                        conversationActions.markConversationRead(updated)
                                        if (messageSubscription == null && !messagingBusy &&
                                            active.updatedAt != updated.updatedAt) {
                                            conversationActions.openConversation(updated)
                                        }
                                    }
                                }
                            }
                        }
                    }, { error ->
                        if (isCurrent()) {
                            waitingForConversations = false
                            updateIndexLoading()
                            conversationLoadFailed = true
                            message = application.errorWithReason(
                                R.string.fb_errchat_load_chats, messagingRepository?.lastListenerError,
                            )
                        }
                    }, { serverRows ->
                        if (!isCurrent()) return@observeConversations
                        serverConversationIndexLoaded = true
                        waitingForConversations = false
                        updateIndexLoading()
                        val visibleIds = serverRows.mapTo(mutableSetOf(), ChatConversation::id)
                        activeConversation?.takeIf { it.id !in visibleIds }?.let {
                            conversationActions.closeConversation()
                        }
                        archivedConversationIds = archivedConversationIds.intersect(visibleIds)
                        restoredClosedConversationIds = restoredClosedConversationIds.intersect(visibleIds)
                        val previousUpdate = cacheIndexUpdate
                        cacheIndexUpdate = scope.launch {
                            previousUpdate?.join()
                            withContext(Dispatchers.IO) {
                                chatCache.replaceIndex(ownerUid, serverRows, System.currentTimeMillis())
                                store.retainConversationPreferences(ownerUid, visibleIds)
                            }
                        }
                    })
            }
        }
    }

    /**
     * Runs one messaging change and shows a readable Firebase error if it fails.
     *
     * @param failure Exception that caused the change to fail.
     * @param block Suspending change to run.
     */
    fun runMessagingAction(
        failure: String,
        block: suspend (MessagingRepository, DeviceEnrollment, Long) -> Unit
    ) {
        with(runtime) {
            with(state) {
                val repository = messagingRepository ?: run {
                    message =
                        runtime.application.getString(R.string.messaging_needs_a_firebase_connected_build)
                    return
                }
                val device = enrollment ?: return
                if (messagingBusy || messagingNeedsReconnect || identityCheck?.isActive == true ||
                    !messagingScreenActive()) return
                if (accounts.authenticatedUid() != device.uid) {
                    stopMessaging()
                    messagingNeedsReconnect = true
                    message = application.getString(R.string.ui_enter_your_account_password_to_reconnect_friends_and_messages)
                    return
                }
                val token = epoch
                messagingBusy = true
                message = null
                scope.launch {
                    // Use the fallback when run messaging action is unavailable.
                    try {
                        block(repository, device, token)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        // Show the result only if the same account is still signed in.
                        if (epoch == token && enrollment?.uid == device.uid) {
                            // Chinese sentences end with a wide full stop, so they need no space.
                            message = failure + (if (failure.endsWith('\u3002')) "" else " ") +
                                application.getString(errorReasonRes(error))
                        }
                    } finally {
                        if (epoch == token && enrollment?.uid == device.uid) messagingBusy = false
                    }
                }
            }
        }
    }

    /**
     * Removes friend and conversation listeners when messaging is no longer needed.
     *
     * @param clearRows Whether to empty the lists on screen.
     * @param keepInvite Whether listeners are only restarting, so the invite may stay in memory.
     */
    fun stopMessaging(clearRows: Boolean = true, keepInvite: Boolean = false) {
        if (!keepInvite) friendInvites.clear()
        listenerGeneration++
        if (clearRows) rowsOwner = null
        identityCheck?.cancel()
        identityCheck = null
        indexLoadTimeout?.cancel()
        indexLoadTimeout = null
        serverConversationIndexLoaded = false
        waitingForSocial = false
        waitingForConversations = false
        updateIndexLoading()
        runtime.conversationActions.stopKeyObservation()
        with(runtime) {
            with(state) {
                socialSubscription?.close()
                socialSubscription = null
                conversationSubscription?.close()
                conversationSubscription = null
                messageSubscription?.close()
                messageSubscription = null
                activeRoomKey = null
                clearMessaging(clearRows)
            }
        }
    }

    /**
     * Registers messaging identity for session messaging.
     *
     * @param identity Signed-in account identity to register for messaging.
     */
    suspend fun registerMessagingIdentity(identity: AccountIdentity) {
        with(runtime) {
            check(accounts.authenticatedUid() == identity.uid)
            val publicKey = withContext(Dispatchers.Default) { KeyManager.getOrCreatePublicKey() }
            check(accounts.authenticatedUid() == identity.uid)
            val marker = messagingIdentityMarker(identity, publicKey.encoded)
            val savedMarker = cloudState.getString("registered_identity", null)
            if (verifiedMessagingIdentityMarker == marker &&
                !shouldRegisterMessagingIdentity(savedMarker, identity, publicKey.encoded)
            ) return
            // First, so the server knows that this chat key and this phone are one device.
            if (!localMode) runCatching { withTimeoutOrNull(5_000) { accountDevices.report(registerOnly = true) } }
                .onFailure { if (it is CancellationException) throw it }
            messagingRepository?.registerUser(identity, publicKey)
            cloudState.edit { putString("registered_identity", marker) }
            verifiedMessagingIdentityMarker = marker
        }
    }

    /**
     * Reconnects device notifications to the conversations visible to the current account.
     */
    fun syncLocalNotificationHandler() {
        with(runtime) {
            val device = enrollment ?: return
            if (localMode) return
            if (accounts.authenticatedUid() == device.uid)
                LocalNotificationEventHandler.start(application)
        }
    }
}

// Checks credentials, loads the account, and opens the next screen.

internal class SessionAccountSignIn(private val runtime: SessionRuntime) {
    /**
     * Session account sign in. Authenticates the account.
     *
     * @param username Username entered for sign in.
     * @param password Password entered for sign in.
     */
    fun authenticate(username: String, password: String, create: Boolean) {
        if (!canStart()) return
        if (!credentialsAreValid(username, password, create)) return

        val needsDeviceConfirmation = runtime.opaqueRecoveryRepository != null
        val timeoutMessage = runtime.application.getString(
            if (create) R.string.the_operation_timed_out_check_your_connection_and_retry_your_account_may_already_exist
            else R.string.the_operation_timed_out_check_your_connection_and_retry,
        )
        runtime.operations.runOperation(
            runtime.application.getString(if (create) R.string.err_create_account else R.string.err_sign_in),
            timeoutMillis = if (needsDeviceConfirmation) 120_000 else 25_000,
            timeoutMessage = timeoutMessage,
            failureFor = { signInFailure(it, create) },
        ) { sessionVersion ->
            val creatingIdentity = create && runtime.pendingIdentity?.username != InputPolicy.username(username)
            val identity = try {
                if (creatingIdentity) {
                    runtime.accounts.create(username, password, runtime.state.accountRole)
                } else {
                    runtime.accounts.authenticate(username, password, runtime.state.accountRole)
                }
            } catch (failure: Exception) {
                if (!showCredentialFailure(failure, creatingIdentity, sessionVersion)) throw failure
                return@runOperation
            }
            if (runtime.epoch != sessionVersion) return@runOperation
            if (creatingIdentity) runtime.pendingIdentity = identity

            if (!runtime.localMode) {
                com.olive.app.data.account.ThisDevice.setReconnectNeeded(runtime.application, null)
                runtime.scope.launch { runCatching { runtime.accountDevices.report(registerOnly = create) } }
            }

            // A new account has no profile to download yet.
            var profile = if (creatingIdentity) null else loadProfile(identity)
            if (runtime.epoch != sessionVersion) return@runOperation
            if (!validateAccountRole(profile, create)) return@runOperation

            runtime.pendingIdentity = identity
            runtime.pendingProfile = profile
            if (needsDeviceConfirmation) {
                val setupRequired = create || profile == null ||
                    (runtime.state.accountRole == AccountRole.USER && AccountPolicy.personalProfileNeedsSetup(profile))
                try {
                    runtime.passwordRecovery.enrollAfterAuthentication(identity.uid, password, sessionVersion, setupRequired)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (setupRequired) {
                        if (runtime.epoch == sessionVersion) {
                            runtime.state.failInput(runtime.passwordRecovery.passwordRecoveryFailure(failure))
                        }
                        return@runOperation
                    }
                    // Existing accounts can sign in even when a legacy key cannot be migrated on this device.
                }
                if (runtime.epoch != sessionVersion) return@runOperation
                // On a new phone the key is restored only now, so the first download had no private details.
                if (profile?.privateLocked == true) {
                    profile = reloadLockedProfile(identity) ?: profile
                    if (runtime.epoch != sessionVersion) return@runOperation
                    runtime.pendingProfile = profile
                }
            }
            openNextScreen(identity, profile)
        }
    }

    /**
     * Stops a second sign in request while the first request is still running.
     *
     * @return True when can start.
     */
    private fun canStart(): Boolean {
        val state = runtime.state
        return !state.busy && runtime.enrollment == null &&
            state.screen in setOf(SessionScreen.NewCredentials, SessionScreen.ReturningCredentials)
    }

    /**
     * Check the form before sending credentials to the account repository.
     *
     * @param username Username entered in the sign in form.
     * @param password Password entered in the sign in form.
     * @return True when the form passes validation.
     */
    private fun credentialsAreValid(username: String, password: String, create: Boolean): Boolean {
        val state = runtime.state
        state.credentialFieldError = null
        val organizationEmail = state.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN) && '@' in username
        val validUsername = if (create) {
            InputPolicy.validUsername(username)
        } else {
            InputPolicy.validExistingUsername(username)
        }
        if (!organizationEmail && !validUsername) {
            state.credentialFieldError = CredentialFieldError.InvalidUsername
            state.failInput(
                runtime.application.getString(if (create) R.string.err_username_new else R.string.err_username_existing)
            )
            return false
        }
        if (create && InputPolicy.reservedUsername(username)) {
            state.credentialFieldError = CredentialFieldError.InvalidUsername
            state.failInput(runtime.application.getString(R.string.err_username_reserved))
            return false
        }
        if (create && !InputPolicy.passwordExcludesUsername(password, username)) {
            state.failInput(runtime.application.getString(R.string.password_excludes_username))
            return false
        }
        if (create && !InputPolicy.validAccountPassword(password, username)) {
            state.credentialFieldError = CredentialFieldError.InvalidPassword
            state.failInput(runtime.application.getString(R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character))
            return false
        }
        if (password.isEmpty()) {
            state.credentialFieldError = CredentialFieldError.IncorrectPassword
            state.failInput(runtime.application.getString(R.string.err_password_missing))
            return false
        }
        return true
    }

    /**
     * Says why sign in or account setup stopped, for every failure that is not about the username or password.
     *
     * @param failure Exception from the sign in attempt.
     */
    private fun signInFailure(failure: Exception, create: Boolean): String =
        if (failure.message?.contains("different account type") == true) {
            // Reached only after the right password, so this reveals nothing to a stranger.
            runtime.application.getString(R.string.err_account_type)
        } else {
            runtime.application.errorWithReason(
                if (create) R.string.err_create_account else R.string.err_sign_in,
                failure,
            )
        }

    /**
     * Shows a taken username or a wrong login on the form. Other failures go to [signInFailure].
     *
     * A wrong password, a missing account and a disabled account all read the same, so nobody can test for accounts.
     *
     * @param failure Exception from the sign in attempt.
     * @return True when the failure should be shown as a credential error.
     */
    private fun showCredentialFailure(failure: Exception, create: Boolean, sessionVersion: Long): Boolean {
        val details = failure.message.orEmpty()
        val usernameUnavailable = create && (
            failure is FirebaseAuthUserCollisionException ||
                (failure is FirebaseFunctionsException &&
                    (failure.code == FirebaseFunctionsException.Code.ALREADY_EXISTS ||
                        (failure.code == FirebaseFunctionsException.Code.INVALID_ARGUMENT &&
                            details == "Choose another username."))) ||
                (failure is IllegalStateException && details.contains("unavailable", ignoreCase = true))
            )
        val incorrectLogin = !create && (
            failure is FirebaseAuthInvalidCredentialsException ||
                failure is FirebaseAuthInvalidUserException ||
                (failure is FirebaseFunctionsException && failure.code in setOf(
                    FirebaseFunctionsException.Code.NOT_FOUND,
                    FirebaseFunctionsException.Code.PERMISSION_DENIED,
                )) ||
                details.contains("sign-in failed", ignoreCase = true)
            )
        if (!usernameUnavailable && !incorrectLogin) return false
        // Ignore a sign in result after the session has been cancelled or replaced.
        if (runtime.epoch == sessionVersion) {
            runtime.state.credentialFieldError = if (usernameUnavailable) {
                CredentialFieldError.UsernameTaken
            } else {
                CredentialFieldError.IncorrectPassword
            }
            runtime.state.failInput(
                runtime.application.getString(
                    if (usernameUnavailable) R.string.err_username_taken else R.string.err_login_mismatch
                )
            )
        }
        return true
    }

    /**
     * Loads the signed in profile before choosing the next screen.
     *
     * @param identity Signed-in account identity whose profile is loaded.
     */
    private suspend fun loadProfile(identity: AccountIdentity): UserProfile? {
        val remote = runtime.accounts.profile(identity)
        return withContext(Dispatchers.IO) {
            if (runtime.store.pendingSync(identity.uid)) runtime.store.profile(identity.uid).openedWith(remote)
            // The account never holds the secret word, so signing in again uses the one chosen on this phone.
            else remote?.takeIf { it.role == AccountRole.USER && it.triggerHash.isBlank() }
                ?.copy(triggerHash = runtime.store.savedTrigger(identity.uid)) ?: remote
        }
    }

    /** Downloads the profile again, or returns null when that fails, so that sign in goes on. */
    private suspend fun reloadLockedProfile(identity: AccountIdentity): UserProfile? = try {
        withTimeoutOrNull(10_000) { loadProfile(identity) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /**
     * Reject organization accounts that were never provisioned and accounts opened under the wrong role.
     *
     * @param profile Profile to validate, or null when none was loaded.
     * @return True when the account role is valid for this sign in.
     */
    private fun validateAccountRole(profile: UserProfile?, create: Boolean): Boolean {
        val chosenRole = runtime.state.accountRole
        if (profile == null && !create && chosenRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)) {
            runtime.accounts.signOut()
            runtime.state.failInput(
                runtime.application.getString(
                    R.string.ui_this_value_account_has_not_been_provisioned_by_an_administrator,
                    chosenRole.localizedTitle(ResourceText(runtime.application.resources)),
                )
            )
            return false
        }
        if (profile != null && profile.role != chosenRole) {
            runtime.accounts.signOut()
            runtime.state.failInput(
                runtime.application.getString(
                    R.string.ui_this_account_is_registered_as_value_select_that_account_type_to_s,
                    profile.role.localizedTitle(ResourceText(runtime.application.resources)),
                )
            )
            return false
        }
        return true
    }

    /**
     * Opens setup, the cover, or the role portal after sign in succeeds.
     *
     * @param identity Signed-in account identity to route.
     * @param profile Profile used to choose the next screen, or null when none was loaded.
     */
    private suspend fun openNextScreen(identity: AccountIdentity, profile: UserProfile?) {
        if (profile != null && profile.role == AccountRole.SAFE_CONTACT &&
            AccountPolicy.personalProfileNeedsSetup(profile)
        ) {
            runtime.navigation.openScreen(SessionScreen.ProfileSetup)
            return
        }
        if (profile != null && profile.role in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
            AccountPolicy.organizationProfileNeedsSetup(profile)
        ) {
            runtime.navigation.openScreen(SessionScreen.OrganizationProfileSetup)
            return
        }
        if (profile != null && profile.role != AccountRole.USER) {
            openReturningNonUser(identity, profile)
            return
        }
        val nextScreen = when {
            profile == null || AccountPolicy.personalProfileNeedsSetup(profile) -> SessionScreen.ProfileSetup
            profile.triggerHash.isBlank() -> SessionScreen.TriggerSetup
            else -> SessionScreen.DevicePin
        }
        runtime.navigation.openScreen(nextScreen)
    }

    /**
     * Safe contacts enter the safe app. Staff and admins enter their separate portal.
     *
     * @param identity Signed-in account identity to route.
     * @param profile Profile that determines the destination screen.
     */
    private suspend fun openReturningNonUser(identity: AccountIdentity, profile: UserProfile) {
        val enrolled = withContext(Dispatchers.IO) { runtime.store.enrollWithoutPin(identity, profile) }
        runtime.enrollment = enrolled
        runtime.appLock.allowSetup(enrolled.uid)
        val state = runtime.state
        state.archivedConversationIds = withContext(Dispatchers.IO) {
            runtime.store.archivedConversationIds(enrolled.uid)
        }
        state.restoredClosedConversationIds = withContext(Dispatchers.IO) {
            runtime.store.restoredClosedConversationIds(enrolled.uid)
        }
        state.privateContactNotes = withContext(Dispatchers.IO) {
            runtime.store.privateContactNotes(enrolled.uid)
        }
        state.profile = profile
        state.coverUsername = profile.username
        state.coverDob = profile.dob
        state.coverFullName = profile.fullName
        state.accountRole = profile.role
        state.language = profile.language
        state.deliveryAddress = profile.address
        runtime.screenHistory.clear()
        runtime.safePageHistory.clear()
        // Safe contacts open their own dashboard instead of a discreet cover.
        if (profile.role == AccountRole.SAFE_CONTACT) {
            state.page = SafePage.Home
            state.screen = SessionScreen.Safe
            runtime.history.refreshHistory(enrolled.uid)
        } else {
            state.screen = SessionScreen.Portal
            if (profile.role == AccountRole.ADMIN) runtime.organization.queueAdminRefresh()
        }
        if (!runtime.localMode) {
            MessageSendWorker.enqueuePending(runtime.application, enrolled.uid)
            runtime.accountSession.watchAccountChanges(identity)
        }
    }
}
