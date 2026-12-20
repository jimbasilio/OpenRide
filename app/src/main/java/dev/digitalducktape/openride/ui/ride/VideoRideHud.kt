package dev.digitalducktape.openride.ui.ride

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.digitalducktape.openride.core.ride.RideGoal
import dev.digitalducktape.openride.core.sensor.ConnectionState
import dev.digitalducktape.openride.ui.common.TimeFormat
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrIcons
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSize
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.zoneColor

/**
 * Display state for the permanent Heart Rate slot in [VideoMetricsDock].
 *
 * Keeping the slot fixed avoids horizontal layout jumps if an Apple Watch / DirCon bridge or
 * BLE strap connects mid-ride.
 */
sealed interface VideoHrDisplay {
    /** No BLE strap paired and no local HR bridge active. */
    data object Off : VideoHrDisplay

    /** A paired strap (or connecting source) has not sent its first valid BPM yet. */
    data object Waiting : VideoHrDisplay

    /** Live heart-rate sample is flowing. */
    data class Live(val bpm: Int) : VideoHrDisplay

    /** Previously live source dropped or went stale. */
    data object Lost : VideoHrDisplay
}

/** Pure formatting & state helpers for the compact video-ride HUD (plain-JUnit testable). */
object VideoHudLabels {
    const val DASH = "--"

    fun elapsed(elapsedSec: Int): String = TimeFormat.elapsed(elapsedSec)

    /** True once the clock crosses 1 hour (`H:MM:SS`) so the pillarbox timer scales to fit. */
    fun isLongElapsed(elapsedSec: Int): Boolean = elapsedSec >= 3_600

    fun goalLabel(goal: RideGoal): String? = when (goal) {
        is RideGoal.Duration -> "GOAL ${TimeFormat.elapsed(goal.targetSec)}"
        is RideGoal.Output -> "GOAL %.0f KJ".format(goal.targetKj)
        RideGoal.None -> null
    }

    /** Short notice for the left pillarbox when sensors are down or the ride auto-paused. */
    fun statusNotice(uiState: InRideUiState): String? = when {
        !uiState.sensorsAvailable -> "NO SENSORS"
        uiState.autoPaused -> "AUTO-PAUSED"
        else -> null
    }

    /** Maps [InRideUiState]'s HR fields to the four visual states of the dock's HR cell. */
    fun heartRate(uiState: InRideUiState): VideoHrDisplay {
        val bpm = uiState.heartRateBpm
        return when {
            uiState.heartRateConnected && bpm != null -> VideoHrDisplay.Live(bpm)
            uiState.heartRateConnectionState == ConnectionState.Disconnected -> VideoHrDisplay.Lost
            uiState.heartRatePaired || uiState.heartRateConnected -> VideoHrDisplay.Waiting
            else -> VideoHrDisplay.Off
        }
    }

    /** Direction of current reading vs running average, or `null` when offline or equal. */
    fun trend(live: Boolean, current: Int, avg: Int): Boolean? =
        if (!live || current == avg) null else current > avg
}

// --- Video HUD typography (derived locally so shared OrType / OrTokensTest floors stay untouched) ---

private val VideoTimerStyle = TextStyle(
    fontSize = 32.sp,
    lineHeight = 36.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
private val VideoTimerLongStyle = TextStyle(
    fontSize = 24.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
private val VideoMetricValueStyle = TextStyle(
    fontSize = 48.sp,
    lineHeight = 52.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = "tnum",
)
private val VideoHeaderStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 1.2.sp,
)
private val VideoFlankLabelStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoFlankValueStyle = TextStyle(
    fontSize = 18.sp,
    lineHeight = 22.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)
private val VideoTripValueStyle = TextStyle(
    fontSize = 20.sp,
    lineHeight = 24.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
)
private val VideoTripUnitStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontWeight = FontWeight.Medium,
)
private val VideoStatusPillStyle = TextStyle(
    fontSize = 14.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 0.6.sp,
)

private val DockHeight = 96.dp
private val PillarboxWidth = 112.dp
private val RightControlWidth = 104.dp

/**
 * Elapsed clock tucked cleanly inside the left 128 dp pillarbox beside the 16:9 class video,
 * keeping the instructor's head and upper frame completely clear.
 */
