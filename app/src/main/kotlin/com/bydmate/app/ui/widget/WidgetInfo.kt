package com.bydmate.app.ui.widget

import com.bydmate.app.data.nativestack.VehicleKind
import kotlin.math.roundToInt

/**
 * Border of layout A. The 12 V battery warns on every car; a low traction battery warns only on
 * an electric car, because a hybrid at a low charge still drives on petrol.
 */
internal fun widgetBorderStatus(kind: VehicleKind, soc: Int?, v12: Double?): Status {
    val volts = widgetVoltStatus(v12)
    val battery = if (widgetShowsFuel(kind)) Status.OK else widgetSocStatus(soc)
    return listOf(volts, battery).filter { it != Status.NO_DATA }.maxByOrNull(::severity) ?: Status.OK
}

/** The 12 V reading to show in the warning line, or null when it is fine or unknown. */
internal fun widgetWarningVolts(v12: Double?): Double? =
    v12?.takeIf { widgetVoltStatus(it) == Status.WARN || widgetVoltStatus(it) == Status.CRIT }

private const val WHOLE_KM_FROM = 9.95

/** This drive's distance: one decimal below 10 km, whole km above. Null when there is no drive. */
internal fun widgetDriveKm(km: Double?): Number? = when {
    km == null || km.isNaN() || km.isInfinite() || km < 0.0 -> null
    km >= WHOLE_KM_FROM -> km.roundToInt()
    else -> (km * 10).roundToInt() / 10.0
}

/**
 * Where each of [values] sits in [text], in the order of [values], so the line can colour them.
 * A value is matched only as a whole number (never inside a longer one) and never twice in the same
 * place, so a translation may put the values in any order. A value not found is skipped.
 */
internal fun numberSpans(text: String, values: List<String>): List<IntRange> {
    val taken = mutableListOf<IntRange>()
    for (value in values.filter { it.isNotEmpty() }) {
        Regex("(?<!\\d)${Regex.escape(value)}(?!\\d)").findAll(text)
            .map { it.range }
            .firstOrNull { span -> taken.none { span.first <= it.last && span.last >= it.first } }
            ?.let(taken::add)
    }
    return taken
}
