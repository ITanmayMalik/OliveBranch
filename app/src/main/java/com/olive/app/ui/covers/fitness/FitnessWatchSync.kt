// Sends today's goals and nutrition totals to a paired Wear OS watch.
package com.olive.app.ui.covers.fitness

import android.content.Context
import androidx.core.content.edit
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

internal object FitnessWatchSync {
    private var lastPublished = ""
    const val DAILY_DATA_PATH = "/olive/fitness/daily"
    const val WATCH_ACTIVITY_PATH = "/olive/fitness/watch-activity"
    const val ACCOUNT_SESSION_PATH = "/olive/account/session"
    const val SYNC_PREFERENCES = "fitness_watch_sync"
    const val ACTIVE_ACCOUNT_ID = "active_account_id"
    const val SESSION_ID = "sessionId"

    /**
     * Tells the paired watch which phone account owns future fitness readings.
     *
     * @param context Context used to read and write the watch sync preferences.
     */
    fun bindAccount(context: Context, accountId: String?) {
        val safeAccountId = accountId.orEmpty().trim()
        val prefs = context.getSharedPreferences(SYNC_PREFERENCES, Context.MODE_PRIVATE)
        if (prefs.getString(ACTIVE_ACCOUNT_ID, "") != safeAccountId || !prefs.contains(SESSION_ID)) {
            prefs.edit(commit = true) {
                if (safeAccountId.isBlank()) remove(ACTIVE_ACCOUNT_ID) else putString(ACTIVE_ACCOUNT_ID, safeAccountId)
                putString(SESSION_ID, java.util.UUID.randomUUID().toString())
                putLong("accountStartedAt", System.currentTimeMillis())
            }
        }
        val request = PutDataMapRequest.create(ACCOUNT_SESSION_PATH).apply {
            dataMap.putString(SESSION_ID, prefs.getString(SESSION_ID, "").orEmpty())
            dataMap.putLong("sessionStartedAt", prefs.getLong("accountStartedAt", 0L))
            dataMap.putBoolean("signedIn", safeAccountId.isNotBlank())
            dataMap.putString("accountId", safeAccountId)
            dataMap.putLong("updatedAt", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
    }

    /**
     * Sends the latest phone fitness summary to the paired Wear OS app.
     *
     * @param context Context used to read sync preferences and reach the watch.
     * @param snapshot Latest fitness snapshot to send to the watch.
     */
    @Synchronized fun publish(context: Context, accountId: String, snapshot: FitnessSnapshot) {
        if (accountId.isBlank() || accountId == "guest") return
        val prefs = context.getSharedPreferences(SYNC_PREFERENCES, Context.MODE_PRIVATE)
        if (prefs.getString(ACTIVE_ACCOUNT_ID, null) != accountId ||
            fitnessAuthenticatedUid() != accountId) return
        val nutrition = snapshot.nutrition
        val signature = "$accountId|${prefs.getString(SESSION_ID, "")}|${java.time.LocalDate.now()}|${snapshot.profile}|${snapshot.stepsToday}|$nutrition"
        if (signature == lastPublished) return
        lastPublished = signature
        val request = PutDataMapRequest.create(DAILY_DATA_PATH).apply {
            dataMap.putString("accountId", accountId)
            dataMap.putString(SESSION_ID, prefs.getString(SESSION_ID, "").orEmpty())
            dataMap.putString("date", java.time.LocalDate.now().toString())
            dataMap.putLong("updatedAt", System.currentTimeMillis())
            dataMap.putInt("phoneSteps", snapshot.stepsToday.coerceAtLeast(0))
            dataMap.putInt("stepGoal", snapshot.profile.stepGoal)
            dataMap.putInt("calorieGoal", snapshot.profile.calorieGoal)
            dataMap.putInt("proteinGoal", snapshot.profile.proteinGoal)
            dataMap.putInt("carbohydrateGoal", snapshot.profile.carbohydrateGoal)
            dataMap.putInt("fatGoal", snapshot.profile.fatGoal)
            dataMap.putFloat("calories", nutrition.calories.coerceAtLeast(0f))
            dataMap.putFloat("protein", nutrition.proteinGrams.coerceAtLeast(0f))
            dataMap.putFloat("carbohydrates", nutrition.carbohydrateGrams.coerceAtLeast(0f))
            dataMap.putFloat("fat", nutrition.fatGrams.coerceAtLeast(0f))
            dataMap.putFloat("fiber", nutrition.fiberGrams.coerceAtLeast(0f))
            dataMap.putFloat("sugar", nutrition.sugarGrams.coerceAtLeast(0f))
            dataMap.putFloat("sodium", nutrition.sodiumMilligrams.coerceAtLeast(0f))
        }.asPutDataRequest().setUrgent()

        Wearable.getDataClient(context).putDataItem(request).addOnFailureListener {
            synchronized(this) { if (lastPublished == signature) lastPublished = "" }
        }
    }
}
