// Records safe app activity for the account.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorReasonRes
import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.shared.failureText
import com.olive.app.ui.users.shared.navigation.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryLockedException
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.FieldChange
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.SettingsEvent
import com.olive.app.data.account.UserProfile
import com.olive.app.data.account.profileChanges
import com.olive.app.security.*
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock

// Owns activity records and history synchronization.
internal class SessionHistory(private val runtime: SessionRuntime) {
    private var loadedSession: Pair<String, Long>? = null
    private var loadVersion = 0
    var loadingUid by mutableStateOf<String?>(null)
        private set
    var failedUid by mutableStateOf<String?>(null)
        private set
    /**
     * Adds a non-sensitive settings action to private account history.
     */
    fun recordSettingsInteraction(area: String, action: String) {
        with(runtime) {
            with(state) {
                if (area == "Olive Branch") return
                val uid = enrollment?.uid ?: return
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        store.recordSettings(
                            uid,
                            SettingsEvent(area = area, action = action)
                        )
                        queueHistorySync()
                    }
                }
            }
        }
    }

    /**
     * Reloads local activity history and private notes for the current account.
     *
     * @param uid UID of the account whose history is reloaded.
     */
    fun refreshHistory(uid: String) {
        with(runtime) {
            with(state) {
                val version = ++loadVersion
                val loadEpoch = epoch
                loadingUid = if (loadedSession == (uid to loadEpoch)) null else uid
                failedUid = null
                scope.launch {
                    try {
                        val (histories, cleanupNeeded) = withContext(Dispatchers.IO) {
                            val purged = store.purgeExpiredPrivateEntries(uid)
                            Triple(store.settingsHistory(uid), store.triggerHistory(uid), store.privateEntries(uid)) to purged
                        }
                        if (enrollment?.uid == uid && epoch == loadEpoch && version == loadVersion) {
                            loadedSession = uid to loadEpoch
                            settingsHistory = histories.first.filter {
                                it.area != "Privacy" && (it.area != "Olive Branch" || it.changes.isNotEmpty())
                            }
                            privacyHistory = histories.first.filter { it.area == "Privacy" }
                            triggerHistory = histories.second
                            privateEntries = histories.third
                        }
                        if (cleanupNeeded) queueHistorySync()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (enrollment?.uid == uid && version == loadVersion) failedUid = uid
                    } finally {
                        if (version == loadVersion) loadingUid = null
                    }
                }
            }
        }
    }

    /**
     * Opens the private activity page with the requested history category selected.
     */
    fun showActivityCategory(value: ActivityCategory) {
        with(runtime) {
            with(state) {
                if (screen == SessionScreen.Safe) {
                    activityCategory = value
                    page = SafePage.Activity
                    message = null
                }
            }
        }
    }

    /**
     * Leaves a history category, or leaves the activity page when no category is open.
     */
    fun activityBack() {
        with(runtime) {
            with(state) {
                if (activityCategory != null) activityCategory = null else navigation.back()
            }
        }
    }

    /**
     * Downloads account activity, merges it with local records, and refreshes the selected history page.
     *
     * @param uid UID of the account whose cloud history is loaded.
     * @param username Username of the account whose history is loaded.
     */
    fun loadCloudHistory(uid: String, username: String) {
        with(runtime) {
            scope.launch {
                // Paint the local cover first. Cloud reconciliation does not belong on the launch critical path.
                delay(1_000.milliseconds)
                val identity = AccountIdentity(uid, username)
                // Messaging registration failing must never block the existing profile/history sync path.
                runCatching { messaging.registerMessagingIdentity(identity) }
                runCatching {
                    accounts.profile(identity) // Reading once upgrades the existing profile object to readable JSON.
                    val records = accounts.historyRecords(identity)
                    withContext(Dispatchers.IO) { store.mergeHistory(uid, records) }
                    refreshHistory(uid)
                }
                queueHistorySync()
            }
        }
    }

    /**
     * Starts a background upload when local history has not reached the cloud yet.
     */
    fun queueHistorySync() {
        with(runtime) {
            with(state) {
                if (localMode || enrollment == null) return
                historySyncJob?.cancel()
                val uid = enrollment!!.uid
                val username = coverUsername
                historySyncJob = scope.launch {
                    delay(750.milliseconds)
                    historySyncMutex.withLock {
                        // Keep syncing only while the same account remains signed in.
                        while (enrollment?.uid == uid) {
                            val pending = withContext(Dispatchers.IO) { store.pendingHistory(uid) }
                            if (pending.isEmpty()) break
                            // A locked entry stays pending without holding back the records after it.
                            var locked = false
                            for (record in pending) {
                                // Turn an unexpected queue history sync failure into a readable message.
                                try {
                                    accounts.saveHistoryRecord(
                                        AccountIdentity(uid, username),
                                        record
                                    )
                                    withContext(Dispatchers.IO) {
                                        store.markHistorySynced(
                                            uid,
                                            record
                                        )
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: PrivateEntryLockedException) {
                                    locked = true
                                } catch (_: Exception) { // Local history is already saved, so a failed cloud copy waits for the next refresh.
                                    return@withLock
                                }
                            }
                            if (locked) break
                        }
                    }
                }
            }
        }
    }
}
