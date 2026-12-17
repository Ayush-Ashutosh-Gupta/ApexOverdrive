package com.example.ui.flight

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.engine.flight.FlightGameWorld
import com.example.ui.theme.ApexRed
import com.example.ui.theme.BronzeMedal
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMedal
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite

@Composable
fun FlightResultsDialog(
    world: FlightGameWorld,
    medalEarned: Medal,
    isNewHighScore: Boolean,
    onRestart: () -> Unit,
    onNextMission: () -> Unit,
    onExit: () -> Unit
) {
    val medalColor = when (medalEarned) {
        Medal.GOLD -> GoldMedal
        Medal.SILVER -> SilverMedal
        Medal.BRONZE -> BronzeMedal
        Medal.NONE -> SilverMist
    }

    Dialog(onDismissRequest = { /* User selects explicit action */ }) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface,
            border = BorderStroke(1.dp, medalColor.copy(alpha = 0.72f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(medalColor.copy(alpha = 0.28f), Color.Transparent)
                            )
                        )
                        .border(1.5.dp, medalColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (medalEarned == Medal.NONE) Icons.Default.FlightTakeoff else Icons.Default.EmojiEvents,
                        contentDescription = "Flight Mission Trophy",
                        tint = medalColor,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "FLIGHT SORTIE COMPLETE",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = medalColor
                )

                val medalLabel = when (medalEarned) {
                    Medal.GOLD -> "GOLD WINGS • ${world.course.goldScore}+ PTS"
                    Medal.SILVER -> "SILVER WINGS • GOLD AT ${world.course.goldScore}"
                    Medal.BRONZE -> "BRONZE WINGS • SILVER AT ${world.course.silverScore}"
                    Medal.NONE -> "BRONZE TARGET: ${world.course.bronzeScore} PTS"
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = medalLabel,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp,
                    color = SilverMist
                )

                if (isNewHighScore) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(RaceGreen.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                            .border(1.dp, RaceGreen.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "New Flight Record",
                            tint = RaceGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "NEW MISSION HIGH SCORE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = RaceGreen
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    FlightStatRow("MISSION", world.course.name, TelemetryWhite)
                    HorizontalDivider(color = HairlineBorder)
                    FlightStatRow("AIRCRAFT", world.aircraft.name, TelemetryWhite)
                    HorizontalDivider(color = HairlineBorder)
                    FlightStatRow("FLIGHT SCORE", "${world.totalScore} PTS", GoldMedal, isMono = true)
                    HorizontalDivider(color = HairlineBorder)
                    FlightStatRow(
                        "FLIGHT TIME",
                        GamePreferences.formatLapTime(world.elapsedTimeMs),
                        ElectricBlue,
                        isMono = true
                    )
                    HorizontalDivider(color = HairlineBorder)
                    FlightStatRow(
                        "GATES / MANEUVERS",
                        "${world.gatesCleared}/${world.gates.size} • ${world.aerobaticManueversCount}",
                        ElectricBlue,
                        isMono = true
                    )
                    HorizontalDivider(color = HairlineBorder)
                    FlightStatRow(
                        "CLEAN LANDINGS / CRASHES",
                        "${world.cleanLandingsCount} / ${world.crashesCount}",
                        if (world.crashesCount == 0) RaceGreen else SilverMist,
                        isMono = true
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = onNextMission,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_flight_next")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = TelemetryWhite
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "NEXT FLIGHT MISSION",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite,
                        letterSpacing = 1.sp,
                        fontSize = 14.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onRestart,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_flight_retry")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Fly Again",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "FLY AGAIN",
                            fontFamily = MotorsportDisplayFont,
                            color = TelemetryWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onExit,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_flight_missions")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = "Flight Missions",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "MISSIONS",
                            fontFamily = MotorsportDisplayFont,
                            color = TelemetryWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FlightStatRow(
    label: String,
    value: String,
    valueColor: Color,
    isMono: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            color = SilverMist,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            fontFamily = if (isMono) TelemetryMonoFont else MotorsportDisplayFont
        )
    }
}