@Composable
fun VideoElapsedPanel(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
) {
    val longClock = VideoHudLabels.isLongElapsed(uiState.elapsedSec)
    val notice = VideoHudLabels.statusNotice(uiState)
    val goal = VideoHudLabels.goalLabel(uiState.goal)

    Column(
        modifier = modifier
            .width(PillarboxWidth)
            .padding(start = OrSpacing.sm, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = VideoHudLabels.elapsed(uiState.elapsedSec),
            style = if (longClock) VideoTimerLongStyle else VideoTimerStyle,
            color = OrColors.OnBackground,
            maxLines = 1,
        )
        Text(
            text = if (uiState.isPaused) "PAUSED" else "ELAPSED",
            style = VideoHeaderStyle,
            color = if (uiState.isPaused) OrColors.Warning else OrColors.OnSurfaceMuted,
            maxLines = 1,
        )
        if (goal != null) {
            Text(
                text = goal,
                style = VideoFlankLabelStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (notice != null) {
            Text(
                text = notice,
                style = VideoStatusPillStyle,
                color = OrColors.Warning,
                maxLines = 2,
                modifier = Modifier
                    .padding(top = OrSpacing.sm)
                    .clip(OrShapes.Small)
                    .background(OrColors.SurfaceRaised)
                    .border(1.dp, OrColors.Warning.copy(alpha = 0.5f), OrShapes.Small)
                    .padding(horizontal = OrSpacing.sm, vertical = OrSpacing.xs),
            )
        }
    }
}

/**
 * Compact ride controls tucked cleanly inside the right 128 dp pillarbox:
 * - Row 1: 48×48 Mute + 48×48 Pause/Resume icon buttons (8 dp gap)
 * - Row 2 (16 dp below): subtle outlined 104×48 End button (still opens confirm dialog)
 * - Row 3 (16 dp below): 104×48 Hide HUD / Fullscreen toggle
 */
@Composable
fun VideoRideControls(
    classMuted: Boolean,
    isPaused: Boolean,
    onToggleMute: () -> Unit,
    onPauseResume: () -> Unit,
    onEndRide: () -> Unit,
    onHideHud: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(top = 12.dp, end = 12.dp)
            .width(RightControlWidth),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.md),
        horizontalAlignment = Alignment.End,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
            HudIconButton(
                icon = if (classMuted) OrIcons.VolumeOff else OrIcons.VolumeUp,
                contentDescription = if (classMuted) "Unmute class" else "Mute class",
                containerColor = OrColors.SurfaceRaised,
                contentColor = if (classMuted) OrColors.Warning else OrColors.OnBackground,
                onClick = onToggleMute,
                modifier = Modifier.size(OrSize.Button),
            )
            HudIconButton(
                icon = if (isPaused) OrIcons.Play else OrIcons.Pause,
                contentDescription = if (isPaused) "Resume ride" else "Pause ride",
                containerColor = if (isPaused) OrColors.Accent else OrColors.SurfaceRaised,
                contentColor = if (isPaused) OrColors.OnAccent else OrColors.OnBackground,
                onClick = onPauseResume,
                modifier = Modifier.size(OrSize.Button),
            )
        }

        // End ride is the least-used, highest-consequence action: subtle outline rather than
        // screaming neon fill, spaced 16 dp away from Pause to prevent accidental mid-ride taps.
        Surface(
            onClick = onEndRide,
            shape = OrShapes.Small,
            color = Color.Transparent,
            border = BorderStroke(1.dp, OrColors.Outline),
            modifier = Modifier
                .width(RightControlWidth)
                .height(OrSize.Button),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "End",
                    style = OrType.Button,
                    color = OrColors.OnBackground,
                    maxLines = 1,
                )
            }
        }

        HudIconButton(
            icon = OrIcons.Fullscreen,
            contentDescription = "Hide ride HUD",
            containerColor = OrColors.SurfaceRaised,
            contentColor = OrColors.OnBackground,
            onClick = onHideHud,
            modifier = Modifier
                .width(RightControlWidth)
                .height(OrSize.Button),
        )
    }
}

