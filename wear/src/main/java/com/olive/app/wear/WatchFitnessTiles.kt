// Watch fitness users: provides glanceable activity and vitals tiles outside the app.
package com.olive.app.wear

import android.content.ComponentName
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.ARC_ANCHOR_START
import androidx.wear.protolayout.LayoutElementBuilders.Arc
import androidx.wear.protolayout.LayoutElementBuilders.ArcLine
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Background
import androidx.wear.protolayout.ModifiersBuilders.Modifiers
import androidx.wear.protolayout.ModifiersBuilders.Padding
import androidx.wear.protolayout.ModifiersBuilders.Semantics
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.TypeBuilders.StringProp
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography.BODY_MEDIUM
import androidx.wear.protolayout.material3.Typography.BODY_SMALL
import androidx.wear.protolayout.material3.Typography.LABEL_MEDIUM
import androidx.wear.protolayout.material3.Typography.NUMERAL_LARGE
import androidx.wear.protolayout.material3.Typography.NUMERAL_MEDIUM
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.argb
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.tile
import kotlin.math.roundToInt

internal data class WatchTileSnapshot(
    val steps: Int,
    val stepGoal: Int,
    val caloriesBurned: Int,
    val currentHeartRate: Int?,
    val peakHeartRate: Int?,
    val lowestHeartRate: Int?,
    val averageHeartRate: Int?,
)

internal object WatchTileData {
    /**
     * Reads the latest synchronized fitness snapshot used by both watch tiles.
     *
     * @param context Context used to read the synchronized fitness snapshot.
     * @return The resulting [WatchTileSnapshot] instance.
     */
    fun read(context: Context): WatchTileSnapshot {
        val state = WatchFitnessData.snapshot(context)
        return WatchTileSnapshot(
            steps = state.displayedSteps, stepGoal = state.stepGoal,
            caloriesBurned = (state.displayedSteps * 0.04f).roundToInt(),
            currentHeartRate = state.heartRate,
            peakHeartRate = state.heartRateSummary.peakBpm.takeIf { it > 0 },
            lowestHeartRate = state.heartRateSummary.lowestBpm.takeIf { it > 0 },
            averageHeartRate = state.heartRateSummary.averageBpm,
        )
    }
}

class OliveActivityTileService : Material3TileService(allowDynamicTheme = false) {
    /**
     * Builds the glanceable step, distance, and calorie tile shown outside the watch app.
     *
     * @param requestParams Request params supplied to [tileResponse].
     * @return The resulting [Tile] for tile response.
     */
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile =
        tile(timeline = Timeline.fromLayoutElement(activityTileLayout(WatchTileData.read(this@OliveActivityTileService))))
}

/**
 * Builds the activity tile layout, with step progress toward the goal, from a [WatchTileSnapshot].
 *
 * @param data Activity snapshot used to render the watch tile.
 * @return The layout element for the activity tile.
 */
internal fun MaterialScope.activityTileLayout(data: WatchTileSnapshot): LayoutElement = ringTile(
    id = "open_activity",
    description = "${data.steps} of ${data.stepGoal} steps, ${data.caloriesBurned} calories burned",
    progress = (data.steps.toFloat() / data.stepGoal).coerceIn(0f, 1f),
    color = WatchAccent,
    lines = listOf(
        tileText("Olive Activity", LABEL_MEDIUM, WatchAccent),
        tileText("${data.steps}", if (data.steps > 9_999) NUMERAL_MEDIUM else NUMERAL_LARGE, WatchText),
        tileText("of ${data.stepGoal} steps", BODY_MEDIUM, WatchSubtle),
        tileText("${data.caloriesBurned} kcal", LABEL_MEDIUM, WatchBurned),
    ),
)

/**
 * Lays out a tile like the app: a neutral screen, a progress ring at its edge, and a few centred lines.
 *
 * @param id Name of the tap action.
 * @param description Words spoken for the whole tile.
 * @param progress Filled share of the ring, from 0 to 1.
 * @param color Colour of the filled part of the ring.
 * @param lines Text shown inside the ring, from top to bottom.
 * @return The finished tile layout, which opens the app when tapped.
 */
