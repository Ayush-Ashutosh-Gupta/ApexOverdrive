package com.example.ui.boat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Waves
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
import com.example.model.BoatCatalog
import com.example.model.BoatCourse
import com.example.model.BoatCourseCatalog
import com.example.ui.theme.ApexRed
import com.example.ui.theme.BronzeMedal
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueTint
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
fun BoatCourseSelectScreen(
    preferences: GamePreferences,
    onSelectAndLaunch: (BoatCourse) -> Unit,
    onOpenBoatSelect: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val activeBoat = remember(preferences.selectedBoatId) {
        BoatCatalog.getBoatById(preferences.selectedBoatId)
    }
    var selectedCourse by remember {
        mutableStateOf(BoatCourseCatalog.getCourseById(preferences.selectedBoatCourseId))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Row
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
                        .testTag("btn_boat_course_back")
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
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "BOAT RACING",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = TelemetryWhite
                    )
                    Text(
                        text = "OFFSHORE & HARBOUR WATERWAYS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                        color = ElectricBlue
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenBoatSelect,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("btn_change_boat")
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsBoat,
                    contentDescription = "Change Boat",
                    tint = ElectricBlue,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = activeBoat.name.uppercase(),
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val isLandscape = maxWidth > 560.dp
            if (isLandscape) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        items(BoatCourseCatalog.courses, key = { it.id }) { course ->
                            BoatCourseListCard(
                                course = course,
                                preferences = preferences,
                                isSelected = course.id == selectedCourse.id,
                                onClick = {
                                    selectedCourse = course
                                    preferences.selectedBoatCourseId = course.id
                                }
                            )
                        }
                    }

                    BoatCourseDetailCard(
                        course = selectedCourse,
                        preferences = preferences,
                        onLaunch = {
                            preferences.selectedBoatCourseId = selectedCourse.id
                            onSelectAndLaunch(selectedCourse)
                        },
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(BoatCourseCatalog.courses, key = { it.id }) { course ->
                            BoatCourseListCard(
                                course = course,
                                preferences = preferences,
                                isSelected = course.id == selectedCourse.id,
                                onClick = {
                                    selectedCourse = course
                                    preferences.selectedBoatCourseId = course.id
                                }
                            )
                        }
                    }

                    BoatCourseDetailCard(
                        course = selectedCourse,
                        preferences = preferences,
                        onLaunch = {
                            preferences.selectedBoatCourseId = selectedCourse.id
                            onSelectAndLaunch(selectedCourse)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun BoatCourseListCard(
    course: BoatCourse,
    preferences: GamePreferences,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val medal = preferences.getBoatMedal(course.id)
    val bestTime = preferences.getBoatBestTimeMs(course.id)
    val medalColor = when (medal) {
        Medal.GOLD -> GoldMedal
        Medal.SILVER -> SilverMedal
        Medal.BRONZE -> BronzeMedal
        Medal.NONE -> MutedSlate.copy(alpha = 0.55f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) ElectricBlueTint else CarbonSurface,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) ElectricBlue else HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("boat_course_card_${course.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(course.deepWaterColor.copy(alpha = 0.45f))
                        .border(1.dp, course.accentColor, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Waves,
                        contentDescription = course.theme.displayName,
                        tint = course.accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = course.name,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${course.theme.displayName} • ${course.laps} LAPS • ${course.difficulty.name}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        color = if (isSelected) ElectricBlue else SilverMist,
                        maxLines = 1
                    )
                    if (bestTime > 0L) {
                        Text(
                            text = "BEST ${GamePreferences.formatLapTime(bestTime)}",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 10.sp,
                            color = RaceGreen
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = if (medal != Medal.NONE) medal.name else "No Medal",
                tint = medalColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun BoatCourseDetailCard(
    course: BoatCourse,
    preferences: GamePreferences,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bestScore = preferences.getBoatBestScore(course.id)
    val bestTime = preferences.getBoatBestTimeMs(course.id)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface,
        border = BorderStroke(1.dp, HairlineStrong),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = course.location.uppercase(),
                    fontFamily = TelemetryMonoFont,
                    fontSize = 10.sp,
                    color = course.accentColor,
                    letterSpacing = 1.sp
                )
                Text(
                    text = course.name.uppercase(),
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite
                )
                Text(
                    text = course.description,
                    fontSize = 12.5.sp,
                    color = SilverMist
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoChip("LAPS", "${course.laps}", Modifier.weight(1f))
                    InfoChip("SWELL", String.format(java.util.Locale.US, "%.1fM", course.waveConfig.amp1 * 2f), Modifier.weight(1f))
                    InfoChip("GOLD", GamePreferences.formatLapTime(course.goldTimeMs), Modifier.weight(1f))
                }

                if (bestTime > 0L || bestScore > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GraphiteCard, RoundedCornerShape(10.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "BEST RACE: ${GamePreferences.formatLapTime(bestTime)}",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 11.sp,
                            color = ElectricBlue
                        )
                        Text(
                            text = "$bestScore PTS",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 11.sp,
                            color = GoldMedal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onLaunch,
                colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("btn_start_boat_race")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = TelemetryWhite,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "LAUNCH RACE",
                    fontFamily = MotorsportDisplayFont,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                    color = TelemetryWhite,
                    fontSize = 15.sp
                )
            }
        }
    }
}

@Composable
private fun InfoChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(PitBlack, RoundedCornerShape(10.dp))
            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = SilverMist
        )
        Text(
            text = value,
            fontFamily = TelemetryMonoFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = TelemetryWhite,
            maxLines = 1
        )
    }
}
