package com.bydmate.app.ui.automation

import com.bydmate.app.data.local.entity.TriggerDef
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The widget button trigger was removed in 6.9. Rules saved before still carry it; they must
 * keep loading so the user sees them in Automate (they never fire).
 */
class ButtonPressTriggerTest {

    private fun oldTrigger(button: Int) = TriggerDef(
        param = "button", chineseName = "", operator = "==", value = button.toString(),
        displayName = "Przycisk $button", kind = "button_press",
    )

    @Test fun `an old button_press trigger survives toJson then fromJson`() {
        val original = oldTrigger(2)
        assertEquals(original, TriggerDef.fromJson(original.toJson()))
    }

    @Test fun `an old button_press trigger survives the rule column JSON`() {
        val list = listOf(oldTrigger(1), oldTrigger(4))
        assertEquals(list, TriggerDef.listFromJson(TriggerDef.listToJson(list)))
    }
}
