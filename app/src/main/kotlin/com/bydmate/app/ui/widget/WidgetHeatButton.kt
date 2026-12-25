package com.bydmate.app.ui.widget

import com.bydmate.app.ui.automation.LevelFamily

/**
 * The widget's "Seat + wheel" button: driver seat heating and steering wheel heating as one
 * switch. Uses the same commands Automate sends, so every gate of [com.bydmate.app.data.automation.ActionDispatcher]
 * applies.
 */
internal object WidgetHeatButton {

    /** Steering wheel heat state as the daemon reports it (see ActionDispatcher): 2 = on, 1 = off. */
    private const val WHEEL_ON = 2
    private const val SEAT_LEVEL_ON = 1
    private const val WHEEL_ON_COMMAND = "方向盘加热"
    private const val WHEEL_OFF_COMMAND = "关闭方向盘加热"

    /** On when the driver seat heats at any level or the wheel heats. Unknown readings are not "on". */
    fun isOn(seatLevel: Int?, wheelState: Int?): Boolean = (seatLevel ?: 0) > 0 || wheelState == WHEEL_ON

    /** Off: seat to level 1 and wheel on. On: both off. */
    fun commandsForTap(on: Boolean): List<String> =
        if (on) listOf(LevelFamily.SEAT_HEAT_DRIVER.command(0), WHEEL_OFF_COMMAND)
        else listOf(LevelFamily.SEAT_HEAT_DRIVER.command(SEAT_LEVEL_ON), WHEEL_ON_COMMAND)
}

/** What the heat button shows. TURNING_* = the commands are on their way to the car. */
internal enum class HeatButtonState { OFF, ON, TURNING_ON, TURNING_OFF }

/**
 * State of the heat button. The wheel state comes from [readWheel] (the helper daemon; it is not
 * in the data snapshot), the seat level from the caller's snapshot.
 *
 * A tap is [begin] (at once, on the main thread: the button says "Turning on…" before anything
 * is sent) and then [send], which takes 1–3 s while the car confirms both commands. After a
 * successful send the button shows the new state for up to [OPTIMISTIC_MS] or until the car
 * reports it.
 */
internal class WidgetHeatToggle(
    private val readWheel: suspend () -> Int?,
    private val dispatch: suspend (String) -> Boolean,
    private val now: () -> Long,
) {
    @Volatile private var wheelState: Int? = null
    @Volatile private var pendingOn: Boolean? = null
    @Volatile private var pendingUntilMs: Long = 0L
    /** The state a tap asked for while its commands are in flight; null when idle. */
    @Volatile private var turningOn: Boolean? = null

    /** Reads the wheel state again. A failed read leaves the highlight to the seat level. */
    suspend fun refresh() {
        wheelState = readWheel()
    }

    fun isOn(seatLevel: Int?): Boolean {
        val measured = WidgetHeatButton.isOn(seatLevel, wheelState)
        val pending = pendingOn ?: return measured
        if (measured == pending || now() > pendingUntilMs) {
            pendingOn = null
            return measured
        }
        return pending
    }

    fun state(seatLevel: Int?): HeatButtonState {
        turningOn?.let { return if (it) HeatButtonState.TURNING_ON else HeatButtonState.TURNING_OFF }
        return if (isOn(seatLevel)) HeatButtonState.ON else HeatButtonState.OFF
    }

    /**
     * Starts a tap: remembers the state it asks for, so [state] shows TURNING_* at once. False
     * while an earlier tap is still in flight (that tap is not doubled). Main thread only.
     */
    fun begin(seatLevel: Int?): Boolean {
        if (turningOn != null) return false
        turningOn = !isOn(seatLevel)
        return true
    }

    /** Sends the commands of the tap [begin] started. True when every command went through. */
    suspend fun send(): Boolean {
        val target = turningOn ?: return false
        try {
            var ok = true
            for (command in WidgetHeatButton.commandsForTap(on = !target)) {
                if (!dispatch(command)) ok = false
            }
            if (ok) {
                pendingOn = target
                pendingUntilMs = now() + OPTIMISTIC_MS
            } else {
                pendingOn = null
            }
            return ok
        } finally {
            turningOn = null
            refresh()
        }
    }

    companion object {
        const val OPTIMISTIC_MS = 10_000L
    }
}
