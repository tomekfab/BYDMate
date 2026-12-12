package com.bydmate.app.ui.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.pow

/**
 * Visual tokens for the floating widget (layout A, 6.9): dark neutral surface, info on the left,
 * three buttons stacked on the right. The fixed footprint is load-bearing: WidgetController sizes
 * the window and the drag clamp from [WIDTH_DP] x [HEIGHT_DP], and [WidgetGestureLogic.hitTest]
 * maps taps to the buttons from the same constants.
 *
 * The surface is [SURFACE_ALPHA] opaque, so text contrast is checked against the worst backdrops
 * (pure white and pure black) through [surfaceOver] — see WidgetStyleTest.
 */
internal object WidgetStyle {
    const val WIDTH_DP = 316
    const val HEIGHT_DP = 155
    const val CORNER_DP = 16
    const val SURFACE_ALPHA = 0.92f

    /** Outer padding on the top, right and bottom; the info side has [PADDING_START_DP]. */
    const val PADDING_DP = 8
    const val PADDING_START_DP = 16
    /** Space between the info area and the button column. */
    const val INFO_GAP_DP = 11
    const val BUTTON_WIDTH_DP = 100
    const val BUTTON_HEIGHT_DP = 43
    const val BUTTON_GAP_DP = 5
    const val BUTTON_CORNER_DP = 11
    const val TILE_DP = 19

    val surface = Color(0xFF202226)
    val border = Color(0xFF34373D)
    val button = Color(0xFF292C31)
    val buttonBorder = Color(0xFF3A3D43)
    val buttonActive = Color(0xFF2A3531)
    val tile = Color(0xFF3A3D43)
    val textPrimary = Color(0xFFF1F2F4)
    val textSecondary = Color(0xFFBDC1C7)
    val textMuted = Color(0xFFA4A8AE)
    val battery = Color(0xFF82C8AA)
    val petrol = Color(0xFFFB923C)
    val warn = Color(0xFFFBBF24)
    val critical = Color(0xFFFF8A80)
}

/** Neutral for OK and NO_DATA; amber or coral only for a real warning. Never green. */
internal fun widgetBorderColor(status: Status): Color = when (status) {
    Status.OK, Status.NO_DATA -> WidgetStyle.border
    Status.WARN -> WidgetStyle.warn
    Status.CRIT -> WidgetStyle.critical
}

/** WCAG 2 contrast ratio (1..21). A translucent [foreground] is composited over [background] first. */
internal fun contrastRatio(foreground: Color, background: Color): Double {
    val fg = foreground.compositeOver(background)
    val a = relativeLuminance(fg)
    val b = relativeLuminance(background)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

/** The opaque colour the translucent widget surface shows over [backdrop]. */
internal fun surfaceOver(backdrop: Color): Color =
    WidgetStyle.surface.copy(alpha = WidgetStyle.SURFACE_ALPHA).compositeOver(backdrop)

private fun relativeLuminance(c: Color): Double =
    0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)

private fun linear(channel: Float): Double {
    val v = channel.toDouble()
    return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
}
