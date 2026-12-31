// Observes emergency alerts and sends the response actions.
package com.olive.app.ui.session

import android.content.Context
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.functions.FirebaseFunctions
import com.olive.app.R
import com.olive.app.data.location.AdminLocationRepository
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.safety.OpenedPlanCopy
import com.olive.app.data.safety.openEmergencyPlanCopy
import com.olive.app.security.*
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

internal data class EmergencyAlert(
    val id: String, val ownerUid: String, val ownerName: String,
    val createdAt: Long, val mediaId: String, val resolvedAt: Long = 0L,
)

// Owns the remote emergency operations. Compose only observes results and sends actions.
internal class EmergencyResponseController(private val context: Context) {
    /**
     * Starts observing alerts.
     *
     * @param onUpdate Runs with the latest alerts.
     * @param onError Runs when observing alerts fails.
     * @param onStale Runs when only cached data is available, so earlier alerts may be out of date.
     * @return Handle that stops alert observation when closed.
     */
    fun observeAlerts(
        onUpdate: (List<EmergencyAlert>) -> Unit,
        onError: (Throwable) -> Unit,
        onStale: () -> Unit = {},
    ): ChatSubscription {
        val listener = FirebaseFirestore.getInstance().collection("emergencyReports")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
                if (failure != null) onError(failure)
                if (snapshot != null && snapshot.metadata.isFromCache) {
                    onStale()
                } else if (snapshot != null) {
                    onUpdate(snapshot.documents.mapNotNull { doc ->
                        val owner = doc.getString("ownerUid") ?: return@mapNotNull null
                        EmergencyAlert(
                            doc.id, owner, doc.getString("ownerName") ?: owner,
                            doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                            doc.getString("mediaId").orEmpty(),
                            doc.getTimestamp("resolvedAt")?.toDate()?.time ?: 0L,
                        )
                    }.sortedByDescending { it.createdAt })
                }
            }
        return ChatSubscription { listener.remove() }
    }

    /**
     * Starts observing locations.
     *
     * @param onUpdate Runs with the latest locations.
     * @param onError Runs when observing locations fails.
     * @return Handle that stops location observation when closed.
     */
    fun observeLocations(
        onUpdate: (List<MapLocationPoint>) -> Unit,
        onError: (Throwable) -> Unit,
    ): ChatSubscription = AdminLocationRepository().observe(onUpdate, onError)

    /**
     * Sets resolved.
     */
    suspend fun setResolved(accountId: String?, alertId: String, resolved: Boolean) =
        call(accountId, alertId, if (resolved) "emergencyResolve" else "emergencyReopen")

    /** Takes the emergency, confirms it or hands it back. The server decides and refuses with a reason. */
    suspend fun respond(accountId: String?, alertId: String, action: EmergencyAction) =
        call(accountId, alertId, action.callable)

    /** Opens the safety plan copy that was sent with an open emergency. */
    suspend fun planCopy(accountId: String?, alertId: String): OpenedPlanCopy {
        check(accountId != null && FirebaseAuth.getInstance().currentUser?.uid == accountId) { "Sign in again to open this." }
        return openEmergencyPlanCopy(alertId)
    }

    private suspend fun call(accountId: String?, alertId: String, callable: String) {
        val user = FirebaseAuth.getInstance().currentUser
        check(accountId != null && user?.uid == accountId) { "Sign in again to resolve this request." }
        user.getIdToken(false).await()
        try {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            throw IllegalStateException(context.getString(R.string.emergency_report_device_verification_failed), failure)
        }
        check(FirebaseAuth.getInstance().currentUser?.uid == accountId) { "Sign in again to resolve this request." }
        FirebaseFunctions.getInstance("northamerica-northeast1")
            .getHttpsCallable(callable)
            .call(mapOf("id" to alertId)).await()
    }
}
