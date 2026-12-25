package com.olive.app.ui.shared

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PathMeasure
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.RectF
import android.graphics.Shader as AndroidShader
import android.util.AttributeSet
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withRotation
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.sin

/**
 * Shared botanical colours for the olive branch: green fading to brown along the branch,
 * brown shading to green on stems, light green leaves, and dark green olives.
 * Unreached parts reuse these real colours at [unreachedAlpha] instead of grey.
 */
internal data class OliveBranchPalette(
    val branchStart: Color,
    val branchMid: Color,
    val branchEnd: Color,
    val stemStart: Color,
    val stemEnd: Color,
    val leafBase: Color,
    val leafMid: Color,
    val leafTip: Color,
    val leafVein: Color,
    val oliveHighlight: Color,
    val oliveMid: Color,
    val oliveShadow: Color,
    val unreachedAlpha: Float,
)

/**
 * Returns the light- or dark-mode botanical olive branch palette.
 */
internal fun oliveBranchPalette(dark: Boolean): OliveBranchPalette = if (dark) {
    OliveBranchPalette(
        branchStart = Color(0xFF7DAE5E),
        branchMid = Color(0xFF988D5E),
        branchEnd = Color(0xFFA67F61),
        stemStart = Color(0xFFA67F61),
        stemEnd = Color(0xFF7DAE5E),
        leafBase = Color(0xFF8EBE64),
        leafMid = Color(0xFFA4D17B),
        leafTip = Color(0xFFBCE395),
        leafVein = Color(0xFF395422),
        oliveHighlight = Color(0xFF6B9444),
        oliveMid = Color(0xFF496B2B),
        oliveShadow = Color(0xFF2D4619),
        unreachedAlpha = 0.32f,
    )
} else {
    OliveBranchPalette(
        branchStart = Color(0xFF4F7A38),
        branchMid = Color(0xFF6B653A),
        branchEnd = Color(0xFF6B4C35),
        stemStart = Color(0xFF6B4C35),
        stemEnd = Color(0xFF4F7A38),
        leafBase = Color(0xFF79A353),
        leafMid = Color(0xFF8FB867),
        leafTip = Color(0xFFA5CA7E),
        leafVein = Color(0xFF4B6D2E),
        oliveHighlight = Color(0xFF4C6E2E),
        oliveMid = Color(0xFF334E1E),
        oliveShadow = Color(0xFF1F3311),
        unreachedAlpha = 0.26f,
    )
}

/**
 * Pure Android Canvas Custom View.
 *
 * Runs the botanical olive branch growth, olive drop, and fade away
 * without any screen or layout coupling.
 */
