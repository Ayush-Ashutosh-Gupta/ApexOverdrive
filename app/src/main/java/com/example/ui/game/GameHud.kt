package com.example.ui.game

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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember
import com.example.data.GamePreferences
import com.example.engine.RacingGameWorld
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import java.util.Locale
import kotlin.math.abs

@Immutable
data class HudSnapshot(
    val position: Int = 1,
    val currentLap: Int = 1,
    val totalLaps: Int = 3,
    val speedKmh: Int = 0,
    val nitroAmount: Float = 100f,
    val isNitroActive: Boolean = false,
    val isDrifting: Boolean = false,
    val driftAngleDeg: Int = 0,
    val driftComboMultiplier: Float = 1f,
    val isDriftBoostActive: Boolean = false,
    val lapTimeMs: Long = 0L,
    val bestLapTimeMs: Long = 0L,
    val showNewBestLapBanner: Boolean = false,
    val integrityPercent: Int = 100,
    val isOffTrack: Boolean = false,
    val isWrecked: Boolean = false,
    val collisionBannerText: String = ""
)

@Composable
fun GameTopHud(
    hud: HudSnapshot,
    world: RacingGameWorld,
    frameTickProvider: () -> Long,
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

        val posFontSize = if (isCompact) 18.sp else 21.sp
        val speedFontSize = if (isCompact) 20.sp else 24.sp
        val timerFontSize = if (isCompact) 12.sp else 13.sp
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
                        // 1. LEFT: Position & Lap Telemetry
                        val posSuffix = when (hud.position) {
                            1 -> "ST"
                            2 -> "ND"
                            3 -> "RD"
                            else -> "TH"
                        }
                        val posColor = when (hud.position) {
                            1 -> GoldMedal
                            2 -> ElectricBlue
                            3 -> TrackAmber
                            else -> TelemetryWhite
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(PitBlack.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                                .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = if (isCompact) 7.dp else 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${hud.position}",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = posFontSize,
                                fontWeight = FontWeight.Bold,
                                color = posColor,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = posSuffix,
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = posColor,
                                modifier = Modifier.padding(start = 1.dp, end = 6.dp),
                                maxLines = 1,
                                softWrap = false
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(HairlineStrong)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = "LAP",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SilverMist,
                                    letterSpacing = 0.6.sp
                                )
                                Text(
                                    text = "${hud.currentLap}/${hud.totalLaps}",
                                    fontFamily = TelemetryMonoFont,
                                    fontSize = if (isCompact) 11.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryWhite,
                                    maxLines = 1,
                                    softWrap = false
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
                                    fontSize = speedFontSize,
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

                            // Custom sleek Nitro Bar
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

                            Spacer(modifier = Modifier.height(3.dp))

                            // Compact Vehicle Integrity / Damage Bar
                            val dmgFrac = (hud.integrityPercent / 100f).coerceIn(0f, 1f)
                            val dmgColor = when {
                                hud.integrityPercent <= 30 -> ApexRed
                                hud.integrityPercent <= 65 -> TrackAmber
                                else -> RaceGreen
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width((nitroBarWidth - 26.dp).coerceAtLeast(38.dp))
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(PitBlack)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(dmgFrac)
                                            .height(4.dp)
                                            .background(dmgColor)
                                    )
                                }
                                Text(
                                    text = "${hud.integrityPercent}%",
                                    fontFamily = TelemetryMonoFont,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = dmgColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // 3. RIGHT: Lap Timer, PB & Accessible Pause Button (48.dp touch target)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Timer,
                                        contentDescription = "Lap Timer",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = GamePreferences.formatLapTime(hud.lapTimeMs),
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = timerFontSize,
                                        fontWeight = FontWeight.Bold,
                                        color = TelemetryWhite,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (hud.bestLapTimeMs > 0L) {
                                    Text(
                                        text = "PB ${GamePreferences.formatLapTime(hud.bestLapTimeMs)}",
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = GoldMedal,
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
                                    .testTag("btn_pause")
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
                                        contentDescription = "Pause Race",
                                        tint = TelemetryWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Draw-phase Mini-Track Progress Strip (throttled ~15Hz, zero recomposition & thread-safe)
                    val barRivalScratch = remember { FloatArray(8) }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    ) {
                        @Suppress("UNUSED_VARIABLE")
                        val tick = frameTickProvider()
                        val (playerProgress, rivalCount) = world.copySafeRadarProgress(barRivalScratch)
                        val cy = size.height * 0.5f

                        // Track bar
                        drawRoundRect(
                            color = PitBlack,
                            topLeft = Offset(0f, cy - 2.dp.toPx()),
                            size = Size(size.width, 4.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )

                        // Rival markers
                        for (i in 0 until rivalCount) {
                            val rivalProgress = barRivalScratch[i].coerceIn(0f, 1f)
                            val rx = rivalProgress * size.width
                            drawCircle(
                                color = ApexRed,
                                radius = 2.5.dp.toPx(),
                                center = Offset(rx, cy)
                            )
                        }

                        // Player marker
                        val px = playerProgress.coerceIn(0f, 1f) * size.width
                        drawCircle(
                            color = TelemetryWhite,
                            radius = 4.dp.toPx(),
                            center = Offset(px, cy)
                        )
                        drawCircle(
                            color = ElectricBlue,
                            radius = 2.8.dp.toPx(),
                            center = Offset(px, cy)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                // Live 60 FPS Circuit Spline Mini-Map Radar (zero allocations in Draw phase)
                MiniCircuitRadar(
                    world = world,
                    frameTickProvider = frameTickProvider,
                    modifier = Modifier.size(if (isLandscape) 62.dp else 68.dp)
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    // Drift / Boost Pill
                    if (hud.isDrifting || hud.isDriftBoostActive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(
                                    color = if (hud.isDriftBoostActive) ElectricBlue else TrackAmber,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (hud.isDriftBoostActive) {
                                    "DRIFT BOOST ACTIVE"
                                } else {
                                    "DRIFT ${abs(hud.driftAngleDeg)}°  •  x${String.format(Locale.US, "%.1f", hud.driftComboMultiplier)}"
                                },
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = PitBlack,
                                maxLines = 1
                            )
                        }
                    }

                    // Off-Track / Collision Severity / Wreck Recovery Banner
                    if (hud.isWrecked || hud.collisionBannerText.isNotEmpty() || hud.isOffTrack) {
                        val badgeText = when {
                            hud.isWrecked -> "SEVERE CRASH • RESPAWNING (+1.5s)"
                            hud.collisionBannerText.isNotEmpty() -> hud.collisionBannerText
                            else -> "OFF TRACK • REDUCED GRIP"
                        }
                        val badgeColor = when {
                            hud.isWrecked || hud.collisionBannerText.contains("SEVERE") -> ApexRed
                            hud.collisionBannerText.contains("HEAVY") -> TrackAmber
                            hud.collisionBannerText.isNotEmpty() -> ElectricBlue
                            else -> TrackAmber
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .background(badgeColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = badgeText,
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = PitBlack,
                                maxLines = 1
                            )
                        }
                    }

                    // New Best Lap Banner
                    AnimatedVisibility(
                        visible = hud.showNewBestLapBanner,
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut()
                    ) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .background(GoldMedal, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                tint = PitBlack,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "NEW BEST LAP  ${GamePreferences.formatLapTime(hud.bestLapTimeMs)}",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = PitBlack,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Symmetry spacer matching radar width
                Spacer(modifier = Modifier.size(if (isLandscape) 62.dp else 68.dp))
            }
        }
    }
}

@Composable
private fun MiniCircuitRadar(
    world: RacingGameWorld,
    frameTickProvider: () -> Long,
    modifier: Modifier = Modifier
) {
    val spline = world.trackSpline
    val mapData = remember(world.track.id) {
        val count = 120
        val normX = FloatArray(count)
        val normY = FloatArray(count)
        val spanX = (spline.maxX - spline.minX).coerceAtLeast(1f)
        val spanZ = (spline.maxZ - spline.minZ).coerceAtLeast(1f)
        val span = maxOf(spanX, spanZ)
        val midX = (spline.minX + spline.maxX) * 0.5f
        val midZ = (spline.minZ + spline.maxZ) * 0.5f
        for (i in 0 until count) {
            val sIdx = ((i.toFloat() / count) * spline.sampleCount).toInt().coerceIn(0, spline.sampleCount - 1)
            normX[i] = ((spline.posX[sIdx] - midX) / span) + 0.5f
            normY[i] = 1f - (((spline.posZ[sIdx] - midZ) / span) + 0.5f)
        }
        Pair(normX, normY)
    }
    val radarPath = remember { Path() }
    val radarRivalScratch = remember { FloatArray(8) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CarbonSurface.copy(alpha = 0.78f))
            .border(1.dp, HairlineStrong, RoundedCornerShape(12.dp))
            .padding(6.dp)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTickProvider()
            val w = size.width
            val h = size.height
            if (w < 4f || h < 4f) return@Canvas

            val pad = 4.dp.toPx()
            val drawW = (w - pad * 2f).coerceAtLeast(1f)
            val drawH = (h - pad * 2f).coerceAtLeast(1f)
            val nx = mapData.first
            val ny = mapData.second

            radarPath.reset()
            for (i in nx.indices) {
                val px = pad + nx[i] * drawW
                val py = pad + ny[i] * drawH
                if (i == 0) radarPath.moveTo(px, py) else radarPath.lineTo(px, py)
            }
            radarPath.close()

            drawPath(
                path = radarPath,
                color = SilverMist.copy(alpha = 0.45f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Start/Finish marker dot
            drawCircle(
                color = RaceGreen,
                radius = 2.5.dp.toPx(),
                center = Offset(pad + nx[0] * drawW, pad + ny[0] * drawH)
            )

            val (pu, rivalCount) = world.copySafeRadarProgress(radarRivalScratch)
            val n = nx.size

            // Rival dots
            for (i in 0 until rivalCount) {
                val u = radarRivalScratch[i].coerceIn(0f, 0.9999f)
                val idx = (u * n).toInt().coerceIn(0, n - 1)
                drawCircle(
                    color = ApexRed,
                    radius = 2.2.dp.toPx(),
                    center = Offset(pad + nx[idx] * drawW, pad + ny[idx] * drawH)
                )
            }

            // Player dot
            val pIdx = (pu.coerceIn(0f, 0.9999f) * n).toInt().coerceIn(0, n - 1)
            val px = pad + nx[pIdx] * drawW
            val py = pad + ny[pIdx] * drawH
            drawCircle(color = TelemetryWhite, radius = 4.dp.toPx(), center = Offset(px, py))
            drawCircle(color = ElectricBlue, radius = 2.8.dp.toPx(), center = Offset(px, py))
        }
    }
}

@Composable
fun GameGaugesHud(
    @Suppress("UNUSED_PARAMETER") world: RacingGameWorld,
    @Suppress("UNUSED_PARAMETER") modifier: Modifier = Modifier
) {
    // Speedometer and Nitro are integrated into GameTopHud
}
