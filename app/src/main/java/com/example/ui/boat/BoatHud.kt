package com.example.ui.boat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GamePreferences
import com.example.data.SteeringMode
import com.example.engine.boat.BoatGameWorld
import com.example.engine.boat.BoatHudSnapshot
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BoatTopHud(
    world: BoatGameWorld,
    hud: BoatHudSnapshot,
    onPauseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            // Left: Position, Lap, Gate Counter & Race Timer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(CarbonSurface.copy(alpha = 0.88f))
                    .border(1.dp, HairlineStrong, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column {
                    Text(
                        text = "POS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = SilverMist
                    )
                    Text(
                        text = "${hud.position}/${hud.totalRacers}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hud.position == 1) GoldMedal else TelemetryWhite,
                        modifier = Modifier.testTag("hud_boat_position")
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = "LAP ${hud.lap}/${hud.totalLaps}",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue,
                        modifier = Modifier.testTag("hud_boat_lap")
                    )
                    Text(
                        text = "GATE ${hud.checkpointsClearedInLap}/${hud.totalCheckpoints}",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 11.sp,
                        color = TelemetryWhite
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = "TIME",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 9.sp,
                        color = SilverMist
                    )
                    Text(
                        text = GamePreferences.formatLapTime(hud.elapsedTimeMs),
                        fontFamily = TelemetryMonoFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite
                    )
                }
            }

            // Center: Next Checkpoint Guidance & Course Minimap
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CarbonSurface.copy(alpha = 0.86f))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    val dirArrow = when {
                        hud.nextGateRelBearingDeg > 18f -> ">>"
                        hud.nextGateRelBearingDeg < -18f -> "<<"
                        else -> "^"
                    }
                    Text(
                        text = "$dirArrow ${hud.nextGateLabel} • ${hud.nextGateDistM}M",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hud.wrongWay) ApexRed else ElectricBlue,
                        modifier = Modifier.testTag("hud_boat_gate")
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                BoatCourseMinimap(
                    world = world,
                    playerPosX = hud.playerPosX,
                    playerPosZ = hud.playerPosZ,
                    nextWaypointIndex = hud.nextWaypointIndex
                )
            }

            // Right: Speedometer (KM/H & KTS), Nitro, Hull Integrity & Pause
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(CarbonSurface.copy(alpha = 0.88f))
                        .border(1.dp, HairlineStrong, RoundedCornerShape(12.dp))
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "${hud.speedKmh} KM/H • ${hud.speedKnots} KTS",
                        fontFamily = TelemetryMonoFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hud.isBoostActive) ElectricBlue else TelemetryWhite,
                        modifier = Modifier.testTag("hud_boat_speed")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    // Nitro Bar
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "N2O",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 9.sp,
                            color = ElectricBlue
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .width(66.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(PitBlack)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width((66f * (hud.nitroPercent / 100f)).dp)
                                    .height(6.dp)
                                    .background(if (hud.isBoostActive) TrackAmber else ElectricBlue)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    // Hull Integrity Bar
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "HULL",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 9.sp,
                            color = SilverMist
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .width(66.dp)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(PitBlack)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width((66f * (hud.integrityPercent / 100f)).dp)
                                    .height(5.dp)
                                    .background(
                                        when {
                                            hud.integrityPercent > 55 -> RaceGreen
                                            hud.integrityPercent > 30 -> TrackAmber
                                            else -> ApexRed
                                        }
                                    )
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onPauseClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("btn_boat_pause")
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(CarbonSurface.copy(alpha = 0.90f))
                            .border(1.dp, HairlineStrong, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = "Pause Boat Race",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Countdown / Wrong-Way / Callouts
        if (hud.countdownLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(PitBlack.copy(alpha = 0.78f))
                    .border(1.5.dp, if (hud.countdownLabel == "GO!") RaceGreen else TrackAmber, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                Text(
                    text = hud.countdownLabel,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hud.countdownLabel == "GO!") RaceGreen else TelemetryWhite,
                    modifier = Modifier.testTag("hud_boat_countdown")
                )
            }
        } else if (hud.wrongWay || hud.warningBanner.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ApexRed.copy(alpha = 0.88f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = TelemetryWhite,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = hud.warningBanner.ifEmpty { "WRONG WAY — TURN AROUND" },
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite
                )
            }
        } else if (hud.activeCallout.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElectricBlue.copy(alpha = 0.22f))
                    .border(1.dp, ElectricBlue, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(
                    text = hud.activeCallout,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TelemetryWhite
                )
            }
        }
    }
}

