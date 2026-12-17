package com.example.ui.boat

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
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.EmojiEvents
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
import com.example.engine.boat.BoatGameWorld
import com.example.ui.theme.ApexRed
import com.example.ui.theme.BronzeMedal
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMedal
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite

@Composable
fun BoatResultsDialog(
    world: BoatGameWorld,
    medalEarned: Medal,
    isNewRecord: Boolean,
    onRestart: () -> Unit,
    onNextCourse: () -> Unit,
    onExit: () -> Unit
) {
    val medalColor = when (medalEarned) {
        Medal.GOLD -> GoldMedal
        Medal.SILVER -> SilverMedal
        Medal.BRONZE -> BronzeMedal
        Medal.NONE -> SilverMist
    }

    Dialog(onDismissRequest = { /* User picks an explicit action */ }) {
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
                        imageVector = if (medalEarned == Medal.NONE) Icons.Default.DirectionsBoat else Icons.Default.EmojiEvents,
                        contentDescription = "Boat Race Trophy",
                        tint = medalColor,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (world.finishPosition == 1) "VICTORY ON WATER!" else "BOAT RACE COMPLETE",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    color = TelemetryWhite
                )

                Text(
                    text = "${world.course.name.uppercase()} • ${world.playerBoat.name.uppercase()}",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 11.sp,
                    color = ElectricBlue
                )

                if (isNewRecord) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(GoldMedal.copy(alpha = 0.16f))
                            .border(1.dp, GoldMedal.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = GoldMedal,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "NEW COURSE RECORD!",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = GoldMedal
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BoatStatRow("FINISH POSITION", "P${world.finishPosition} / 4", if (world.finishPosition == 1) GoldMedal else TelemetryWhite)
                    BoatStatRow("RACE TIME", GamePreferences.formatLapTime(world.finishTimeMs), ElectricBlue)
                    BoatStatRow("BEST LAP", GamePreferences.formatLapTime(world.bestLapTimeMs), RaceGreen)
                    BoatStatRow("CHECKPOINTS", "${world.totalCheckpointsCleared}", TelemetryWhite)
                    HorizontalDivider(color = HairlineBorder)
                    BoatStatRow("MEDAL AWARDED", medalEarned.name, medalColor)
                    BoatStatRow("TOTAL SCORE", "${world.totalScore} PTS", GoldMedal)
                }

                Spacer(modifier = Modifier.height(16.dp))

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
                            .testTag("btn_boat_results_restart")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Restart Boat Race",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "RETRY",
                            fontFamily = MotorsportDisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = TelemetryWhite
                        )
                    }

                    Button(
                        onClick = onNextCourse,
                        colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_boat_results_next")
                    ) {
                        Text(
                            text = "NEXT COURSE",
                            fontFamily = MotorsportDisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = TelemetryWhite
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = TelemetryWhite,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = onExit,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_boat_results_exit")
                ) {
                    Icon(
                        imageVector = Icons.Default.Home,
                        contentDescription = "Exit to Harbour",
                        tint = SilverMist,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "BACK TO COURSES",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = SilverMist
                    )
                }
            }
        }
    }
}

@Composable
private fun BoatStatRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = SilverMist
        )
        Text(
            text = value,
            fontFamily = TelemetryMonoFont,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}