/** Single 48×48 corner button that brings the HUD back after full-bleed mode. */
@Composable
fun RestoreHudButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HudIconButton(
        icon = OrIcons.FullscreenExit,
        contentDescription = "Show ride HUD",
        containerColor = OrColors.SurfaceRaised,
        contentColor = OrColors.OnBackground,
        borderColor = OrColors.Outline,
        onClick = onClick,
        modifier = modifier
            .padding(start = OrSpacing.sm, top = 12.dp)
            .size(OrSize.Button),
    )
}

@Composable
private fun HudIconButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
) {
    val borderMod = if (borderColor != null) {
        Modifier.border(1.dp, borderColor, OrShapes.Small)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .clip(OrShapes.Small)
            .background(containerColor)
            .then(borderMod)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(OrSize.IconInline),
        )
    }
}

/**
 * Solid 96 dp bottom telemetry dock for [VideoRideScreen].
 *
 * Sits cleanly beneath the 16:9 class video (0% video obstruction) and consolidates all four
 * primary readings (Cadence, Output, Resistance, Heart Rate) plus Speed / Distance / Total Output
 * into a single 96 dp tier.
 */
@Composable
fun VideoMetricsDock(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
) {
    val live = uiState.sensorsAvailable
    val dash = VideoHudLabels.DASH
    val dividerColor = OrColors.Outline

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DockHeight)
            .background(OrColors.Surface)
            .drawBehind {
                // 1 dp top border drawn inside bounds so it consumes zero extra layout height.
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, 0.5.dp.toPx()),
                    end = Offset(size.width, 0.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = OrSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Horizontal weights match the 1280 dp Bike+ budget: 16 + 248 + 280 + 240 + 200 + 280 + 16.
        PrimaryDockCell(
            header = "CADENCE · RPM",
            value = if (live) "${uiState.metrics.cadenceRpm}" else dash,
            avg = "${uiState.aggregates.avgCadence}",
            avgTrend = VideoHudLabels.trend(live, uiState.metrics.cadenceRpm, uiState.aggregates.avgCadence),
            best = "${uiState.aggregates.maxCadence}",
            showRightDivider = true,
            modifier = Modifier.weight(248f),
        )
        PrimaryDockCell(
            header = "OUTPUT · W",
            value = if (live) "${uiState.metrics.powerWatts}" else dash,
            valueColor = uiState.currentZone?.let { zoneColor(it) } ?: OrColors.OnBackground,
            avg = "${uiState.aggregates.avgPower}",
            avgTrend = VideoHudLabels.trend(live, uiState.metrics.powerWatts, uiState.aggregates.avgPower),
            best = "${uiState.aggregates.maxPower}",
            showRightDivider = true,
            modifier = Modifier.weight(280f),
        )
        PrimaryDockCell(
            header = "RESISTANCE · %",
            value = if (live) "${uiState.metrics.resistancePercent}" else dash,
            avg = "${uiState.aggregates.avgResistance}",
            avgTrend = VideoHudLabels.trend(live, uiState.metrics.resistancePercent, uiState.aggregates.avgResistance),
            best = null,
            showRightDivider = true,
            modifier = Modifier.weight(240f),
        )
        HeartRateDockCell(
            display = VideoHudLabels.heartRate(uiState),
            showRightDivider = true,
            modifier = Modifier.weight(200f),
        )
        TripDockCell(
            uiState = uiState,
            modifier = Modifier.weight(280f),
        )
    }
}

