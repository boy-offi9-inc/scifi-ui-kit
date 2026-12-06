package com.boyoffi9.scifikit.core

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max

/**
 * Painter for HUD sparklines: a telemetry graph on a chamfered panel. A bright
 * polyline with glow, a faded fill under the line, faint horizontal grid lines,
 * an optional warning threshold, and a pulsing head dot with a digital readout.
 *
 * Rules from CONTRIBUTING.md hold here: nothing is allocated inside [draw]
 * (paints, paths and the gradient are cached and rebuilt only when the geometry
 * or data changes), the system animation setting is respected by the caller,
 * and colors come from the palette.
 */
class SparklineHudPainter {

    enum class Style { Line, Area, Bars }

    /** Telemetry samples. Clamped to [minValue]..[maxValue] on normalize. */
    var data: FloatArray = floatArrayOf()
        set(value) {
            field = value
            geometryDirty = true
        }

    var label: String = ""
    var unit: String = ""
    var style: Style = Style.Area
    var accentColor: Int = 0xFF00E5FF.toInt()
    var warningColor: Int = 0xFFFF2D6F.toInt()
    var trackColor: Int = 0xFF7FB8C4.toInt()
    var textColor: Int = 0xFFE8FDFF.toInt()
    var glow: Float = 1f
    var strokePx: Float = 6f
    var textSizePx: Float = 34f
    var gridRows: Int = 3
    var warning: Float = Float.NaN   // threshold in value units; NaN = off
    var animate: Boolean = true
    var minValue: Float = 0f
    var maxValue: Float = 1f

