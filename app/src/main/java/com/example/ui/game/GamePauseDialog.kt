package com.example.ui.game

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
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import com.example.ui.theme.TelemetryMonoFont
import com.example.ui.theme.TelemetryWhite
import com.example.ui.theme.TrackAmber

@Composable
fun GamePauseDialog(
    useTiltControls: Boolean,
    onToggleControls: (Boolean) -> Unit,
    soundEnabled: Boolean,
    onToggleSound: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onToggleHaptics: (Boolean) -> Unit,
    showPerfOverlay: Boolean = false,
    onTogglePerfOverlay: (Boolean) -> Unit = {},
    titleText: String = "RACE PAUSED",
    steeringAssistMode: SteeringAssistMode? = null,
    onSteeringAssistChange: ((SteeringAssistMode) -> Unit)? = null,
    gyroTestModeEnabled: Boolean = false,
    onToggleGyroTestMode: ((Boolean) -> Unit)? = null,
    steeringMode: SteeringMode? = null,
    onSteeringModeChange: ((SteeringMode) -> Unit)? = null,
    onCalibrateGyro: (() -> Unit)? = null,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onExit: () -> Unit
) {
    Dialog(onDismissRequest = onResume) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineStrong),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = titleText,
                    fontFamily = MotorsportDisplayFont,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = TelemetryWhite
                )

                Spacer(modifier = Modifier.height(16.dp))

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (useTiltControls) Icons.Default.ScreenRotation else Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (useTiltControls) "Gyro Controls" else "Touch Controls",
                                    color = TelemetryWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = if (useTiltControls) "Multi-axis Gyro Fusion" else "On-Screen Steering",
                                    color = SilverMist,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Switch(
                            checked = useTiltControls,
                            onCheckedChange = onToggleControls,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_pause_controls")
                        )
                    }

                    if (steeringMode != null && onSteeringModeChange != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "STEERING INPUT MODE",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = SilverMist
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    SteeringMode.ANALOG to "WHEEL",
                                    SteeringMode.BUTTONS to "BUTTONS",
                                    SteeringMode.TILT to "TILT"
                                ).forEach { (mode, label) ->
                                    val selected = steeringMode == mode
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onSteeringModeChange(mode) }
                                            .testTag("btn_pause_steer_${mode.name.lowercase()}"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) ElectricBlue else PitBlack,
                                        border = BorderStroke(1.dp, if (selected) ElectricBlue else HairlineStrong)
                                    ) {
                                        Text(
                                            text = label,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) PitBlack else TelemetryWhite,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (useTiltControls && onCalibrateGyro != null) {
                        OutlinedButton(
                            onClick = onCalibrateGyro,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .testTag("btn_pause_calibrate_gyro")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = "Calibrate Gyro",
                                tint = ElectricBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "CALIBRATE GYRO NEUTRAL",
                                fontFamily = MotorsportDisplayFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricBlue
                            )
                        }
                    }

                    if (steeringAssistMode != null && onSteeringAssistChange != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "STEERING ASSIST",
                                    fontFamily = MotorsportDisplayFont,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    color = SilverMist
                                )
                                if (gyroTestModeEnabled) {
                                    Text(
                                        text = "TEST MODE: OFF",
                                        fontFamily = TelemetryMonoFont,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TrackAmber
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SteeringAssistMode.entries.forEach { mode ->
                                    val selected = steeringAssistMode == mode
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onSteeringAssistChange(mode) }
                                            .testTag("btn_pause_assist_${mode.name.lowercase()}"),
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) ElectricBlue else PitBlack,
                                        border = BorderStroke(1.dp, if (selected) ElectricBlue else HairlineStrong)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            fontFamily = MotorsportDisplayFont,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) PitBlack else TelemetryWhite,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (onToggleGyroTestMode != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Gyro Test Mode",
                                    color = if (gyroTestModeEnabled) TrackAmber else TelemetryWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = if (gyroTestModeEnabled) {
                                        "ACTIVE — All assists OFF + live diagnostic HUD"
                                    } else {
                                        "Raw gyro diagnostic (forces assists OFF)"
                                    },
                                    color = if (gyroTestModeEnabled) TrackAmber else SilverMist,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = gyroTestModeEnabled,
                                onCheckedChange = onToggleGyroTestMode,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PitBlack,
                                    checkedTrackColor = TrackAmber
                                ),
                                modifier = Modifier.testTag("switch_pause_gyro_test_mode")
                            )
                        }
                    }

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
                            Text(text = "Sound Effects", color = TelemetryWhite, fontSize = 14.sp)
                        }
                        Switch(
                            checked = soundEnabled,
                            onCheckedChange = onToggleSound,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_pause_sound")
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
                            Text(text = "Vibration & Rumble", color = TelemetryWhite, fontSize = 14.sp)
                        }
                        Switch(
                            checked = hapticsEnabled,
                            onCheckedChange = onToggleHaptics,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_pause_haptics")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(text = "Dev Telemetry HUD", color = TelemetryWhite, fontSize = 14.sp)
                        }
                        Switch(
                            checked = showPerfOverlay,
                            onCheckedChange = onTogglePerfOverlay,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = PitBlack,
                                checkedTrackColor = ElectricBlue
                            ),
                            modifier = Modifier.testTag("switch_perf_overlay")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = onResume,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_resume_race")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Resume",
                        tint = TelemetryWhite
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "RESUME",
                        fontFamily = MotorsportDisplayFont,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryWhite,
                        letterSpacing = 1.sp,
                        fontSize = 15.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onRestart,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_pause_restart")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Restart",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "RESTART",
                            fontFamily = MotorsportDisplayFont,
                            color = TelemetryWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onExit,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_pause_exit")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = "Exit",
                            tint = TelemetryWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "EXIT",
                            fontFamily = MotorsportDisplayFont,
                            color = TelemetryWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
