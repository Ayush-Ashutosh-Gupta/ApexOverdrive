package com.example.ui.records

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.model.BoatCourseCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import com.example.ui.theme.ApexRed
import com.example.ui.theme.BronzeMedal
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMedal
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber

@Composable
fun RecordsDialog(
    preferences: GamePreferences,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Circuits, 1 = Solo Stunt, 2 = Solo Flight, 3 = Boat Racing

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineStrong),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CAREER RECORDS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = TelemetryWhite
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_records")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Records",
                            tint = SilverMist
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    CareerPill("RACES", "${preferences.totalRaces}", ElectricBlue)
                    CareerPill("WINS", "${preferences.totalWins}", GoldMedal)
                    CareerPill("RACE", "${preferences.getTotalMedals()}/${TrackCatalog.tracks.size}", TrackAmber)
                    CareerPill("STUNT", "${preferences.getTotalStuntMedals()}/${StuntCourseCatalog.courses.size}", ElectricBlue)
                    CareerPill("FLIGHT", "${preferences.getTotalFlightMedals()}/${FlightCourseCatalog.courses.size}", GoldMedal)
                    CareerPill("BOAT", "${preferences.getTotalBoatMedals()}/${BoatCourseCatalog.courses.size}", RaceGreen)
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Mode Records Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PitBlack, RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (activeTab == 0) ApexRed else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { activeTab = 0 }
                            .testTag("tab_records_circuits")
                    ) {
                        Text(
                            text = "CIRCUITS",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            color = if (activeTab == 0) TelemetryWhite else SilverMist,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (activeTab == 1) ElectricBlueMutedColor else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { activeTab = 1 }
                            .testTag("tab_records_stunt")
                    ) {
                        Text(
                            text = "STUNT (${preferences.totalStuntRuns})",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            color = if (activeTab == 1) TelemetryWhite else SilverMist,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (activeTab == 2) TrackAmber else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { activeTab = 2 }
                            .testTag("tab_records_flight")
                    ) {
                        Text(
                            text = "FLIGHT (${preferences.totalFlightRuns})",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            color = if (activeTab == 2) PitBlack else SilverMist,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (activeTab == 3) RaceGreen else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { activeTab = 3 }
                            .testTag("tab_records_boat")
                    ) {
                        Text(
                            text = "BOAT (${preferences.totalBoatRaces})",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                            color = if (activeTab == 3) PitBlack else SilverMist,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (activeTab == 0) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(265.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(TrackCatalog.tracks) { track ->
                            val bestLap = preferences.getBestLapTimeMs(track.id)
                            val medal = preferences.getTrackMedal(track.id)
                            val medalColor = when (medal) {
                                Medal.GOLD -> GoldMedal
                                Medal.SILVER -> SilverMedal
                                Medal.BRONZE -> BronzeMedal
                                Medal.NONE -> MutedSlate.copy(alpha = 0.5f)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PitBlack, RoundedCornerShape(10.dp))
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EmojiEvents,
                                        contentDescription = if (medal != Medal.NONE) medal.name else "No Medal",
                                        tint = medalColor,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = track.name,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TelemetryWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.location,
                                            fontSize = 11.sp,
                                            color = SilverMist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = if (bestLap > 0) GamePreferences.formatLapTime(bestLap) else "--:--.---",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bestLap > 0) ElectricBlue else MutedSlate,
                                    fontFamily = TelemetryMonoFont,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else if (activeTab == 1) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(265.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(StuntCourseCatalog.courses) { course ->
                            val bestScore = preferences.getStuntBestScore(course.id)
                            val bestTime = preferences.getStuntBestTimeMs(course.id)
                            val medal = preferences.getStuntMedal(course.id)
                            val medalColor = when (medal) {
                                Medal.GOLD -> GoldMedal
                                Medal.SILVER -> SilverMedal
                                Medal.BRONZE -> BronzeMedal
                                Medal.NONE -> MutedSlate.copy(alpha = 0.5f)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PitBlack, RoundedCornerShape(10.dp))
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bolt,
                                        contentDescription = if (medal != Medal.NONE) medal.name else "No Medal",
                                        tint = medalColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = course.name,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TelemetryWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${course.difficulty.name} • BEST ${GamePreferences.formatLapTime(bestTime)}",
                                            fontFamily = TelemetryMonoFont,
                                            fontSize = 10.sp,
                                            color = SilverMist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = if (bestScore > 0) "$bestScore PTS" else "---",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bestScore > 0) GoldMedal else MutedSlate,
                                    fontFamily = TelemetryMonoFont,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else if (activeTab == 2) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(265.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(FlightCourseCatalog.courses) { course ->
                            val bestScore = preferences.getFlightBestScore(course.id)
                            val bestTime = preferences.getFlightBestTimeMs(course.id)
                            val medal = preferences.getFlightMedal(course.id)
                            val medalColor = when (medal) {
                                Medal.GOLD -> GoldMedal
                                Medal.SILVER -> SilverMedal
                                Medal.BRONZE -> BronzeMedal
                                Medal.NONE -> MutedSlate.copy(alpha = 0.5f)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PitBlack, RoundedCornerShape(10.dp))
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FlightTakeoff,
                                        contentDescription = if (medal != Medal.NONE) medal.name else "No Medal",
                                        tint = medalColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = course.name,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TelemetryWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${course.challengeType.displayName} • BEST ${GamePreferences.formatLapTime(bestTime)}",
                                            fontFamily = TelemetryMonoFont,
                                            fontSize = 10.sp,
                                            color = SilverMist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = if (bestScore > 0) "$bestScore PTS" else "---",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bestScore > 0) GoldMedal else MutedSlate,
                                    fontFamily = TelemetryMonoFont,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(265.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(BoatCourseCatalog.courses) { course ->
                            val bestScore = preferences.getBoatBestScore(course.id)
                            val bestTime = preferences.getBoatBestTimeMs(course.id)
                            val medal = preferences.getBoatMedal(course.id)
                            val medalColor = when (medal) {
                                Medal.GOLD -> GoldMedal
                                Medal.SILVER -> SilverMedal
                                Medal.BRONZE -> BronzeMedal
                                Medal.NONE -> MutedSlate.copy(alpha = 0.5f)
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PitBlack, RoundedCornerShape(10.dp))
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DirectionsBoat,
                                        contentDescription = if (medal != Medal.NONE) medal.name else "No Medal",
                                        tint = medalColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = course.name,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TelemetryWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${course.difficulty.name} • BEST ${if (bestTime > 0) GamePreferences.formatLapTime(bestTime) else "--:--.---"}",
                                            fontFamily = TelemetryMonoFont,
                                            fontSize = 10.sp,
                                            color = SilverMist,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Text(
                                    text = if (bestScore > 0) "$bestScore PTS" else "---",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bestScore > 0) GoldMedal else MutedSlate,
                                    fontFamily = TelemetryMonoFont,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = "CLOSE",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = TelemetryWhite
                    )
                }
            }
        }
    }
}

private val ElectricBlueMutedColor = Color(0xFF0369A1)

@Composable
private fun CareerPill(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = SilverMist
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            fontFamily = TelemetryMonoFont
        )
    }
}
