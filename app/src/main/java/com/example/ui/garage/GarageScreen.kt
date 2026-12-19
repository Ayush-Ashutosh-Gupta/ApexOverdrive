package com.example.ui.garage

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.GamePreferences
import com.example.engine.VehicleRenderer
import com.example.engine.gl.Showroom3DViewport
import com.example.engine.gl.vehicle.ModelSource
import com.example.engine.gl.vehicle.VehicleAssetLoader
import com.example.model.Aircraft
import com.example.model.AircraftCatalog
import com.example.model.AircraftCategory
import com.example.model.AircraftPerformanceModel
import com.example.model.Boat
import com.example.model.BoatCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.Vehicle
import com.example.model.VehicleCatalog
import com.example.model.VehiclePerformanceModel
import com.example.model.VehicleType
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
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
import kotlin.math.sin

private enum class GarageTab {
    CARS,
    BIKES,
    AIRCRAFT,
    BOATS
}

@Composable
fun GarageScreen(
    preferences: GamePreferences,
    initialTabAircraft: Boolean = false,
    initialTabBoat: Boolean = false,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var equippedCarId by remember { mutableStateOf(preferences.selectedCarId) }
    var equippedBikeId by remember { mutableStateOf(preferences.selectedBikeId) }
    var equippedAircraftId by remember { mutableStateOf(preferences.selectedAircraftId) }
    var equippedBoatId by remember { mutableStateOf(preferences.selectedBoatId) }

    var selectedTab by remember {
        mutableStateOf(
            when {
                initialTabBoat -> GarageTab.BOATS
                initialTabAircraft -> GarageTab.AIRCRAFT
                VehicleCatalog.getVehicleById(preferences.selectedVehicleId).type == VehicleType.BIKE -> GarageTab.BIKES
                else -> GarageTab.CARS
            }
        )
    }

    var selectedVehicle by remember {
        mutableStateOf(
            VehicleCatalog.getVehicleById(
                if (selectedTab == GarageTab.BIKES) preferences.selectedBikeId else preferences.selectedCarId
            )
        )
    }
    var selectedAircraft by remember {
        mutableStateOf(AircraftCatalog.getAircraftById(preferences.selectedAircraftId))
    }
    var selectedBoat by remember {
        mutableStateOf(BoatCatalog.getBoatById(preferences.selectedBoatId))
    }
    var aircraftCategoryFilter by remember { mutableStateOf<AircraftCategory?>(null) }

    val vehicleList = if (selectedTab == GarageTab.BIKES) VehicleCatalog.bikes else VehicleCatalog.cars
    val aircraftList = remember(aircraftCategoryFilter) {
        if (aircraftCategoryFilter == null) AircraftCatalog.allAircraft
        else AircraftCatalog.allAircraft.filter { it.category == aircraftCategoryFilter }
    }
    val boatList = remember { BoatCatalog.boats }

    val infiniteTransition = rememberInfiniteTransition(label = "garageTurntable")
    val animTimeState: State<Float> = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 62.831853f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 45_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "turntablePhase"
    )

    val selectCarsTab = {
        selectedTab = GarageTab.CARS
        if (selectedVehicle.type != VehicleType.CAR) {
            selectedVehicle = VehicleCatalog.getVehicleById(preferences.selectedCarId)
        }
    }
    val selectBikesTab = {
        selectedTab = GarageTab.BIKES
        if (selectedVehicle.type != VehicleType.BIKE) {
            selectedVehicle = VehicleCatalog.getVehicleById(preferences.selectedBikeId)
        }
    }
    val selectAircraftTab = {
        selectedTab = GarageTab.AIRCRAFT
    }
    val selectBoatsTab = {
        selectedTab = GarageTab.BOATS
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(14.dp)
    ) {
        val isLandscape = maxWidth > 550.dp

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Left Pane: 3D Showroom Stage & Carousel
                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedTab == GarageTab.AIRCRAFT) {
                        AircraftHangarStage(
                            aircraft = selectedAircraft,
                            animTimeProvider = { animTimeState.value },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )

                        AircraftCategoryFilterRow(
                            selectedFilter = aircraftCategoryFilter,
                            onSelectFilter = { cat ->
                                aircraftCategoryFilter = cat
                                val nextList = if (cat == null) AircraftCatalog.allAircraft else AircraftCatalog.allAircraft.filter { it.category == cat }
                                if (nextList.isNotEmpty() && nextList.none { it.id == selectedAircraft.id }) {
                                    selectedAircraft = nextList.first()
                                }
                            }
                        )

                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("garage_aircraft_carousel"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(aircraftList, key = { it.id }) { plane ->
                                AircraftSelectionCard(
                                    aircraft = plane,
                                    isSelected = plane.id == selectedAircraft.id,
                                    isEquipped = plane.id == equippedAircraftId,
                                    width = 142.dp,
                                    onClick = { selectedAircraft = plane }
                                )
                            }
                        }
                    } else if (selectedTab == GarageTab.BOATS) {
                        BoatShowroomStage(
                            boat = selectedBoat,
                            animTimeProvider = { animTimeState.value },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                        )

                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("garage_boat_carousel"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(boatList, key = { it.id }) { boat ->
                                BoatSelectionCard(
                                    boat = boat,
                                    isSelected = boat.id == selectedBoat.id,
                                    isEquipped = boat.id == equippedBoatId,
                                    width = 142.dp,
                                    onClick = { selectedBoat = boat }
                                )
                            }
                        }
                    } else {
                        GarageTurntableStage(
                            vehicle = selectedVehicle,
                            vehicleType = if (selectedTab == GarageTab.BIKES) VehicleType.BIKE else VehicleType.CAR,
                            animTimeProvider = { animTimeState.value },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )

                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("garage_vehicle_carousel"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(vehicleList, key = { it.id }) { veh ->
                                VehicleSelectionCard(
                                    vehicle = veh,
                                    isSelected = veh.id == selectedVehicle.id,
                                    isEquipped = veh.id == (if (selectedTab == GarageTab.BIKES) equippedBikeId else equippedCarId),
                                    width = 126.dp,
                                    onClick = { selectedVehicle = veh }
                                )
                            }
                        }
                    }
                }

                // Right Pane: Header, 3-Tab Switcher, Specs, Equip
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GarageBackButton(onBack = onBack)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when (selectedTab) {
                                    GarageTab.AIRCRAFT -> "HANGAR"
                                    GarageTab.BOATS -> "DOCKS"
                                    else -> "GARAGE"
                                },
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp,
                                color = TelemetryWhite
                            )
                        }

                        GarageCategoryToggle(
                            selectedTab = selectedTab,
                            onSelectCars = selectCarsTab,
                            onSelectBikes = selectBikesTab,
                            onSelectAircraft = selectAircraftTab,
                            onSelectBoats = selectBoatsTab
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        if (selectedTab == GarageTab.AIRCRAFT) {
                            AircraftSpecsPanel(
                                aircraft = selectedAircraft,
                                compact = true
                            )
                        } else if (selectedTab == GarageTab.BOATS) {
                            BoatSpecsPanel(
                                boat = selectedBoat,
                                compact = true
                            )
                        } else {
                            VehicleSpecsPanel(
                                vehicle = selectedVehicle,
                                compact = true
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (selectedTab == GarageTab.AIRCRAFT) {
                        EquipMachineButton(
                            isEquipped = selectedAircraft.id == equippedAircraftId,
                            equipLabel = "SELECT AIRCRAFT",
                            equippedLabel = "EQUIPPED FOR FLIGHT",
                            testTag = "btn_equip_aircraft",
                            onEquip = {
                                preferences.selectedAircraftId = selectedAircraft.id
                                equippedAircraftId = selectedAircraft.id
                            }
                        )
                    } else if (selectedTab == GarageTab.BOATS) {
                        EquipMachineButton(
                            isEquipped = selectedBoat.id == equippedBoatId,
                            equipLabel = "SELECT BOAT",
                            equippedLabel = "EQUIPPED FOR BOAT RACES",
                            testTag = "btn_equip_boat",
                            onEquip = {
                                preferences.selectedBoatId = selectedBoat.id
                                equippedBoatId = selectedBoat.id
                            }
                        )
                    } else {
                        EquipMachineButton(
                            isEquipped = selectedVehicle.id == (if (selectedTab == GarageTab.BIKES) equippedBikeId else equippedCarId),
                            equipLabel = "SELECT",
                            equippedLabel = "EQUIPPED",
                            testTag = "btn_equip_vehicle",
                            onEquip = {
                                if (selectedVehicle.type == VehicleType.BIKE) {
                                    preferences.selectedBikeId = selectedVehicle.id
                                    equippedBikeId = selectedVehicle.id
                                } else {
                                    preferences.selectedCarId = selectedVehicle.id
                                    equippedCarId = selectedVehicle.id
                                }
                            }
                        )
                    }
                }
            }
        } else {
            // Portrait Layout
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GarageBackButton(onBack = onBack)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (selectedTab) {
                                GarageTab.AIRCRAFT -> "FLIGHT HANGAR"
                                GarageTab.BOATS -> "BOAT DOCKS"
                                else -> "GARAGE"
                            },
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            color = TelemetryWhite
                        )
                    }

                    Box(
                        modifier = Modifier
                            .background(CarbonSurface, RoundedCornerShape(8.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        val badgeText = when (selectedTab) {
                            GarageTab.CARS -> "${vehicleList.size} CARS"
                            GarageTab.BIKES -> "${vehicleList.size} BIKES"
                            GarageTab.AIRCRAFT -> "${aircraftList.size} AIRCRAFT"
                            GarageTab.BOATS -> "${boatList.size} BOATS"
                        }
                        Text(
                            text = badgeText,
                            fontFamily = TelemetryMonoFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElectricBlue
                        )
                    }
                }

                // 4-Tab Segmented Switcher: CARS | BIKES | AIRCRAFT | BOATS
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CarbonSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val isCars = selectedTab == GarageTab.CARS
                    val isBikes = selectedTab == GarageTab.BIKES
                    val isAircraft = selectedTab == GarageTab.AIRCRAFT
                    val isBoats = selectedTab == GarageTab.BOATS

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (isCars) ApexRed else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = selectCarsTab)
                            .testTag("tab_cars")
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.DirectionsCar,
                                contentDescription = null,
                                tint = if (isCars) TelemetryWhite else SilverMist,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "CARS (10)",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 0.8.sp,
                                color = if (isCars) TelemetryWhite else SilverMist,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (isBikes) ApexRed else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = selectBikesTab)
                            .testTag("tab_bikes")
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.TwoWheeler,
                                contentDescription = null,
                                tint = if (isBikes) TelemetryWhite else SilverMist,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "BIKES (10)",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 0.8.sp,
                                color = if (isBikes) TelemetryWhite else SilverMist,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (isAircraft) ElectricBlue else Color.Transparent,
                        modifier = Modifier
                            .weight(1.08f)
                            .clickable(onClick = selectAircraftTab)
                            .testTag("tab_aircraft")
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flight,
                                contentDescription = null,
                                tint = if (isAircraft) PitBlack else SilverMist,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "PLANES (16)",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.5.sp,
                                color = if (isAircraft) PitBlack else SilverMist,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (isBoats) ElectricBlue else Color.Transparent,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = selectBoatsTab)
                            .testTag("tab_boats")
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.DirectionsBoat,
                                contentDescription = null,
                                tint = if (isBoats) PitBlack else SilverMist,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "BOATS (4)",
                                fontFamily = MotorsportDisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.5.sp,
                                color = if (isBoats) PitBlack else SilverMist,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (selectedTab == GarageTab.AIRCRAFT) {
                    AircraftHangarStage(
                        aircraft = selectedAircraft,
                        animTimeProvider = { animTimeState.value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                    )

                    AircraftCategoryFilterRow(
                        selectedFilter = aircraftCategoryFilter,
                        onSelectFilter = { cat ->
                            aircraftCategoryFilter = cat
                            val nextList = if (cat == null) AircraftCatalog.allAircraft else AircraftCatalog.allAircraft.filter { it.category == cat }
                            if (nextList.isNotEmpty() && nextList.none { it.id == selectedAircraft.id }) {
                                selectedAircraft = nextList.first()
                            }
                        }
                    )

                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("garage_aircraft_carousel"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(aircraftList, key = { it.id }) { plane ->
                            AircraftSelectionCard(
                                aircraft = plane,
                                isSelected = plane.id == selectedAircraft.id,
                                isEquipped = plane.id == equippedAircraftId,
                                width = 148.dp,
                                onClick = { selectedAircraft = plane }
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            AircraftSpecsPanel(
                                aircraft = selectedAircraft,
                                compact = false
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        EquipMachineButton(
                            isEquipped = selectedAircraft.id == equippedAircraftId,
                            equipLabel = "SELECT AIRCRAFT",
                            equippedLabel = "EQUIPPED FOR FLIGHT",
                            testTag = "btn_equip_aircraft",
                            onEquip = {
                                preferences.selectedAircraftId = selectedAircraft.id
                                equippedAircraftId = selectedAircraft.id
                            }
                        )
                    }
                } else if (selectedTab == GarageTab.BOATS) {
                    BoatShowroomStage(
                        boat = selectedBoat,
                        animTimeProvider = { animTimeState.value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                    )

                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("garage_boat_carousel"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(boatList, key = { it.id }) { boat ->
                            BoatSelectionCard(
                                boat = boat,
                                isSelected = boat.id == selectedBoat.id,
                                isEquipped = boat.id == equippedBoatId,
                                width = 148.dp,
                                onClick = { selectedBoat = boat }
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            BoatSpecsPanel(
                                boat = selectedBoat,
                                compact = false
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        EquipMachineButton(
                            isEquipped = selectedBoat.id == equippedBoatId,
                            equipLabel = "SELECT BOAT",
                            equippedLabel = "EQUIPPED FOR BOAT RACES",
                            testTag = "btn_equip_boat",
                            onEquip = {
                                preferences.selectedBoatId = selectedBoat.id
                                equippedBoatId = selectedBoat.id
                            }
                        )
                    }
                } else {
                    GarageTurntableStage(
                        vehicle = selectedVehicle,
                        vehicleType = if (selectedTab == GarageTab.BIKES) VehicleType.BIKE else VehicleType.CAR,
                        animTimeProvider = { animTimeState.value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                    )

                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("garage_vehicle_carousel"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        items(vehicleList, key = { it.id }) { veh ->
                            VehicleSelectionCard(
                                vehicle = veh,
                                isSelected = veh.id == selectedVehicle.id,
                                isEquipped = veh.id == (if (selectedTab == GarageTab.BIKES) equippedBikeId else equippedCarId),
                                width = 136.dp,
                                onClick = { selectedVehicle = veh }
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            VehicleSpecsPanel(
                                vehicle = selectedVehicle,
                                compact = false
                            )
                        }

                        EquipMachineButton(
                            isEquipped = selectedVehicle.id == (if (selectedTab == GarageTab.BIKES) equippedBikeId else equippedCarId),
                            equipLabel = "SELECT VEHICLE",
                            equippedLabel = "EQUIPPED",
                            testTag = "btn_equip_vehicle",
                            onEquip = {
                                if (selectedVehicle.type == VehicleType.BIKE) {
                                    preferences.selectedBikeId = selectedVehicle.id
                                    equippedBikeId = selectedVehicle.id
                                } else {
                                    preferences.selectedCarId = selectedVehicle.id
                                    equippedCarId = selectedVehicle.id
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GarageBackButton(onBack: () -> Unit) {
    IconButton(
        onClick = onBack,
        modifier = Modifier
            .size(48.dp)
            .testTag("btn_garage_back")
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
}

@Composable
private fun GarageCategoryToggle(
    selectedTab: GarageTab,
    onSelectCars: () -> Unit,
    onSelectBikes: () -> Unit,
    onSelectAircraft: () -> Unit,
    onSelectBoats: () -> Unit
) {
    Row(
        modifier = Modifier
            .background(CarbonSurface, RoundedCornerShape(10.dp))
            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selectedTab == GarageTab.CARS) ApexRed else Color.Transparent)
                .clickable(onClick = onSelectCars)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("tab_cars")
        ) {
            Text(
                text = "CARS",
                fontFamily = MotorsportDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (selectedTab == GarageTab.CARS) TelemetryWhite else SilverMist
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selectedTab == GarageTab.BIKES) ApexRed else Color.Transparent)
                .clickable(onClick = onSelectBikes)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("tab_bikes")
        ) {
            Text(
                text = "BIKES",
                fontFamily = MotorsportDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (selectedTab == GarageTab.BIKES) TelemetryWhite else SilverMist
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selectedTab == GarageTab.AIRCRAFT) ElectricBlue else Color.Transparent)
                .clickable(onClick = onSelectAircraft)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("tab_aircraft")
        ) {
            Text(
                text = "AIRCRAFT",
                fontFamily = MotorsportDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (selectedTab == GarageTab.AIRCRAFT) PitBlack else SilverMist
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (selectedTab == GarageTab.BOATS) ElectricBlue else Color.Transparent)
                .clickable(onClick = onSelectBoats)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("tab_boats")
        ) {
            Text(
                text = "BOATS",
                fontFamily = MotorsportDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                color = if (selectedTab == GarageTab.BOATS) PitBlack else SilverMist
            )
        }
    }
}

@Composable
private fun AircraftCategoryFilterRow(
    selectedFilter: AircraftCategory?,
    onSelectFilter: (AircraftCategory?) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item {
            FilterChipPill(
                label = "ALL (16)",
                selected = selectedFilter == null,
                onClick = { onSelectFilter(null) }
            )
        }
        items(AircraftCategory.entries) { cat ->
            FilterChipPill(
                label = cat.badgeLabel,
                selected = selectedFilter == cat,
                onClick = { onSelectFilter(cat) }
            )
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) ElectricBlue else CarbonSurface)
            .border(1.dp, if (selected) ElectricBlue else HairlineBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = if (selected) PitBlack else SilverMist,
            maxLines = 1
        )
    }
}

@Composable
private fun AircraftHangarStage(
    aircraft: Aircraft,
    animTimeProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    val profile = remember(aircraft.id) { AircraftPerformanceModel.forAircraft(aircraft) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1424), Color(0xFF0F1B2E), PitBlack)
                )
            )
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!isRobolectric) {
            Showroom3DViewport(
                aircraft = aircraft,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to PitBlack.copy(alpha = 0.58f),
                            0.35f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (size.width < 4f || size.height < 4f) return@Canvas
                val t = animTimeProvider()
                val cx = size.width * 0.5f
                val cy = size.height * 0.58f
                val ringW = (size.width * 0.62f).coerceAtLeast(120f)
                val ringH = (size.height * 0.24f).coerceAtLeast(32f)

                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(aircraft.accentColor.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(cx, cy + size.height * 0.12f),
                        radius = ringW * 0.55f
                    ),
                    topLeft = Offset(cx - ringW * 0.55f, cy - ringH * 0.2f),
                    size = Size(ringW * 1.1f, ringH * 1.1f)
                )

                val hover = sin(t * 2.2f) * 4f
                val wingSpanPx = (size.width * 0.42f).coerceIn(72f, 150f)
                val fusePx = (size.height * 0.26f).coerceIn(34f, 68f)
                val p = Path().apply {
                    moveTo(cx, cy - fusePx + hover)
                    lineTo(cx + wingSpanPx, cy + 6f + hover)
                    lineTo(cx + wingSpanPx * 0.24f, cy + 16f + hover)
                    lineTo(cx + wingSpanPx * 0.32f, cy + fusePx * 0.72f + hover)
                    lineTo(cx, cy + fusePx * 0.52f + hover)
                    lineTo(cx - wingSpanPx * 0.32f, cy + fusePx * 0.72f + hover)
                    lineTo(cx - wingSpanPx * 0.24f, cy + 16f + hover)
                    lineTo(cx - wingSpanPx, cy + 6f + hover)
                    close()
                }
                drawPath(p, color = aircraft.primaryColor)
                drawPath(p, color = aircraft.accentColor, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
        ) {
            Text(
                text = aircraft.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite
            )
            Text(
                text = "${aircraft.roleLabel.uppercase()}  •  ${aircraft.maxSpeedKmh.toInt()} KM/H",
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .background(PitBlack.copy(alpha = 0.76f), RoundedCornerShape(6.dp))
                .border(1.dp, aircraft.accentColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("badge_aircraft_weight_class")
        ) {
            Text(
                text = "${aircraft.weightClass.label} • ${profile.wingspanDisplay()}",
                fontFamily = TelemetryMonoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = aircraft.accentColor
            )
        }

        if (!isRobolectric) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .background(PitBlack.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "DRAG 3D HANGAR VIEW",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SilverMist
                )
            }
        }
    }
}

private fun com.example.model.AircraftPerformanceProfile.wingspanDisplay(): String {
    return "${aircraft.wingspanM.toInt()}M SPAN"
}

@Composable
private fun AircraftSelectionCard(
    aircraft: Aircraft,
    isSelected: Boolean,
    isEquipped: Boolean,
    width: Dp,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .testTag("aircraft_card_${aircraft.id}"),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) GraphiteCard else CarbonSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ElectricBlue else HairlineBorder
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(aircraft.primaryColor, CircleShape)
                        .border(1.dp, aircraft.accentColor, CircleShape)
                )
                if (isEquipped) {
                    Box(
                        modifier = Modifier
                            .background(RaceGreen, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "FLIGHT ACTIVE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            color = PitBlack
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = aircraft.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${aircraft.maxSpeedKmh.toInt()} KM/H • ${aircraft.wingspanM.toInt()}M",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = SilverMist,
                fontFamily = TelemetryMonoFont,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AircraftSpecsPanel(
    aircraft: Aircraft,
    compact: Boolean
) {
    val profile = remember(aircraft.id) { AircraftPerformanceModel.forAircraft(aircraft) }
    val compatibleCount = remember(aircraft.id) {
        FlightCourseCatalog.courses.count { it.isAircraftCompatible(aircraft) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CarbonSurface)
            .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
            .padding(if (compact) 10.dp else 14.dp)
            .testTag("panel_aircraft_specs"),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "FLIGHT AERODYNAMICS",
                fontFamily = MotorsportDisplayFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = SilverMist
            )
            Text(
                text = "${aircraft.massKg.toInt()} KG • $compatibleCount/${FlightCourseCatalog.courses.size} MODES",
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue
            )
        }
        Text(
            text = profile.handlingSummary,
            fontSize = 10.sp,
            color = TelemetryWhite.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SpecBar(
            label = "MAX AIRSPEED",
            valueText = "${aircraft.maxSpeedKmh.toInt()} KM/H",
            fraction = profile.speedScore,
            color = ApexRed
        )
        SpecBar(
            label = "ROLL & PITCH AGILITY",
            valueText = "${(profile.agilityScore * 100).toInt()}%",
            fraction = profile.agilityScore,
            color = ElectricBlue
        )
        SpecBar(
            label = "CLIMB & THRUST",
            valueText = "${(profile.climbScore * 100).toInt()}%",
            fraction = profile.climbScore,
            color = RaceGreen
        )
        SpecBar(
            label = "SHORT-FIELD / STOL",
            valueText = "${aircraft.minRunwayM.toInt()}M RWY",
            fraction = profile.stolScore,
            color = TrackAmber
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryStatChip(
                label = "STALL",
                value = "${aircraft.stallSpeedKmh.toInt()}",
                color = ApexRed,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "VROTATE",
                value = "${aircraft.takeoffSpeedKmh.toInt()}",
                color = ElectricBlue,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "SPAN",
                value = "${aircraft.wingspanM.toInt()}M",
                color = TelemetryWhite,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "ACRO",
                value = if (aircraft.aerobaticCapable) "YES" else "NO",
                color = if (aircraft.aerobaticCapable) RaceGreen else SilverMist,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun GarageTurntableStage(
    vehicle: Vehicle,
    vehicleType: VehicleType,
    animTimeProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val studioImageRes = if (vehicleType == VehicleType.CAR) {
        R.drawable.img_supercar_hero
    } else {
        R.drawable.img_superbike_hero
    }

    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    val context = LocalContext.current
    val assetStatus = remember(vehicle.id) {
        VehicleAssetLoader.inspectStatus(context, vehicle)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(CarbonSurface)
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!isRobolectric) {
            Showroom3DViewport(
                vehicle = vehicle,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to PitBlack.copy(alpha = 0.55f),
                            0.35f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
            )
        } else {
            Image(
                painter = painterResource(id = studioImageRes),
                contentDescription = "${vehicle.name} Showroom",
                contentScale = ContentScale.Crop,
                alpha = 0.28f,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to PitBlack.copy(alpha = 0.45f),
                            0.6f to PitBlack.copy(alpha = 0.30f),
                            1.0f to PitBlack.copy(alpha = 0.90f)
                        )
                    )
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                if (size.width < 4f || size.height < 4f) return@Canvas
                val t = animTimeProvider()
                val cx = size.width * 0.5f
                val cy = size.height * 0.68f
                val ringW = (size.width * 0.58f).coerceAtLeast(120f)
                val ringH = (size.height * 0.24f).coerceAtLeast(32f)
                val glowRadius = (ringW * 0.55f).coerceAtLeast(24f)

                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(vehicle.accentColor.copy(alpha = 0.28f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = glowRadius
                    ),
                    topLeft = Offset(cx - ringW * 0.56f, cy - ringH * 0.56f),
                    size = Size(ringW * 1.12f, ringH * 1.12f)
                )

                drawOval(
                    color = HairlineStrong,
                    topLeft = Offset(cx - ringW * 0.5f, cy - ringH * 0.5f),
                    size = Size(ringW, ringH),
                    style = Stroke(width = 2.dp.toPx())
                )

                val slightSteer = sin(t * 1.4f) * 0.28f
                val renderScale = (size.minDimension / 240f).coerceIn(1.35f, 2.25f)
                VehicleRenderer.drawVehicle(
                    scope = this,
                    vehicle = vehicle,
                    centerX = cx,
                    centerY = cy - size.height * 0.09f,
                    scale = renderScale,
                    steer = slightSteer,
                    isBraking = false,
                    isNitro = true,
                    animTime = t
                )
            }
        }

        val perfProfile = remember(vehicle.id) { VehiclePerformanceModel.forVehicle(vehicle) }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
        ) {
            Text(
                text = vehicle.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite
            )
            Text(
                text = "${vehicle.style.name.replace("_", " ")}  •  ${perfProfile.effectiveTopSpeedKmh.toInt()} KM/H",
                fontFamily = TelemetryMonoFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .background(PitBlack.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                .border(
                    1.dp,
                    if (assetStatus.source == ModelSource.GLB_ASSET) RaceGreen.copy(alpha = 0.65f) else HairlineBorder,
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("badge_vehicle_model_source")
        ) {
            Text(
                text = if (assetStatus.source == ModelSource.GLB_ASSET) "GLB LOD0" else "GLB PENDING · FALLBACK",
                fontFamily = TelemetryMonoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = if (assetStatus.source == ModelSource.GLB_ASSET) RaceGreen else SilverMist
            )
        }

        if (!isRobolectric) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .background(PitBlack.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "DRAG 3D TO INSPECT",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SilverMist
                )
            }
        }
    }
}

@Composable
private fun VehicleSelectionCard(
    vehicle: Vehicle,
    isSelected: Boolean,
    isEquipped: Boolean,
    width: Dp,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .testTag("vehicle_card_${vehicle.id}"),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) GraphiteCard else CarbonSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ApexRed else HairlineBorder
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(vehicle.primaryColor, CircleShape)
                        .border(1.dp, TelemetryWhite.copy(alpha = 0.7f), CircleShape)
                )
                if (isEquipped) {
                    Box(
                        modifier = Modifier
                            .background(RaceGreen, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "ACTIVE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = PitBlack
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = vehicle.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${VehiclePerformanceModel.forVehicle(vehicle).effectiveTopSpeedKmh.toInt()} KM/H",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = SilverMist,
                fontFamily = TelemetryMonoFont
            )
        }
    }
}

@Composable
private fun VehicleSpecsPanel(
    vehicle: Vehicle,
    compact: Boolean
) {
    val profile = remember(vehicle.id) { VehiclePerformanceModel.forVehicle(vehicle) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CarbonSurface)
            .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
            .padding(if (compact) 10.dp else 14.dp)
            .testTag("panel_vehicle_specs"),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "UNIFIED PHYSICS TELEMETRY",
                fontFamily = MotorsportDisplayFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = SilverMist
            )
            Text(
                text = "${profile.massKg.toInt()} KG",
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue
            )
        }
        Text(
            text = profile.roleSummary,
            fontSize = 10.sp,
            color = TelemetryWhite.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SpecBar(
            label = "TOP SPEED (EFF)",
            valueText = "${profile.effectiveTopSpeedKmh.toInt()} KM/H",
            fraction = profile.topSpeedScore,
            color = ApexRed
        )
        SpecBar(
            label = "ACCELERATION",
            valueText = "${(profile.accelerationScore * 100).toInt()}%",
            fraction = profile.accelerationScore,
            color = ElectricBlue
        )
        SpecBar(
            label = "HANDLING",
            valueText = "${(profile.handlingScore * 100).toInt()}%",
            fraction = profile.handlingScore,
            color = RaceGreen
        )
        SpecBar(
            label = "BRAKING",
            valueText = "${(profile.brakingScore * 100).toInt()}%",
            fraction = profile.brakingScore,
            color = TelemetryWhite
        )
        SpecBar(
            label = "NITRO BOOST",
            valueText = "${(profile.nitroScore * 100).toInt()}%",
            fraction = profile.nitroScore,
            color = TrackAmber
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryStatChip(
                label = "0-100",
                value = "%.1fs".format(profile.estZeroTo100Sec),
                color = ElectricBlue,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "VMAX",
                value = "${profile.effectiveTopSpeedKmh.toInt()}",
                color = ApexRed,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "100-0",
                value = "${profile.estBrake100To0Meters.toInt()}M",
                color = TelemetryWhite,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "NITRO",
                value = "%.1fs".format(profile.nitroDurationSec),
                color = TrackAmber,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TelemetryStatChip(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(PitBlack)
            .border(1.dp, HairlineBorder, RoundedCornerShape(7.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            color = SilverMist
        )
        Text(
            text = value,
            fontFamily = TelemetryMonoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun EquipMachineButton(
    isEquipped: Boolean,
    equipLabel: String,
    equippedLabel: String,
    testTag: String,
    onEquip: () -> Unit
) {
    Button(
        onClick = onEquip,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isEquipped) RaceGreen else ApexRed
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = if (isEquipped) Icons.Default.Check else Icons.Default.Speed,
            contentDescription = null,
            tint = if (isEquipped) PitBlack else TelemetryWhite,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (isEquipped) equippedLabel else equipLabel,
            fontFamily = MotorsportDisplayFont,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            color = if (isEquipped) PitBlack else TelemetryWhite,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun SpecBar(
    label: String,
    valueText: String,
    fraction: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontFamily = MotorsportDisplayFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                color = SilverMist
            )
            Text(
                text = valueText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                fontFamily = TelemetryMonoFont
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(PitBlack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(5.dp)
                    .background(color)
            )
        }
    }
}

@Composable
private fun BoatShowroomStage(
    boat: Boat,
    animTimeProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF07182A), Color(0xFF0B2338), PitBlack)
                )
            )
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!isRobolectric) {
            Showroom3DViewport(
                boat = boat,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to PitBlack.copy(alpha = 0.50f),
                            0.35f to Color.Transparent,
                            1.0f to Color.Transparent
                        )
                    )
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (size.width < 4f || size.height < 4f) return@Canvas
                val t = animTimeProvider()
                val cx = size.width * 0.5f
                val cy = size.height * 0.62f
                val hullW = (size.width * 0.64f).coerceAtLeast(120f)
                val hullH = (size.height * 0.20f).coerceAtLeast(26f)
                val bob = sin(t * 1.8f) * 3f

                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(boat.accentColor.copy(alpha = 0.24f), Color.Transparent),
                        center = Offset(cx, cy + hullH * 0.4f),
                        radius = hullW * 0.55f
                    ),
                    topLeft = Offset(cx - hullW * 0.55f, cy - hullH * 0.1f + bob),
                    size = Size(hullW * 1.1f, hullH * 1.4f)
                )

                val bowX = cx + hullW * 0.52f
                val sternX = cx - hullW * 0.48f
                val p = Path().apply {
                    moveTo(sternX, cy - hullH * 0.35f + bob)
                    lineTo(bowX, cy - hullH * 0.05f + bob)
                    lineTo(sternX + hullW * 0.10f, cy + hullH * 0.55f + bob)
                    lineTo(sternX, cy + hullH * 0.45f + bob)
                    close()
                }
                drawPath(p, color = boat.hullColor)
                drawPath(p, color = boat.accentColor, style = Stroke(width = 2.dp.toPx()))
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
        ) {
            Text(
                text = boat.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite
            )
            Text(
                text = "${boat.hullType.displayName}  •  ${boat.topSpeedKmh.toInt()} KM/H",
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .background(PitBlack.copy(alpha = 0.76f), RoundedCornerShape(6.dp))
                .border(1.dp, boat.accentColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("badge_boat_hull_class")
        ) {
            Text(
                text = String.format(Locale.US, "%.1fM • %.2fM BEAM", boat.hullLengthM, boat.beamWidthM),
                fontFamily = TelemetryMonoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = boat.accentColor
            )
        }

        if (!isRobolectric) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .background(PitBlack.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "DRAG 3D SHOWROOM VIEW",
                    fontFamily = TelemetryMonoFont,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SilverMist
                )
            }
        }
    }
}

