package com.example.ui.flight

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.model.AircraftCatalog
import com.example.model.FlightCourse
import com.example.model.FlightCourseCatalog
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
fun FlightCourseSelectionScreen(
    preferences: GamePreferences,
    onSelectAndLaunch: (FlightCourse) -> Unit,
    onOpenHangar: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val activeAircraft = remember(preferences.selectedAircraftId) {
        AircraftCatalog.getAircraftById(preferences.selectedAircraftId)
    }
    var selectedCourse by remember {
        mutableStateOf(FlightCourseCatalog.getCourseById(preferences.selectedFlightCourseId))
    }

    val isCompatible = remember(selectedCourse.id, activeAircraft.id) {
        selectedCourse.isAircraftCompatible(activeAircraft)
    }
    val incompatReason = remember(selectedCourse.id, activeAircraft.id) {
        selectedCourse.incompatibilityReason(activeAircraft)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_flight_select_back")
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(CarbonSurface)
                            .border(1.dp, HairlineStrong, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(
                        text = "SOLO FLIGHT MISSIONS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = TelemetryWhite
                    )
                    Text(
                        text = "6 FLIGHT OPERATIONS & CHALLENGES",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        color = ElectricBlue
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenHangar,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                modifier = Modifier
                    .height(42.dp)
                    .testTag("btn_flight_open_hangar")
            ) {
                Icon(
                    imageVector = Icons.Default.Flight,
                    contentDescription = null,
                    tint = ElectricBlue,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = activeAircraft.name,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1
                )
            }
        }

        // Mission List
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 4.dp)
        ) {
            items(FlightCourseCatalog.courses, key = { it.id }) { course ->
                val compatible = course.isAircraftCompatible(activeAircraft)
                val reason = course.incompatibilityReason(activeAircraft)
                val isSelected = course.id == selectedCourse.id
                val bestScore = preferences.getFlightBestScore(course.id)
                val medal = preferences.getFlightMedal(course.id)
                val medalColor = when (medal) {
                    Medal.GOLD -> GoldMedal
                    Medal.SILVER -> SilverMedal
                    Medal.BRONZE -> BronzeMedal
                    Medal.NONE -> MutedSlate.copy(alpha = 0.45f)
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) GraphiteCard else CarbonSurface,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = when {
                            isSelected && compatible -> ElectricBlue
                            isSelected && !compatible -> ApexRed
                            else -> HairlineBorder
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedCourse = course }
                        .testTag("flight_course_card_${course.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = course.challengeType.displayName.uppercase(),
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    color = course.accentColor
                                )
                                Text(
                                    text = course.name,
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryWhite
                                )
                                Text(
                                    text = course.location,
                                    fontSize = 11.sp,
                                    color = SilverMist
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (bestScore > 0) {
                                    Text(
                                        text = "$bestScore PTS",
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = GoldMedal,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.EmojiEvents,
                                    contentDescription = medal.name,
                                    tint = medalColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Text(
                            text = course.description,
                            fontSize = 11.sp,
                            color = TelemetryWhite.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (tag in course.highlights) {
                                Box(
                                    modifier = Modifier
                                        .background(PitBlack, RoundedCornerShape(6.dp))
                                        .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = tag,
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SilverMist
                                    )
                                }
                            }
                        }

                        if (!compatible && reason != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ApexRed.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                    .border(1.dp, ApexRed.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Block,
                                    contentDescription = "Incompatible Aircraft",
                                    tint = ApexRed,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${activeAircraft.name}: $reason",
                                    fontFamily = TelemetryMonoFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryWhite
                                )
                            }
                        }
                    }
                }
            }
        }

        // Launch Action Footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!isCompatible) {
                Button(
                    onClick = onOpenHangar,
                    colors = ButtonDefaults.buttonColors(containerColor = TrackAmber),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("btn_swap_compatible_aircraft")
                ) {
                    Icon(
                        imageVector = Icons.Default.Flight,
                        contentDescription = null,
                        tint = PitBlack,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "CHANGE AIRCRAFT IN HANGAR",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        letterSpacing = 1.sp,
                        color = PitBlack
                    )
                }
            } else {
                Button(
                    onClick = {
                        preferences.selectedFlightCourseId = selectedCourse.id
                        onSelectAndLaunch(selectedCourse)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RaceGreen),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_launch_flight")
                ) {
                    Icon(
                        imageVector = Icons.Default.FlightTakeoff,
                        contentDescription = null,
                        tint = PitBlack,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "TAKE OFF • ${selectedCourse.name.uppercase()}",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 1.1.sp,
                        color = PitBlack,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
