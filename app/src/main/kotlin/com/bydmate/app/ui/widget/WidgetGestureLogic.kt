package com.bydmate.app.ui.widget

/** What a tap on the floating widget does (layout A). */
internal enum class WidgetTarget { OPEN_APP, SPLIT_POCKET_CASTS, SPLIT_SPOTIFY, HEAT }

/**
 * Pure tap classification for the floating widget. Kept Android-free so it is
 * unit-tested like DragGestureLogic.
 */
internal object WidgetGestureLogic {

    private val buttonTargets = listOf(WidgetTarget.SPLIT_POCKET_CASTS, WidgetTarget.SPLIT_SPOTIFY, WidgetTarget.HEAT)

    /**
     * Maps a tap at ([x], [y]) px inside a measured view of [viewWidth] x [viewHeight] px to its
     * target. The view keeps the [WidgetStyle] proportions at every size, so the tap is first
     * converted to the widget's own dp. The button column takes the right side, including the
     * outer padding and half of the gap to the info area; a gap between two buttons goes to the
     * nearer one, so no tap in the column is lost. Everything else opens BYDMate.
     */
    fun hitTest(x: Float, y: Float, viewWidth: Int, viewHeight: Int): WidgetTarget {
        if (viewWidth <= 0 || viewHeight <= 0) return WidgetTarget.OPEN_APP
        val xDp = x * WidgetStyle.WIDTH_DP / viewWidth
        val yDp = y * WidgetStyle.HEIGHT_DP / viewHeight
        val columnLeft = WidgetStyle.WIDTH_DP - WidgetStyle.PADDING_DP - WidgetStyle.BUTTON_WIDTH_DP -
            WidgetStyle.INFO_GAP_DP / 2f
        if (xDp < columnLeft) return WidgetTarget.OPEN_APP
        val pitch = WidgetStyle.BUTTON_HEIGHT_DP + WidgetStyle.BUTTON_GAP_DP
        val columnTop = (WidgetStyle.HEIGHT_DP - (buttonTargets.size * pitch - WidgetStyle.BUTTON_GAP_DP)) / 2f
        // Band i spans from the middle of the gap above button i to the middle of the gap below it.
        val index = ((yDp - columnTop + WidgetStyle.BUTTON_GAP_DP / 2f) / pitch).toInt()
        return buttonTargets[index.coerceIn(0, buttonTargets.lastIndex)]
    }

    /**
     * The button to light up while a finger rests on [target], or null: the range area has no
     * button look, and a button that would ignore the tap (app missing, already opening, heat
     * change in flight) must not look like it took it.
     */
    fun pressedTarget(target: WidgetTarget, buttons: WidgetButtonsState): WidgetTarget? {
        val accepts = when (target) {
            WidgetTarget.OPEN_APP -> false
            WidgetTarget.SPLIT_POCKET_CASTS -> buttons.pocketCasts == SplitButtonState.READY
            WidgetTarget.SPLIT_SPOTIFY -> buttons.spotify == SplitButtonState.READY
            WidgetTarget.HEAT -> buttons.heat == HeatButtonState.ON || buttons.heat == HeatButtonState.OFF
        }
        return target.takeIf { accepts }
    }
}
