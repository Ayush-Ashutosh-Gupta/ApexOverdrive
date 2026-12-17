package com.example.ui.flight

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.engine.flight.FlightHudSnapshot
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber

@Composable
fun FlightTopHud(
    hud: FlightHudSnapshot,
    onPauseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        // Subtle center artificial horizon crosshair
        Canvas(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 86.dp)
                .size(130.dp, 68.dp)
        ) {
            val cx = size.width * 0.5f
            val cy = (size.height * 0.5f + hud.pitchDeg.coerceIn(-25f, 25f) * 1.1f)
            rotate(degrees = -hud.rollDeg, pivot = Offset(cx, cy)) {
                drawLine(
                    color = ElectricBlue.copy(alpha = 0.52f),
                    start = Offset(cx - 46f, cy),
                    end = Offset(cx - 14f, cy),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = ElectricBlue.copy(alpha = 0.52f),
                    start = Offset(cx + 14f, cy),
                    end = Offset(cx + 46f, cy),
                    strokeWidth = 2.dp.toPx()
                )
            }
            drawCircle(
                color = GoldMedal.copy(alpha = 0.72f),
                radius = 3.dp.toPx(),
                center = Offset(size.width * 0.5f, size.height * 0.5f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Telemetry Tape: IAS, ALT, V/S, HDG
                Row(
                    modifier = Modifier
                        .background(PitBlack.copy(alpha = 0.76f), RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AvionicsCell("IAS", "${hud.airspeedKmh} KM/H", if (hud.isStallWarning) ApexRed else ElectricBlue)
                    AvionicsCell("ALT", "${hud.altitudeM} M", TelemetryWhite)
                    val vsSign = if (hud.verticalSpeedMs >= 0f) "+" else ""
                    AvionicsCell("V/S", "$vsSign${String.format("%.1f", hud.verticalSpeedMs)}", if (hud.verticalSpeedMs < -8f) TrackAmber else RaceGreen)
                    AvionicsCell("HDG", "${hud.headingDeg.toString().padStart(3, '0')}°", SilverMist)
                }

                // Center Objective & Timer
                Column(
                    modifier = Modifier
                        .background(PitBlack.copy(alpha = 0.76f), RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${hud.nextGateLabel} • ${hud.nextGateDistM}M",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue,
                        maxLines = 1
                    )
                    Text(
                        text = "GATES ${hud.gatesCleared}/${hud.totalGates}  •  ${hud.score} PTS  •  ${GamePreferences.formatLapTime(hud.elapsedTimeMs)}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = GoldMedal,
                        maxLines = 1
                    )
                }

                // Right Systems: THR, GEAR, FLAPS & Pause
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .background(PitBlack.copy(alpha = 0.76f), RoundedCornerShape(10.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvionicsCell("THR", "${hud.throttlePercent}%", RaceGreen)
                        AvionicsCell("BST", "${hud.boostPercent}%", if (hud.isBoostActive) ElectricBlue else SilverMist)
                        AvionicsCell("GEAR", if (hud.gearDeployed) "DN" else "UP", if (hud.gearDeployed) TrackAmber else RaceGreen)
                        val flapLabel = when (hud.flapStage) {
                            1 -> "T/O"
                            2 -> "LDG"
                            else -> "UP"
                        }
                        AvionicsCell("FLAP", flapLabel, ElectricBlue)
                    }

                    IconButton(
                        onClick = onPauseClick,
                        modifier = Modifier
                            .size(48.dp)
                            .background(CarbonSurface.copy(alpha = 0.88f), RoundedCornerShape(12.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                            .testTag("btn_flight_pause")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = "Pause Flight",
                            tint = TelemetryWhite
                        )
                    }
                }
            }

            if (hud.warningBanner.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .background(ApexRed.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = hud.warningBanner,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = TelemetryWhite
                    )
                }
            } else if (hud.activeCallout.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .background(PitBlack.copy(alpha = 0.82f), RoundedCornerShape(8.dp))
                        .border(1.dp, ElectricBlue.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = hud.activeCallout,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = GoldMedal
                    )
                }
            }
        }
    }
}

@Composable
private fun AvionicsCell(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = SilverMist
        )
        Text(
            text = value,
            fontFamily = TelemetryMonoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}