private fun MaterialScope.ringTile(
    id: String,
    description: String,
    progress: Float,
    color: Color,
    lines: List<LayoutElement>,
): LayoutElement {
    val content = Column.Builder().apply { lines.forEach(::addContent) }.build()
    return Box.Builder().setWidth(expand()).setHeight(expand())
        .setModifiers(
            Modifiers.Builder()
                .setClickable(openWatchApp(id))
                .setSemantics(
                    Semantics.Builder().setContentDescription(StringProp.Builder(description).build()).build(),
                )
                .setBackground(Background.Builder().setColor(argb(WatchBackground.toArgb())).build())
                .setPadding(Padding.Builder().setAll(dp(5f)).build())
                .build(),
        )
        .addContent(tileRing(1f, WatchTrack))
        .apply { if (progress > 0f) addContent(tileRing(progress, color)) }
        .addContent(content)
        .build()
}

/**
 * Draws one part of the ring, clockwise from the top.
 *
 * @param share Length of the line as a share of the full circle.
 * @param color Colour of the line.
 * @return The ring line.
 */
private fun tileRing(share: Float, color: Color): LayoutElement = Arc.Builder()
    .setAnchorAngle(degrees(0f))
    .setAnchorType(ARC_ANCHOR_START)
    .addContent(
        ArcLine.Builder().setLength(degrees(360f * share)).setThickness(dp(9f)).setColor(argb(color.toArgb())).build(),
    )
    .build()

/**
 * Builds one centred line of tile text.
 *
 * @param value Words to show.
 * @param typography Text style from the watch type scale.
 * @param color Colour of the text.
 * @return The text element.
 */
private fun MaterialScope.tileText(value: String, typography: Int, color: Color): LayoutElement =
    text(value.layoutString, typography = typography, color = color.toArgb().argb, maxLines = 1)

class OliveVitalsTileService : Material3TileService(allowDynamicTheme = false) {
    /**
     * Builds the glanceable heart-rate tile and its no-reading state.
     *
     * @param requestParams Request params supplied to [tileResponse].
     * @return The resulting [Tile] for tile response.
     */
    override suspend fun MaterialScope.tileResponse(requestParams: TileRequest): Tile =
        tile(timeline = Timeline.fromLayoutElement(vitalsTileLayout(WatchTileData.read(this@OliveVitalsTileService))))
}

/**
 * Computes vitals tile layout for this material scope.
 *
 * @param data Data supplied to [vitalsTileLayout].
 * @return The resulting [LayoutElement] for vitals tile layout.
 */
internal fun MaterialScope.vitalsTileLayout(data: WatchTileSnapshot): LayoutElement {
    val current = data.currentHeartRate?.toString() ?: "--"
    val range = if (data.lowestHeartRate != null && data.peakHeartRate != null) {
        "${data.lowestHeartRate}–${data.peakHeartRate} today"
    } else {
        "No heart-rate data yet"
    }
    val average = data.averageHeartRate?.let { "Avg $it bpm" } ?: "Waiting for readings"
    val hasReading = data.currentHeartRate != null
    val heartProgress = ((data.currentHeartRate ?: 0) / 200f).coerceIn(0f, 1f)
    val detail = if (data.averageHeartRate == null) BODY_SMALL else BODY_MEDIUM
    return ringTile(
        id = "open_vitals",
        description = "Current heart rate $current beats per minute. $range. $average",
        progress = heartProgress,
        color = WatchHeart,
        lines = listOf(
            tileText("Olive Vitals", LABEL_MEDIUM, WatchAccent),
            tileText(current, if (hasReading) NUMERAL_LARGE else NUMERAL_MEDIUM, if (hasReading) WatchHeart else WatchSubtle),
            tileText("bpm", LABEL_MEDIUM, WatchText),
            tileText(range, detail, WatchSubtle),
            tileText(average, detail, WatchSubtle),
        ),
    )
}

/**
 * Opens the full Olive Fitness watch app when a user taps either tile.
 *
 * @param id ID supplied to [openWatchApp].
 * @return The resulting open watch app.
 */
private fun MaterialScope.openWatchApp(id: String) = clickable(
    id = id,
    action = launchAction(
        ComponentName(
            "com.olive.app",
            WatchFitnessActivity::class.java.name,
        )
    ),
)