@Composable
private fun BoatCourseMinimap(
    world: BoatGameWorld,
    playerPosX: Float,
    playerPosZ: Float,
    nextWaypointIndex: Int
) {
    Canvas(
        modifier = Modifier
            .size(width = 76.dp, height = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(PitBlack.copy(alpha = 0.72f))
            .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        val spanX = (world.courseMaxX - world.courseMinX).coerceAtLeast(10f)
        val spanZ = (world.courseMaxZ - world.courseMinZ).coerceAtLeast(10f)

        fun mapX(wx: Float): Float = ((world.courseMaxX - wx) / spanX).coerceIn(0f, 1f) * size.width
        fun mapY(wz: Float): Float = ((world.courseMaxZ - wz) / spanZ).coerceIn(0f, 1f) * size.height

        val path = Path()
        val wps = world.waypoints
        for (i in wps.indices) {
            val px = mapX(wps[i].x)
            val py = mapY(wps[i].z)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        drawPath(path, color = SilverMist.copy(alpha = 0.45f), style = Stroke(width = 2.5f))

        // Next target gate highlight
        val wp = wps[nextWaypointIndex.coerceIn(wps.indices)]
        drawCircle(
            color = TrackAmber,
            radius = 5f,
            center = Offset(mapX(wp.x), mapY(wp.z))
        )

        // Player dot
        drawCircle(
            color = ElectricBlue,
            radius = 5.5f,
            center = Offset(mapX(playerPosX), mapY(playerPosZ))
        )
    }
}

@Composable
fun BoatControlsOverlay(
    useTiltControls: Boolean,
    steeringMode: SteeringMode = if (useTiltControls) SteeringMode.TILT else SteeringMode.ANALOG,
    tiltAngleProvider: () -> Float,
    onSteerLeft: (Boolean) -> Unit,
    onSteerRight: (Boolean) -> Unit,
    onThrottle: (Boolean) -> Unit,
    onBrake: (Boolean) -> Unit,
    onBoost: (Boolean) -> Unit,
    onCalibrateTilt: () -> Unit = {},
    onAnalogSteer: (Float, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val activeMode = if (useTiltControls) SteeringMode.TILT else steeringMode

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        val isLandscape = maxWidth > 550.dp
        val isCompactPortrait = maxWidth < 430.dp

        val arrowSize = if (isLandscape) 58.dp else 54.dp
        val wheelSize = if (isLandscape) 124.dp else if (isCompactPortrait) 104.dp else 116.dp
        val gasSize = if (isLandscape) 68.dp else if (isCompactPortrait) 60.dp else 66.dp
        val auxSize = if (isLandscape) 56.dp else if (isCompactPortrait) 48.dp else 54.dp
        val gap = if (isCompactPortrait) 8.dp else 10.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            when (activeMode) {
                SteeringMode.TILT -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(CarbonSurface.copy(alpha = 0.80f))
                                .border(1.dp, HairlineStrong, RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.ScreenRotation,
                                    contentDescription = "Boat Tilt Steering Active",
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "GYRO HELM",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryWhite
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Canvas(
                                modifier = Modifier
                                    .width(88.dp)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(PitBlack)
                            ) {
                                val steer = tiltAngleProvider().coerceIn(-1f, 1f)
                                val centerX = size.width * 0.5f
                                val w = abs(steer) * (size.width * 0.5f)
                                val startX = if (steer >= 0f) centerX else centerX - w
                                drawRect(
                                    color = ElectricBlue,
                                    topLeft = Offset(startX, 0f),
                                    size = Size(w.coerceAtLeast(4f), size.height)
                                )
                                drawLine(
                                    color = Color.White.copy(alpha = 0.55f),
                                    start = Offset(centerX, 0f),
                                    end = Offset(centerX, size.height),
                                    strokeWidth = 2f
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CarbonSurface.copy(alpha = 0.85f))
                                .border(1.dp, ElectricBlue.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                                .clickable { onCalibrateTilt() }
                                .testTag("btn_boat_calibrate_gyro")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = "Calibrate Boat Gyro",
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "ZERO",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = TelemetryWhite
                            )
                        }
                    }
                }

                SteeringMode.BUTTONS -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BoatTouchButton(
                            label = "LEFT",
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            size = arrowSize,
                            baseColor = CarbonSurface,
                            activeColor = ElectricBlue,
                            testTag = "btn_boat_steer_left",
                            onPressedChange = onSteerLeft
                        )
                        BoatTouchButton(
                            label = "RIGHT",
                            icon = Icons.AutoMirrored.Filled.ArrowForward,
                            size = arrowSize,
                            baseColor = CarbonSurface,
                            activeColor = ElectricBlue,
                            testTag = "btn_boat_steer_right",
                            onPressedChange = onSteerRight
                        )
                    }
                }

                SteeringMode.ANALOG -> {
                    BoatHelmWheelPad(
                        size = wheelSize,
                        onSteerChange = onAnalogSteer,
                        modifier = Modifier.testTag("boat_helm_wheel")
                    )
                }
            }

            // Right Side: BRAKE + BOOST + THROTTLE
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.Bottom
            ) {
                BoatTouchButton(
                    label = "BRAKE",
                    icon = Icons.Default.Stop,
                    size = auxSize,
                    baseColor = CarbonSurface,
                    activeColor = ApexRed,
                    testTag = "btn_boat_brake",
                    onPressedChange = onBrake
                )

                BoatTouchButton(
                    label = "BOOST",
                    icon = Icons.Default.Bolt,
                    size = auxSize,
                    baseColor = CarbonSurface,
                    activeColor = TrackAmber,
                    testTag = "btn_boat_boost",
                    onPressedChange = onBoost
                )

                BoatTouchButton(
                    label = "THROTTLE",
                    icon = Icons.Default.PlayArrow,
                    size = gasSize,
                    baseColor = CarbonSurface,
                    activeColor = RaceGreen,
                    testTag = "btn_boat_throttle",
                    onPressedChange = onThrottle
                )
            }
        }
    }
}

