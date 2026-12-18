package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.FlightControlMode
import com.example.data.GamePreferences
import com.example.data.SteeringAssistMode
import com.example.data.SteeringMode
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
import androidx.compose.runtime.collectAsState
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber
import java.util.Locale

@Composable
fun SettingsDialog(
    preferences: GamePreferences,
    onOrientationChange: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    var useTilt by remember { mutableStateOf(preferences.useTiltControls) }
    var steeringMode by remember { mutableStateOf(preferences.steeringMode) }
    var flightControlMode by remember { mutableStateOf(preferences.flightControlMode) }
    var steeringSensitivity by remember { mutableFloatStateOf(preferences.steeringSensitivity) }
    var steeringResponseCurve by remember { mutableFloatStateOf(preferences.steeringResponseCurve) }
    var cameraFollowStrength by remember { mutableFloatStateOf(preferences.cameraFollowStrength) }
    var sensitivity by remember { mutableFloatStateOf(preferences.tiltSensitivity) }
    var deadzoneDeg by remember { mutableFloatStateOf(preferences.gyroDeadzoneDeg) }
    var invertTilt by remember { mutableStateOf(preferences.invertTiltSteering) }
    var invertPitch by remember { mutableStateOf(preferences.invertGyroPitch) }
    var invertRoll by remember { mutableStateOf(preferences.invertGyroRoll) }
    var steeringAssist by remember { mutableStateOf(preferences.steeringAssistMode) }
    var stabilityAssist by remember { mutableStateOf(preferences.stabilityAssist) }
    var tractionControl by remember { mutableStateOf(preferences.tractionControl) }
    val gyroTestMode by GamePreferences.gyroTestModeState.collectAsState()
    var gyroCalNote by remember { mutableStateOf("") }
    var sound by remember { mutableStateOf(preferences.soundEnabled) }
    var haptics by remember { mutableStateOf(preferences.hapticsEnabled) }
    var orientation by remember { mutableStateOf(preferences.orientationMode) }
    var showPerfOverlay by remember { mutableStateOf(preferences.showPerformanceOverlay) }
    val scrollState = rememberScrollState()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineStrong),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SETTINGS",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = TelemetryWhite
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_settings")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Settings",
                            tint = SilverMist
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                ) {

                // Screen Orientation Setting
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = "SCREEN ORIENTATION",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        color = ElectricBlue
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "auto" to "AUTO",
                            "landscape" to "LANDSCAPE",
                            "portrait" to "PORTRAIT"
                        ).forEach { (mode, label) ->
                            val isSelected = orientation == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        orientation = mode
                                        preferences.orientationMode = mode
                                        onOrientationChange(mode)
                                    }
                                    .testTag("btn_orientation_$mode"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ApexRed else PitBlack,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) ApexRed else HairlineStrong
                                )
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TelemetryWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Driving Assists Section (Manual OFF by default)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "DRIVING ASSISTS",
                            fontFamily = MotorsportDisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            color = ElectricBlue
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Steering Assist (Manual = OFF)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TelemetryWhite
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SteeringAssistMode.entries.forEach { mode ->
                            val isSelected = steeringAssist == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        steeringAssist = mode
                                        preferences.steeringAssistMode = mode
                                    }
                                    .testTag("btn_assist_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ElectricBlue else PitBlack,
                                border = BorderStroke(1.dp, if (isSelected) ElectricBlue else HairlineStrong)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) PitBlack else TelemetryWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    SettingToggleRow(
                        title = "Stability Assist",
                        subtitle = "Damps extreme yaw & oversteer slides",
                        checked = stabilityAssist,
                        testTag = "switch_stability_assist",
                        onCheckedChange = {
                            stabilityAssist = it
                            preferences.stabilityAssist = it
                        }
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    SettingToggleRow(
                        title = "Traction Control",
                        subtitle = "Limits off-track & corner-exit wheelspin",
                        checked = tractionControl,
                        testTag = "switch_traction_control",
                        onCheckedChange = {
                            tractionControl = it
                            preferences.tractionControl = it
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    SettingToggleRow(
                        title = "Gyro Test Mode",
                        subtitle = if (gyroTestMode) {
                            "TEST MODE ACTIVE: All assists forced OFF + live gyro overlay"
                        } else {
                            "Temporarily disables all assists & shows live gyro overlay"
                        },
                        checked = gyroTestMode,
                        testTag = "switch_gyro_test_mode",
                        onCheckedChange = {
                            preferences.gyroTestModeEnabled = it
                        }
                    )

                    if (gyroTestMode) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "TEST MODE OVERRIDE: Saved assists preserved, runtime assists OFF",
                            fontFamily = TelemetryMonoFont,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TrackAmber
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Control Scheme & Multi-Axis Gyroscope Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (useTilt) Icons.Default.ScreenRotation else Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (useTilt) "Gyroscope Controls" else "Touch Controls",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = TelemetryWhite
                                )
                                Text(
                                    text = if (useTilt) "Multi-axis Game Rotation fusion" else "On-screen steering buttons",
                                    fontSize = 11.sp,
                                    color = SilverMist
                                )
                            }
                        }
                        Switch(
                            checked = useTilt,
                            onCheckedChange = {
                                useTilt = it
                                preferences.useTiltControls = it
                                steeringMode = preferences.steeringMode
                                flightControlMode = preferences.flightControlMode
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_tilt_toggle")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "RACING & STUNT STEERING MODE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = SilverMist
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            SteeringMode.ANALOG to "WHEEL",
                            SteeringMode.BUTTONS to "BUTTONS",
                            SteeringMode.TILT to "TILT"
                        ).forEach { (mode, label) ->
                            val isSelected = steeringMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        steeringMode = mode
                                        preferences.steeringMode = mode
                                        useTilt = (mode == SteeringMode.TILT)
                                    }
                                    .testTag("btn_steering_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ElectricBlue else PitBlack,
                                border = BorderStroke(1.dp, if (isSelected) ElectricBlue else HairlineStrong)
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) PitBlack else TelemetryWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "SOLO FLIGHT CONTROL MODE",
                        fontFamily = MotorsportDisplayFont,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = SilverMist
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            FlightControlMode.TOUCH to "FLIGHT STICK",
                            FlightControlMode.TILT to "TILT GYRO"
                        ).forEach { (mode, label) ->
                            val isSelected = flightControlMode == mode
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        flightControlMode = mode
                                        preferences.flightControlMode = mode
                                    }
                                    .testTag("btn_flight_mode_${mode.name.lowercase()}"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ElectricBlue else PitBlack,
                                border = BorderStroke(1.dp, if (isSelected) ElectricBlue else HairlineStrong)
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) PitBlack else TelemetryWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    SettingSliderRow(
                        title = "STEERING SENSITIVITY",
                        valueText = String.format(Locale.US, "%.2fx", steeringSensitivity),
                        value = steeringSensitivity,
                        valueRange = 0.5f..2.0f,
                        testTag = "slider_steering_sensitivity",
                        onValueChange = {
                            steeringSensitivity = it
                            preferences.steeringSensitivity = it
                        }
                    )

                    SettingSliderRow(
                        title = "RESPONSE CURVE (PRECISION)",
                        valueText = "${(steeringResponseCurve * 100f).toInt()}%",
                        value = steeringResponseCurve,
                        valueRange = 0f..1f,
                        testTag = "slider_steering_curve",
                        onValueChange = {
                            steeringResponseCurve = it
                            preferences.steeringResponseCurve = it
                        }
                    )

                    SettingSliderRow(
                        title = "CAMERA FOLLOW STRENGTH",
                        valueText = String.format(Locale.US, "%.2fx", cameraFollowStrength),
                        value = cameraFollowStrength,
                        valueRange = 0.4f..1.5f,
                        testTag = "slider_camera_follow",
                        onValueChange = {
                            cameraFollowStrength = it
                            preferences.cameraFollowStrength = it
                        }
                    )

                    if (useTilt || flightControlMode == FlightControlMode.TILT) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "GYRO SENSITIVITY",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = SilverMist
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fx", sensitivity),
                                fontFamily = TelemetryMonoFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricBlue
                            )
                        }
                        Slider(
                            value = sensitivity,
                            onValueChange = {
                                sensitivity = it
                                preferences.tiltSensitivity = it
                            },
                            valueRange = 0.5f..2.5f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricBlue,
                                activeTrackColor = ElectricBlue,
                                inactiveTrackColor = PitBlack
                            ),
                            modifier = Modifier.testTag("slider_sensitivity")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DEADZONE",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = SilverMist
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f°", deadzoneDeg),
                                fontFamily = TelemetryMonoFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricBlue
                            )
                        }
                        Slider(
                            value = deadzoneDeg,
                            onValueChange = {
                                deadzoneDeg = it
                                preferences.gyroDeadzoneDeg = it
                            },
                            valueRange = 0f..10f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricBlue,
                                activeTrackColor = ElectricBlue,
                                inactiveTrackColor = PitBlack
                            ),
                            modifier = Modifier.testTag("slider_gyro_deadzone")
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        OutlinedButton(
                            onClick = {
                                preferences.clearGyroCalibrations()
                                gyroCalNote = "Gyro reset. Hold the phone in your normal driving pose and start driving. It calibrates itself."
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_settings_calibrate_gyro")
                        ) {
                            Text(
                                text = "RECALIBRATE GYRO",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = ElectricBlue
                            )
                        }
                        if (gyroCalNote.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = gyroCalNote,
                                fontFamily = TelemetryMonoFont,
                                fontSize = 10.sp,
                                color = SilverMist.copy(alpha = 0.85f)
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        SettingToggleRow(
                            title = "Invert Steering Axis",
                            subtitle = if (invertTilt) "Inverted steering polarity" else "Standard steering polarity",
                            checked = invertTilt,
                            testTag = "switch_invert_tilt",
                            onCheckedChange = {
                                invertTilt = it
                                preferences.invertTiltSteering = it
                            }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        SettingToggleRow(
                            title = "Invert Pitch (Flight / Stunt)",
                            subtitle = "Flips climb/dive gyro axis",
                            checked = invertPitch,
                            testTag = "switch_invert_pitch",
                            onCheckedChange = {
                                invertPitch = it
                                preferences.invertGyroPitch = it
                            }
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        SettingToggleRow(
                            title = "Invert Roll (Flight / Stunt)",
                            subtitle = "Flips left/right bank gyro axis",
                            checked = invertRoll,
                            testTag = "switch_invert_roll",
                            onCheckedChange = {
                                invertRoll = it
                                preferences.invertGyroRoll = it
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = {
                            preferences.resetControlSettingsToDefaults()
                            steeringMode = preferences.steeringMode
                            flightControlMode = preferences.flightControlMode
                            useTilt = preferences.useTiltControls
                            steeringSensitivity = preferences.steeringSensitivity
                            steeringResponseCurve = preferences.steeringResponseCurve
                            cameraFollowStrength = preferences.cameraFollowStrength
                            sensitivity = preferences.tiltSensitivity
                            deadzoneDeg = preferences.gyroDeadzoneDeg
                            invertTilt = preferences.invertTiltSteering
                            invertPitch = preferences.invertGyroPitch
                            invertRoll = preferences.invertGyroRoll
                            steeringAssist = preferences.steeringAssistMode
                            stabilityAssist = preferences.stabilityAssist
                            tractionControl = preferences.tractionControl
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("btn_reset_control_settings")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset control settings",
                            tint = SilverMist,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "RESET CONTROL DEFAULTS",
                            fontFamily = MotorsportDisplayFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = SilverMist
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Audio & Haptics Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteCard, RoundedCornerShape(12.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = RaceGreen,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Sound Effects", color = TelemetryWhite, fontSize = 14.sp)
                        }
                        Switch(
                            checked = sound,
                            onCheckedChange = {
                                sound = it
                                preferences.soundEnabled = it
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_sound")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Vibration,
                                contentDescription = null,
                                tint = SilverMist,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Haptic Feedback", color = TelemetryWhite, fontSize = 14.sp)
                        }
                        Switch(
                            checked = haptics,
                            onCheckedChange = {
                                haptics = it
                                preferences.hapticsEnabled = it
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_haptics")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Dev Telemetry HUD", color = TelemetryWhite, fontSize = 14.sp)
                                Text(
                                    text = "Live FPS, 1% low, frame times & memory",
                                    fontSize = 11.sp,
                                    color = SilverMist
                                )
                            }
                        }
                        Switch(
                            checked = showPerfOverlay,
                            onCheckedChange = {
                                showPerfOverlay = it
                                preferences.showPerformanceOverlay = it
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_settings_perf_overlay")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PitBlack, RoundedCornerShape(10.dp))
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ElectricBolt,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Fixed 60 Hz simulation with triple-buffer VSYNC OpenGL ES 3D pacing.",
                        fontSize = 11.sp,
                        color = SilverMist,
                        lineHeight = 15.sp
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "AAG Studios - AAG AI Maniac Builder",
                    fontSize = 11.sp,
                    color = SilverMist,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("txt_credit")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_save_settings")
                ) {
                    Text(
                        text = "DONE",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = TelemetryWhite
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = TelemetryWhite
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = SilverMist
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PitBlack,
                checkedTrackColor = ElectricBlue
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SettingSliderRow(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontFamily = MotorsportDisplayFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = SilverMist
        )
        Text(
            text = valueText,
            fontFamily = TelemetryMonoFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = ElectricBlue
        )
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        colors = SliderDefaults.colors(
            thumbColor = ElectricBlue,
            activeTrackColor = ElectricBlue,
            inactiveTrackColor = PitBlack
        ),
        modifier = Modifier.testTag(testTag)
    )
}
