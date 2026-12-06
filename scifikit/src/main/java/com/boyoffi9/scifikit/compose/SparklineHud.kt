package com.boyoffi9.scifikit.compose

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boyoffi9.scifikit.core.SparklineHudPainter

/**
 * HUD sparkline for Compose. Pass telemetry samples; the line sweeps in on
 * first composition and the head dot carries the latest value readout.
 */
@Composable
fun SparklineHud(
    data: FloatArray,
    modifier: Modifier = Modifier,
    label: String = "",
    unit: String = "",
    style: SparklineHudPainter.Style = SparklineHudPainter.Style.Area,
    minValue: Float = 0f,
    maxValue: Float = 1f,
    warning: Float? = null,
    gridRows: Int = 3,
    height: Dp = 96.dp,
    fontSize: TextUnit = 13.sp,
    accentColor: Color = Color(LocalSciFiPalette.current.accent),
    warningColor: Color = Color(LocalSciFiPalette.current.secondary),
    trackColor: Color = Color(LocalSciFiPalette.current.dim),
    textColor: Color = Color(LocalSciFiPalette.current.text),
) {
    val density = LocalDensity.current
    val glow = LocalSciFiPalette.current.glow
    val painter = remember { SparklineHudPainter() }
    val animate = rememberAnimationsEnabled()
    val reveal by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = if (animate) 900 else 0),
        label = "sparklineReveal",
    )

    painter.data = data
    painter.label = label
    painter.unit = unit
    painter.style = style
    painter.minValue = minValue
    painter.maxValue = maxValue
    painter.warning = warning ?: Float.NaN
    painter.gridRows = gridRows
    painter.accentColor = accentColor.toArgb()
    painter.warningColor = warningColor.toArgb()
    painter.trackColor = trackColor.toArgb()
    painter.textColor = textColor.toArgb()
    painter.glow = glow
    painter.strokePx = with(density) { 2.5.dp.toPx() }
    painter.textSizePx = with(density) { fontSize.toPx() }
    painter.animate = false // painter-side sweep off; Compose drives the reveal

    // Compose animates a 0→1 reveal; the painter draws everything when
    // its internal progress is at 1, so emulate by scaling samples shown.
    painter.reveal = if (animate) reveal else 1f

    val desc = buildString {
        if (label.isNotEmpty()) append(label)
        if (data.isNotEmpty()) {
            if (isNotEmpty()) append(": ")
            append("latest ")
            append(if (data.last() >= 100f) data.last().toInt().toString() else String.format("%.1f", data.last()))
            if (unit.isNotEmpty()) append(" $unit")
        }
    }

    androidx.compose.ui.layout.Layout(
        content = {},
        modifier = modifier
            .semantics { contentDescription = desc }
            .drawBehind {
                drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, 0L) }
            },
    ) { _, constraints ->
        // unbounded width (wrap-content parents) would throw on layout() — fall back to a sane default
        val defaultW = with(density) { 280.dp.toPx() }.toInt()
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else defaultW
        val h = with(density) { height.toPx() }.toInt()
        layout(w.coerceAtLeast(0), h.coerceAtLeast(0)) {}
    }
}
