package com.bydmate.app.ui.widget

import com.bydmate.app.data.nativestack.VehicleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The info side of layout A: border state, the warning line, this drive and the coloured numbers. */
class WidgetInfoTest {

    // --- border ---

    @Test fun `a healthy car keeps the neutral border`() {
        assertEquals(Status.OK, widgetBorderStatus(VehicleKind.EV, soc = 64, v12 = 13.8))
        assertEquals(Status.OK, widgetBorderStatus(VehicleKind.HYBRID, soc = 64, v12 = 13.8))
    }

    @Test fun `a low 12 V battery turns the border amber or red on every car`() {
        assertEquals(Status.WARN, widgetBorderStatus(VehicleKind.HYBRID, soc = 80, v12 = 12.3))
        assertEquals(Status.CRIT, widgetBorderStatus(VehicleKind.EV, soc = 80, v12 = 11.6))
    }

    @Test fun `a low battery warns on an electric car`() {
        assertEquals(Status.WARN, widgetBorderStatus(VehicleKind.EV, soc = 25, v12 = 13.0))
        assertEquals(Status.CRIT, widgetBorderStatus(VehicleKind.EV, soc = 9, v12 = 13.0))
    }

    @Test fun `a low battery is normal on a hybrid, which still has petrol`() {
        assertEquals(Status.OK, widgetBorderStatus(VehicleKind.HYBRID, soc = 9, v12 = 13.0))
    }

    @Test fun `the worse of the two wins`() {
        assertEquals(Status.CRIT, widgetBorderStatus(VehicleKind.EV, soc = 25, v12 = 11.6))
    }

    @Test fun `no readings is no warning`() {
        assertEquals(Status.OK, widgetBorderStatus(VehicleKind.EV, soc = null, v12 = null))
    }

    // --- warning line ---

    @Test fun `the 12 V warning line shows only below the warning threshold`() {
        assertEquals(11.6, widgetWarningVolts(11.6)!!, 0.0)
        assertEquals(12.4, widgetWarningVolts(12.4)!!, 0.0)
        assertNull(widgetWarningVolts(12.5))
        assertNull(widgetWarningVolts(null))
    }

    // --- this drive ---

    @Test fun `a short drive keeps one decimal, a longer one whole km`() {
        assertEquals(3.5, widgetDriveKm(3.46))
        assertEquals(24, widgetDriveKm(24.3))
        assertEquals(10, widgetDriveKm(9.96))
    }

    @Test fun `no drive gives no distance`() {
        assertNull(widgetDriveKm(null))
        assertNull(widgetDriveKm(-1.0))
        assertNull(widgetDriveKm(Double.NaN))
    }

    // --- coloured numbers ---

    @Test fun `number spans mark each value`() {
        assertEquals(listOf(0..1, 13..15), numberSpans("28 battery · 635 petrol", listOf("28", "635")))
    }

    @Test fun `a repeated value marks two different places`() {
        assertEquals(listOf(0..1, 13..14), numberSpans("28 battery · 28 petrol", listOf("28", "28")))
    }

    @Test fun `a translation with the values in another order still finds both`() {
        assertEquals(listOf(14..15, 0..2), numberSpans("635 benzyna · 28 bateria", listOf("28", "635")))
    }

    @Test fun `a value is never matched inside a longer number`() {
        assertEquals(listOf(6..6), numberSpans("128 a 8 b", listOf("8")))
    }

    @Test fun `a value that is not in the text is skipped`() {
        assertEquals(listOf(0..1), numberSpans("28 battery", listOf("28", "635")))
    }
}
