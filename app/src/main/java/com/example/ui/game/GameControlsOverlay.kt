package com.example.ui.game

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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.SteeringMode
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryWhite
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Ergonomic two-thumb racing & stunt control overlay:
 * - LEFT SIDE: Continuous Analog Virtual Steering Wheel (ANALOG, default),
 *   Discrete Left/Right buttons (BUTTONS), or Live Tilt Gauge + ZERO (TILT).
 * - RIGHT SIDE (ALL modes): BRAKE & BOOST placed cleanly beside each other
 *   next to GAS, with navigationBarsPadding and multi-touch isolation.
 */
@Composable
fun GameControlsOverlay(
    useTiltControls: Boolean,
    tiltAngleProvider: () -> Float, // -1f to +1f, read in Draw phase
    onSteerLeft: (Boolean) -> Unit,
    onSteerRight: (Boolean) -> Unit,
    onThrottle: (Boolean) -> Unit,
    onBrake: (Boolean) -> Unit,
    onNitro: (Boolean) -> Unit,
    onCalibrateTilt: () -> Unit = {},
    steeringMode: SteeringMode = if (useTiltControls) SteeringMode.TILT else SteeringMode.ANALOG,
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
        val wheelSize = if (isLandscape) 126.dp else if (isCompactPortrait) 108.dp else 118.dp
        val gasSize = if (isLandscape) 68.dp else if (isCompactPortrait) 60.dp else 66.dp
        val brakeSize = if (isLandscape) 56.dp else if (isCompactPortrait) 48.dp else 54.dp
        val nitroSize = if (isLandscape) 56.dp else if (isCompactPortrait) 48.dp else 54.dp
        val pedalGap = if (isCompactPortrait) 8.dp else 10.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            // LEFT SIDE: Steering control dedicated to left thumb
            when (activeMode) {
                SteeringMode.TILT -> {
                    Column(
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(CarbonSurface.copy(alpha = 0.88f), RoundedCornerShape(10.dp))
                                    .border(1.dp, HairlineStrong, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ScreenRotation,
                                    contentDescription = "Gyro steering",
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "TILT",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    color = TelemetryWhite
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CarbonSurface.copy(alpha = 0.88f))
                                    .border(1.dp, ElectricBlue.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                    .clickable(onClick = onCalibrateTilt)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("btn_quick_calibrate_gyro")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CenterFocusStrong,
                                    contentDescription = "Recenter Gyro",
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "ZERO",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                    color = ElectricBlue
                                )
                            }
                        }

                        Canvas(
                            modifier = Modifier
                                .width(if (isCompactPortrait) 114.dp else 132.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(PitBlack.copy(alpha = 0.88f))
                                .border(1.dp, HairlineStrong, RoundedCornerShape(7.dp))
                        ) {
                            val safeAngle = tiltAngleProvider().let { if (it.isNaN()) 0f else it.coerceIn(-1f, 1f) }
                            val cy = size.height * 0.5f
                            val centerX = size.width * 0.5f
                            val maxTravel = (size.width * 0.5f) - 7.dp.toPx()

                            drawLine(
                                color = SilverMist.copy(alpha = 0.5f),
                                start = Offset(centerX, 2f),
                                end = Offset(centerX, size.height - 2f),
                                strokeWidth = 1.5f
                            )

                            if (abs(safeAngle) > 0.03f) {
                                val endX = centerX + safeAngle * maxTravel
                                val leftX = minOf(centerX, endX)
                                val barW = abs(endX - centerX)
                                drawRoundRect(
                                    color = ElectricBlue.copy(alpha = 0.42f),
                                    topLeft = Offset(leftX, 2f),
                                    size = Size(barW, size.height - 4f),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }

                            val puckX = (centerX + safeAngle * maxTravel).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                            drawCircle(
                                color = ElectricBlue,
                                radius = 4.5.dp.toPx(),
                                center = Offset(puckX, cy)
                            )
                        }
                    }
                }

                SteeringMode.ANALOG -> {
                    AnalogSteeringWheelPad(
                        size = wheelSize,
                        onSteerChange = onAnalogSteer
                    )
                }

                SteeringMode.BUTTONS -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isCompactPortrait) 10.dp else 14.dp)
                    ) {
                        ArcadeControlButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Steer Left",
                            testTag = "btn_steer_left",
                            size = arrowSize,
                            onPressChange = onSteerLeft
                        )
                        ArcadeControlButton(
                            icon = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Steer Right",
                            testTag = "btn_steer_right",
                            size = arrowSize,
                            onPressChange = onSteerRight
                        )
                    }
                }
            }

            // RIGHT SIDE (ALL MODES): BRAKE & BOOST cleanly side-by-side next to GAS
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(pedalGap)
            ) {
                val isTilt = activeMode == SteeringMode.TILT
                ArcadePedalButton(
                    label = "BRAKE",
                    icon = Icons.Default.Stop,
                    baseColor = ApexRed,
                    size = brakeSize,
                    testTag = if (isTilt) "btn_brake" else "btn_touch_brake",
                    onPressChange = onBrake
                )
                ArcadePedalButton(
                    label = "BOOST",
                    icon = Icons.Default.Bolt,
                    baseColor = ElectricBlue,
                    size = nitroSize,
                    testTag = if (isTilt) "btn_nitro" else "btn_touch_nitro",
                    onPressChange = onNitro
                )
                ArcadePedalButton(
                    label = "GAS",
                    icon = Icons.Default.PlayArrow,
                    baseColor = RaceGreen,
                    size = gasSize,
                    testTag = if (isTilt) "btn_gas" else "btn_touch_gas",
                    onPressChange = onThrottle
                )
            }
        }
    }
}

