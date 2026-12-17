package com.example.ui.flight

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.SilverMist
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import kotlin.math.sqrt

@Composable
fun FlightControlsOverlay(
    useTiltControls: Boolean,
    gearDeployed: Boolean,
    flapStage: Int,
    pitchProvider: () -> Float,
    rollProvider: () -> Float,
    onPitchUp: (Boolean) -> Unit,
    onPitchDown: (Boolean) -> Unit,
    onRollLeft: (Boolean) -> Unit,
    onRollRight: (Boolean) -> Unit,
    onThrottleUp: (Boolean) -> Unit,
    onThrottleDown: (Boolean) -> Unit,
    onBrake: (Boolean) -> Unit,
    onBoost: (Boolean) -> Unit,
    onToggleGear: () -> Unit,
    onCycleFlaps: () -> Unit,
    onCalibrateGyro: () -> Unit,
    onAnalogStick: (pitch: Float, roll: Float, active: Boolean) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        val isCompactPortrait = maxWidth < 430.dp
        val thrWidth = if (isCompactPortrait) 64.dp else 76.dp
        val auxWidth = if (isCompactPortrait) 68.dp else 80.dp
        val stickSize = if (isCompactPortrait) 124.dp else 140.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            // LEFT COCKPIT POD: Gear + Flaps + Throttle + Brake & Boost
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CarbonSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, if (gearDeployed) TrackAmber else RaceGreen),
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onToggleGear)
                            .testTag("btn_flight_gear")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = if (gearDeployed) "GEAR DN" else "GEAR UP",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (gearDeployed) TrackAmber else RaceGreen
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CarbonSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onCycleFlaps)
                            .testTag("btn_flight_flaps")
                    ) {
                        val flapTxt = when (flapStage) {
                            1 -> "FLAP T/O"
                            2 -> "FLAP LDG"
                            else -> "FLAP UP"
                        }
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                            Text(
                                text = flapTxt,
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricBlue
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HoldFlightButton(
                            label = "THR +",
                            color = RaceGreen,
                            width = thrWidth,
                            height = 48.dp,
                            testTag = "btn_flight_thr_up",
                            onPressedChange = onThrottleUp
                        )
                        HoldFlightButton(
                            label = "THR -",
                            color = TrackAmber,
                            width = thrWidth,
                            height = 48.dp,
                            testTag = "btn_flight_thr_down",
                            onPressedChange = onThrottleDown
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HoldFlightButton(
                            label = "BOOST",
                            color = ElectricBlue,
                            width = auxWidth,
                            height = 48.dp,
                            testTag = "btn_flight_boost",
                            isBoost = true,
                            onPressedChange = onBoost
                        )
                        HoldFlightButton(
                            label = "BRAKE",
                            color = ApexRed,
                            width = auxWidth,
                            height = 50.dp,
                            testTag = "btn_flight_brake",
                            onPressedChange = onBrake
                        )
                    }
                }
            }

            // CENTER: Live 2D Gyro Attitude Crosshair & Zero Button in Tilt Mode
            if (useTiltControls) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .size(width = 112.dp, height = 42.dp)
                            .background(PitBlack.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
                            .border(1.dp, HairlineStrong, RoundedCornerShape(10.dp))
                    ) {
                        val roll = rollProvider().let { if (it.isNaN()) 0f else it.coerceIn(-1f, 1f) }
                        val pitch = pitchProvider().let { if (it.isNaN()) 0f else it.coerceIn(-1f, 1f) }
                        val cx = size.width * 0.5f + roll * (size.width * 0.34f)
                        val cy = size.height * 0.5f - pitch * (size.height * 0.30f)
                        drawLine(
                            color = Color.White.copy(alpha = 0.24f),
                            start = Offset(10f, size.height * 0.5f),
                            end = Offset(size.width - 10f, size.height * 0.5f),
                            strokeWidth = 1.dp.toPx()
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.24f),
                            start = Offset(size.width * 0.5f, 6f),
                            end = Offset(size.width * 0.5f, size.height - 6f),
                            strokeWidth = 1.dp.toPx()
                        )
                        drawCircle(
                            color = ElectricBlue,
                            radius = 5.5.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CarbonSurface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .clickable(onClick = onCalibrateGyro)
                            .testTag("btn_flight_calibrate_gyro")
                    ) {
                        Text(
                            text = "ZERO GYRO",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElectricBlue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // RIGHT FLIGHT STICK POD: 2D Analog Virtual Stick (Touch Mode) or Precision Trim Arrows (Tilt Mode)
            if (!useTiltControls) {
                FlightAnalogStickPad(
                    size = stickSize,
                    onStickChange = onAnalogStick
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HoldArrowButton(
                        icon = Icons.Default.KeyboardArrowUp,
                        contentDesc = "Nose Up",
                        testTag = "btn_flight_pitch_up",
                        onPressedChange = onPitchUp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        HoldArrowButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDesc = "Bank Left",
                            testTag = "btn_flight_roll_left",
                            onPressedChange = onRollLeft
                        )
                        HoldArrowButton(
                            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDesc = "Bank Right",
                            testTag = "btn_flight_roll_right",
                            onPressedChange = onRollRight
                        )
                    }
                    HoldArrowButton(
                        icon = Icons.Default.KeyboardArrowDown,
                        contentDesc = "Nose Down",
                        testTag = "btn_flight_pitch_down",
                        onPressedChange = onPitchDown
                    )
                }
            }
        }
    }
}

/**
 * 2D Analog Virtual Flight Stick:
 * Dragging up climbs (+pitch), down dives (-pitch), left banks left (-roll), right banks right (+roll).
 * Snaps smoothly back to neutral (0, 0) on release, cancel, dispose, or window focus loss.
 */
