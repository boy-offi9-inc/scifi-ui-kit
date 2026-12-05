package com.boyoffi9.scifikit

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.core.content.withStyledAttributes
import com.boyoffi9.scifikit.core.SparklineHudPainter
import com.boyoffi9.scifikit.core.animationsEnabled

/**
 * HUD sparkline for XML layouts. Feed it samples via `app:sfSparkData` is not
 * possible for arrays — set `data` from code (or `sfSparkSamples` count with
 * `sfSparkSeed` for demo data). See the Compose `SparklineHud` for the
 * state-driven variant.
 */
class SparklineHudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val painter = SparklineHudPainter()
    private var ticking = false

    /** Replace the whole series. */
    fun setData(values: FloatArray) {
        painter.data = values
        painter.invalidateData()
        invalidate()
    }

    /** Push one new sample, sliding the window. */
    fun push(value: Float) {
        val old = painter.data
        val n = old.size
        if (n == 0) {
            setData(floatArrayOf(value))
            return
        }
        val next = FloatArray(n)
        System.arraycopy(old, 1, next, 0, n - 1)
        next[n - 1] = value
        painter.data = next
        painter.invalidateData()
        invalidate()
    }

    var label: String
        get() = painter.label
        set(value) { painter.label = value; invalidate() }

    var unit: String
        get() = painter.unit
        set(value) { painter.unit = value; invalidate() }

    var warning: Float
        get() = painter.warning
        set(value) { painter.warning = value; invalidate() }

    var minValue: Float
        get() = painter.minValue
        set(value) { painter.minValue = value; painter.invalidateData(); invalidate() }

    var maxValue: Float
        get() = painter.maxValue
        set(value) { painter.maxValue = value; painter.invalidateData(); invalidate() }

    var style: SparklineHudPainter.Style
        get() = painter.style
        set(value) { painter.style = value; painter.invalidateData(); invalidate() }

    init {
        setWillNotDraw(false)
        val density = context.resources.displayMetrics.density
        painter.strokePx = 2.5f * density
        painter.textSizePx = 13f * density

        val palette = context.sciFiPalette()
        painter.accentColor = palette.accent
        painter.warningColor = palette.secondary
        painter.trackColor = palette.dim
        painter.textColor = palette.text
        painter.glow = palette.glow

        context.withStyledAttributes(attrs, R.styleable.SparklineHudView, defStyleAttr, 0) {
            painter.label = getString(R.styleable.SparklineHudView_sfLabel) ?: ""
            painter.unit = getString(R.styleable.SparklineHudView_sfUnit) ?: ""
            painter.gridRows = getInt(R.styleable.SparklineHudView_sfGridRows, painter.gridRows)
            painter.minValue = getFloat(R.styleable.SparklineHudView_sfMinValue, painter.minValue)
            painter.maxValue = getFloat(R.styleable.SparklineHudView_sfMaxValue, painter.maxValue)
            val w = getFloat(R.styleable.SparklineHudView_sfWarningAt, Float.NaN)
            if (!w.isNaN()) painter.warning = w
            painter.style = when (getInt(R.styleable.SparklineHudView_sfSparkStyle, 0)) {
                1 -> SparklineHudPainter.Style.Area
                2 -> SparklineHudPainter.Style.Bars
                else -> SparklineHudPainter.Style.Line
            }
            painter.accentColor = getColor(R.styleable.SparklineHudView_sfAccentColor, painter.accentColor)
            painter.warningColor = getColor(R.styleable.SparklineHudView_sfWarningColor, painter.warningColor)
            val samples = getInt(R.styleable.SparklineHudView_sfSparkSamples, 0)
            if (samples >= 2) {
                // deterministic demo wave so XML previews are not empty
                val seed = getFloat(R.styleable.SparklineHudView_sfSparkSeed, 0f)
                painter.data = FloatArray(samples) { i ->
                    val t = i / (samples - 1f).coerceAtLeast(1f)
                    painter.minValue + (painter.maxValue - painter.minValue) *
                        (0.5f + 0.32f * kotlin.math.sin(t * 6.28f + seed) + 0.12f * kotlin.math.sin(t * 17f))
                }
            }
        }
        painter.animate = animationsEnabled()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        painter.draw(canvas, width.toFloat(), height.toFloat(), SystemClock.uptimeMillis())
        if (painter.isAnimating() && !ticking) {
            ticking = true
            postInvalidateOnAnimation()
        } else if (!painter.isAnimating()) {
            ticking = false
        }
    }
}
