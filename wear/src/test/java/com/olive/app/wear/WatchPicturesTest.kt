// Watch screen tests: draws every page and tile on round screens and checks that nothing falls off the edge.
package com.olive.app.wear

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.DeviceParametersBuilders.SCREEN_SHAPE_ROUND
import androidx.wear.protolayout.LayoutElementBuilders.Arc
import androidx.wear.protolayout.LayoutElementBuilders.ArcLine
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.LayoutElementBuilders.Text
import androidx.wear.protolayout.expression.VersionBuilders.VersionInfo
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.materialScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.hypot

/**
 * Pictures are written only when the `olive.watch.pictures` system property, or the `OLIVE_WATCH_PICTURES`
 * environment variable, names a folder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchPicturesTest {
    @get:Rule
    val compose = createComposeRule()

    private val folder = (System.getProperty("olive.watch.pictures") ?: System.getenv("OLIVE_WATCH_PICTURES"))
        ?.takeIf { it.isNotBlank() }?.let(::File)
    private val full = WatchFitnessState(
        watchSteps = 12_480, stepGoal = 15_000, heartRate = 128, heartRateStatus = "Live",
        heartRateSummary = WatchHeartRateSummary(164, 58, 9_200, 100, 1_240, 20),
        calories = 1_650f, protein = 75f, carbohydrates = 140f, fat = 35f, phoneConnected = true,
    )

    @Test
    @Config(qualifiers = "w192dp-h192dp-small-notlong-round-watch-xhdpi")
    fun everyPageFitsASmallRoundWatch() = checkPages(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-small-notlong-round-watch-xhdpi")
    fun everyPageFitsALargeRoundWatch() = checkPages(227)

    @Test
    @Config(qualifiers = "w192dp-h192dp-small-notlong-round-watch-xhdpi")
    fun everyTileFitsASmallRoundWatch() = checkTiles(192)

    @Test
    @Config(qualifiers = "w227dp-h227dp-small-notlong-round-watch-xhdpi")
    fun everyTileFitsALargeRoundWatch() = checkTiles(227)

    private fun checkPages(size: Int) {
        val state = mutableStateOf(full)
        val visit = mutableStateOf(0)
        compose.setContent { key(visit.value) { OliveWatchFitnessApp(state.value) } }
        fun open(page: String, data: WatchFitnessState) {
            compose.runOnIdle { state.value = data; visit.value++ }
            compose.onNodeWithContentDescription("$page tab").performClick()
            compose.waitForIdle()
            insideCircle("title", compose.onNodeWithText("Olive Fitness"))
            WatchPage.entries.forEach { page ->
                val tab = compose.onNodeWithContentDescription("${page.label} tab")
                tab.assertHeightIsAtLeast(48.dp)
                // The pill is drawn 4dp inside the top and bottom of its touch area.
                insideCircle(page.label, tab, corner = 18f, trim = 4f)
            }
        }

        open("Home", full)
        insideCircle("steps", compose.onNodeWithContentDescription("12480 steps of 15000 total steps"), ring = true)
        save("$size-home", screen())
        endOfPage("$size-home-end", "kcal burned")

        open("Move", full)
        insideCircle("timer", compose.onNodeWithText("00:00:00"))
        compose.onNodeWithText("Start").assertHeightIsAtLeast(48.dp)
        insideCircle("start", compose.onNodeWithText("Start"), corner = 24f)
        save("$size-move-idle", screen())
        compose.onNodeWithText("Start").performClick()
        compose.waitForIdle()
        insideCircle("finish", compose.onNodeWithText("Finish"), corner = 24f)
        save("$size-move-running", screen())
        compose.onNodeWithText("kcal").performScrollTo()
        save("$size-move-running-stats", screen())
        endOfPage("$size-move-running-end", "kcal burned")

        for ((name, data) in listOf("data" to full, "no-data" to WatchFitnessState())) {
            open("Vitals", data)
            save("$size-vitals-$name", screen())
            val bpm = data.heartRate?.toString() ?: "--"
            val summary = compose.onNodeWithContentDescription("Current heart rate $bpm", substring = true)
            summary.assertExists()
            swipeToEnd()
            save("$size-vitals-$name-end", screen())
        }
        for ((name, data) in listOf("synced" to full, "not-synced" to WatchFitnessState())) {
            open("Food", data)
            insideCircle("calories", compose.onNodeWithText("${data.calories.toInt()} kcal"))
            insideCircle("goal", compose.onNodeWithText("Goal 2000"))
            insideCircle("sync", compose.onNodeWithText(if (data.phoneConnected) "Synced" else "Not synced"))
            save("$size-food-$name", screen())
            swipeToEnd()
            insideCircle("fat", compose.onNodeWithText("Fat"))
            save("$size-food-$name-end", screen())
        }
    }

    private fun swipeToEnd() {
        compose.onNodeWithContentDescription("fitness summary", substring = true).performRotaryScrollInput {
            repeat(3) { rotateToScrollVertically(400f) }
        }
        compose.waitForIdle()
    }

    private fun endOfPage(name: String, last: String) {
        swipeToEnd()
        insideCircle(last, compose.onNodeWithText(last))
        save(name, screen())
    }

    /** Checks the four corners of an element, allowing for its own rounded corners, against the round screen. */
    private fun insideCircle(
        name: String, node: SemanticsNodeInteraction, corner: Float = 0f, ring: Boolean = false, trim: Float = 0f,
    ) {
        node.assertExists()
        val bounds = node.fetchSemanticsNode().boundsInWindow.let {
            val cut = with(compose.density) { trim.dp.toPx() }
            Rect(it.left, it.top + cut, it.right, it.bottom - cut)
        }
        val radius = compose.onRoot().fetchSemanticsNode().size.width / 2f
        val inset = if (ring) bounds.width / 2f else with(compose.density) { corner.dp.toPx() }
        assertTrue("$name is off the round screen: $bounds", reach(bounds, inset, radius) <= radius + 1f)
        assertTrue("$name has no size", bounds.width > 0f && bounds.height > 0f)
    }

    private fun reach(bounds: Rect, inset: Float, centre: Float): Float {
        val dx = maxOf(centre - bounds.left - inset, bounds.right - inset - centre, 0f)
        val dy = maxOf(centre - bounds.top - inset, bounds.bottom - inset - centre, 0f)
        return hypot(dx, dy) + inset
    }

    private fun screen(): Bitmap = compose.onRoot().captureToImage().asAndroidBitmap()

    private fun save(name: String, picture: Bitmap) {
        assertEquals("$name must fill a square round screen", picture.width, picture.height)
        val pixels = IntArray(picture.width * picture.height).also {
            picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height)
        }
        assertTrue("$name drew nothing", pixels.distinct().size > 8)
        val target = folder ?: return
        target.mkdirs()
        val round = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        val side = picture.width.toFloat()
        Canvas(round).apply {
            clipPath(Path().apply { addCircle(side / 2, side / 2, side / 2, Path.Direction.CW) })
            drawBitmap(picture.copy(Bitmap.Config.ARGB_8888, false), 0f, 0f, null)
        }
        File(target, "$name.png").outputStream().use { round.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun checkTiles(size: Int) {
        val none = WatchTileSnapshot(0, 8_000, 0, null, null, null, null)
        val some = WatchTileSnapshot(12_480, 15_000, 499, 128, 164, 58, 92)
        val tiles = listOf<Pair<String, MaterialScope.() -> LayoutElement>>(
            "tile-activity" to { activityTileLayout(some) },
            "tile-activity-empty" to { activityTileLayout(none) },
            "tile-vitals" to { vitalsTileLayout(some) },
            "tile-vitals-no-data" to { vitalsTileLayout(none) },
        )
        val device = DeviceParameters.Builder().setScreenWidthDp(size).setScreenHeightDp(size).setScreenDensity(2f)
            .setScreenShape(SCREEN_SHAPE_ROUND).setFontScale(1f)
            .setRendererSchemaVersion(VersionInfo.Builder().setMajor(1).setMinor(500).build()).build()
        for ((name, layout) in tiles) {
            val tile = materialScope(
                RuntimeEnvironment.getApplication(), device, allowDynamicTheme = false, layout = layout,
            )
            save("$size-$name", drawTile(tile as Box, size))
        }
        if (size == 227) {
            // The same drawing, at 400px, is the preview shown in the watch's tile picker.
            val preview = materialScope(RuntimeEnvironment.getApplication(), device, allowDynamicTheme = false) {
                activityTileLayout(some.copy(steps = 6_240, stepGoal = 8_000, caloriesBurned = 250))
            }
            save("preview-activity", drawTile(preview as Box, size, 400f / size))
            val vitals = materialScope(RuntimeEnvironment.getApplication(), device, allowDynamicTheme = false) {
                vitalsTileLayout(some.copy(currentHeartRate = 72, peakHeartRate = 118))
            }
            save("preview-vitals", drawTile(vitals as Box, size, 400f / size))
        }
    }

    /**
     * Draws the few element kinds our tiles use. The real renderer ships with the watch, not with this project,
     * so this is a close stand-in: a background, ring lines, and centred text.
     */
    private fun drawTile(tile: Box, size: Int, density: Float = 2f): Bitmap {
        val pixels = Math.round(size * density)
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = pixels / 2f
        val modifiers = checkNotNull(tile.modifiers)
        canvas.drawColor(checkNotNull(modifiers.background?.color).argb)
        val margin = checkNotNull(modifiers.padding?.top).value * density
        var ringWidth = 0f
        tile.contents.filterIsInstance<Arc>().forEach { arc ->
            val line = arc.contents.single() as ArcLine
            ringWidth = checkNotNull(line.thickness).value * density
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = ringWidth; strokeCap = Paint.Cap.ROUND
                color = checkNotNull(line.color).argb
            }
            val edge = margin + ringWidth / 2
            canvas.drawArc(RectF(edge, edge, pixels - edge, pixels - edge), -90f, checkNotNull(line.length).value, false, paint)
        }
        val lines = tile.contents.filterIsInstance<Column>().single().contents.map { it as Text }
        val heights = lines.map { checkNotNull(it.lineHeight).value * density }
        val free = centre - margin - ringWidth
        var top = centre - heights.sum() / 2
        lines.forEachIndexed { index, line ->
            val font = checkNotNull(line.fontStyle)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = checkNotNull(font.size).value * density
                typeface = Typeface.create(Typeface.SANS_SERIF, font.weight?.value ?: 400, false)
                color = checkNotNull(font.color).argb; textAlign = Paint.Align.CENTER
            }
            val words = checkNotNull(line.text).value
            val bottom = top + heights[index]
            // Measures the inked part of the line: a tall line box has empty space above and below its digits.
            val metrics = paint.fontMetrics
            val baseline = (top + bottom - metrics.ascent - metrics.descent) / 2
            val ink = android.graphics.Rect().also { paint.getTextBounds(words, 0, words.length, it) }
            val far = maxOf(centre - (baseline + ink.top), baseline + ink.bottom - centre)
            val reach = hypot(paint.measureText(words) / 2, far)
            assertTrue("\"$words\" at ${font.size?.value}sp reaches $reach of $free", reach <= free)
            canvas.drawText(words, centre, baseline, paint)
            top = bottom
        }
        assertEquals(WatchBackground.toArgb(), bitmap.getPixel(pixels / 2, (margin + ringWidth).toInt() + 3))
        return bitmap
    }
}