    /** Reveal progress 0..1. Compose drives it; Views leave it internal. */
    var reveal: Float = -1f

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val warnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val readoutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.MITER
        strokeCap = Paint.Cap.SQUARE
    }
    private val frame = HudFramePainter()

    private val linePath = Path()
    private val fillPath = Path()
    private var fillShader: LinearGradient? = null

    private var geometryDirty = true
    private var lastW = 0f
    private var lastH = 0f

    fun textHeightPx(): Float = textSizePx * 1.1f

    fun isAnimating(): Boolean {
        return reveal >= 0f && reveal < 0.9995f
    }

    /** Call when data or style changes at runtime to force geometry rebuild. */
    fun invalidateData() {
        geometryDirty = true
        reveal = if (animate) 0f else 1f
    }

    /** Data-only refresh: rebuild geometry but keep the current reveal —
     *  used by sliding pushes so a live graph never re-sweeps. */
    fun dataChanged() {
        geometryDirty = true
    }

    fun draw(canvas: Canvas, width: Float, height: Float, nowMs: Long) {
        if (data.size < 2) return
        if (reveal < 0f) reveal = if (animate) 0f else 1f
        if (isAnimating()) reveal = (reveal + 0.045f).coerceAtMost(1f)

        if (width != lastW || height != lastH || geometryDirty) {
            geometryDirty = false
            lastW = width
            lastH = height
            rebuildGeometry(width, height)
        }

        // panel chassis
        frame.draw(canvas, width, height, nowMs)

        val pad = textSizePx * 0.8f
        val top = textSizePx * 1.6f
        val bottom = height - textSizePx * 1.2f
        val left = pad
        val right = width - pad
        val plotH = max(bottom - top, 1f)
        val plotW = max(right - left, 1f)

        // grid
        gridPaint.color = trackColor
        gridPaint.alpha = 60
        if (gridRows > 0) {
            for (i in 1..gridRows) {
                val y = top + plotH * i / (gridRows + 1)
                canvas.drawLine(left, y, right, y, gridPaint)
            }
        }

        // warning threshold
        if (!warning.isNaN()) {
            val wy = valueToY(warning, top, plotH)
            warnPaint.color = warningColor
            warnPaint.alpha = 170
            canvas.drawLine(left, wy, right, wy, warnPaint)
        }

        // bars or line
        when (style) {
            Style.Bars -> drawBars(canvas, left, right, top, plotH)
            else -> drawLine(canvas, left, right, top, plotH)
        }

        // head dot at the reveal frontier + readout
        drawHeadAndReadout(canvas, left, right, top, plotH, nowMs)

        // label
        if (label.isNotEmpty()) {
            labelPaint.color = textColor
            labelPaint.alpha = 200
            labelPaint.textSize = textSizePx * 0.62f
            canvas.drawText(label, left, textSizePx, labelPaint)
        }
    }

    private fun valueToY(v: Float, top: Float, plotH: Float): Float {
        val span = max(maxValue - minValue, 1e-6f)
        val t = ((v - minValue) / span).coerceIn(0f, 1f)
        return top + plotH * (1f - t)
    }

    private fun drawLine(canvas: Canvas, left: Float, right: Float, top: Float, plotH: Float) {
        val n = data.size
        val vis = reveal
        val visible = max(2, (n * vis).toInt())
        linePaint.color = accentColor
        linePaint.strokeWidth = strokePx
        linePaint.setShadowLayer(8f * glow, 0f, 0f, accentColor)
        canvas.drawPath(linePath, linePaint)
        linePaint.clearShadowLayer()

        if (style == Style.Area) {
            fillPaint.shader = fillShader
            fillPaint.alpha = (140 * vis).toInt().coerceIn(0, 140)
            canvas.drawPath(fillPath, fillPaint)
        }

        // hide the not-yet-revealed tail by clipping is avoided; the path is
        // prebuilt to the reveal frontier (rebuilt each frame while animating)
        if (isAnimating()) rebuildPath(left, right, top, plotH, visible)
    }

    private fun drawBars(canvas: Canvas, left: Float, right: Float, top: Float, plotH: Float) {
        val n = data.size
        val slot = (right - left) / n
        val barW = (slot * 0.62f).coerceAtLeast(1f)
        val vis = reveal
        val visible = (n * vis).toInt().coerceIn(0, n)
        barPaint.setShadowLayer(6f * glow, 0f, 0f, accentColor)
        for (i in 0 until visible) {
            val x = left + slot * i + (slot - barW) / 2f
            val y = valueToY(data[i], top, plotH)
            barPaint.color = accentColor
            barPaint.alpha = 235
            canvas.drawRect(x, y, x + barW, top + plotH, barPaint)
        }
        barPaint.clearShadowLayer()
    }

    private fun drawHeadAndReadout(canvas: Canvas, left: Float, right: Float, top: Float, plotH: Float, nowMs: Long) {
        val n = data.size
        val vis = reveal
        val idx = ((n - 1) * vis).toInt().coerceIn(0, n - 1)
        val pulse = if (animate) 1f + 0.25f * ((nowMs % 900L) / 900f) else 1f
        val hx = left + (right - left) * idx / (n - 1).coerceAtLeast(1)
        val hy = valueToY(data[idx], top, plotH)
        headPaint.color = accentColor
        headPaint.setShadowLayer(10f * glow, 0f, 0f, accentColor)
        canvas.drawCircle(hx, hy, strokePx * 0.9f * pulse, headPaint)
        headPaint.clearShadowLayer()

        val last = data[idx]
        val valueText = if (last >= 100f) "${last.toInt()}" else String.format("%.1f", last)
        val text = valueText + if (unit.isNotEmpty()) " $unit" else ""
        readoutPaint.color = textColor
        readoutPaint.textSize = textSizePx * 0.78f
        canvas.drawText(text, right, top - textSizePx * 0.5f, readoutPaint)
    }

    // -- geometry caching ---------------------------------------------------

    private fun rebuildGeometry(width: Float, height: Float) {
        val top = textSizePx * 1.6f
        val bottom = height - textSizePx * 1.2f
        val pad = textSizePx * 0.8f
        rebuildPath(pad, width - pad, top, max(bottom - top, 1f), data.size)
        rebuildFill(width - 2f * pad, top, bottom, pad)
    }

    private fun rebuildPath(left: Float, right: Float, top: Float, plotH: Float, visible: Int) {
        val n = data.size
        linePath.reset()
        if (visible < 2) return
        val span = right - left
        for (i in 0 until visible) {
            val x = left + span * i / (n - 1).coerceAtLeast(1)
            val y = valueToY(data[i], top, plotH)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
        }
    }

    private fun rebuildFill(width: Float, top: Float, bottom: Float, pad: Float) {
        if (style != Style.Area) return
        fillPath.reset()
        val n = data.size
        val left = pad
        val span = width
        fillPath.moveTo(left, bottom)
        for (i in 0 until n) {
            fillPath.lineTo(left + span * i / (n - 1).coerceAtLeast(1), valueToY(data[i], top, bottom - top))
        }
        fillPath.lineTo(left + span, bottom)
        fillPath.close()
        fillShader = LinearGradient(
            0f, top, 0f, bottom,
            (accentColor and 0x00FFFFFF) or (0x66 shl 24).toInt(),
            (accentColor and 0x00FFFFFF) or (0x00 shl 24).toInt(),
            Shader.TileMode.CLAMP,
        )
    }

}
