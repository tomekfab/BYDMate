package com.bydmate.app.ui.widget

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmate.app.R
import com.bydmate.app.data.nativestack.VehicleKind
import com.bydmate.app.domain.usage.RealRange
import com.bydmate.app.ui.dashboard.HybridPetrolPresentation
import com.bydmate.app.ui.dashboard.petrolLitresText

/** A split button: ready, starting its pair, or inert because an app is missing. */
internal enum class SplitButtonState { READY, OPENING, NOT_INSTALLED }

/** Everything the three buttons of layout A show. Icons are the apps' own launcher icons, if found. */
@Immutable
internal data class WidgetButtonsState(
    val pocketCasts: SplitButtonState = SplitButtonState.READY,
    val spotify: SplitButtonState = SplitButtonState.READY,
    val heat: HeatButtonState = HeatButtonState.OFF,
    val wazeIcon: ImageBitmap? = null,
    val pocketCastsIcon: ImageBitmap? = null,
    val spotifyIcon: ImageBitmap? = null,
)

/**
 * Layout A (6.9) — [WidgetStyle.WIDTH_DP] × [WidgetStyle.HEIGHT_DP] dp.
 *
 * Left: the real range as the hero, its battery and petrol parts (electric car: the battery
 * percent), and this drive. A 12 V warning replaces the drive line and colours the border.
 * Right: three stacked buttons — Waze + Pocket Casts, Waze + Spotify, and seat + wheel heating.
 *
 * Touches never reach Compose: WidgetController's touch listener owns drag and tap and maps a tap
 * through [WidgetGestureLogic.hitTest]. [onTap] serves the accessibility actions only; [pressed]
 * is the button under a resting finger, set by the same listener.
 */