internal class OliveAnimationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var onOlivePositionChanged: ((x: Float, y: Float) -> Unit)? = null

    private fun currentPalette(): OliveBranchPalette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return oliveBranchPalette(night)
    }

    private val initialPalette = currentPalette()

    // Paints
    private val branchPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = 12f
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
        color = initialPalette.branchStart.toArgb()
    }

    private val stemPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = 6f
        strokeCap = AndroidPaint.Cap.ROUND
        color = initialPalette.stemStart.toArgb()
    }

    private val leafPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
        color = initialPalette.leafMid.toArgb()
    }

    private val olivePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
    }

    private val highlightPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.FILL
        color = AndroidColor.argb(140, 255, 255, 255)
    }

    private val ripplePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeWidth = 5f
        color = initialPalette.oliveMid.toArgb()
    }

    private val branchPath = AndroidPath()
    private val subPath = AndroidPath()
    private val pathMeasure = PathMeasure()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)
    private val leafFractions = floatArrayOf(0.18f, 0.32f, 0.46f, 0.60f, 0.74f, 0.88f)
    private val leafPath = AndroidPath()
    private val oliveOval = RectF()
    private val highlightOval = RectF()
    private val gradientMatrix = AndroidMatrix()
    private val oliveGradient = AndroidRadialGradient(
        -11.4f,
        -11.4f,
        53.2f,
        initialPalette.oliveHighlight.toArgb(),
        initialPalette.oliveShadow.toArgb(),
        AndroidShader.TileMode.CLAMP,
    )

    /**
     * Rebuilds the branch path when the animation view changes size.
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        branchPath.reset()
        branchPath.moveTo(0f, h * 0.12f)
        branchPath.cubicTo(
            w * 0.28f, h * 0.08f,
            w * 0.65f, h * 0.24f,
            w * 1.05f, h * 0.18f
        )
        pathMeasure.setPath(branchPath, false)
        if (w > 0) {
            val palette = currentPalette()
            branchPaint.shader = AndroidLinearGradient(
                0f, h * 0.12f, w.toFloat(), h * 0.18f,
                intArrayOf(
                    palette.branchStart.toArgb(),
                    palette.branchMid.toArgb(),
                    palette.branchEnd.toArgb(),
                ),
                null,
                AndroidShader.TileMode.CLAMP,
            )
        }
    }

    /**
     * Draws the growing branch, leaves, falling olive, and ripple for this frame.
     */
    override fun onDraw(canvas: AndroidCanvas) {
        super.onDraw(canvas)
        if (progress <= 0f || progress >= 1f) return

        val palette = currentPalette()
        val h = height.toFloat()

        val branchGrowth = (progress / 0.38f).coerceIn(0f, 1f)
        val oliveGrowth = if (progress < 0.32f) 0f else ((progress - 0.32f) / 0.20f).coerceIn(0f, 1f)
        val oliveDrop = if (progress < 0.52f) 0f else {
            val d = ((progress - 0.52f) / 0.36f).coerceIn(0f, 1f)
            d.toDouble().pow(1.75).toFloat()
        }
        val ripple = if (progress < 0.86f) 0f else ((progress - 0.86f) / 0.14f).coerceIn(0f, 1f)

        // Alphas, fade away as animation progresses
        val branchAlpha = if (progress < 0.50f) 1f else (1f - (progress - 0.50f) / 0.26f).coerceIn(0f, 1f)
        val oliveAlpha = if (progress < 0.58f) 1f else (1f - (progress - 0.58f) / 0.28f).coerceIn(0f, 1f)

        leafPaint.color = palette.leafMid.toArgb()
        ripplePaint.color = palette.oliveMid.toArgb()
        olivePaint.alpha = (oliveAlpha * 255).toInt()
        highlightPaint.alpha = (oliveAlpha * 140).toInt()

        // 1. Draw Trimmed Branch Path (unreached portion in faded real green-to-brown, never grey)
        if (branchAlpha > 0.005f && branchGrowth > 0f) {
            val totalLen = pathMeasure.length
            val grownLen = totalLen * branchGrowth
            if (grownLen < totalLen) {
                subPath.reset()
                pathMeasure.getSegment(grownLen, totalLen, subPath, true)
                branchPaint.alpha = (branchAlpha * palette.unreachedAlpha * 255).toInt()
                canvas.drawPath(subPath, branchPaint)
            }
            subPath.reset()
            pathMeasure.getSegment(0f, grownLen, subPath, true)
            branchPaint.alpha = (branchAlpha * 255).toInt()
            canvas.drawPath(subPath, branchPaint)

            // 2. Draw Leaves (unreached leaves in faded light green)
            for (i in leafFractions.indices) {
                val frac = leafFractions[i]
                if (pathMeasure.getPosTan(totalLen * frac, pos, tan)) {
                    val reached = branchGrowth >= frac * 0.82f
                    val leafProgress = if (reached) ((branchGrowth - frac * 0.82f) / 0.22f).coerceIn(0f, 1f) else 0.85f
                    leafPaint.alpha = ((if (reached) branchAlpha else branchAlpha * palette.unreachedAlpha) * 255).toInt()
                    val baseAngle = Math.toDegrees(atan2(tan[1].toDouble(), tan[0].toDouble())).toFloat()
                    val side = if (i % 2 == 0) -1f else 1f
                    canvas.withRotation(baseAngle + side * 42f, pos[0], pos[1]) {
                        drawLeaf(canvas, pos[0], pos[1], leafProgress)
                    }
                }
            }
        }

        // 3. Draw Olive
        if (oliveGrowth > 0f && oliveAlpha > 0.005f && pathMeasure.getPosTan(pathMeasure.length * 0.68f, pos, tan)) {
            val anchorX = pos[0]
            val anchorY = pos[1]
            val baseRadius = 38f
            val budScale = oliveGrowth.coerceIn(0f, 1f)

            val oliveX: Float
            val oliveY: Float
            var rot = 12f

            // Keep the olive attached to its stem until the falling stage begins.
            if (oliveDrop == 0f) {
                oliveX = anchorX + 4f
                oliveY = anchorY + (40f * budScale)
                if (branchAlpha > 0.01f) {
                    val stemEndY = oliveY - baseRadius * 0.6f * budScale
                    stemPaint.shader = AndroidLinearGradient(
                        anchorX, anchorY, oliveX, stemEndY,
                        palette.stemStart.toArgb(), palette.stemEnd.toArgb(),
                        AndroidShader.TileMode.CLAMP,
                    )
                    stemPaint.alpha = (branchAlpha * 255).toInt()
                    canvas.drawLine(anchorX, anchorY, oliveX, stemEndY, stemPaint)
                }
            } else {
                val dropStart = anchorY + 40f
                val floorY = h * 0.92f
                oliveX = anchorX + (sin(oliveDrop * Math.PI.toFloat() * 1.5f) * 20f)
                oliveY = dropStart + ((floorY - dropStart) * oliveDrop)
                rot = 12f + (oliveDrop * 160f)
            }

            onOlivePositionChanged?.invoke(oliveX, oliveY)

            gradientMatrix.setTranslate(oliveX, oliveY)
            oliveGradient.setLocalMatrix(gradientMatrix)
            olivePaint.shader = oliveGradient
            oliveOval.set(
                oliveX - baseRadius * 0.8f * budScale,
                oliveY - baseRadius * 1.1f * budScale,
                oliveX + baseRadius * 0.8f * budScale,
                oliveY + baseRadius * 1.1f * budScale
            )
            highlightOval.set(
                oliveX - baseRadius * 0.4f,
                oliveY - baseRadius * 0.6f,
                oliveX,
                oliveY - baseRadius * 0.1f,
            )
            canvas.withRotation(rot, oliveX, oliveY) {
                drawOval(oliveOval, olivePaint)
                drawOval(highlightOval, highlightPaint)
            }

            // 4. Ground Ripple
            if (ripple > 0f) {
                ripplePaint.alpha = ((1f - ripple) * 180 * oliveAlpha).toInt()
                canvas.drawCircle(oliveX, h * 0.92f, 120f * ripple, ripplePaint)
            }
        }
    }

    /**
     * Draws one growing leaf on the animated olive branch.
     */
    private fun drawLeaf(canvas: AndroidCanvas, x: Float, y: Float, scale: Float) {
        leafPath.reset()
        val len = 65f * scale
        val wid = 26f * scale
        leafPath.moveTo(x, y)
        leafPath.cubicTo(x + len * 0.4f, y - wid, x + len * 0.85f, y - wid * 0.6f, x + len, y)
        leafPath.cubicTo(x + len * 0.85f, y + wid * 0.6f, x + len * 0.4f, y + wid, x, y)
        canvas.drawPath(leafPath, leafPaint)
    }
}
