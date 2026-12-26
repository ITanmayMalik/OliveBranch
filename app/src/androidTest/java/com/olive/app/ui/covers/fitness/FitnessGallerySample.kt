package com.olive.app.ui.covers.fitness

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin

/** Fills the fitness cover with two weeks of made-up days for pictures, then puts back what was saved before. */
internal class FitnessGallerySample(private val context: Context) {
    private var saved: List<Pair<SharedPreferences, Map<String, *>>> = emptyList()

    fun fill(accountId: String, workoutRunning: Boolean = false) {
        val store = FitnessStore(context, accountId)
        val workouts = FitnessWorkoutStore(context, accountId)
        saved = listOf(store.preferences, workouts.preferences).map { it to HashMap(it.all) }
        saved.forEach { it.first.edit().clear().commit() }
        store.saveProfile(FitnessProfile(stepGoal = 10_000, calorieGoal = 2_200))
        store.dismissGoalQuestionnaire()
        val today = LocalDate.now()
        fun at(date: LocalDate, hour: Int, minute: Int) =
            date.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val steps = listOf(6120, 9840, 10460, 7300, 11890, 4210, 8050, 10120, 9320, 12640, 5480, 10870, 9010, 7432)
        steps.forEachIndexed { index, total ->
            val date = today.minusDays(13L - index)
            // One day without a watch, so the gap in the charts is pictured too.
            val heart = if (index == 5) emptyList() else (0..52).map {
                HeartRateSample(at(date, 7, 0) + it * 15 * 60_000L, (74 + 14 * sin(it / 5.0) + if (it in 40..44) 48 else 0).toInt() + index % 4)
            }
            store.recordHealthConnect(total, heart, date)
            if (heart.isNotEmpty()) store.preferences.edit()
                .putLong("heart_rate_resting_total_$date", (58L + index % 5) * 10).putInt("heart_rate_resting_sample_count_$date", 10).commit()
            foods.forEachIndexed { place, (name, kcal, meal) ->
                val hour = listOf(8, 12, 12, 15, 18)[place]
                if (index < 13 || place < 4) store.restoreFood(
                    FoodLogEntry(
                        "sample-$index-$place",
                        NutritionFood("sample-$place", name, "", "1 serving", kcal + index * 6f, kcal / 22f, kcal / 9f, kcal / 34f, FoodDataSource.MANUAL),
                        1f, meal, at(date, hour, 20),
                    ),
                    date,
                )
            }
            store.addWater(1_250 + index * 130 % 900, 2_000, date)
        }
        listOf(
            Triple(4L, OutdoorWorkoutType.CYCLE, 14_200.0), Triple(3L, OutdoorWorkoutType.WALK, 2_900.0),
            Triple(1L, OutdoorWorkoutType.RUN, 5_240.0), Triple(0L, OutdoorWorkoutType.WALK, 2_600.0),
        ).forEach { (ago, type, metres) ->
            val start = at(today.minusDays(ago), 7, 30)
            workouts.start(type, start)
            workouts.preferences.edit().putLong("distance_bits", metres.toBits()).commit()
            workouts.finish(start + 32 * 60_000L)
        }
        if (workoutRunning) {
            val now = System.currentTimeMillis()
            workouts.start(OutdoorWorkoutType.RUN, now - 24 * 60_000L)
            workouts.preferences.edit().putLong("distance_bits", 4_180.0.toBits()).commit()
            workouts.pause(now)
        }
    }

    fun restore() {
        saved.forEach { (preferences, values) ->
            val edit = preferences.edit().clear()
            values.forEach { (key, value) ->
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is String -> edit.putString(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            edit.commit()
        }
        saved = emptyList()
    }

    private val foods = listOf(
        Triple("Oatmeal with berries", 340f, MealType.BREAKFAST), Triple("Chicken wrap", 460f, MealType.LUNCH),
        Triple("Side salad", 90f, MealType.LUNCH), Triple("Apple", 95f, MealType.SNACK), Triple("Salmon and rice", 620f, MealType.DINNER),
    )
}