/**
 * Ergonomic virtual steering wheel / continuous analog pad (-1f..+1f).
 * Supports immediate center touch or horizontal swipe, with automatic spring-back to 0f on release/cancel.
 */
@Composable
fun AnalogSteeringWheelPad(
    size: Dp,
    onSteerChange: (steer: Float, active: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var steerValue by remember { mutableFloatStateOf(0f) }
    var isActive by remember { mutableStateOf(false) }
    val currentOnSteerChange by rememberUpdatedState(onSteerChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && isActive) {
            isActive = false
            steerValue = 0f
            currentOnSteerChange(0f, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isActive || steerValue != 0f) {
                isActive = false
                steerValue = 0f
                currentOnSteerChange(0f, false)
            }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(PitBlack.copy(alpha = 0.72f))
                .border(
                    width = if (isActive) 2.dp else 1.2.dp,
                    color = if (isActive) ElectricBlue else HairlineStrong,
                    shape = CircleShape
                )
                .testTag("analog_steer_control")
                .pointerInput(Unit) {
                    awaitEachGesture {
                        try {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            val halfW = (this.size.width * 0.42f).coerceAtLeast(18f)
                            val centerX = this.size.width * 0.5f

                            fun updateFromX(x: Float) {
                                val normalized = ((x - centerX) / halfW).coerceIn(-1f, 1f)
                                steerValue = normalized
                                isActive = true
                                currentOnSteerChange(normalized, true)
                            }

                            updateFromX(down.position.x)

                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Release) {
                                    val stillDown = event.changes.any { it.id == pointerId && it.pressed }
                                    if (!stillDown) break
                                }
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) {
                                    break
                                }
                                updateFromX(change.position.x)
                            }
                        } finally {
                            isActive = false
                            steerValue = 0f
                            currentOnSteerChange(0f, false)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                val r = (kotlin.math.min(this.size.width, this.size.height) * 0.5f) - 4.dp.toPx()
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val rimStroke = 7.dp.toPx()

                // Outer wheel rim
                drawCircle(
                    color = if (isActive) ElectricBlue.copy(alpha = 0.22f) else CarbonSurface.copy(alpha = 0.85f),
                    radius = r,
                    center = center,
                    style = Stroke(width = rimStroke)
                )

                // Active steering angle arc on rim
                val sweepDeg = steerValue * 95f
                if (abs(sweepDeg) > 1.5f) {
                    drawArc(
                        color = ElectricBlue,
                        startAngle = -90f,
                        sweepAngle = sweepDeg,
                        useCenter = false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = rimStroke, cap = StrokeCap.Round)
                    )
                }

                // Rotating steering spokes + top center stripe
                val wheelAngleRad = (steerValue * 78f) * (PI.toFloat() / 180f)
                val cosA = cos(wheelAngleRad)
                val sinA = sin(wheelAngleRad)

                fun rotPoint(lx: Float, ly: Float): Offset =
                    Offset(center.x + lx * cosA - ly * sinA, center.y + lx * sinA + ly * cosA)

                val spokeR = r - rimStroke * 0.45f
                // Left, Right & Bottom spokes
                drawLine(
                    color = TelemetryWhite.copy(alpha = if (isActive) 0.9f else 0.65f),
                    start = center,
                    end = rotPoint(-spokeR, 0f),
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = TelemetryWhite.copy(alpha = if (isActive) 0.9f else 0.65f),
                    start = center,
                    end = rotPoint(spokeR, 0f),
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = SilverMist.copy(alpha = 0.55f),
                    start = center,
                    end = rotPoint(0f, spokeR * 0.92f),
                    strokeWidth = 3.5.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Top-center motorsport red/blue stripe
                val markerPos = rotPoint(0f, -r)
                drawCircle(
                    color = if (isActive) ApexRed else ElectricBlue,
                    radius = 4.dp.toPx(),
                    center = markerPos
                )

                // Center hub
                drawCircle(
                    color = GraphiteElevated,
                    radius = 9.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = if (isActive) ElectricBlue else HairlineStrong,
                    radius = 9.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "STEER",
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = if (isActive) ElectricBlue else SilverMist
        )
    }
}

@Composable
fun ArcadeControlButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    size: Dp = 58.dp,
    onPressChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var isPressed by remember { mutableStateOf(false) }
    val currentOnPressChange by rememberUpdatedState(onPressChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && isPressed) {
            isPressed = false
            currentOnPressChange(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isPressed) {
                isPressed = false
                currentOnPressChange(false)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .scale(if (isPressed) 0.93f else 1.0f)
            .clip(CircleShape)
            .background(
                brush = Brush.verticalGradient(
                    colors = if (isPressed) {
                        listOf(ElectricBlue, Color(0xFF0369A1))
                    } else {
                        listOf(GraphiteElevated.copy(alpha = 0.92f), CarbonSurface.copy(alpha = 0.92f))
                    }
                )
            )
            .border(
                width = if (isPressed) 1.5.dp else 1.dp,
                color = if (isPressed) TelemetryWhite else HairlineStrong,
                shape = CircleShape
            )
            .testTag(testTag)
            .pointerInput(Unit) {
                val slopPx = 18.dp.toPx()
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        currentOnPressChange(true)
                        val pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) break
                            val pos = change.position
                            if (pos.x < -slopPx || pos.x > this.size.width + slopPx ||
                                pos.y < -slopPx || pos.y > this.size.height + slopPx
                            ) {
                                break
                            }
                        }
                    } finally {
                        isPressed = false
                        currentOnPressChange(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isPressed) PitBlack else TelemetryWhite,
            modifier = Modifier.size(size * 0.48f)
        )
    }
}

