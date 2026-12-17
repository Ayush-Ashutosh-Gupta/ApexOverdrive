package com.example.ui.menu

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.Build
import com.example.R
import com.example.data.GamePreferences
import com.example.engine.gl.Showroom3DViewport
import com.example.model.BoatCourseCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
import com.example.ui.records.RecordsDialog
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueTint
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

@Composable
fun MainMenuScreen(
    preferences: GamePreferences,
    onOrientationChange: (String) -> Unit = {},
    onStartRace: () -> Unit,
    onOpenStunt: () -> Unit = {},
    onOpenFlight: () -> Unit = {},
    onOpenBoat: () -> Unit = {},
    onOpenGarage: () -> Unit,
    onOpenTracks: () -> Unit
) {
    var showSettings by remember { mutableStateOf(false) }
    var showRecords by remember { mutableStateOf(false) }
    var prefsEpoch by remember { mutableIntStateOf(0) }
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }

    // Read fresh preferences whenever settings dialog closes or quick toggles run
    val vehicle = remember(prefsEpoch, preferences.selectedVehicleId) {
        VehicleCatalog.getVehicleById(preferences.selectedVehicleId)
    }
    val track = remember(prefsEpoch, preferences.selectedTrackId) {
        TrackCatalog.getTrackById(preferences.selectedTrackId)
    }
    val isTilt = remember(prefsEpoch) { preferences.useTiltControls }
    val totalMedals = remember(prefsEpoch) { preferences.getTotalMedals() }
    val totalStuntMedals = remember(prefsEpoch) { preferences.getTotalStuntMedals() }
    val totalFlightMedals = remember(prefsEpoch) { preferences.getTotalFlightMedals() }
    val totalBoatMedals = remember(prefsEpoch) { preferences.getTotalBoatMedals() }

    val heroImageRes = if (vehicle.type == VehicleType.BIKE) {
        R.drawable.img_superbike_hero
    } else {
        R.drawable.img_supercar_hero
    }

    val infiniteTransition = rememberInfiniteTransition(label = "playPulse")
    val playScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "playScale"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
    ) {
        val screenWidth = maxWidth
        val isLandscape = screenWidth > 550.dp

        if (isLandscape) {
            // Landscape Split-Stage Motorsport Layout
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Left: Cinematic Hero Frame & Brand Title
                Box(
                    modifier = Modifier
                        .weight(1.08f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CarbonSurface)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                ) {
                    if (!isRobolectric) {
                        Showroom3DViewport(
                            vehicle = vehicle,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = heroImageRes),
                            contentDescription = "${vehicle.name} Hero",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.verticalGradient(
                                    0.0f to PitBlack.copy(alpha = if (isRobolectric) 0.25f else 0.40f),
                                    0.55f to PitBlack.copy(alpha = if (isRobolectric) 0.55f else 0.12f),
                                    1.0f to PitBlack.copy(alpha = 0.94f)
                                )
                            )
                    )

                    // Top-left Medals Pill
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(14.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CarbonSurface.copy(alpha = 0.88f))
                            .border(1.dp, HairlineStrong, RoundedCornerShape(10.dp))
                            .clickable { showRecords = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("btn_top_records")
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = "Records",
                            tint = GoldMedal,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "$totalMedals/${TrackCatalog.tracks.size} RACE • $totalStuntMedals/${StuntCourseCatalog.courses.size} STUNT • $totalFlightMedals/${FlightCourseCatalog.courses.size} FLIGHT • $totalBoatMedals/${BoatCourseCatalog.courses.size} BOAT",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp,
                            color = TelemetryWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Bottom-left Brand Header
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(18.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(3.dp)
                                .background(ApexRed)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "APEX OVERDRIVE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            color = TelemetryWhite
                        )
                        Text(
                            text = "MOTORSPORT CHAMPIONSHIP",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.2.sp,
                            color = ElectricBlue
                        )
                    }
                }

                // Right: Controls Bar, Active Machine/Circuit Cards, Primary Play & Navigation
                Column(
                    modifier = Modifier
                        .weight(1.0f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Utility Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CarbonSurface,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.clickable { showSettings = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isTilt) Icons.Default.ScreenRotation else Icons.Default.TouchApp,
                                    contentDescription = null,
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isTilt) "TILT STEERING" else "TOUCH STEERING",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    color = TelemetryWhite
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val nextMode = when (preferences.orientationMode) {
                                        "auto" -> "landscape"
                                        "landscape" -> "portrait"
                                        else -> "auto"
                                    }
                                    preferences.orientationMode = nextMode
                                    onOrientationChange(nextMode)
                                    prefsEpoch++
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_quick_orientation")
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
                                        imageVector = Icons.Default.ScreenRotation,
                                        contentDescription = "Cycle Screen Orientation",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { showSettings = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_top_settings")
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
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings",
                                        tint = TelemetryWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Active Vehicle & Circuit Loadout Card
                    LoadoutSummaryCard(
                        vehicleName = vehicle.name,
                        vehicleMeta = "${vehicle.type.name} • ${vehicle.topSpeedKmh.toInt()} KM/H",
                        isBike = vehicle.type == VehicleType.BIKE,
                        trackName = track.name,
                        trackMeta = "${track.difficulty.name} • ${track.laps} LAPS",
                        onOpenGarage = onOpenGarage,
                        onOpenTracks = onOpenTracks
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Primary PLAY CTA & SOLO STUNT / SOLO FLIGHT Row
                    Button(
                        onClick = onStartRace,
                        colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .scale(playScale)
                            .testTag("btn_start_race")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = TelemetryWhite,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "PLAY RACE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                            color = TelemetryWhite,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenStunt,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = ElectricBlueTint),
                            border = BorderStroke(1.5.dp, ElectricBlue),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_solo_stunt")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "SOLO STUNT",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = TelemetryWhite,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenFlight,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = TrackAmber.copy(alpha = 0.14f)),
                            border = BorderStroke(1.5.dp, TrackAmber),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_solo_flight")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FlightTakeoff,
                                contentDescription = null,
                                tint = TrackAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "SOLO FLIGHT",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = TelemetryWhite,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = onOpenBoat,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = RaceGreen.copy(alpha = 0.14f)),
                        border = BorderStroke(1.5.dp, RaceGreen),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_boat_racing")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DirectionsBoat,
                            contentDescription = null,
                            tint = RaceGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "BOAT RACING",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.0.sp,
                            color = TelemetryWhite,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Secondary Navigation Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenGarage,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineStrong),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_main_garage")
                        ) {
                            Icon(
                                imageVector = if (vehicle.type == VehicleType.BIKE) Icons.Default.TwoWheeler else Icons.Default.DirectionsCar,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "GARAGE",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                color = TelemetryWhite,
                                fontSize = 12.sp,
                                letterSpacing = 1.sp
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenTracks,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                            border = BorderStroke(1.dp, HairlineStrong),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_main_tracks")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = null,
                                tint = TelemetryWhite,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "TRACKS",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                color = TelemetryWhite,
                                fontSize = 12.sp,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }
            }
        } else {
            // Portrait Full-Bleed Hero Layout
            val heroHeight = (maxHeight * 0.36f).coerceIn(185.dp, 300.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight)
                ) {
                    if (!isRobolectric) {
                        Showroom3DViewport(
                            vehicle = vehicle,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = heroImageRes),
                            contentDescription = "${vehicle.name} Hero",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.verticalGradient(
                                    0.0f to PitBlack.copy(alpha = if (isRobolectric) 0.35f else 0.45f),
                                    0.45f to PitBlack.copy(alpha = if (isRobolectric) 0.45f else 0.14f),
                                    1.0f to PitBlack
                                )
                            )
                    )

                    // Top Navigation Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(CarbonSurface.copy(alpha = 0.88f))
                                .border(1.dp, HairlineStrong, RoundedCornerShape(10.dp))
                                .clickable { showRecords = true }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("btn_top_records")
                        ) {
                            Icon(
                                imageVector = Icons.Default.EmojiEvents,
                                contentDescription = "Records",
                                tint = GoldMedal,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "$totalMedals/${TrackCatalog.tracks.size} RACE • $totalStuntMedals/${StuntCourseCatalog.courses.size} STUNT • $totalFlightMedals/${FlightCourseCatalog.courses.size} FLIGHT • $totalBoatMedals/${BoatCourseCatalog.courses.size} BOAT",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                color = TelemetryWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val nextMode = when (preferences.orientationMode) {
                                        "auto" -> "landscape"
                                        "landscape" -> "portrait"
                                        else -> "auto"
                                    }
                                    preferences.orientationMode = nextMode
                                    onOrientationChange(nextMode)
                                    prefsEpoch++
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_portrait_orientation")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(CarbonSurface.copy(alpha = 0.88f))
                                        .border(1.dp, HairlineStrong, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ScreenRotation,
                                        contentDescription = "Cycle Orientation",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { showSettings = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("btn_top_settings")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(CarbonSurface.copy(alpha = 0.88f))
                                        .border(1.dp, HairlineStrong, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings",
                                        tint = TelemetryWhite,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Brand Identity Anchored into Hero Fade
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(3.dp)
                                .background(ApexRed)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "APEX OVERDRIVE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = if (screenWidth < 360.dp) 26.sp else 32.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp,
                            color = TelemetryWhite,
                            maxLines = 1
                        )
                        Text(
                            text = "MOTORSPORT CHAMPIONSHIP",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.4.sp,
                            color = ElectricBlue,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Active Machine & Circuit Card
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    LoadoutSummaryCard(
                        vehicleName = vehicle.name,
                        vehicleMeta = "${vehicle.type.name} • ${vehicle.topSpeedKmh.toInt()} KM/H",
                        isBike = vehicle.type == VehicleType.BIKE,
                        trackName = track.name,
                        trackMeta = "${track.difficulty.name} • ${track.laps} LAPS",
                        onOpenGarage = onOpenGarage,
                        onOpenTracks = onOpenTracks
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Primary PLAY CTA
                Button(
                    onClick = onStartRace,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(58.dp)
                        .scale(playScale)
                        .testTag("btn_start_race")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = TelemetryWhite,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "PLAY",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        color = TelemetryWhite
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // SOLO STUNT & SOLO FLIGHT Mode Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenStunt,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = ElectricBlueTint),
                        border = BorderStroke(1.5.dp, ElectricBlue),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("btn_solo_stunt")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "SOLO STUNT",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            color = TelemetryWhite,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenFlight,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = TrackAmber.copy(alpha = 0.14f)),
                        border = BorderStroke(1.5.dp, TrackAmber),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("btn_solo_flight")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FlightTakeoff,
                            contentDescription = null,
                            tint = TrackAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "SOLO FLIGHT",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                            color = TelemetryWhite,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onOpenBoat,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = RaceGreen.copy(alpha = 0.14f)),
                    border = BorderStroke(1.5.dp, RaceGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(50.dp)
                        .testTag("btn_boat_racing")
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsBoat,
                        contentDescription = null,
                        tint = RaceGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "BOAT RACING",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                        color = TelemetryWhite,
                        maxLines = 1
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Secondary Navigation Buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenGarage,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("btn_main_garage")
                    ) {
                        Icon(
                            imageVector = if (vehicle.type == VehicleType.BIKE) Icons.Default.TwoWheeler else Icons.Default.DirectionsCar,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "GARAGE",
                            fontFamily = MotorsportDisplayFont,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = TelemetryWhite,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenTracks,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("btn_main_tracks")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Map,
                            contentDescription = null,
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "TRACKS",
                            fontFamily = MotorsportDisplayFont,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = TelemetryWhite,
                            fontSize = 13.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Steering Mode Subtle Footer Pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CarbonSurface,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .clickable { showSettings = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isTilt) Icons.Default.ScreenRotation else Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isTilt) "CONTROLS: TILT STEERING" else "CONTROLS: TOUCH BUTTONS",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                            color = SilverMist
                        )
                    }
                }
            }
        }

        if (showSettings) {
            SettingsDialog(
                preferences = preferences,
                onOrientationChange = onOrientationChange,
                onDismiss = {
                    showSettings = false
                    prefsEpoch++
                }
            )
        }

        if (showRecords) {
            RecordsDialog(
                preferences = preferences,
                onDismiss = { showRecords = false }
            )
        }
    }
}

@Composable
private fun LoadoutSummaryCard(
    vehicleName: String,
    vehicleMeta: String,
    isBike: Boolean,
    trackName: String,
    trackMeta: String,
    onOpenGarage: () -> Unit,
    onOpenTracks: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CarbonSurface,
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenGarage)
                    .padding(end = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isBike) Icons.Default.TwoWheeler else Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "MACHINE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = SilverMist
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = vehicleName,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = vehicleMeta,
                    fontFamily = TelemetryMonoFont,
                    fontSize = 10.sp,
                    color = ElectricBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(40.dp)
                    .background(HairlineStrong)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenTracks)
                    .padding(start = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        tint = ApexRed,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "CIRCUIT",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = SilverMist
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = trackName,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = trackMeta,
                    fontFamily = TelemetryMonoFont,
                    fontSize = 10.sp,
                    color = SilverMist,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