@Composable
private fun BoatSelectionCard(
    boat: Boat,
    isSelected: Boolean,
    isEquipped: Boolean,
    width: Dp,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .width(width)
            .clickable(onClick = onClick)
            .testTag("boat_card_${boat.id}"),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) GraphiteCard else CarbonSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) ElectricBlue else HairlineBorder
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(boat.hullColor, CircleShape)
                        .border(1.dp, boat.accentColor, CircleShape)
                )
                if (isEquipped) {
                    Box(
                        modifier = Modifier
                            .background(RaceGreen, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "BOAT ACTIVE",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 7.sp,
                            fontWeight = FontWeight.Bold,
                            color = PitBlack
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = boat.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${boat.topSpeedKmh.toInt()} KM/H • ${String.format(Locale.US, "%.1f", boat.hullLengthM)}M",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = SilverMist,
                fontFamily = TelemetryMonoFont,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BoatSpecsPanel(
    boat: Boat,
    compact: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CarbonSurface)
            .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
            .padding(if (compact) 10.dp else 14.dp)
            .testTag("panel_boat_specs"),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HYDRODYNAMICS",
                fontFamily = MotorsportDisplayFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = SilverMist
            )
            Text(
                text = boat.hullType.displayName,
                fontFamily = TelemetryMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = ElectricBlue
            )
        }
        Text(
            text = boat.tagline,
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = boat.accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SpecBar(
            label = "MAX SPEED",
            valueText = "${boat.topSpeedKmh.toInt()} KM/H",
            fraction = (boat.topSpeedKmh / 220f).coerceIn(0f, 1f),
            color = ApexRed
        )
        SpecBar(
            label = "HOLE-SHOT ACCELERATION",
            valueText = "${(boat.acceleration * 100).toInt()}%",
            fraction = boat.acceleration,
            color = ElectricBlue
        )
        SpecBar(
            label = "CARVE HANDLING",
            valueText = "${(boat.handling * 100).toInt()}%",
            fraction = boat.handling,
            color = RaceGreen
        )
        SpecBar(
            label = "WAVE STABILITY",
            valueText = "${(boat.waterStability * 100).toInt()}%",
            fraction = boat.waterStability,
            color = TrackAmber
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryStatChip(
                label = "TURN",
                value = "${(boat.turnResponsiveness * 100).toInt()}",
                color = ApexRed,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "LEN",
                value = String.format(Locale.US, "%.1fM", boat.hullLengthM),
                color = ElectricBlue,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "BEAM",
                value = String.format(Locale.US, "%.2fM", boat.beamWidthM),
                color = TelemetryWhite,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatChip(
                label = "HULL",
                value = boat.hullType.name,
                color = RaceGreen,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
