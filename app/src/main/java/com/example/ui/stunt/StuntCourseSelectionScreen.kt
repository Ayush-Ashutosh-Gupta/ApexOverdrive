package com.example.ui.stunt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.engine.stunt.StuntCourseGeometry
import com.example.model.Difficulty
import com.example.model.StuntCourse
import com.example.model.StuntCourseCatalog
import com.example.model.StuntSegmentType
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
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
import com.example.ui.theme.TrackAmber
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

private data class StuntIsoNode(
    val nx: Float,
    val ny: Float,
    val groundNy: Float,
    val type: StuntSegmentType,
    val hasDeck: Boolean
)

private data class StuntCourseBlueprint(
    val nodes: List<StuntIsoNode>,
    val lengthMeters: Int,
    val gapCount: Int,
    val hasLoop: Boolean,
    val hasCorkscrew: Boolean
)

private object StuntCoursePreviewCache {
    private val cache = ConcurrentHashMap<String, StuntCourseBlueprint>()

    fun getOrCompute(course: StuntCourse): StuntCourseBlueprint {
        return cache.getOrPut(course.id) {
            val geom = StuntCourseGeometry(course, sampleStepMeters = 3.5f)
            val n = geom.sampleCount
            val isoX = FloatArray(n)
            val isoY = FloatArray(n)
            val groundY = FloatArray(n)

            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE

            // Isometric projection rotated 35 deg around Y so loops, curves, climbs, and gaps separate cleanly
            val cosYaw = 0.819f
            val sinYaw = 0.574f
            for (i in 0 until n) {
                val wx = geom.posX[i]
                val wy = geom.posY[i]
                val wz = geom.posZ[i]
                val rx = wx * cosYaw - wz * sinYaw
                val rz = wx * sinYaw + wz * cosYaw

                val px = rx + rz * 0.25f
                val gY = rz * 0.34f
                val py = gY - wy * 0.92f
                isoX[i] = px
                isoY[i] = py
                groundY[i] = gY

                if (px < minX) minX = px; if (px > maxX) maxX = px
                if (py < minY) minY = py; if (py > maxY) maxY = py
                if (gY < minY) minY = gY; if (gY > maxY) maxY = gY
            }

            val spanX = max(1f, maxX - minX)
            val spanY = max(1f, maxY - minY)
            val nodes = ArrayList<StuntIsoNode>(n)
            for (i in 0 until n) {
                nodes.add(
                    StuntIsoNode(
                        nx = (isoX[i] - minX) / spanX,
                        ny = (isoY[i] - minY) / spanY,
                        groundNy = (groundY[i] - minY) / spanY,
                        type = geom.segmentTypeAtSample[i],
                        hasDeck = geom.hasDeck[i]
                    )
                )
            }
            StuntCourseBlueprint(
                nodes = nodes,
                lengthMeters = geom.totalLengthMeters.toInt(),
                gapCount = geom.getTotalGapsCount(),
                hasLoop = geom.hasVerticalLoop(),
                hasCorkscrew = geom.hasCorkscrew()
            )
        }
    }
}