@Composable
fun ArcadePedalButton(
    label: String,
    icon: ImageVector,
    baseColor: Color,
    size: Dp = 64.dp,
    testTag: String,
    onPressChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var isPressed by remember { mutableStateOf(false) }
    val currentOnPressChange by rememberUpdatedState(onPressChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && isPressed) {
            isPressed = false
            currentOnPressChange(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isPressed) {
                isPressed = false
                currentOnPressChange(false)
            }
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .scale(if (isPressed) 0.93f else 1.0f)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    brush = Brush.verticalGradient(
                        colors = if (isPressed) {
                            listOf(baseColor, baseColor.copy(alpha = 0.72f))
                        } else {
                            listOf(GraphiteCard.copy(alpha = 0.92f), PitBlack.copy(alpha = 0.92f))
                        }
                    )
                )
                .border(
                    width = if (isPressed) 1.5.dp else 1.dp,
                    color = if (isPressed) TelemetryWhite else baseColor.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp)
                )
                .testTag(testTag)
                .pointerInput(Unit) {
                    val slopPx = 18.dp.toPx()
                    awaitEachGesture {
                        try {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            isPressed = true
                            currentOnPressChange(true)
                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) break
                                val pos = change.position
                                if (pos.x < -slopPx || pos.x > this.size.width + slopPx ||
                                    pos.y < -slopPx || pos.y > this.size.height + slopPx
                                ) {
                                    break
                                }
                            }
                        } finally {
                            isPressed = false
                            currentOnPressChange(false)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isPressed) PitBlack else baseColor,
                modifier = Modifier.size(size * 0.46f)
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = if (isPressed) baseColor else SilverMist
        )
    }
}
