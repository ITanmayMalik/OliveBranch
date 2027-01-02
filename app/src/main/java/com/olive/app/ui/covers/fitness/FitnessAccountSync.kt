package com.olive.app.ui.covers.fitness

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.work.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.olive.app.data.account.AccountSyncRepository
import com.olive.app.data.network.nonNegativeFloat
import com.olive.app.data.network.sha256Hex
import com.olive.app.data.safety.signedInKeys
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Returns the fitness authenticated user ID.
 */
internal fun fitnessAuthenticatedUid(): String? = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

/**
 * Hashes the account ID for use in fitness storage names.
 *
 * @param uid Account UID to hash into a storage key.
 */
internal fun fitnessAccountKey(uid: String): String = sha256Hex(uid)

/**
 * Computes fitness preferences.
 *
 * @param context Context used to open the account's preferences.
 * @param uid Account whose preferences are opened.
 */
internal fun fitnessPreferences(context: Context, uid: String, workout: Boolean = false): SharedPreferences {
    val prefix = if (workout) "fitness_workout_" else "fitness_cover_"
    val preferences = context.getSharedPreferences(prefix + fitnessAccountKey(uid), Context.MODE_PRIVATE)
    if (!preferences.contains("_migrated")) {
        val legacyName = prefix + if (workout) uid.hashCode().toUInt().toString(16) else uid.hashCode().toString()
        val legacy = context.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
        // Record who claimed the legacy cache. A hash collision cannot migrate it into a second account.
        if (legacy.getString("_owner", uid) == uid) {
            legacy.edit(commit = true) { putString("_owner", uid) }
            preferences.edit(commit = true) {
                legacy.all.filterKeys { !it.startsWith("_") }.forEach { (key, value) -> putFitnessValue(key, value) }
                putBoolean("_migrated", true)
            }
        } else preferences.edit(commit = true) { putBoolean("_migrated", true) }
    }
    return preferences
}

/**
 * Stores fitness value on shared preferences editor.
 *
 * @receiver The preferences editor receiving the fitness value.
 * @param key Preference key to write.
 */
private fun SharedPreferences.Editor.putFitnessValue(key: String, value: Any?) {
    when (value) {
        is String -> putString(key, value)
        is Int -> putInt(key, value)
        is Long -> putLong(key, value)
        is Float -> putFloat(key, value)
        is Boolean -> putBoolean(key, value)
        null -> remove(key)
    }
}

/**
 * Computes cloud fitness key.
 *
 * @param key Preference key to test against the cloud sync rules.
 */
internal fun cloudFitnessKey(key: String) = key in setOf("weight_kg", "height_cm", "step_goal",
    "calorie_goal", "protein_goal", "carbohydrate_goal", "fat_goal", "water_goal_ml", "workout_history") ||
    savedFoodKeyPattern.matches(key) ||
    Regex("""(?:activity_steps|heart_rate_[a-z_]+)_\d{4}-\d{2}-\d{2}""").matches(key)

// Fitness entries are uploaded only encrypted for their owner (issue #32). The phone's own copies are not changed.
private const val SEALED_FITNESS = "sealed1:"
internal var fitnessKeys: suspend () -> UnlockedAccountKeyset? = ::signedInKeys

internal fun sealFitness(payload: String, owner: String, keyset: UnlockedAccountKeyset): String {
    val reader = SealReader(
        owner, keyset.keyId, keyset.epoch, java.util.Base64.getEncoder().encodeToString(keyset.publicKey.encoded),
    )
    val sealed = SafetyPlanSeal.seal(payload, owner, "fitness", listOf(reader))
    // Opened before it is uploaded, so an entry that cannot be read never replaces one that can.
    check(SafetyPlanSeal.open(sealed, owner, "fitness", keyset) == payload) { "Fitness entry could not be encrypted" }
    return SEALED_FITNESS + sealed
}

/** Null when it is not encrypted or cannot be opened here. */
internal fun openFitness(payload: String?, owner: String, keyset: UnlockedAccountKeyset?): String? =
    if (payload == null || keyset == null || !payload.startsWith(SEALED_FITNESS)) null
    else SafetyPlanSeal.open(payload.removePrefix(SEALED_FITNESS), owner, "fitness", keyset)