@Composable
fun StuntCourseSelectionScreen(
    preferences: GamePreferences,
    onSelectAndLaunch: (StuntCourse) -> Unit,
    onOpenGarage: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val vehicle = remember(preferences.selectedVehicleId) {
        VehicleCatalog.getVehicleById(preferences.selectedVehicleId)
    }
    val totalMedals = remember { preferences.getTotalStuntMedals() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
            .padding(top = 12.dp)
    ) {
        val columns = when {
            maxWidth >= 900.dp -> 3
            maxWidth > 560.dp -> 2
            else -> 1
        }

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
                            .testTag("btn_stunt_back")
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

                    Column {
                        Text(
                            text = "SOLO STUNT ARENA",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                            color = TelemetryWhite
                        )
                        Text(
                            text = "RAMPS • LOOPS • CHASM GAPS • TRICK COMBOS",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            color = ElectricBlue
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(CarbonSurface, RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = GoldMedal,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "$totalMedals/${StuntCourseCatalog.courses.size}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Garage Machine Continuity Strip
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CarbonSurface,
                border = BorderStroke(1.dp, HairlineStrong),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clickable(onClick = onOpenGarage)
                    .testTag("btn_stunt_garage")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = if (vehicle.type == VehicleType.BIKE) Icons.Default.TwoWheeler else Icons.Default.DirectionsCar,
                            contentDescription = "Active Machine",
                            tint = ElectricBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "GARAGE MACHINE: ${vehicle.name}",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = TelemetryWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${vehicle.type.name} • ${vehicle.topSpeedKmh.toInt()} KM/H • TAP TO SWAP IN GARAGE",
                                fontFamily = TelemetryMonoFont,
                                fontSize = 10.sp,
                                color = SilverMist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "GARAGE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        color = ElectricBlue,
                        modifier = Modifier
                            .background(Color(0xFF0E1D33), RoundedCornerShape(8.dp))
                            .border(1.dp, ElectricBlue.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(StuntCourseCatalog.courses, key = { it.id }) { course ->
                    val bestScore = remember(course.id) { preferences.getStuntBestScore(course.id) }
                    val bestTime = remember(course.id) { preferences.getStuntBestTimeMs(course.id) }
                    val medal = remember(course.id) { preferences.getStuntMedal(course.id) }
                    val isSelected = preferences.selectedStuntCourseId == course.id

                    StuntCourseCard(
                        course = course,
                        bestScore = bestScore,
                        bestTimeMs = bestTime,
                        medal = medal,
                        isSelected = isSelected,
                        onLaunch = {
                            preferences.selectedStuntCourseId = course.id
                            onSelectAndLaunch(course)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StuntCourseCard(
    course: StuntCourse,
    bestScore: Int,
    bestTimeMs: Long,
    medal: Medal,
    isSelected: Boolean,
    onLaunch: () -> Unit
) {
    val diffColor = when (course.difficulty) {
        Difficulty.BEGINNER, Difficulty.AMATEUR -> RaceGreen
        Difficulty.PRO -> ElectricBlue
        Difficulty.MASTER -> ApexRed
    }
    val medalColor = when (medal) {
        Medal.GOLD -> GoldMedal
        Medal.SILVER -> SilverMedal
        Medal.BRONZE -> BronzeMedal
        Medal.NONE -> SilverMist.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) course.accentColor else HairlineBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stunt_card_${course.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val blueprint = remember(course.id) { StuntCoursePreviewCache.getOrCompute(course) }

            // Cached 3D-Isometric Course Blueprint Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(course.skyColorTop, course.skyColorBottom)
                        )
                    )
                    .border(1.dp, course.accentColor.copy(alpha = 0.48f), RoundedCornerShape(12.dp))
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val nodes = blueprint.nodes
                    if (nodes.size < 2) return@Canvas

                    val padX = 18f
                    val padTop = 24f
                    val padBottom = 14f
                    val availW = (size.width - padX * 2f).coerceAtLeast(10f)
                    val availH = (size.height - padTop - padBottom).coerceAtLeast(10f)

                    // Subtle blueprint grid lines
                    val gridColor = TelemetryWhite.copy(alpha = 0.06f)
                    for (r in 1..3) {
                        val gy = padTop + (availH * r / 4f)
                        drawLine(gridColor, Offset(padX, gy), Offset(size.width - padX, gy), strokeWidth = 1f)
                    }

                    // Ground shadow ribbon showing true 3D elevation height above arena floor
                    for (i in 0 until nodes.size - 1) {
                        val a = nodes[i]
                        val b = nodes[i + 1]
                        val ax = padX + a.nx * availW
                        val agy = padTop + a.groundNy * availH
                        val bx = padX + b.nx * availW
                        val bgy = padTop + b.groundNy * availH
                        drawLine(
                            color = PitBlack.copy(alpha = 0.40f),
                            start = Offset(ax, agy),
                            end = Offset(bx, bgy),
                            strokeWidth = 3f,
                            cap = StrokeCap.Round
                        )
                    }

                    // Elevated course geometry polyline
                    val dashGap = PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f)
                    for (i in 0 until nodes.size - 1) {
                        val a = nodes[i]
                        val b = nodes[i + 1]
                        val p0 = Offset(padX + a.nx * availW, padTop + a.ny * availH)
                        val p1 = Offset(padX + b.nx * availW, padTop + b.ny * availH)

                        if (!a.hasDeck || !b.hasDeck) {
                            drawLine(
                                color = ApexRed.copy(alpha = 0.85f),
                                start = p0,
                                end = p1,
                                strokeWidth = 2.4f,
                                pathEffect = dashGap
                            )
                        } else {
                            val col = when (a.type) {
                                StuntSegmentType.RAMP -> GoldMedal
                                StuntSegmentType.VERTICAL_LOOP -> course.accentColor
                                StuntSegmentType.CORKSCREW -> TrackAmber
                                StuntSegmentType.NARROW_BEAM -> ElectricBlue
                                else -> TelemetryWhite.copy(alpha = 0.92f)
                            }
                            val strokeW = if (a.type == StuntSegmentType.NARROW_BEAM) 2.2f else 4.2f
                            drawLine(
                                color = col.copy(alpha = 0.30f),
                                start = p0,
                                end = p1,
                                strokeWidth = strokeW + 3f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = col,
                                start = p0,
                                end = p1,
                                strokeWidth = strokeW,
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    val startPt = Offset(padX + nodes.first().nx * availW, padTop + nodes.first().ny * availH)
                    val endPt = Offset(padX + nodes.last().nx * availW, padTop + nodes.last().ny * availH)
                    drawCircle(color = RaceGreen, radius = 4.5f, center = startPt)
                    drawCircle(color = GoldMedal, radius = 5f, center = endPt)
                }

                // Bottom-left: Course Length & Chasm Gap Count Badge
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .background(PitBlack.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val loopTag = if (blueprint.hasLoop) " • LOOP" else if (blueprint.hasCorkscrew) " • CORK" else ""
                    Text(
                        text = "${blueprint.lengthMeters}M • ${blueprint.gapCount} GAPS$loopTag",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue
                    )
                }

                // Difficulty & Medal Overlay Badges
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = course.difficulty.name,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = PitBlack,
                        modifier = Modifier
                            .background(diffColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(PitBlack.copy(alpha = 0.78f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EmojiEvents,
                            contentDescription = null,
                            tint = medalColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (medal == Medal.NONE) "UNRANKED" else medal.name,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = medalColor
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = course.name,
                fontFamily = MotorsportDisplayFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TelemetryWhite
            )
            Text(
                text = "${course.subtitle} • ${course.location}",
                fontFamily = MotorsportDisplayFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = course.accentColor
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = course.description,
                fontSize = 12.sp,
                color = SilverMist,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (tag in course.highlights) {
                    Text(
                        text = tag,
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        color = TelemetryWhite,
                        modifier = Modifier
                            .background(GraphiteCard, RoundedCornerShape(6.dp))
                            .border(1.dp, HairlineBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Medal Targets + Personal Best Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GraphiteCard, RoundedCornerShape(10.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "BEST SCORE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = SilverMist
                    )
                    Text(
                        text = if (bestScore > 0) "$bestScore PTS" else "---",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = GoldMedal
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "BEST TIME",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = SilverMist
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = GamePreferences.formatLapTime(bestTimeMs),
                            fontFamily = TelemetryMonoFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TelemetryWhite
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "GOLD TARGET",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = SilverMist
                    )
                    Text(
                        text = "${course.goldScore}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = onLaunch,
                colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("btn_play_${course.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = GoldMedal,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "LAUNCH STUNT RUN",
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = TelemetryWhite
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = TelemetryWhite,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