@Composable
fun FlightAnalogStickPad(
    size: Dp,
    onStickChange: (pitch: Float, roll: Float, active: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var normRoll by remember { mutableFloatStateOf(0f) }
    var normPitch by remember { mutableFloatStateOf(0f) }
    var isActive by remember { mutableStateOf(false) }
    val currentOnStick by rememberUpdatedState(onStickChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && isActive) {
            isActive = false
            normRoll = 0f
            normPitch = 0f
            currentOnStick(0f, 0f, false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isActive || normRoll != 0f || normPitch != 0f) {
                isActive = false
                normRoll = 0f
                normPitch = 0f
                currentOnStick(0f, 0f, false)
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
                .background(PitBlack.copy(alpha = 0.76f))
                .border(
                    width = if (isActive) 2.dp else 1.2.dp,
                    color = if (isActive) ElectricBlue else HairlineStrong,
                    shape = CircleShape
                )
                .testTag("flight_analog_stick")
                .pointerInput(Unit) {
                    awaitEachGesture {
                        try {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            val cx = this.size.width * 0.5f
                            val cy = this.size.height * 0.5f
                            val radius = (minOf(this.size.width, this.size.height) * 0.38f).coerceAtLeast(18f)

                            fun updateFromPos(pos: Offset) {
                                var dx = (pos.x - cx) / radius
                                var dy = (cy - pos.y) / radius // Upward drag = positive climb pitch
                                val mag = sqrt(dx * dx + dy * dy)
                                if (mag > 1f) {
                                    dx /= mag
                                    dy /= mag
                                }
                                normRoll = dx.coerceIn(-1f, 1f)
                                normPitch = dy.coerceIn(-1f, 1f)
                                isActive = true
                                currentOnStick(normPitch, normRoll, true)
                            }

                            updateFromPos(down.position)

                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Release) {
                                    val stillDown = event.changes.any { it.id == pointerId && it.pressed }
                                    if (!stillDown) break
                                }
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) break
                                updateFromPos(change.position)
                            }
                        } finally {
                            isActive = false
                            normRoll = 0f
                            normPitch = 0f
                            currentOnStick(0f, 0f, false)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                val maxR = (minOf(this.size.width, this.size.height) * 0.5f) - 10.dp.toPx()

                // Crosshairs & inner neutral ring
                drawLine(
                    color = HairlineStrong,
                    start = Offset(10f, center.y),
                    end = Offset(this.size.width - 10f, center.y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = HairlineStrong,
                    start = Offset(center.x, 10f),
                    end = Offset(center.x, this.size.height - 10f),
                    strokeWidth = 1.dp.toPx()
                )
                drawCircle(
                    color = HairlineStrong.copy(alpha = 0.7f),
                    radius = maxR * 0.55f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                val puckCenter = Offset(
                    x = center.x + normRoll * maxR,
                    y = center.y - normPitch * maxR
                )

                if (isActive) {
                    drawLine(
                        color = ElectricBlue.copy(alpha = 0.6f),
                        start = center,
                        end = puckCenter,
                        strokeWidth = 3.dp.toPx()
                    )
                }

                // Thumbstick head
                drawCircle(
                    color = if (isActive) ElectricBlue else GraphiteElevated,
                    radius = 18.dp.toPx(),
                    center = puckCenter
                )
                drawCircle(
                    color = if (isActive) TelemetryWhite else ElectricBlue.copy(alpha = 0.75f),
                    radius = 18.dp.toPx(),
                    center = puckCenter,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = if (isActive) PitBlack else ElectricBlue,
                    radius = 5.dp.toPx(),
                    center = puckCenter
                )
            }
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "FLIGHT STICK",
            fontFamily = MotorsportDisplayFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = if (isActive) ElectricBlue else SilverMist
        )
    }
}

@Composable
private fun HoldFlightButton(
    label: String,
    color: Color,
    width: Dp,
    height: Dp,
    testTag: String,
    isBoost: Boolean = false,
    onPressedChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnPressed by rememberUpdatedState(onPressedChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && pressed) {
            pressed = false
            currentOnPressed(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (pressed) {
                pressed = false
                currentOnPressed(false)
            }
        }
    }

    Box(
        modifier = Modifier
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) color.copy(alpha = 0.85f) else CarbonSurface.copy(alpha = 0.84f))
            .border(1.5.dp, if (pressed) TelemetryWhite else color.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
            .testTag(testTag)
            .pointerInput(Unit) {
                val slopPx = 16.dp.toPx()
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        currentOnPressed(true)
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
                        pressed = false
                        currentOnPressed(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isBoost) {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = null,
                    tint = if (pressed) PitBlack else color,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
            }
            Text(
                text = label,
                fontFamily = MotorsportDisplayFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (pressed) PitBlack else TelemetryWhite
            )
        }
    }
}

@Composable
private fun HoldArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDesc: String,
    testTag: String,
    onPressedChange: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnPressed by rememberUpdatedState(onPressedChange)
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    LaunchedEffect(windowFocused) {
        if (!windowFocused && pressed) {
            pressed = false
            currentOnPressed(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (pressed) {
                pressed = false
                currentOnPressed(false)
            }
        }
    }

    Box(
        modifier = Modifier
            .size(54.dp, 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) ElectricBlue.copy(alpha = 0.85f) else CarbonSurface.copy(alpha = 0.78f))
            .border(1.5.dp, if (pressed) TelemetryWhite else HairlineStrong, RoundedCornerShape(12.dp))
            .testTag(testTag)
            .pointerInput(Unit) {
                val slopPx = 16.dp.toPx()
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        currentOnPressed(true)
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
                        pressed = false
                        currentOnPressed(false)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = if (pressed) PitBlack else TelemetryWhite,
            modifier = Modifier.size(26.dp)
        )
    }
}
