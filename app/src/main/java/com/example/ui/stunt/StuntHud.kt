package com.example.ui.stunt

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.engine.stunt.StuntHudSnapshot
import com.example.model.StuntSegmentType
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import java.util.Locale

@Composable
fun StuntTopHud(
    hud: StuntHudSnapshot,
    onPauseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val isLandscape = maxWidth > 550.dp
        val isCompact = maxWidth < 380.dp
        val nitroBarWidth = if (isCompact) 66.dp else if (isLandscape) 108.dp else 86.dp

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = if (isLandscape) 660.dp else 460.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = CarbonSurface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HairlineStrong)
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = if (isCompact) 8.dp else 12.dp,
                        vertical = if (isLandscape) 6.dp else 8.dp
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. LEFT: Stunt Score & Combo Multiplier
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(PitBlack.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                                .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = if (isCompact) 7.dp else 10.dp, vertical = 5.dp)
                        ) {
                            Column {
                                Text(
                                    text = "STUNT SCORE",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SilverMist,
                                    letterSpacing = 0.6.sp
                                )
                                Text(
                                    text = "${hud.score}",
                                    fontFamily = TelemetryMonoFont,
                                    fontSize = if (isCompact) 14.sp else 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = GoldMedal,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.testTag("txt_stunt_score")
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Box(
                                modifier = Modifier
                                    .background(
                                        color = if (hud.comboMultiplier > 1.05f) ElectricBlue else GraphiteCard,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "x${String.format(Locale.US, "%.1f", hud.comboMultiplier)}",
                                    fontFamily = TelemetryMonoFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hud.comboMultiplier > 1.05f) PitBlack else TelemetryWhite
                                )
                            }
                        }

                        // 2. CENTER: Speedometer & Nitro Gauge
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${hud.speedKmh}",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = if (isCompact) 20.sp else 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hud.isNitroActive) ElectricBlue else TelemetryWhite,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = " KM/H",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SilverMist,
                                    modifier = Modifier.padding(bottom = 3.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            Spacer(modifier = Modifier.height(2.dp))

                            val nitroFraction = (hud.nitroAmount / 100f).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .width(nitroBarWidth)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(PitBlack)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(nitroFraction)
                                        .height(5.dp)
                                        .background(if (hud.isNitroActive) TelemetryWhite else ElectricBlue)
                                )
                            }
                        }

                        // 3. RIGHT: Run Timer, Checkpoints & 48.dp Pause Button
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = "Elapsed Time",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = GamePreferences.formatLapTime(hud.elapsedTimeMs),
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = if (isCompact) 11.sp else 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TelemetryWhite,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Flag,
                                        contentDescription = null,
                                        tint = RaceGreen,
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "CP ${hud.checkpointIdx}/${hud.totalCheckpoints} • ${(hud.progressFraction * 100f).toInt()}%",
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SilverMist,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            IconButton(
                                onClick = onPauseClick,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_stunt_pause")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(GraphiteCard)
                                        .border(1.dp, HairlineStrong, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Pause,
                                        contentDescription = "Pause Stunt Run",
                                        tint = TelemetryWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Course Progress Bar
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    ) {
                        val cy = size.height * 0.5f
                        val prog = hud.progressFraction.coerceIn(0f, 1f)
                        drawRoundRect(
                            color = PitBlack,
                            topLeft = Offset(0f, cy - 2.dp.toPx()),
                            size = Size(size.width, 4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                        drawRoundRect(
                            color = ElectricBlue,
                            topLeft = Offset(0f, cy - 2.dp.toPx()),
                            size = Size(size.width * prog, 4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                        val px = prog * size.width
                        drawCircle(color = TelemetryWhite, radius = 4.dp.toPx(), center = Offset(px, cy))
                        drawCircle(color = GoldMedal, radius = 2.6.dp.toPx(), center = Offset(px, cy))
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Airborne Mid-Air Attitude, Airtime & Control Telemetry Pill
            if (hud.isAirborne) {
                val airLabel = String.format(
                    Locale.US,
                    "AIR %.1fs • P %d° R %d° • FLIP / ROLL / NITRO",
                    hud.airTimeSec,
                    hud.airPitchDeg.toInt(),
                    hud.airRollDeg.toInt()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(ElectricBlue.copy(alpha = 0.94f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("stunt_airborne_pill")
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = PitBlack,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = airLabel,
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = PitBlack,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            } else {
                val sectorLabel = when (hud.currentSegmentType) {
                    StuntSegmentType.RAMP -> "LAUNCH RAMP"
                    StuntSegmentType.VERTICAL_LOOP -> "360° VERTICAL LOOP"
                    StuntSegmentType.CORKSCREW -> "CORKSCREW SPIRAL"
                    StuntSegmentType.NARROW_BEAM -> "NARROW SKYBEAM"
                    else -> null
                }
                if (sectorLabel != null) {
                    Box(
                        modifier = Modifier
                            .background(CarbonSurface.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
                            .border(1.dp, ElectricBlue.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = sectorLabel,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = ElectricBlue,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }

            // Crash / Recovery Banner
            if (hud.crashBanner.isNotBlank() || hud.isRecovering) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(ApexRed.copy(alpha = 0.94f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = TelemetryWhite,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = hud.crashBanner.ifBlank { "RESPAWNING AT CHECKPOINT..." },
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = TelemetryWhite,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Stunt Trick Callout Pill
            AnimatedVisibility(
                visible = hud.activeCallout.isNotBlank(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(GoldMedal, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                        .testTag("stunt_callout_pill")
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = PitBlack,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = hud.activeCallout,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp,
                        color = PitBlack,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