// The cloud is account-owned. The preferences are an offline cache and durable per-document outbox.
internal object FitnessAccountSync {
    val ready = MutableStateFlow(true)
    val failed = MutableStateFlow(false)
    private var uid: String? = null
    private var registration: ListenerRegistration? = null
    private var applying = false
    // Snapshots are applied in the order they arrive, although opening them can wait for the account key.
    private val snapshots = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val applyOrder = Mutex()
    private var preferences: SharedPreferences? = null
    private var workouts: SharedPreferences? = null
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /**
     * Binds the fitness account sync.
     *
     * @param context Context used to cancel old work and bind the watch.
     */
    fun bind(context: Context, accountId: String?) {
        if (uid == accountId && registration != null) return
        val previous = uid
        if (previous != null && previous != accountId) {
            WorkManager.getInstance(context).cancelUniqueWork("fitness-health-${fitnessAccountKey(previous)}")
            WorkManager.getInstance(context).cancelUniqueWork("fitness-upload-${fitnessAccountKey(previous)}")
        }
        registration?.remove()
        listener?.let { preferences?.unregisterOnSharedPreferenceChangeListener(it); workouts?.unregisterOnSharedPreferenceChangeListener(it) }
        registration = null
        uid = accountId
        ready.value = accountId == null
        failed.value = false
        FitnessWatchSync.bindAccount(context, accountId)
        if (accountId == null) return
        val owner = accountId
        val local = fitnessPreferences(context, owner)
        val workout = fitnessPreferences(context, owner, workout = true)
        preferences = local
        workouts = workout
        ready.value = outbox(context, owner).getBoolean("_hydrated", false) ||
            local.all.keys.any { cloudFitnessKey(it) || it.startsWith("foods_") }
        listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (uid != owner || applying || key == null || !cloudFitnessKey(key)) return@OnSharedPreferenceChangeListener
            queue(context, owner, key, prefs.all[key])
            publish(context, owner)
        }.also { local.registerOnSharedPreferenceChangeListener(it); workout.registerOnSharedPreferenceChangeListener(it) }
        val ref = FirebaseFirestore.getInstance().collection("users").document(owner).collection("fitness")
        registration = ref.addSnapshotListener { snapshot, error ->
            if (uid != owner || fitnessAuthenticatedUid() != owner) return@addSnapshotListener
            if (error != null) { failed.value = true; ready.value = true; return@addSnapshotListener }
            if (snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
            snapshots.launch { applyOrder.withLock {
            val keyset = if (snapshot.documents.any { it.getString("payload")?.startsWith(SEALED_FITNESS) == true }) {
                fitnessKeys()
            } else null
            if (uid != owner || fitnessAuthenticatedUid() != owner) return@withLock
            applying = true
            try {
                val pending = outbox(context, owner)
                val remoteIds = snapshot.documents.map { it.id }.toSet()
                // First sync migrates only local keys absent from the server. Existing cloud data wins.
                if (!pending.getBoolean("_hydrated", false)) {
                    for (prefs in listOf(local, workout)) prefs.all.filterKeys(::cloudFitnessKey).forEach { (key, value) ->
                        if (key !in remoteIds && !pending.contains(key)) queue(context, owner, key, value)
                    }
                    local.all.filterKeys { it.startsWith("foods_") }.forEach { (key, value) ->
                        val date = key.removePrefix("foods_")
                        runCatching { JSONArray(value as String) }.getOrNull()?.let { entries ->
                            for (i in 0 until entries.length()) {
                                val entry = entries.getJSONObject(i)
                                val id = "meal_${date}_${entry.getString("logId")}"
                                if (id !in remoteIds && !pending.contains(id)) queue(context, owner, id, entry.toString())
                            }
                        }
                    }
                }
                snapshot.documents.forEach { doc ->
                    if (pending.contains(doc.id) && !doc.id.startsWith("activity_steps_")) return@forEach
                    val payload = openFitness(doc.getString("payload"), owner, keyset) ?: return@forEach
                    val value = decode(payload)
                    if (doc.id.startsWith("meal_") || doc.id.startsWith("drink_")) {
                        applyMeal(local, doc.id, value as? String)
                    } else if (cloudFitnessKey(doc.id)) {
                        val prefs = if (doc.id == "workout_history") workout else local
                        // Step totals never decrease due to two devices publishing in a different order.
                        val incoming = if (doc.id.startsWith("activity_steps_") && value is Int)
                            maxOf(value, prefs.getInt(doc.id, 0)) else value
                        prefs.edit(commit = true) { putFitnessValue(doc.id, incoming) }
                        if (incoming != value) queue(context, owner, doc.id, incoming)
                    }
                }
                pending.edit(commit = true) { putBoolean("_hydrated", true) }
                ready.value = true
                failed.value = false
            } finally { applying = false }
            publish(context, owner)
            schedule(context, owner)
            } }
        }
        schedule(context, owner)
        FitnessHealthConnect.schedule(context, owner)
    }