@Composable
private fun BoatHelmWheelPad(
    size: Dp,
    onSteerChange: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestCallback by rememberUpdatedState(onSteerChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var steerValue by remember { mutableFloatStateOf(0f) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(windowFocused) {
        if (!windowFocused && isPressed) {
            isPressed = false
            steerValue = 0f
            latestCallback(0f, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose { latestCallback(0f, false) }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(GraphiteElevated.copy(alpha = 0.85f), CarbonSurface.copy(alpha = 0.90f))
                )
            )
            .border(
                width = if (isPressed) 2.5.dp else 1.5.dp,
                color = if (isPressed) ElectricBlue else HairlineStrong,
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    val maxRadius = (this.size.width * 0.42f).coerceAtLeast(24f)
                    val cx = this.size.width * 0.5f

                    fun updateFromX(px: Float) {
                        val raw = ((px - cx) / maxRadius).coerceIn(-1f, 1f)
                        steerValue = if (abs(raw) < 0.04f) 0f else raw
                        latestCallback(steerValue, true)
                    }

                    updateFromX(down.position.x)
                    down.consume()

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed || event.type == PointerEventType.Release) {
                                break
                            }
                            updateFromX(change.position.x)
                            change.consume()
                        }
                    } finally {
                        isPressed = false
                        steerValue = 0f
                        latestCallback(0f, false)
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = this.size.minDimension * 0.36f
            val c = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
            drawCircle(
                color = if (isPressed) ElectricBlue else SilverMist.copy(alpha = 0.72f),
                radius = r,
                center = c,
                style = Stroke(width = 7f)
            )
            val rotRad = steerValue * 1.15f
            val spokes = 3
            for (i in 0 until spokes) {
                val a = rotRad + i * (2f * PI.toFloat() / spokes) - (PI.toFloat() * 0.5f)
                drawLine(
                    color = if (i == 0) ElectricBlue else SilverMist.copy(alpha = 0.8f),
                    start = c,
                    end = Offset(c.x + cos(a) * r, c.y + sin(a) * r),
                    strokeWidth = if (i == 0) 6f else 5f,
                    cap = StrokeCap.Round
                )
            }
            drawCircle(color = GraphiteCard, radius = 12f, center = c)
            drawCircle(color = if (isPressed) ElectricBlue else SilverMist, radius = 6f, center = c)
        }
        Text(
            text = "HELM",
            fontFamily = MotorsportDisplayFont,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            color = SilverMist,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
    }
}

@Composable
private fun BoatTouchButton(
    label: String,
    icon: ImageVector,
    size: Dp,
    baseColor: Color,
    activeColor: Color,
    testTag: String,
    onPressedChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val latestCallback by rememberUpdatedState(onPressedChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && pressed) {
            pressed = false
            latestCallback(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose { latestCallback(false) }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .size(size)
            .scale(if (pressed) 0.93f else 1.0f)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (pressed) activeColor.copy(alpha = 0.85f) else baseColor.copy(alpha = 0.84f)
            )
            .border(
                width = if (pressed) 2.dp else 1.dp,
                color = if (pressed) TelemetryWhite else activeColor.copy(alpha = 0.72f),
                shape = RoundedCornerShape(16.dp)
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    latestCallback(true)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed || event.type == PointerEventType.Release) {
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        pressed = false
                        latestCallback(false)
                    }
                }
            }
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (pressed) PitBlack else activeColor,
            modifier = Modifier.size(size * 0.42f)
        )
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = if (pressed) PitBlack else TelemetryWhite,
            maxLines = 1
        )
    }
}
