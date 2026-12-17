package com.example.ui.game

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import java.util.Locale

/**
 * Compact, tap-transparent developer telemetry overlay showing real Android frame timing,
 * 1% low FPS, P50/P95 latencies, CPU simulation vs GL submission durations, catch-up ticks,
 * and heap + native memory headroom against the 3 GB ceiling.
 */
@Composable
fun GamePerfOverlay(
    perf: PerfMetricsSnapshot,
    modifier: Modifier = Modifier
) {
    val fpsColor = when {
        perf.avgFps >= perf.targetFps - 3f -> RaceGreen
        perf.avgFps >= 40f -> TrackAmber
        else -> ApexRed
    }
    val memColor = when {
        perf.appMemoryMb < 1536f -> RaceGreen
        perf.appMemoryMb < 2048f -> TrackAmber
        else -> ApexRed
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CarbonSurface.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, if (perf.gyroTestModeActive) TrackAmber else HairlineStrong),
        modifier = modifier
            .widthIn(min = 204.dp, max = if (perf.gyroDiagnosticsActive || perf.gyroTestModeActive) 264.dp else 236.dp)
            .testTag("perf_overlay_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (perf.gyroTestModeActive) "DEV + TEST MODE" else "DEV TELEMETRY",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = if (perf.gyroTestModeActive) TrackAmber else ElectricBlue
                )
                Text(
                    text = perf.timingSourceLabel,
                    fontFamily = TelemetryMonoFont,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = SilverMist
                )
            }

            Spacer(modifier = Modifier.height(1.dp))

            PerfRow(
                label = "FPS / 1% LOW",
                value = String.format(Locale.US, "%.1f / %.1f", perf.avgFps, perf.onePercentLowFps),
                valueColor = fpsColor
            )
            PerfRow(
                label = "PACE / DISP",
                value = "${perf.targetFps}Hz / ${perf.displayRefreshHz}Hz",
                valueColor = if (perf.targetFps < 60) TrackAmber else TelemetryWhite
            )
            PerfRow(
                label = "P50 / P95",
                value = String.format(Locale.US, "%.1f / %.1f ms", perf.p50FrameMs, perf.p95FrameMs)
            )
            PerfRow(
                label = "QUALITY / JIT",
                value = String.format(Locale.US, "%s %.1fms", perf.qualityProfileLabel.take(4), perf.frameJitterMs),
                valueColor = if (perf.qualityProfileLabel == "PERFORMANCE") TrackAmber else ElectricBlue
            )
            PerfRow(
                label = "MISSED / CATCHUP",
                value = "${perf.missedFrames} / ${perf.catchUpStepsTotal}",
                valueColor = if (perf.missedFrames > 0) TrackAmber else RaceGreen
            )
            PerfRow(
                label = "SIM 60HZ",
                value = String.format(Locale.US, "%.2f ms (x%d)", perf.cpuSimMs, perf.lastCatchUpSteps)
            )
            PerfRow(
                label = "GL SUBMIT",
                value = String.format(Locale.US, "%.2f ms (%dch)", perf.glSubmitMs, perf.activeChunks)
            )
            PerfRow(
                label = "MEM / CEIL",
                value = String.format(Locale.US, "%.0f / %d MB", perf.appMemoryMb, perf.memoryCeilingMb),
                valueColor = memColor
            )

            if (perf.gyroDiagnosticsActive || perf.gyroTestModeActive) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (perf.gyroTestModeActive) "GYRO TEST MODE" else "GYRO TELEMETRY",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = if (perf.gyroTestModeActive) TrackAmber else ElectricBlue
                    )
                    Text(
                        text = if (perf.gyroLiveReceiving) "RX ACTIVE" else "NO SIGNAL",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (perf.gyroLiveReceiving) RaceGreen else ApexRed
                    )
                }
                PerfRow(
                    label = "SRC / CAL",
                    value = "${perf.gyroSourceLabel} / ${perf.gyroCalStatusLabel}",
                    valueColor = if (perf.gyroCalStatusLabel == "CALIBRATED" || perf.gyroCalStatusLabel == "SAVED") RaceGreen else TrackAmber
                )
                PerfRow(
                    label = "RAW P / R",
                    value = String.format(Locale.US, "%.1f° / %.1f°", perf.gyroRawPitchDeg, perf.gyroRawRollDeg)
                )
                PerfRow(
                    label = "CAL Δ P / R",
                    value = String.format(Locale.US, "%.1f° / %.1f°", perf.gyroDeltaPitchDeg, perf.gyroDeltaRollDeg)
                )
                PerfRow(
                    label = "PHYS STEER",
                    value = String.format(Locale.US, "%+.2f", perf.physicsSteerInput),
                    valueColor = ElectricBlue
                )
                PerfRow(
                    label = "ASSISTS",
                    value = "STR:${perf.effectiveSteeringAssistLabel} STB:${if (perf.effectiveStabilityAssist) "ON" else "OFF"} TC:${if (perf.effectiveTractionControl) "ON" else "OFF"}",
                    valueColor = if (perf.effectiveSteeringAssistLabel == "OFF" && !perf.effectiveStabilityAssist && !perf.effectiveTractionControl) RaceGreen else TrackAmber
                )
            }
        }
    }
}