@Composable
internal fun FloatingWidgetView(
    soc: Int?,
    rangeKm: Double?,
    tripDistanceKm: Double?,
    tripKwh: Double?,
    voltage12v: Double?,
    alpha: Float,
    scaleFactor: Float = 1.0f,
    kind: VehicleKind = VehicleKind.EV,
    petrol: HybridPetrolPresentation? = null,
    realRange: RealRange? = null,
    buttons: WidgetButtonsState = WidgetButtonsState(),
    pressed: WidgetTarget? = null,
    onTap: (WidgetTarget) -> Unit = {},
) {
    val status = widgetBorderStatus(kind, soc, voltage12v)
    val warning = status == Status.WARN || status == Status.CRIT
    val shape = RoundedCornerShape(WidgetStyle.CORNER_DP.dp)

    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density * scaleFactor,
        fontScale = baseDensity.fontScale,
    )

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        Row(
            modifier = Modifier
                .alpha(alpha.coerceIn(0.3f, 1.0f))
                .size(width = WidgetStyle.WIDTH_DP.dp, height = WidgetStyle.HEIGHT_DP.dp)
                .shadow(elevation = 6.dp, shape = shape)
                .background(WidgetStyle.surface.copy(alpha = WidgetStyle.SURFACE_ALPHA), shape)
                .border(if (warning) 1.5.dp else 1.dp, widgetBorderColor(status), shape)
                .padding(
                    start = WidgetStyle.PADDING_START_DP.dp,
                    top = WidgetStyle.PADDING_DP.dp,
                    end = WidgetStyle.PADDING_DP.dp,
                    bottom = WidgetStyle.PADDING_DP.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InfoColumn(
                soc = soc,
                rangeKm = rangeKm,
                tripDistanceKm = tripDistanceKm,
                tripKwh = tripKwh,
                voltage12v = voltage12v,
                kind = kind,
                petrol = petrol,
                realRange = realRange,
                onOpen = { onTap(WidgetTarget.OPEN_APP) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            Spacer(Modifier.width(WidgetStyle.INFO_GAP_DP.dp))
            ButtonColumn(buttons, pressed, onTap)
        }
    }
}

// ---- Info side ----

@Composable
@Suppress("LongParameterList") // one flat input per line of the info side
private fun InfoColumn(
    soc: Int?,
    rangeKm: Double?,
    tripDistanceKm: Double?,
    tripKwh: Double?,
    voltage12v: Double?,
    kind: VehicleKind,
    petrol: HybridPetrolPresentation?,
    realRange: RealRange?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hybrid = widgetShowsFuel(kind)
    val rangeLines = if (hybrid) {
        widgetRangeLines(
            realRange,
            WidgetRangeTemplates(
                headline = stringResource(R.string.widget_range_headline),
                parts = stringResource(R.string.widget_range_parts),
                band = stringResource(R.string.widget_range_band),
                battery = stringResource(R.string.widget_range_battery),
                petrol = stringResource(R.string.widget_range_petrol),
                lastKnown = stringResource(R.string.widget_range_last_known),
            ),
        )
    } else null
    val heroText = rangeLines?.valueText ?: rangeKm?.let { "%.0f".format(it) } ?: "—"
    val heroColor = if (rangeLines?.lastKnown == true) WidgetStyle.textSecondary else WidgetStyle.textPrimary

    val socStatus = if (hybrid) Status.OK else widgetSocStatus(soc)
    val socColor = when (socStatus) {
        Status.WARN, Status.CRIT -> statusTextColor(socStatus)
        else -> WidgetStyle.battery
    }
    val parts: AnnotatedString? = when {
        rangeLines?.parts != null -> colored(
            widgetPartsLine(rangeLines)!!,
            listOf(rangeLines.batteryKm.toString() to WidgetStyle.battery, rangeLines.petrolKm.toString() to WidgetStyle.petrol),
        )
        rangeLines?.lastKnown == true -> AnnotatedString(rangeLines.lastKnownText)
        soc != null -> {
            val percent = "$soc%"
            colored(stringResource(R.string.widget_battery_percent, soc), listOf(percent to socColor))
        }
        else -> null
    }

    val volts = widgetWarningVolts(voltage12v)
    val driveKm = widgetDriveKm(tripDistanceKm)
    val driveLine = driveKm?.let { km ->
        val distance = if (km is Int) stringResource(R.string.widget_drive_km_whole, km)
            else stringResource(R.string.widget_trip_km_value, km.toDouble())
        val amount = if (hybrid) petrol?.petrolLitresText(context)
            else tripKwh?.takeIf { it >= 0.0 }?.let { stringResource(R.string.widget_drive_kwh, it) }
        if (amount != null) stringResource(R.string.widget_drive_line, distance, amount)
        else stringResource(R.string.widget_drive_line_distance, distance)
    }
    val warningLine = volts?.let { stringResource(R.string.widget_warning_12v, it) }

    val unit = stringResource(R.string.widget_unit_km)
    val openLabel = stringResource(R.string.widget_cd_open_app)
    val description = listOfNotNull("$heroText $unit", parts?.text, warningLine ?: driveLine).joinToString(". ")

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = description
            role = Role.Button
            onClick(label = openLabel) {
                onOpen()
                true
            }
        },
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = heroText,
                fontSize = 37.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.SemiBold,
                style = WidgetNumberStyle,
                color = heroColor,
                maxLines = 1,
            )
            Text(
                text = " $unit",
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                style = WidgetNumberStyle,
                color = WidgetStyle.textSecondary,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (parts != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = parts,
                    fontSize = 13.sp,
                    style = WidgetNumberStyle,
                    color = WidgetStyle.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // A low battery is never shown by colour alone.
                MetricWarning(socStatus)
            }
        }
        when {
            warningLine != null -> Text(
                text = warningLine,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = WidgetNumberStyle,
                color = statusTextColor(widgetVoltStatus(voltage12v)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            driveLine != null -> Text(
                text = driveLine,
                fontSize = 13.sp,
                style = WidgetNumberStyle,
                color = WidgetStyle.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** [text] with each value of [values] drawn semibold in its colour. */
private fun colored(text: String, values: List<Pair<String, Color>>): AnnotatedString {
    val spans = numberSpans(text, values.map { it.first })
    return buildAnnotatedString {
        append(text)
        // numberSpans skips a value it cannot find, so match colours by the text under each span.
        val remaining = values.toMutableList()
        spans.forEach { span ->
            val value = text.substring(span.first, span.last + 1)
            val index = remaining.indexOfFirst { it.first == value }
            val color = if (index >= 0) remaining.removeAt(index).second else WidgetStyle.textPrimary
            addStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold), span.first, span.last + 1)
        }
    }
}

/** Secondary line under the hero range: the battery and petrol parts, or the last-known note. */
internal fun widgetPartsLine(lines: WidgetRangeLines?): String? = when {
    lines == null -> null
    lines.parts == null -> if (lines.lastKnown) lines.lastKnownText else null
    lines.lastKnown -> "${lines.lastKnownText} · ${lines.parts}"
    else -> lines.parts
}

// ---- Buttons ----

@Composable
private fun ButtonColumn(buttons: WidgetButtonsState, pressed: WidgetTarget?, onTap: (WidgetTarget) -> Unit) {
    Column(
        modifier = Modifier.width(WidgetStyle.BUTTON_WIDTH_DP.dp),
        verticalArrangement = Arrangement.spacedBy(WidgetStyle.BUTTON_GAP_DP.dp, Alignment.CenterVertically),
    ) {
        SplitButton(
            name = stringResource(R.string.widget_app_pocket_casts),
            state = buttons.pocketCasts,
            wazeIcon = buttons.wazeIcon,
            appIcon = buttons.pocketCastsIcon,
            fallback = PodcastGlyph,
            pressed = pressed == WidgetTarget.SPLIT_POCKET_CASTS,
            onClick = { onTap(WidgetTarget.SPLIT_POCKET_CASTS) },
        )
        SplitButton(
            name = stringResource(R.string.widget_app_spotify),
            state = buttons.spotify,
            wazeIcon = buttons.wazeIcon,
            appIcon = buttons.spotifyIcon,
            fallback = MusicGlyph,
            pressed = pressed == WidgetTarget.SPLIT_SPOTIFY,
            onClick = { onTap(WidgetTarget.SPLIT_SPOTIFY) },
        )
        HeatButton(
            state = buttons.heat,
            pressed = pressed == WidgetTarget.HEAT,
            onClick = { onTap(WidgetTarget.HEAT) },
        )
    }
}

@Composable
private fun SplitButton(
    name: String,
    state: SplitButtonState,
    wazeIcon: ImageBitmap?,
    appIcon: ImageBitmap?,
    fallback: ImageVector,
    pressed: Boolean,
    onClick: () -> Unit,
) {
    val label = when (state) {
        SplitButtonState.READY -> name
        SplitButtonState.OPENING -> stringResource(R.string.widget_button_opening)
        SplitButtonState.NOT_INSTALLED -> stringResource(R.string.widget_button_not_installed)
    }
    val description = when (state) {
        SplitButtonState.READY -> stringResource(R.string.widget_cd_split_pair, name)
        SplitButtonState.OPENING -> stringResource(R.string.widget_cd_split_opening, name)
        SplitButtonState.NOT_INSTALLED -> stringResource(R.string.widget_cd_not_installed, name)
    }
    WidgetButton(
        label = label,
        description = description,
        active = state == SplitButtonState.OPENING,
        dimmed = state == SplitButtonState.NOT_INSTALLED,
        pressed = pressed,
        onClick = onClick.takeIf { state == SplitButtonState.READY },
    ) {
        Tile(bitmap = wazeIcon, glyph = NavigationGlyph)
        if (state == SplitButtonState.OPENING) {
            SpinnerTile()
        } else {
            Tile(bitmap = appIcon, glyph = fallback, overlap = true)
        }
    }
}

@Composable
private fun HeatButton(state: HeatButtonState, pressed: Boolean, onClick: () -> Unit) {
    val on = state == HeatButtonState.ON
    val busy = state == HeatButtonState.TURNING_ON || state == HeatButtonState.TURNING_OFF
    val tint = if (on) WidgetStyle.battery else WidgetStyle.textPrimary
    WidgetButton(
        label = stringResource(
            when (state) {
                HeatButtonState.OFF -> R.string.widget_button_heat
                HeatButtonState.ON -> R.string.widget_button_heat_on
                HeatButtonState.TURNING_ON -> R.string.widget_button_heat_turning_on
                HeatButtonState.TURNING_OFF -> R.string.widget_button_heat_turning_off
            },
        ),
        description = stringResource(
            when {
                busy -> R.string.widget_cd_heat_busy
                on -> R.string.widget_cd_heat_on
                else -> R.string.widget_cd_heat_off
            },
        ),
        active = on || busy,
        activeBorder = if (on) 2.dp else 1.dp,
        dimmed = false,
        pressed = pressed,
        // The car is still answering the last tap: a second tap would not be sent.
        onClick = onClick.takeIf { !busy },
    ) {
        Tile(glyph = SeatHeatGlyph, tint = tint)
        if (busy) SpinnerTile() else Tile(glyph = WheelGlyph, tint = tint, overlap = true)
    }
}

/** The second tile of a button whose action is on its way: a small spinner. */
@Composable
private fun SpinnerTile() {
    Tile(overlap = true) {
        CircularProgressIndicator(
            modifier = Modifier.size(11.dp),
            color = WidgetStyle.battery,
            strokeWidth = 1.5.dp,
        )
    }
}

@Composable
@Suppress("LongParameterList") // every visual state of one button
private fun WidgetButton(
    label: String,
    description: String,
    active: Boolean,
    dimmed: Boolean,
    onClick: (() -> Unit)?,
    activeBorder: Dp = 1.dp,
    pressed: Boolean = false,
    tiles: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(WidgetStyle.BUTTON_CORNER_DP.dp)
    Box(
        modifier = Modifier
            .size(WidgetStyle.BUTTON_WIDTH_DP.dp, WidgetStyle.BUTTON_HEIGHT_DP.dp)
            // Pressed: a lighter face and a slight shrink, unlike any resting state, so the
            // finger sees the button take the touch even on a button that is already on.
            .scale(if (pressed) PRESSED_SCALE else 1f)
            .alpha(if (dimmed) DIMMED_ALPHA else 1f)
            .clip(shape)
            .background(
                when {
                    pressed -> WidgetStyle.tile
                    active -> WidgetStyle.buttonActive
                    else -> WidgetStyle.button
                },
            )
            .border(
                width = if (active) activeBorder else 1.dp,
                color = if (active) WidgetStyle.battery else WidgetStyle.buttonBorder,
                shape = shape,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                if (onClick == null) disabled() else onClick { onClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { tiles() }
            Text(
                text = label,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = WidgetStyle.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** One 19 dp icon tile: the app's own icon when found, else a plain glyph. */
@Composable
private fun Tile(
    bitmap: ImageBitmap? = null,
    glyph: ImageVector? = null,
    tint: Color = WidgetStyle.textPrimary,
    overlap: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = Modifier
            .then(if (overlap) Modifier.offset(x = (-4).dp) else Modifier)
            .size(WidgetStyle.TILE_DP.dp)
            .clip(shape)
            .background(WidgetStyle.tile)
            .border(1.3.dp, WidgetStyle.button, shape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            content != null -> content()
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            glyph != null -> Icon(glyph, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        }
    }
}

private const val DIMMED_ALPHA = 0.45f
private const val PRESSED_SCALE = 0.95f

/** Plain stroke glyphs on a 24-unit grid, the mockup's stand-ins for a missing app icon. */
private fun strokeGlyph(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { d ->
            addPath(
                pathData = addPathNodes(d),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private val NavigationGlyph = strokeGlyph("navigation", "M3 11L22 2L13 21L11 13Z")
private val PodcastGlyph = strokeGlyph(
    "podcast",
    "M9 5a3 3 0 0 1 6 0v6a3 3 0 0 1 -6 0Z",
    "M19 10v1a7 7 0 0 1 -14 0v-1M12 18v4",
)
private val MusicGlyph = strokeGlyph(
    "music",
    "M9 18V5l12 -2v13",
    "M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
    "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
)
private val SeatHeatGlyph = strokeGlyph(
    "seat_heat",
    "M7 3v10a2 2 0 0 0 2 2h8l2 6",
    "M7 13h-1",
    "M11 3c1 1 1 2 0 3s-1 2 0 3",
)
private val WheelGlyph = strokeGlyph(
    "steering_wheel",
    "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0",
    "M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
    "M3.5 10h6.5M14 10h6.5M12 14v7",
)

// ---- Shared bits ----

/** Keep a non-color warning beside the value that caused it. */
@Composable
private fun MetricWarning(status: Status) {
    if (status != Status.WARN && status != Status.CRIT) return
    Spacer(Modifier.width(3.dp))
    Icon(
        imageVector = Icons.Outlined.WarningAmber,
        contentDescription = stringResource(
            if (status == Status.CRIT) R.string.widget_cd_critical else R.string.widget_cd_warning,
        ),
        tint = statusTextColor(status),
        modifier = Modifier.size(13.dp),
    )
}

/** Sans-serif with tabular figures, so digits keep a fixed width as values change. */
private val WidgetNumberStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontFeatureSettings = "tnum",
)

/** Neutral text unless the status is a real warning: amber for WARN, coral for CRIT. */
private fun statusTextColor(status: Status): Color = when (status) {
    Status.WARN -> WidgetStyle.warn
    Status.CRIT -> WidgetStyle.critical
    else -> WidgetStyle.textPrimary
}

/** Only a confirmed hybrid shows the petrol side of the real range. */
internal fun widgetShowsFuel(kind: VehicleKind): Boolean = kind == VehicleKind.HYBRID

// ---- Status model (covered by WidgetStyleTest and WidgetInfoTest) ----

internal enum class Status { OK, WARN, CRIT, NO_DATA }

internal fun widgetSocStatus(soc: Int?): Status = when {
    soc == null -> Status.NO_DATA
    soc < 15 -> Status.CRIT
    soc < 30 -> Status.WARN
    else -> Status.OK
}

internal fun widgetVoltStatus(v12: Double?): Status = when {
    v12 == null -> Status.OK
    v12 < 12.0 -> Status.CRIT
    v12 < 12.5 -> Status.WARN
    else -> Status.OK
}

internal fun severity(s: Status): Int = when (s) {
    Status.NO_DATA -> -1
    Status.OK -> 0
    Status.WARN -> 1
    Status.CRIT -> 2
}
