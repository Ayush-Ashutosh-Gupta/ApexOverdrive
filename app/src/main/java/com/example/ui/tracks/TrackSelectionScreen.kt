package com.example.ui.tracks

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.data.Medal
import com.example.model.Difficulty
import com.example.model.Track
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
import java.util.Locale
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
fun TrackSelectionScreen(
    preferences: GamePreferences,
    onSelectAndRace: (Track) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var selectedDifficultyFilter by remember { mutableStateOf<Difficulty?>(null) }
    val gridState = rememberLazyGridState()

    LaunchedEffect(selectedDifficultyFilter) {
        gridState.scrollToItem(0)
    }

    val filteredTracks = remember(selectedDifficultyFilter) {
        if (selectedDifficultyFilter == null) {
            TrackCatalog.tracks
        } else {
            TrackCatalog.tracks.filter { it.difficulty == selectedDifficultyFilter }
        }
    }
    val selectedTrack = remember(preferences.selectedTrackId) {
        TrackCatalog.getTrackById(preferences.selectedTrackId)
    }
    val selectedPreview = remember(selectedTrack.id) {
        TrackSplinePreviewCache.getOrBuild(selectedTrack)
    }
    val selectedCar = remember(preferences.selectedCarId) {
        VehicleCatalog.getVehicleById(preferences.selectedCarId)
    }
    val selectedBike = remember(preferences.selectedBikeId) {
        VehicleCatalog.getVehicleById(preferences.selectedBikeId)
    }
    var raceType by remember {
        mutableStateOf(
            if (VehicleCatalog.getVehicleById(preferences.selectedVehicleId).type == VehicleType.BIKE) VehicleType.BIKE else VehicleType.CAR
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(top = 12.dp)
    ) {
        val isLandscape = maxWidth > 550.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_tracks_back")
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
                                contentDescription = "Back to Menu",
                                tint = TelemetryWhite,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Text(
                        text = "CIRCUITS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        color = TelemetryWhite
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(CarbonSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = GoldMedal,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "${preferences.getTotalMedals()} / ${TrackCatalog.tracks.size}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Difficulty Filter Chips
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedDifficultyFilter == null,
                        onClick = { selectedDifficultyFilter = null },
                        label = {
                            Text(
                                text = "ALL (${TrackCatalog.tracks.size})",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ApexRed,
                            selectedLabelColor = TelemetryWhite,
                            containerColor = CarbonSurface,
                            labelColor = SilverMist
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selectedDifficultyFilter == null,
                            borderColor = HairlineBorder,
                            selectedBorderColor = ApexRed
                        ),
                        modifier = Modifier.testTag("filter_all")
                    )
                }
                items(Difficulty.entries.toTypedArray()) { diff ->
                    val isSel = selectedDifficultyFilter == diff
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedDifficultyFilter = diff },
                        label = {
                            Text(
                                text = diff.name,
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ApexRed,
                            selectedLabelColor = TelemetryWhite,
                            containerColor = CarbonSurface,
                            labelColor = SilverMist
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSel,
                            borderColor = HairlineBorder,
                            selectedBorderColor = ApexRed
                        ),
                        modifier = Modifier.testTag("filter_${diff.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Race machine picker: uses the garage-selected car or bike
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "RACE WITH",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.0.sp,
                    color = MutedSlate
                )
                listOf(
                    Triple(VehicleType.CAR, "btn_pick_car", "CAR" to selectedCar.name),
                    Triple(VehicleType.BIKE, "btn_pick_bike", "BIKE" to selectedBike.name)
                ).forEach { (type, tag, pair) ->
                    val isSel = raceType == type
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSel) ApexRed.copy(alpha = 0.16f) else CarbonSurface)
                            .border(1.dp, if (isSel) ApexRed else HairlineBorder, RoundedCornerShape(9.dp))
                            .clickable {
                                raceType = type
                                preferences.selectedVehicleId = if (type == VehicleType.BIKE) selectedBike.id else selectedCar.id
                            }
                            .padding(horizontal = 10.dp)
                            .testTag(tag),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = pair.first,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSel) ApexRed else MutedSlate
                        )
                        Text(
                            text = pair.second.uppercase(),
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TelemetryWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Compact Selected Circuit Telemetry Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .background(CarbonSurface, RoundedCornerShape(10.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "EQUIPPED: ${selectedTrack.name.uppercase()}",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${selectedPreview.metrics.archetype.displayName} • ${String.format(Locale.US, "%.1f", selectedPreview.lengthKm)} KM • Δ${selectedPreview.elevationRangeM}M",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = ElectricBlue,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // 15 Tracks Adaptive Grid (sized cleanly so 2 cards stay visible in 412x915 portrait without scrolling)
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(if (isLandscape) 2 else 1),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredTracks, key = { it.id }) { track ->
                    TrackCard(
                        track = track,
                        preferences = preferences,
                        bannerHeight = if (isLandscape) 90.dp else 108.dp,
                        onRaceClick = {
                            preferences.selectedTrackId = track.id
                            onSelectAndRace(track)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun TrackCard(
    track: Track,
    preferences: GamePreferences,
    bannerHeight: androidx.compose.ui.unit.Dp = 132.dp,
    onRaceClick: () -> Unit
) {
    val bestLap = preferences.getBestLapTimeMs(track.id)
    val medal = preferences.getTrackMedal(track.id)
    val isSelected = preferences.selectedTrackId == track.id

    val diffColor = when (track.difficulty) {
        Difficulty.BEGINNER -> RaceGreen
        Difficulty.AMATEUR -> ElectricBlue
        Difficulty.PRO -> TrackAmber
        Difficulty.MASTER -> ApexRed
    }

    val medalColor = when (medal) {
        Medal.GOLD -> GoldMedal
        Medal.SILVER -> SilverMedal
        Medal.BRONZE -> BronzeMedal
        Medal.NONE -> MutedSlate
    }

    val previewData = remember(track.id) {
        TrackSplinePreviewCache.getOrBuild(track)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("track_card_${track.id}"),
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ApexRed else HairlineBorder
        )
    ) {
        Column {
            // Unique Track Environment & 3D Isometric Circuit Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight)
                    .background(PitBlack)
            ) {
                TrackCircuitBanner(
                    track = track,
                    previewData = previewData,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.verticalGradient(
                                0.0f to PitBlack.copy(alpha = 0.16f),
                                0.65f to PitBlack.copy(alpha = 0.25f),
                                1.0f to CarbonSurface
                            )
                        )
                )

                // Top-left: Laps & Scenery Badge
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(PitBlack.copy(alpha = 0.80f), RoundedCornerShape(6.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${track.laps} LAPS  •  ${previewData.metrics.archetype.displayName}",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite
                    )
                }

                // Bottom-left: Crossover / Surface / Direction badge
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .background(ElectricBlueTint.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
                        .border(1.dp, ElectricBlue.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dirTag = if (previewData.metrics.isCounterClockwise) "CCW" else "CW"
                    val crossoverTag = if (previewData.metrics.crossoverCount > 0) " • OVERPASS" else ""
                    Text(
                        text = "$dirTag • ${track.surfaceType.displayName}$crossoverTag",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue
                    )
                }

                // Top-right: Difficulty Pill
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(PitBlack.copy(alpha = 0.82f), RoundedCornerShape(6.dp))
                        .border(1.dp, diffColor.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = track.difficulty.name,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = diffColor
                    )
                }

                // Bottom-right: Earned Medal Badge
                if (medal != Medal.NONE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(PitBlack.copy(alpha = 0.82f), RoundedCornerShape(6.dp))
                            .border(1.dp, medalColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = medal.name,
                            tint = medalColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = medal.name,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = medalColor
                        )
                    }
                }
            }

            // Track Info & Race CTA
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = track.name,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.location,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = ElectricBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = track.description,
                    fontSize = 11.sp,
                    color = SilverMist,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Circuit Specs Strip (Length, Elevation Span, Corners, Banking)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val specText = String.format(
                        Locale.US,
                        "%.1f KM  •  Δ%dM ELEV  •  %d TURNS  •  %d° BANK",
                        previewData.lengthKm,
                        previewData.elevationRangeM,
                        previewData.corners,
                        previewData.metrics.maxBankingDeg.toInt()
                    )
                    Text(
                        text = specText,
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = SilverMist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (bestLap > 0) ElectricBlue else MutedSlate,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (bestLap > 0) "PB ${GamePreferences.formatLapTime(bestLap)}" else "NO RECORD",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (bestLap > 0) TelemetryWhite else MutedSlate,
                            fontFamily = TelemetryMonoFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = onRaceClick,
                        colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("btn_race_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Race ${track.name}",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "RACE",
                            fontFamily = MotorsportDisplayFont,
                            color = TelemetryWhite,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