/**
 * Compact dedicated diagnostic overlay shown automatically when GYRO TEST MODE is active.
 */
@Composable
fun GyroTestOverlay(
    perf: PerfMetricsSnapshot,
    modifier: Modifier = Modifier
) {
    val allAssistsOff = perf.effectiveSteeringAssistLabel == "OFF" &&
        !perf.effectiveStabilityAssist &&
        !perf.effectiveTractionControl
    val assistSummary = "STR:${perf.effectiveSteeringAssistLabel} STB:${if (perf.effectiveStabilityAssist) "ON" else "OFF"} TC:${if (perf.effectiveTractionControl) "ON" else "OFF"}"

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CarbonSurface.copy(alpha = 0.88f),
        border = BorderStroke(1.5.dp, TrackAmber),
        modifier = modifier
            .widthIn(min = 216.dp, max = 256.dp)
            .testTag("gyro_test_overlay_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = TrackAmber,
                    modifier = Modifier.testTag("gyro_test_badge")
                ) {
                    Text(
                        text = "TEST MODE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        color = PitBlack,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = if (perf.gyroLiveReceiving) "GYRO RX: ACTIVE" else "GYRO RX: NO SIGNAL",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (perf.gyroLiveReceiving) RaceGreen else ApexRed,
                    modifier = Modifier.testTag("gyro_test_rx_status")
                )
            }

            Spacer(modifier = Modifier.height(1.dp))

            PerfRow(
                label = "RAW ROLL",
                value = String.format(Locale.US, "%+.1f°", perf.gyroRawRollDeg),
                valueTag = "gyro_test_raw_roll"
            )
            PerfRow(
                label = "CAL Δ ROLL",
                value = String.format(Locale.US, "%+.1f°", perf.gyroDeltaRollDeg),
                valueTag = "gyro_test_delta_roll"
            )
            PerfRow(
                label = "PHYS STEER",
                value = String.format(Locale.US, "%+.2f", perf.physicsSteerInput),
                valueColor = ElectricBlue,
                valueTag = "gyro_test_physics_steer"
            )

            // Visual -1.0 .. +1.0 steering bar
            val clampedSteer = perf.physicsSteerInput.coerceIn(-1f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(PitBlack, RoundedCornerShape(3.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(6.dp)
                        .background(SilverMist.copy(alpha = 0.5f))
                )
                Box(
                    modifier = Modifier
                        .offset(x = (clampedSteer * 92f).dp)
                        .width(10.dp)
                        .height(6.dp)
                        .background(ElectricBlue, RoundedCornerShape(3.dp))
                )
            }

            PerfRow(
                label = "ASSISTS",
                value = assistSummary,
                valueColor = if (allAssistsOff) RaceGreen else ApexRed,
                valueTag = "gyro_test_assists"
            )
        }
    }
}

@Composable
private fun PerfRow(
    label: String,
    value: String,
    valueColor: Color = TelemetryWhite,
    valueTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = TelemetryMonoFont,
            fontSize = 9.sp,
            color = SilverMist,
            maxLines = 1
        )
        Text(
            text = value,
            fontFamily = TelemetryMonoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier
        )
    }
}
