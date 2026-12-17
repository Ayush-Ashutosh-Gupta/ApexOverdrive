package com.example.ui.boat

import android.os.Build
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.engine.gl.Showroom3DViewport
import com.example.model.Boat
import com.example.model.BoatCatalog
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueTint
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

@Composable
fun BoatSelectScreen(
    preferences: GamePreferences,
    onContinueToCourses: (Boat) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    var selectedBoat by remember {
        mutableStateOf(BoatCatalog.getBoatById(preferences.selectedBoatId))
    }
    var equippedBoatId by remember { mutableStateOf(preferences.selectedBoatId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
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
                        .testTag("btn_boat_select_back")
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
                            contentDescription = "Back to Main Menu",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "MARINE HARBOUR",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = TelemetryWhite
                    )
                    Text(
                        text = "SELECT POWERBOAT CLASS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp,
                        color = ElectricBlue
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ElectricBlueTint,
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.65f))
            ) {
                Text(
                    text = "${BoatCatalog.boats.size} HULLS",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = ElectricBlue,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
                    // Left: Boat List
                    LazyColumn(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        items(BoatCatalog.boats, key = { it.id }) { boat ->
                            BoatListItem(
                                boat = boat,
                                isSelected = boat.id == selectedBoat.id,
                                isEquipped = boat.id == equippedBoatId,
                                onClick = {
                                    selectedBoat = boat
                                    equippedBoatId = boat.id
                                    preferences.selectedBoatId = boat.id
                                }
                            )
                        }
                    }

                    // Right: 3D Preview + Hull Specs
                    BoatDetailsPanel(
                        boat = selectedBoat,
                        isRobolectric = isRobolectric,
                        onSelectCourse = {
                            preferences.selectedBoatId = selectedBoat.id
                            onContinueToCourses(selectedBoat)
                        },
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BoatDetailsPanel(
                        boat = selectedBoat,
                        isRobolectric = isRobolectric,
                        onSelectCourse = {
                            preferences.selectedBoatId = selectedBoat.id
                            onContinueToCourses(selectedBoat)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1.15f)
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.85f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(BoatCatalog.boats, key = { it.id }) { boat ->
                            BoatListItem(
                                boat = boat,
                                isSelected = boat.id == selectedBoat.id,
                                isEquipped = boat.id == equippedBoatId,
                                onClick = {
                                    selectedBoat = boat
                                    equippedBoatId = boat.id
                                    preferences.selectedBoatId = boat.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoatListItem(
    boat: Boat,
    isSelected: Boolean,
    isEquipped: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) ElectricBlueTint else CarbonSurface,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) ElectricBlue else HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("boat_card_${boat.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(boat.hullColor.copy(alpha = 0.25f))
                        .border(1.dp, boat.accentColor, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsBoat,
                        contentDescription = boat.name,
                        tint = boat.accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = boat.name,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${boat.hullType.displayName} • ${boat.topSpeedKmh.toInt()} KM/H",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        color = if (isSelected) ElectricBlue else SilverMist,
                        maxLines = 1
                    )
                }
            }
            if (isEquipped) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Equipped Boat",
                    tint = RaceGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BoatDetailsPanel(
    boat: Boat,
    isRobolectric: Boolean,
    onSelectCourse: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface,
        border = BorderStroke(1.dp, HairlineStrong),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 3D Turntable Preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(PitBlack, GraphiteCard)
                        )
                    )
                    .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
            ) {
                if (!isRobolectric) {
                    Showroom3DViewport(
                        boat = boat,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.DirectionsBoat,
                            contentDescription = "${boat.name} Preview",
                            tint = boat.accentColor,
                            modifier = Modifier.size(54.dp)
                        )
                        Text(
                            text = boat.hullType.displayName,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElectricBlue
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = boat.name.uppercase(),
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite
                    )
                    Text(
                        text = boat.tagline,
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        color = boat.accentColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = boat.description,
                    fontSize = 11.5.sp,
                    color = SilverMist,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                BoatStatBar("TOP SPEED", (boat.topSpeedKmh / 200f).coerceIn(0f, 1f), "${boat.topSpeedKmh.toInt()} KM/H", ApexRed)
                BoatStatBar("ACCELERATION", boat.acceleration, "${(boat.acceleration * 100).toInt()}%", TrackAmber)
                BoatStatBar("HANDLING", boat.handling, "${(boat.handling * 100).toInt()}%", ElectricBlue)
                BoatStatBar("WATER STABILITY", boat.waterStability, "${(boat.waterStability * 100).toInt()}%", RaceGreen)
                BoatStatBar("TURN RESPONSE", boat.turnResponsiveness, "${(boat.turnResponsiveness * 100).toInt()}%", boat.accentColor)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onSelectCourse,
                colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("btn_boat_select_course")
            ) {
                Text(
                    text = "CHOOSE COURSE",
                    fontFamily = MotorsportDisplayFont,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = TelemetryWhite,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = TelemetryWhite,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BoatStatBar(
    label: String,
    value: Float,
    valueText: String,
    accent: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                fontFamily = MotorsportDisplayFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = SilverMist
            )
            Text(
                text = valueText,
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(PitBlack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(value.coerceIn(0.05f, 1f))
                    .fillMaxHeight()
                    .background(accent)
            )
        }
    }
}