@Composable
private fun PrimaryDockCell(
    header: String,
    value: String,
    avg: String,
    avgTrend: Boolean?,
    best: String?,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
    valueColor: Color = OrColors.OnBackground,
) {
    Column(
        modifier = modifier
            .dockCellDivider(showRightDivider)
            .padding(horizontal = 12.dp, vertical = OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        Text(
            text = header,
            style = VideoHeaderStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            Text(
                text = value,
                style = VideoMetricValueStyle,
                color = valueColor,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier.height(46.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AvgBestLine(label = "AVG", value = avg, trend = avgTrend)
                if (best != null) {
                    AvgBestLine(label = "BEST", value = best, trend = null)
                }
            }
        }
    }
}

@Composable
private fun AvgBestLine(
    label: String,
    value: String,
    trend: Boolean?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        if (trend != null) {
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = if (trend) "above average" else "below average",
                tint = if (trend) OrColors.Success else OrColors.OnSurfaceMuted,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (trend) 180f else 0f),
            )
        }
        Text(
            text = label,
            style = VideoFlankLabelStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            style = VideoFlankValueStyle,
            color = OrColors.OnBackground,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeartRateDockCell(
    display: VideoHrDisplay,
    showRightDivider: Boolean,
    modifier: Modifier = Modifier,
) {
    val heartIcon = when (display) {
        VideoHrDisplay.Off -> OrIcons.HeartOutline
        else -> OrIcons.Heart
    }
    val heartTint = when (display) {
        VideoHrDisplay.Off -> OrColors.OnSurfaceMuted
        VideoHrDisplay.Waiting, is VideoHrDisplay.Live -> OrColors.Info
        VideoHrDisplay.Lost -> OrColors.Warning
    }
    val mainText = when (display) {
        is VideoHrDisplay.Live -> "${display.bpm}"
        else -> VideoHudLabels.DASH
    }
    val mainColor = when (display) {
        is VideoHrDisplay.Live -> OrColors.OnBackground
        else -> OrColors.OnSurfaceMuted
    }
    val stateLabel = when (display) {
        VideoHrDisplay.Off -> "Off"
        VideoHrDisplay.Waiting -> "Waiting"
        VideoHrDisplay.Lost -> "Lost"
        is VideoHrDisplay.Live -> null
    }
    val stateColor = when (display) {
        VideoHrDisplay.Lost -> OrColors.Warning
        else -> OrColors.OnSurfaceMuted
    }

    Column(
        modifier = modifier
            .dockCellDivider(showRightDivider)
            .padding(horizontal = 12.dp, vertical = OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = heartIcon,
                contentDescription = null,
                tint = heartTint,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "HR · BPM",
                style = VideoHeaderStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
        ) {
            Text(
                text = mainText,
                style = if (display == VideoHrDisplay.Off) {
                    VideoMetricValueStyle.copy(fontSize = 32.sp, fontWeight = FontWeight.Medium)
                } else {
                    VideoMetricValueStyle
                },
                color = mainColor,
                maxLines = 1,
            )
            if (stateLabel != null) {
                Text(
                    text = stateLabel,
                    style = VideoFlankLabelStyle,
                    color = stateColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TripDockCell(
    uiState: InRideUiState,
    modifier: Modifier = Modifier,
) {
    val live = uiState.sensorsAvailable
    val dash = VideoHudLabels.DASH
    val speedValue = if (live) "%.1f".format(uiState.units.speed(uiState.metrics.speedMph)) else dash
    val distanceValue = if (live) "%.2f".format(uiState.units.distance(uiState.distanceMiles)) else dash
    val totalValue = "%.0f".format(uiState.liveOutputKj)

    Column(
        modifier = modifier
            .padding(start = 12.dp, end = OrSpacing.xs, top = OrSpacing.sm, bottom = OrSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(OrSpacing.xs),
    ) {
        TripRow(label = "SPEED", value = speedValue, unit = uiState.units.speedUnit)
        TripRow(label = "DISTANCE", value = distanceValue, unit = uiState.units.distanceUnit)
        TripRow(label = "TOTAL", value = totalValue, unit = "kJ")
    }
}

@Composable
private fun TripRow(
    label: String,
    value: String,
    unit: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = VideoFlankLabelStyle,
            color = OrColors.OnSurfaceMuted,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.xs),
        ) {
            Text(
                text = value,
                style = VideoTripValueStyle,
                color = OrColors.OnBackground,
                maxLines = 1,
            )
            Text(
                text = unit,
                style = VideoTripUnitStyle,
                color = OrColors.OnSurfaceMuted,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 1.dp),
            )
        }
    }
}

private fun Modifier.dockCellDivider(enabled: Boolean): Modifier =
    if (!enabled) {
        this
    } else {
        drawBehind {
            val inset = 12.dp.toPx()
            drawLine(
                color = OrColors.Outline,
                start = Offset(size.width - 0.5.dp.toPx(), inset),
                end = Offset(size.width - 0.5.dp.toPx(), size.height - inset),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }
