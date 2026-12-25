package com.bydmate.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/** Layout A hit-testing, in dp of a 316 x 155 widget drawn at 1:1 and at other sizes. */
class WidgetGestureLogicTest {

    private fun hit(xDp: Float, yDp: Float, scale: Float = 1f) = WidgetGestureLogic.hitTest(
        x = xDp * scale,
        y = yDp * scale,
        viewWidth = (WidgetStyle.WIDTH_DP * scale).toInt(),
        viewHeight = (WidgetStyle.HEIGHT_DP * scale).toInt(),
    )

    @Test fun `a tap on the range opens BYDMate`() {
        assertEquals(WidgetTarget.OPEN_APP, hit(60f, 80f))
    }

    @Test fun `the centre of each button hits that button`() {
        assertEquals(WidgetTarget.SPLIT_POCKET_CASTS, hit(258f, 29.5f))
        assertEquals(WidgetTarget.SPLIT_SPOTIFY, hit(258f, 77.5f))
        assertEquals(WidgetTarget.HEAT, hit(258f, 125.5f))
    }

    @Test fun `the gap between two buttons goes to the nearer one`() {
        assertEquals(WidgetTarget.SPLIT_POCKET_CASTS, hit(258f, 52f))
        assertEquals(WidgetTarget.SPLIT_SPOTIFY, hit(258f, 54f))
    }

    @Test fun `the outer padding around the buttons still hits them`() {
        assertEquals(WidgetTarget.SPLIT_POCKET_CASTS, hit(312f, 2f))
        assertEquals(WidgetTarget.HEAT, hit(312f, 153f))
    }

    @Test fun `just left of the button column opens BYDMate`() {
        assertEquals(WidgetTarget.OPEN_APP, hit(200f, 29.5f))
    }

    @Test fun `hit-testing follows the widget size setting`() {
        assertEquals(WidgetTarget.SPLIT_SPOTIFY, hit(258f, 77.5f, scale = 1.6f))
        assertEquals(WidgetTarget.OPEN_APP, hit(60f, 77.5f, scale = 0.7f))
    }

    @Test fun `an unmeasured view opens BYDMate`() {
        assertEquals(
            WidgetTarget.OPEN_APP,
            WidgetGestureLogic.hitTest(x = 10f, y = 10f, viewWidth = 0, viewHeight = 0),
        )
    }

    // --- pressedTarget: which button lights up under the finger ---

    @Test fun `the range area never shows a press`() {
        assertEquals(null, WidgetGestureLogic.pressedTarget(WidgetTarget.OPEN_APP, WidgetButtonsState()))
    }

    @Test fun `a ready button shows the press`() {
        val ready = WidgetButtonsState()
        assertEquals(WidgetTarget.SPLIT_POCKET_CASTS, WidgetGestureLogic.pressedTarget(WidgetTarget.SPLIT_POCKET_CASTS, ready))
        assertEquals(WidgetTarget.SPLIT_SPOTIFY, WidgetGestureLogic.pressedTarget(WidgetTarget.SPLIT_SPOTIFY, ready))
        assertEquals(WidgetTarget.HEAT, WidgetGestureLogic.pressedTarget(WidgetTarget.HEAT, ready))
        assertEquals(WidgetTarget.HEAT, WidgetGestureLogic.pressedTarget(WidgetTarget.HEAT, ready.copy(heat = HeatButtonState.ON)))
    }

    @Test fun `a button that would ignore the tap shows no press`() {
        val buttons = WidgetButtonsState(
            pocketCasts = SplitButtonState.NOT_INSTALLED,
            spotify = SplitButtonState.OPENING,
            heat = HeatButtonState.TURNING_ON,
        )
        assertEquals(null, WidgetGestureLogic.pressedTarget(WidgetTarget.SPLIT_POCKET_CASTS, buttons))
        assertEquals(null, WidgetGestureLogic.pressedTarget(WidgetTarget.SPLIT_SPOTIFY, buttons))
        assertEquals(null, WidgetGestureLogic.pressedTarget(WidgetTarget.HEAT, buttons))
        assertEquals(null, WidgetGestureLogic.pressedTarget(WidgetTarget.HEAT, buttons.copy(heat = HeatButtonState.TURNING_OFF)))
    }
}