    /**
     * Queues a signed in account's meal change for sync.
     *
     * @param context Context used to enqueue the sync work.
     * @param entryId Meal log ID, unique within its date.
     */
    fun meal(context: Context, owner: String, date: String, entryId: String, entry: String?) {
        if (owner == "guest") return
        queue(context, owner, "meal_${date}_$entryId", entry)
    }

    /**
     * Queues a signed in account's water entry change for sync.
     *
     * @param context Context used to enqueue the sync work.
     * @param entryId Drink log ID, unique within its date.
     */
    fun water(context: Context, owner: String, date: String, entryId: String, entry: String) {
        if (owner == "guest") return
        queue(context, owner, "drink_${date}_$entryId", entry)
    }

    /**
     * Applies meal.
     */
    private fun applyMeal(local: SharedPreferences, id: String, entry: String?) {
        val drink = id.startsWith("drink_")
        val prefix = if (drink) "drink_" else "meal_"
        val date = id.removePrefix(prefix).take(10)
        val entryId = id.removePrefix("${prefix}${date}_")
        val key = if (drink) "water_$date" else "foods_$date"
        val existing = runCatching { JSONArray(local.getString(key, "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        for (i in 0 until existing.length()) {
            val value = existing.getJSONObject(i)
            if (value.optString("logId") != entryId) next.put(value)
        }
        if (entry != null) runCatching { JSONObject(entry) }.getOrNull()?.let(next::put)
        local.edit(commit = true) { putString(key, next.toString()) }
    }

    /**
     * Opens the local queue for the specified account's pending fitness updates.
     *
     * @param context Context used to open the outbox preferences.
     */
    internal fun outbox(context: Context, owner: String) = context.getSharedPreferences("fitness_outbox_${fitnessAccountKey(owner)}", Context.MODE_PRIVATE)

    /**
     * Computes queue.
     *
     * @param context Context used to write the outbox and schedule the upload.
     * @param key Outbox key for the changed value.
     */
    private fun queue(context: Context, owner: String, key: String, value: Any?) {
        val payload = JSONObject().put("type", when (value) {
            is Int -> "int"; is Long -> "long"; is Float -> "float"; is Boolean -> "bool"; is String -> "string"; else -> "null"
        }).put("value", value ?: JSONObject.NULL).toString()
        val pending = outbox(context, owner)
        synchronized(pending) { pending.edit(commit = true) { putString(key, payload) } }
        schedule(context, owner)
    }

    /**
     * Decodes the fitness account sync.
     */
    internal fun decode(payload: String): Any? = runCatching {
        val value = JSONObject(payload)
        when (value.getString("type")) {
            "int" -> value.getInt("value"); "long" -> value.getLong("value")
            "float" -> value.getDouble("value").toFloat().takeIf(Float::isFinite); "bool" -> value.getBoolean("value")
            "string" -> value.getString("value"); else -> null
        }
    }.getOrNull()

    /**
     * Publishes the fitness account sync.
     *
     * @param context Context used to send the watch update.
     */
    internal fun publish(context: Context, owner: String) {
        if (uid != owner || !ready.value || fitnessAuthenticatedUid() != owner) return
        FitnessWatchSync.publish(context, owner, FitnessStore(context, owner).snapshot())
    }

/**
     * Schedules the fitness account sync.
     *
     * @param context Context used to enqueue the upload work.
     */
    private fun schedule(context: Context, owner: String) {
        if (fitnessAuthenticatedUid() != owner) return
        val data = workDataOf("uid" to owner)
        WorkManager.getInstance(context).enqueueUniqueWork("fitness-upload-${fitnessAccountKey(owner)}",
            ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<FitnessUploadWorker>().setInputData(data)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
}

internal class FitnessUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    /**
     * Uploads queued fitness changes for the signed in account.
     *
     * @return WorkManager [Result] indicating success, retry, or failure.
     */
    override suspend fun doWork(): Result {
        val owner = inputData.getString("uid") ?: return Result.failure()
        if (fitnessAuthenticatedUid() != owner) return Result.success()
        val pending = FitnessAccountSync.outbox(applicationContext, owner)
        if (!pending.getBoolean("_hydrated", false)) return Result.retry()
        try {
            // Without the account key the entries wait here.
            val keyset = if (pending.all.keys.any { !it.startsWith("_") }) fitnessKeys() ?: return Result.retry() else null
            // Preserve newer edits made while an earlier value is being uploaded.
            for ((key, raw) in pending.all.filterKeys { !it.startsWith("_") }) {
                if (fitnessAuthenticatedUid() != owner) return Result.success()
                val payload = raw as? String ?: continue
                FirebaseFirestore.getInstance().collection("users").document(owner).collection("fitness").document(key)
                    .set(mapOf(
                        "schemaVersion" to 1, "payload" to sealFitness(payload, owner, checkNotNull(keyset)),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )).await()
                synchronized(pending) {
                    if (pending.getString(key, null) == payload) pending.edit(commit = true) { remove(key) }
                }
            }
            return if (pending.all.keys.any { !it.startsWith("_") }) Result.retry() else Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { return Result.retry() }
    }
}

private const val SAVED_FOOD_PREFIX = "saved_food_"
internal val savedFoodKeyPattern = Regex("${SAVED_FOOD_PREFIX}[0-9a-f]{64}")
private const val RECENT_SEARCHES = "recent_food_searches_v2"

/** Searches saved before the private phrase was checked. They may contain it, so they are deleted, not moved. */
private const val UNCHECKED_SEARCHES = "recent_food_searches"

internal data class SavedFood(val id: String, val food: NutritionFood?, val savedAt: Long)
internal data class RecentFoodSearch(val query: String, val barcode: Boolean)

internal class FitnessFoodLibrary(private val preferences: SharedPreferences) {
    init {
        if (preferences.contains(UNCHECKED_SEARCHES)) preferences.edit { remove(UNCHECKED_SEARCHES) }
    }

    /**
     * Starts observing saved foods.
     *
     * @param emitInitial Whether to emit the current list immediately upon registration.
     * @param onChange Called with the saved foods after a change.
     */
    fun observeSavedFoods(emitInitial: Boolean = true, onChange: (List<SavedFood>) -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || savedFoodKeyPattern.matches(key)) onChange(savedFoods())
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        if (emitInitial) onChange(savedFoods())
        return AutoCloseable { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /**
     * Returns the saved foods.
     */
    fun savedFoods(): List<SavedFood> = preferences.all.asSequence()
        .filter { (key, _) -> savedFoodKeyPattern.matches(key) }
        .mapNotNull { (_, raw) ->
            runCatching {
                val entry = JSONObject(raw as String)
                SavedFood(entry.getString("id"),
                    entry.optJSONObject("food")?.toNutritionFood(includeServingOptions = true),
                    entry.getLong("savedAt"))
            }.getOrNull()
        }
        .sortedByDescending(SavedFood::savedAt).toList()

    /**
     * Sets saved.
     */
    fun setSaved(food: NutritionFood, saved: Boolean) {
        if (!saved) {
            remove(food.id)
            return
        }
        val entry = JSONObject().put("id", food.id).put("savedAt", System.currentTimeMillis())
        if (food.source != FoodDataSource.FATSECRET) {
            entry.put("food", food.toJson(includeServingOptions = true))
        }
        preferences.edit { putString(key(food.id), entry.toString()) }
    }

    /**
     * Removes the fitness food library.
     */
    fun remove(id: String) = preferences.edit { remove(key(id)) }

    /**
     * Returns the searches.
     */
    fun searches(): List<RecentFoodSearch> = runCatching {
        val stored = JSONArray(preferences.getString(RECENT_SEARCHES, "[]"))
        (0 until stored.length()).mapNotNull { index ->
            val entry = stored.optJSONObject(index) ?: return@mapNotNull null
            val query = entry.optString("query")
            query.takeIf(String::isNotBlank)?.let { RecentFoodSearch(it, entry.optBoolean("barcode")) }
        }
    }.getOrDefault(emptyList())

    /**
     * Records search.
     */
    fun recordSearch(search: RecentFoodSearch) {
        val normalized = search.copy(query = search.query.trim())
        if (normalized.query.isBlank()) return
        val updated = (listOf(normalized) + searches()).distinctBy { it.query.lowercase() to it.barcode }.take(8)
        val encoded = JSONArray().apply {
            updated.forEach { put(JSONObject().put("query", it.query).put("barcode", it.barcode)) }
        }
        preferences.edit { putString(RECENT_SEARCHES, encoded.toString()) }
    }

    /**
     * Computes key.
     */
    private fun key(id: String) = SAVED_FOOD_PREFIX + fitnessAccountKey(id)
}

internal interface FoodNutritionDataSource {
    /**
     * Searches the food nutrition data source.
     *
     * @param query Search text to send to the food providers.
     */
    suspend fun search(query: String, page: Int): FoodSearchResult
    /**
     * Looks up barcode.
     */
    suspend fun lookupBarcode(barcode: String): FoodSearchResult
    /**
     * Computes food by ID.
     */
    suspend fun foodById(id: String): NutritionFood? = null
}

internal class FoodNutritionRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val signedIn: () -> Boolean = { runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null }.getOrDefault(false) },
    functions: () -> FirebaseFunctions = {
        FirebaseFunctions.getInstance("northamerica-northeast1")
    },
) : FoodNutritionDataSource {
    // Manual entry and scanning can open before Firebase is available.
    private val remoteFunctions by lazy(functions)
    /**
     * Both sources are independent. A failure in one source does not hide results from the other.
     *
     * @param query Search text to send to the food providers.
     */
    suspend fun search(query: String): FoodSearchResult = search(query, 0)

    /**
     * Searches FatSecret and Open Food Facts for one page of results.
     *
     * @param query Search text to send to the food providers.
     */
    override suspend fun search(query: String, page: Int): FoodSearchResult = search(query, page, "")

    /**
     * Searches both food sources, skipping Open Food Facts when a food type is set.
     *
     * @param query Search text to send to the food providers.
     */
    suspend fun search(query: String, page: Int = 0, foodType: String): FoodSearchResult = coroutineScope {
        val cleanQuery = query.trim().take(80)
        if (cleanQuery.length < 2) return@coroutineScope FoodSearchResult()

        val searches = listOf(
            async { providerResult { searchFatSecret(cleanQuery, page, foodType) } },
            async { providerResult {
                if (foodType.isBlank()) searchOpenFoodFacts(cleanQuery, page) else FoodSearchResult()
            } },
        ).awaitAll()
        searches.forEachIndexed { index, search ->
            search.exceptionOrNull()?.let { error ->
                val provider = if (index == 0) "FatSecret" else "Open Food Facts"
                Log.w("FitnessFoodSearch", "$provider search failed", error)
            }
        }
        val foods = searches.flatMap { it.getOrDefault(FoodSearchResult()).foods }
            .distinctBy { food ->
                food.barcode.takeIf(String::isNotBlank)
                    ?: "${food.name.lowercase()}|${food.brand.lowercase()}"
            }
            .take(40)
        FoodSearchResult(
            foods = foods,
            providerFailures = searches.count { it.isFailure } * if (foodType.isBlank()) 1 else 2,
            hasMore = searches.any { it.getOrNull()?.hasMore == true },
            needsSignIn = !signedIn() && searches.any {
                (it.exceptionOrNull() as? com.google.firebase.functions.FirebaseFunctionsException)?.code ==
                    com.google.firebase.functions.FirebaseFunctionsException.Code.UNAUTHENTICATED
            },
            needsIpApproval = searches.any {
                (it.exceptionOrNull() as? com.google.firebase.functions.FirebaseFunctionsException)?.code ==
                    com.google.firebase.functions.FirebaseFunctionsException.Code.FAILED_PRECONDITION
            },
        )
    }

    /**
     * Looks up barcode. Without an account the public packaged-food source answers instead.
     */
    override suspend fun lookupBarcode(barcode: String): FoodSearchResult = try {
        fatSecret(mapOf("barcode" to barcode.trim()))
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Exception) {
        val code = (error as? com.google.firebase.functions.FirebaseFunctionsException)?.code
        val packaged = if (code == com.google.firebase.functions.FirebaseFunctionsException.Code.UNAUTHENTICATED) {
            providerResult { openFoodFactsBarcode(barcode.trim()) }.getOrNull()
        } else null
        packaged ?: FoodSearchResult(providerFailures = 2, needsIpApproval =
            code == com.google.firebase.functions.FirebaseFunctionsException.Code.FAILED_PRECONDITION)
    }

    /**
     * Finds one packaged product in Open Food Facts by its barcode.
     */
    private suspend fun openFoodFactsBarcode(barcode: String): FoodSearchResult = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(barcode, StandardCharsets.UTF_8.toString())
        val request = openFoodFactsRequest("https://world.openfoodfacts.org/api/v2/product/$encoded" +
            "?fields=code,product_name,brands,nutriments")
        client.newCall(request).execute().use { response ->
            // An unknown barcode is an ordinary empty answer.
            if (response.code == 404) return@use FoodSearchResult()
            check(response.isSuccessful) { "Open Food Facts returned ${response.code}" }
            val product = JSONObject(response.body.string()).optJSONObject("product")
            FoodSearchResult(foods = listOfNotNull(parseOpenFoodFactsProduct(product)))
        }
    }

    /**
     * Builds a request that identifies this app to Open Food Facts.
     */
    private fun openFoodFactsRequest(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", "OliveBranchSchoolProject/1.0 (yourolivebranch.ca)")
        .build()

    /**
     * Searches fat secret.
     *
     * @param query Search text sent to FatSecret.
     */
    private suspend fun searchFatSecret(query: String, page: Int, foodType: String) =
        fatSecret(mapOf("query" to query, "page" to page, "foodType" to foodType))

    /**
     * Computes food by ID.
     */
    override suspend fun foodById(id: String): NutritionFood? {
        val foodId = id.removePrefix("fatsecret:").substringBefore(':')
        val food = fatSecret(mapOf("action" to "detail", "foodId" to foodId)).foods.firstOrNull() ?: return null
        if (food.id == id) return food
        return food.servingOptions.firstOrNull { it.id == id }?.copy(servingOptions = food.servingOptions)
    }

    /**
     * Computes fat secret.
     *
     * @param parameters Request fields sent to the nutrition function.
     */
    private suspend fun fatSecret(parameters: Map<String, Any>): FoodSearchResult {
        val response = remoteFunctions.getHttpsCallable("nutritionFoodSearch")
            .call(parameters).await().data as? Map<*, *> ?: error("Missing food response")
        return FoodSearchResult(
            foods = (response["foods"] as? List<*>).orEmpty().mapNotNull { raw ->
                parseFatSecretFood(raw as? Map<*, *> ?: return@mapNotNull null)
            },
            hasMore = response["hasMore"] == true,
        )
    }

    /**
     * Searches Open Food Facts when packaged-food results are needed.
     *
     * @param query Search text sent to Open Food Facts.
     */
    private suspend fun searchOpenFoodFacts(query: String, page: Int): FoodSearchResult =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
            val url = "https://world.openfoodfacts.org/cgi/search.pl" +
                    "?search_terms=$encoded&search_simple=1&action=process&json=1&page_size=20" +
                    "&page=${page + 1}&fields=code,product_name,brands,nutriments"
            client.newCall(openFoodFactsRequest(url)).execute().use { response ->
                check(response.isSuccessful) { "Open Food Facts returned ${response.code}" }
                val body = response.body.string()
                val payload = JSONObject(body)
                val products = payload.optJSONArray("products") ?: return@use FoodSearchResult()
                val foods = buildList {
                    for (index in 0 until products.length()) {
                        parseOpenFoodFactsProduct(products.optJSONObject(index))?.let(::add)
                    }
                }
                FoodSearchResult(foods = foods, hasMore = (page + 1) * 20 < payload.optInt("count"))
            }
        }
}

internal data class FoodSearchResult(
    val foods: List<NutritionFood> = emptyList(),
    val providerFailures: Int = 0,
    val hasMore: Boolean = false,
    val needsIpApproval: Boolean = false,
    val needsSignIn: Boolean = false,
)

/**
 * Converts a FatSecret result into the shared nutrition model.
 */
internal fun parseFatSecretFood(value: Map<*, *>): NutritionFood? {
    val name = value["name"]?.toString()?.trim().orEmpty()
    if (name.isBlank()) return null
    return NutritionFood(
        id = "fatsecret:${value["id"]}",
        name = name,
        brand = value["brand"]?.toString().orEmpty(),
        servingDescription = value["servingDescription"]?.toString()
            ?.takeIf(String::isNotBlank) ?: "1 serving",
        calories = value.nonNegativeFloat("calories"),
        proteinGrams = value.nonNegativeFloat("proteinGrams"),
        carbohydrateGrams = value.nonNegativeFloat("carbohydrateGrams"),
        fatGrams = value.nonNegativeFloat("fatGrams"),
        source = FoodDataSource.FATSECRET,
        barcode = value["barcode"]?.toString().orEmpty(),
        saturatedFatGrams = value.nonNegativeFloat("saturatedFatGrams"),
        transFatGrams = value.nonNegativeFloat("transFatGrams"),
        fiberGrams = value.nonNegativeFloat("fiberGrams"),
        sugarGrams = value.nonNegativeFloat("sugarGrams"),
        sodiumMilligrams = value.nonNegativeFloat("sodiumMilligrams"),
        cholesterolMilligrams = value.nonNegativeFloat("cholesterolMilligrams"),
        potassiumMilligrams = value.nonNegativeFloat("potassiumMilligrams"),
        servingOptions = (value["servings"] as? List<*>).orEmpty().mapNotNull { raw ->
            val serving = raw as? Map<*, *> ?: return@mapNotNull null
            parseFatSecretFood(value.filterKeys { it != "servings" } + serving +
                mapOf("id" to "${value["id"]}:${serving["servingId"]}"))
        },
    )
}

/**
 * Converts open food facts product.
 */
private fun parseOpenFoodFactsProduct(product: JSONObject?): NutritionFood? {
    product ?: return null
    val name = product.optString("product_name").trim()
    if (name.isBlank()) return null
    val nutrients = product.optJSONObject("nutriments") ?: JSONObject()
    if (!nutrients.hasCoreNutrition()) return null
    return NutritionFood(
        id = "openfoodfacts:${product.optString("code", name)}",
        name = name,
        brand = product.optString("brands").substringBefore(',').trim(),
        // OFF nutrients below are per 100 g, never per the product's arbitrary serving size.
        servingDescription = "100 g",
        calories = nutrients.nonNegativeFloat("energy-kcal_100g"),
        proteinGrams = nutrients.nonNegativeFloat("proteins_100g"),
        carbohydrateGrams = nutrients.nonNegativeFloat("carbohydrates_100g"),
        fatGrams = nutrients.nonNegativeFloat("fat_100g"),
        source = FoodDataSource.OPEN_FOOD_FACTS,
        barcode = product.optString("code"),
        saturatedFatGrams = nutrients.nonNegativeFloat("saturated-fat_100g"),
        transFatGrams = nutrients.nonNegativeFloat("trans-fat_100g"),
        fiberGrams = nutrients.nonNegativeFloat("fiber_100g"),
        sugarGrams = nutrients.nonNegativeFloat("sugars_100g"),
        sodiumMilligrams = nutrients.nonNegativeFloat("sodium_100g") * 1_000f,
        cholesterolMilligrams = nutrients.nonNegativeFloat("cholesterol_100g") * 1_000f,
        potassiumMilligrams = nutrients.nonNegativeFloat("potassium_100g") * 1_000f,
    )
}

/**
 * Keeps only foods that include calories and the three main macros.
 *
 * @receiver The JSON object containing the stored fields.
 * @return True when has core nutrition.
 */
private fun JSONObject.hasCoreNutrition() =
    has("energy-kcal_100g") && has("proteins_100g") &&
            has("carbohydrates_100g") && has("fat_100g")

/**
 * Cancellation belongs to the screen lifecycle, not to provider fallback.
 *
 * @param block Provider lookup to run.
 * @param T The type of data returned by the food lookup provider.
 * @return Outcome [Result] wrapping the provider result result or failure.
 */
private suspend fun <T> providerResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: kotlinx.coroutines.CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
