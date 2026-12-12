package com.bydmate.app.ui.widget

import com.bydmate.app.ui.automation.LevelFamily
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetHeatButtonTest {

    // --- isOn ---

    @Test fun `seat heating above zero is on`() {
        assertTrue(WidgetHeatButton.isOn(seatLevel = 1, wheelState = 1))
        assertTrue(WidgetHeatButton.isOn(seatLevel = 3, wheelState = null))
    }

    @Test fun `wheel heating on (2) is on even with the seat off`() {
        assertTrue(WidgetHeatButton.isOn(seatLevel = 0, wheelState = 2))
    }

    @Test fun `both off is off`() {
        assertFalse(WidgetHeatButton.isOn(seatLevel = 0, wheelState = 1))
    }

    @Test fun `unknown readings are not on`() {
        assertFalse(WidgetHeatButton.isOn(seatLevel = null, wheelState = null))
        assertFalse(WidgetHeatButton.isOn(seatLevel = 0, wheelState = 0))
        assertFalse(WidgetHeatButton.isOn(seatLevel = 0, wheelState = 7))
    }

    // --- commandsForTap ---

    @Test fun `a tap while off sets the seat to level 1 and turns the wheel on`() {
        assertEquals(
            listOf(LevelFamily.SEAT_HEAT_DRIVER.command(1), "方向盘加热"),
            WidgetHeatButton.commandsForTap(on = false),
        )
    }

    @Test fun `a tap while on turns the seat and the wheel off`() {
        assertEquals(
            listOf(LevelFamily.SEAT_HEAT_DRIVER.command(0), "关闭方向盘加热"),
            WidgetHeatButton.commandsForTap(on = true),
        )
    }

    // --- WidgetHeatToggle (state + optimistic highlight) ---

    private class Fakes {
        var wheel: Int? = 1
        var now = 1_000L
        var failCommand: String? = null
        val sent = mutableListOf<String>()
        val toggle = WidgetHeatToggle(
            readWheel = { wheel },
            dispatch = { cmd -> sent += cmd; cmd != failCommand },
            now = { now },
        )
    }

    @Test fun `refresh reads the wheel state through the injected reader`() = runTest {
        val f = Fakes()
        f.wheel = 2
        f.toggle.refresh()
        assertTrue(f.toggle.isOn(seatLevel = 0))
    }

    @Test fun `a failed wheel read leaves the highlight to the seat level`() = runTest {
        val f = Fakes()
        f.wheel = null
        f.toggle.refresh()
        assertFalse(f.toggle.isOn(seatLevel = 0))
        assertTrue(f.toggle.isOn(seatLevel = 2))
    }

    @Test fun `a tap while off sends the on commands and highlights at once`() = runTest {
        val f = Fakes()
        f.toggle.refresh()
        assertTrue(f.toggle.tap(seatLevel = 0))
        assertEquals(WidgetHeatButton.commandsForTap(on = false), f.sent)
        // The car has not reported yet: the optimistic state shows "on".
        assertTrue(f.toggle.isOn(seatLevel = 0))
    }

    @Test fun `a tap while on sends the off commands`() = runTest {
        val f = Fakes()
        f.toggle.refresh()
        assertTrue(f.toggle.tap(seatLevel = 2))
        assertEquals(WidgetHeatButton.commandsForTap(on = true), f.sent)
        assertFalse(f.toggle.isOn(seatLevel = 2))
    }

    @Test fun `the optimistic state expires when the car never confirms`() = runTest {
        val f = Fakes()
        f.toggle.refresh()
        f.toggle.tap(seatLevel = 0)
        f.now += WidgetHeatToggle.OPTIMISTIC_MS + 1
        assertFalse(f.toggle.isOn(seatLevel = 0))
    }

    @Test fun `once the car confirms, its reading wins`() = runTest {
        val f = Fakes()
        f.toggle.refresh()
        f.toggle.tap(seatLevel = 0)
        assertTrue(f.toggle.isOn(seatLevel = 1))
        // Later the driver turns it off on the car: the reading is followed, not the old tap.
        f.wheel = 1
        f.toggle.refresh()
        assertFalse(f.toggle.isOn(seatLevel = 0))
    }

    @Test fun `a failed command reports failure, still tries the other one and keeps no optimistic state`() = runTest {
        val f = Fakes()
        f.failCommand = LevelFamily.SEAT_HEAT_DRIVER.command(1)
        f.toggle.refresh()
        assertFalse(f.toggle.tap(seatLevel = 0))
        assertEquals(2, f.sent.size)
        assertFalse(f.toggle.isOn(seatLevel = 0))
    }
}
