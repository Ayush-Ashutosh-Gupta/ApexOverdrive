package com.example.engine

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.example.model.Vehicle
import com.example.model.VehicleStyle
import com.example.model.VehicleType
import kotlin.math.abs
import kotlin.math.sin

/**
 * Hyperrealistic Vehicle Renderer supporting distinct body architectures for each vehicle style:
 * - Le Mans Prototype / Supercar: Shark fin dorsal spine, twin side tunnels, active GT wing, center titanium exhausts.
 * - Formula Hypercar: Exposed pushrod suspension wishbones, ultra-wide exposed rear racing slicks, F1 halo safety hoop, multi-tier DRS wing.
 * - Widebody GT Tuner / Coupe: Riveted flared wheel arches, louvered fastback window slats, huge carbon ducktail, quad staggered exhausts.
 * - Open-Top Speedster: Barchetta open cockpit with driver helmet and harness, twin aerodynamic headrest nacelles, Pagani-style circular quad exhausts.
 * - Hyper Muscle: Supercharged blower scoop with butterfly valves, muscular squared shoulders, full-width smoked retro LED blade, twin blast pipes.
 * - MotoGP Prototype: Carbon biplane winglets, undertail Akrapovic exhaust, gold Öhlins monoshock, Brembo caliper, sparking knee slider.
 * - Cyber Lightcycle: Enclosed hubless hollow rear wheel with glowing neon halo, cybernetic circuit traces, prone rider, plasma vector thrusters.
 * - Power Chopper: Extended raked front forks, drag handlebars, exposed steel trellis double-cradle frame, 300mm fat rear tire, dual slash-cut pipes.
 * - Naked Streetfighter: Aggressive stripped-down engine block, neon orange tubular trellis chassis, low stubby underbelly exhaust, insectoid headlights.
 */
object VehicleRenderer {

    private val scratchPathA = Path()
    private val scratchPathB = Path()
    private val scratchPathC = Path()

    private var cachedGhostSourceId: String? = null
    private var cachedGhostVehicle: Vehicle? = null

    private fun getGhostVehicle(vehicle: Vehicle): Vehicle {
        if (cachedGhostSourceId != vehicle.id || cachedGhostVehicle == null) {
            cachedGhostSourceId = vehicle.id
            cachedGhostVehicle = vehicle.copy(
                primaryColor = Color(0x6638BDF8),
                secondaryColor = Color(0x330A192F),
                accentColor = Color(0xCC38BDF8),
                glowColor = Color(0xFF38BDF8)
            )
        }
        return cachedGhostVehicle!!
    }

    fun drawVehicle(
        scope: DrawScope,
        vehicle: Vehicle,
        centerX: Float,
        centerY: Float,
        scale: Float = 1.0f,
        steer: Float = 0f,
        isBraking: Boolean = false,
        isNitro: Boolean = false,
        animTime: Float = 0f,
        isGhost: Boolean = false,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        if (scale <= 0.05f) return

        val effVehicle = if (isGhost) getGhostVehicle(vehicle) else vehicle

        if (effVehicle.type == VehicleType.CAR) {
            when (effVehicle.style) {
                VehicleStyle.SUPERCAR -> drawSupercarLeMans(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.HYPERCAR -> drawFormulaHypercar(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.COUPE -> drawWidebodyGTRacer(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.SPEEDSTER -> drawOpenTopSpeedster(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.MUSCLE -> drawHyperMuscleBlower(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                else -> drawSupercarLeMans(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
            }
        } else {
            when (effVehicle.style) {
                VehicleStyle.MOTOGP, VehicleStyle.SUPERBIKE -> drawMotoGPPrototype(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.LIGHTCYCLE -> drawCyberLightcycle(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.CHOPPER -> drawPowerChopperCruiser(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                VehicleStyle.STREETFIGHTER -> drawNakedStreetfighter(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
                else -> drawMotoGPPrototype(scope, effVehicle, centerX, centerY, scale, steer, isBraking, isNitro, animTime, isGhost, driftAngle, isDrifting)
            }
        }
    }

    // ==========================================
    // 1. LE MANS PROTOTYPE / SUPERCAR
    // ==========================================
    private fun drawSupercarLeMans(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val rollDeg = (-steer * 6.5f) + (driftAngle * 0.75f)
        val w = 112f * s
        val h = 62f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(rollDeg, Offset(0f, 0f))
        }) {
            drawCarShadow(w, h)
            if (isNitro) drawNitroJets(w * 0.26f, h * 0.44f, 15f * s, 54f * s, vehicle.glowColor, animTime)

            // Wheels & Brembo Brakes
            drawRacingSlicks(-w * 0.44f, w * 0.44f, h * 0.16f, 18f * s, 36f * s, s, isGlowing = isBraking || isDrifting)

            // Lower Venturi Diffuser & Carbon Side Tunnels
            val diffuserY = h * 0.32f
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(-w * 0.42f, diffuserY),
                size = Size(w * 0.84f, 14f * s),
                cornerRadius = CornerRadius(4f * s, 4f * s)
            )
            // Vertical Diffuser Fins
            for (i in -3..3) {
                if (i == 0) continue
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(i * 12f * s, diffuserY),
                    end = Offset(i * 14f * s, diffuserY + 14f * s),
                    strokeWidth = 2f * s
                )
            }
            // Center F1 Rain Strobe
            drawCircle(
                color = if ((sin(animTime * 14f) > 0f)) Color(0xFFFF1744) else Color(0xFF450A0A),
                radius = 3.5f * s,
                center = Offset(0f, diffuserY + 7f * s)
            )

            // Main Aerodynamic Carbon Body
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(vehicle.primaryColor.copy(alpha = 0.95f), vehicle.secondaryColor),
                    startY = -h * 0.15f,
                    endY = h * 0.40f
                ),
                topLeft = Offset(-w * 0.46f, -h * 0.12f),
                size = Size(w * 0.92f, h * 0.48f),
                cornerRadius = CornerRadius(16f * s, 16f * s)
            )

            // Side Aerodynamic Venturi Tunnels
            drawRoundRect(
                color = Color(0xFF0A0F1D),
                topLeft = Offset(-w * 0.40f, 0f),
                size = Size(10f * s, 18f * s),
                cornerRadius = CornerRadius(3f * s, 3f * s)
            )
            drawRoundRect(
                color = Color(0xFF0A0F1D),
                topLeft = Offset(w * 0.40f - 10f * s, 0f),
                size = Size(10f * s, 18f * s),
                cornerRadius = CornerRadius(3f * s, 3f * s)
            )

            // Glass Canopy Cockpit & Gold Heat Shield
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0284C7), Color(0xFF0F172A)),
                    startY = -h * 0.45f,
                    endY = -h * 0.10f
                ),
                topLeft = Offset(-w * 0.24f, -h * 0.45f),
                size = Size(w * 0.48f, h * 0.36f),
                cornerRadius = CornerRadius(14f * s, 14f * s)
            )
            // Gold Reflective Heat Shield in Engine Deck
            drawRoundRect(
                color = Color(0xDDA16207),
                topLeft = Offset(-w * 0.16f, -h * 0.14f),
                size = Size(w * 0.32f, 10f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )

            // Dorsal Shark Fin (Le Mans Prototype Signature)
            val finPath = scratchPathA.apply {
                reset()
                moveTo(0f, -h * 0.48f)
                lineTo(0f, -h * 0.16f)
                lineTo(-2.5f * s, -h * 0.16f)
                lineTo(-1f * s, -h * 0.48f)
                close()
            }
            drawPath(finPath, color = Color(0xFF1E293B))
            drawLine(color = vehicle.accentColor, start = Offset(0f, -h * 0.48f), end = Offset(0f, -h * 0.16f), strokeWidth = 2.2f * s)

            // Active Aero GT Wing
            val wingPitch = if (isBraking) -8f * s else 0f
            val wingY = -h * 0.30f + wingPitch
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(-w * 0.48f, wingY),
                size = Size(w * 0.96f, 7f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )
            // Swan-neck wing pylons
            drawLine(color = Color(0xFF64748B), start = Offset(-w * 0.20f, wingY + 4f * s), end = Offset(-w * 0.20f, -h * 0.10f), strokeWidth = 3f * s)
            drawLine(color = Color(0xFF64748B), start = Offset(w * 0.20f, wingY + 4f * s), end = Offset(w * 0.20f, -h * 0.10f), strokeWidth = 3f * s)

            // Full-Width Continuous LED Neon Lightbar Taillights
            val tailColor = if (isBraking) Color(0xFFFF0033) else vehicle.glowColor
            drawLine(
                color = tailColor,
                start = Offset(-w * 0.40f, h * 0.08f),
                end = Offset(w * 0.40f, h * 0.08f),
                strokeWidth = if (isBraking) 6f * s else 3.8f * s,
                cap = StrokeCap.Round
            )
            // Center Dual Titanium Exhausts
            drawExhaustPipes(0f, h * 0.24f, 14f * s, s, isGlowing = isBraking || isDrifting)
        }
    }

    // ==========================================
    // 2. FORMULA HYPERCAR (Open-Wheel, F1 Halo, Exposed Suspension)
    // ==========================================
    private fun drawFormulaHypercar(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val rollDeg = (-steer * 5.0f) + (driftAngle * 0.75f)
        val w = 118f * s
        val h = 64f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(rollDeg, Offset(0f, 0f))
        }) {
            drawCarShadow(w * 1.05f, h)
            if (isNitro) drawNitroJets(0f, h * 0.46f, 22f * s, 68f * s, vehicle.glowColor, animTime)

            // Exposed Chrome / Carbon Pushrod Suspension Wishbones
            val suspColor = Color(0xFF94A3B8)
            // Left Wishbones
            drawLine(suspColor, Offset(-w * 0.18f, -h * 0.05f), Offset(-w * 0.46f, -h * 0.08f), strokeWidth = 2.5f * s)
            drawLine(suspColor, Offset(-w * 0.18f, h * 0.16f), Offset(-w * 0.46f, h * 0.18f), strokeWidth = 2.5f * s)
            // Right Wishbones
            drawLine(suspColor, Offset(w * 0.18f, -h * 0.05f), Offset(w * 0.46f, -h * 0.08f), strokeWidth = 2.5f * s)
            drawLine(suspColor, Offset(w * 0.18f, h * 0.16f), Offset(w * 0.46f, h * 0.18f), strokeWidth = 2.5f * s)

            // Ultra-Wide Exposed Rear Racing Slicks with Yellow Pirelli-Style Markings
            drawExposedFormulaSlick(-w * 0.46f, h * 0.10f, 24f * s, 42f * s, s, isGlowing = isBraking || isDrifting)
            drawExposedFormulaSlick(w * 0.46f, h * 0.10f, 24f * s, 42f * s, s, isGlowing = isBraking || isDrifting)

            // Aerodynamic Stepped Cockpit Monocoque Tub
            val tubPath = scratchPathA.apply {
                reset()
                moveTo(-w * 0.15f, -h * 0.50f)
                lineTo(w * 0.15f, -h * 0.50f)
                lineTo(w * 0.22f, h * 0.34f)
                lineTo(-w * 0.22f, h * 0.34f)
                close()
            }
            drawPath(
                tubPath,
                brush = Brush.verticalGradient(
                    colors = listOf(vehicle.primaryColor, vehicle.secondaryColor),
                    startY = -h * 0.50f,
                    endY = h * 0.34f
                )
            )

            // Carbon Engine Intake Airbox Scoop above Driver Helmet
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(-10f * s, -h * 0.52f),
                size = Size(20f * s, 18f * s),
                cornerRadius = CornerRadius(5f * s, 5f * s)
            )
            drawCircle(color = Color.Black, radius = 5.5f * s, center = Offset(0f, -h * 0.44f))

            // F1 Titanium Halo Safety Ring
            val haloColor = Color(0xFF334155)
            drawOval(haloColor, Offset(-w * 0.14f, -h * 0.36f), Size(w * 0.28f, 16f * s), style = Stroke(width = 3.5f * s))
            drawLine(haloColor, Offset(0f, -h * 0.36f), Offset(0f, -h * 0.24f), strokeWidth = 4f * s)

            // Driver Helmet inside Cockpit with Holographic Visor
            drawCircle(color = vehicle.accentColor, radius = 9f * s, center = Offset(0f, -h * 0.28f))
            drawRoundRect(
                color = Color(0xFF00E5FF),
                topLeft = Offset(-6f * s, -h * 0.31f),
                size = Size(12f * s, 5f * s),
                cornerRadius = CornerRadius(2f * s, 2f * s)
            )

            // Multi-Element DRS Rear Wing with Carbon Endplates
            val wingY = -h * 0.20f
            // Lower Element
            drawRoundRect(Color(0xFF020617), Offset(-w * 0.40f, wingY + 6f * s), Size(w * 0.80f, 5f * s), CornerRadius(1f * s, 1f * s))
            // Upper DRS Flap
            drawRoundRect(Color(0xFF0F172A), Offset(-w * 0.40f, wingY), Size(w * 0.80f, 4f * s), CornerRadius(1f * s, 1f * s))
            // Wing Endplates
            drawRoundRect(vehicle.primaryColor, Offset(-w * 0.42f, wingY - 6f * s), Size(5f * s, 20f * s), CornerRadius(1.5f * s, 1.5f * s))
            drawRoundRect(vehicle.primaryColor, Offset(w * 0.42f - 5f * s, wingY - 6f * s), Size(5f * s, 20f * s), CornerRadius(1.5f * s, 1.5f * s))

            // Central Low Rain LED Strobe & F1 Blast Pipe
            drawCircle(color = Color(0xFFFF0033), radius = 4f * s, center = Offset(0f, h * 0.32f))
            drawCircle(color = Color(0xFF38BDF8), radius = 5.5f * s, center = Offset(0f, h * 0.22f), style = Stroke(width = 2f * s))
        }
    }

    // ==========================================
    // 3. WIDEBODY GT RACER / COUPE
    // ==========================================
    private fun drawWidebodyGTRacer(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val rollDeg = (-steer * 7.5f) + (driftAngle * 0.75f)
        val w = 114f * s
        val h = 66f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(rollDeg, Offset(0f, 0f))
        }) {
            drawCarShadow(w, h)
            if (isNitro) {
                drawNitroJets(-w * 0.34f, h * 0.42f, 13f * s, 48f * s, vehicle.glowColor, animTime)
                drawNitroJets(w * 0.34f, h * 0.42f, 13f * s, 48f * s, vehicle.glowColor, animTime)
            }

            // Wide Offset Deep-Dish Concave Wheels
            drawRacingSlicks(-w * 0.46f, w * 0.46f, h * 0.15f, 20f * s, 38f * s, s, isGlowing = isBraking || isDrifting)

            // Riveted Widebody Flared Fender Arches
            val flareColor = vehicle.primaryColor
            drawRoundRect(flareColor, Offset(-w * 0.49f, -h * 0.05f), Size(22f * s, 36f * s), CornerRadius(8f * s, 8f * s))
            drawRoundRect(flareColor, Offset(w * 0.49f - 22f * s, -h * 0.05f), Size(22f * s, 36f * s), CornerRadius(8f * s, 8f * s))
            // Fender Rivet Details
            for (r in 0..3) {
                drawCircle(Color(0xFFCBD5E1), 1f * s, Offset(-w * 0.48f + 3f * s, -h * 0.02f + r * 9f * s))
                drawCircle(Color(0xFFCBD5E1), 1f * s, Offset(w * 0.48f - 3f * s, -h * 0.02f + r * 9f * s))
            }

            // Main Coupe Body Shell
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(vehicle.primaryColor, vehicle.secondaryColor),
                    startY = -h * 0.10f,
                    endY = h * 0.38f
                ),
                topLeft = Offset(-w * 0.42f, -h * 0.10f),
                size = Size(w * 0.84f, h * 0.48f),
                cornerRadius = CornerRadius(14f * s, 14f * s)
            )

            // Fastback Rear Window with Louvered Sun Slats
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(-w * 0.28f, -h * 0.42f),
                size = Size(w * 0.56f, h * 0.32f),
                cornerRadius = CornerRadius(12f * s, 12f * s)
            )
            for (l in 1..4) {
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(-w * 0.25f, -h * 0.42f + l * 6f * s),
                    end = Offset(w * 0.25f, -h * 0.42f + l * 6f * s),
                    strokeWidth = 2.5f * s
                )
            }

            // Aggressive Carbon Ducktail / Wickerbill Spoiler
            val ducktailPath = scratchPathA.apply {
                reset()
                moveTo(-w * 0.44f, -h * 0.12f)
                lineTo(-w * 0.46f, -h * 0.26f)
                lineTo(w * 0.46f, -h * 0.26f)
                lineTo(w * 0.44f, -h * 0.12f)
                close()
            }
            drawPath(ducktailPath, color = Color(0xFF020617))
            drawLine(vehicle.accentColor, Offset(-w * 0.46f, -h * 0.26f), Offset(w * 0.46f, -h * 0.26f), strokeWidth = 2.5f * s)

            // Staggered Quad Titanium Exhaust Tips (2 Left, 2 Right)
            val exhaustY = h * 0.28f
            drawExhaustPipes(-w * 0.30f, exhaustY, 14f * s, s, isGlowing = isBraking || isDrifting)
            drawExhaustPipes(w * 0.30f, exhaustY, 14f * s, s, isGlowing = isBraking || isDrifting)

            // Twin Smoked LED Horizontal Taillight Blocks
            val lightColor = if (isBraking) Color(0xFFFF0033) else vehicle.glowColor
            drawRoundRect(lightColor, Offset(-w * 0.38f, h * 0.06f), Size(28f * s, 8f * s), CornerRadius(3f * s, 3f * s))
            drawRoundRect(lightColor, Offset(w * 0.38f - 28f * s, h * 0.06f), Size(28f * s, 8f * s), CornerRadius(3f * s, 3f * s))
        }
    }

    // ==========================================
    // 4. OPEN-TOP SPEEDSTER / BARCHETTA
    // ==========================================
    private fun drawOpenTopSpeedster(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val rollDeg = (-steer * 6.5f) + (driftAngle * 0.75f)
        val w = 110f * s
        val h = 60f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(rollDeg, Offset(0f, 0f))
        }) {
            drawCarShadow(w, h)
            if (isNitro) drawNitroJets(0f, h * 0.44f, 24f * s, 60f * s, vehicle.glowColor, animTime)

            // Wheels
            drawRacingSlicks(-w * 0.43f, w * 0.43f, h * 0.14f, 18f * s, 36f * s, s, isGlowing = isBraking || isDrifting)

            // Sleek Speedster Body
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(vehicle.primaryColor, vehicle.secondaryColor),
                    startY = -h * 0.15f,
                    endY = h * 0.36f
                ),
                topLeft = Offset(-w * 0.44f, -h * 0.10f),
                size = Size(w * 0.88f, h * 0.46f),
                cornerRadius = CornerRadius(16f * s, 16f * s)
            )

            // Twin Aerodynamic Flying Buttress Nacelles behind Headrests
            drawRoundRect(vehicle.primaryColor, Offset(-w * 0.24f, -h * 0.38f), Size(18f * s, 26f * s), CornerRadius(8f * s, 8f * s))
            drawRoundRect(vehicle.primaryColor, Offset(w * 0.24f - 18f * s, -h * 0.38f), Size(18f * s, 26f * s), CornerRadius(8f * s, 8f * s))

            // Open Cockpit Interior
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(-w * 0.28f, -h * 0.32f),
                size = Size(w * 0.56f, 22f * s),
                cornerRadius = CornerRadius(6f * s, 6f * s)
            )
            // Driver Helmet & Harness
            drawCircle(color = vehicle.accentColor, radius = 8.5f * s, center = Offset(-w * 0.12f, -h * 0.22f))
            drawRoundRect(Color(0xFF38BDF8), Offset(-w * 0.12f - 5f * s, -h * 0.25f), Size(10f * s, 4f * s), CornerRadius(1.5f * s, 1.5f * s))

            // Pagani-Style Circular Quad Exhaust Cluster in Center Heat Shield
            val exhCenter = Offset(0f, h * 0.16f)
            drawCircle(Color(0xFF1E293B), 14f * s, exhCenter)
            drawCircle(Color(0xFF64748B), 14f * s, exhCenter, style = Stroke(width = 2f * s))
            // 4 Mini Exhaust Tips
            drawCircle(Color(0xFF0F172A), 4.5f * s, Offset(-4.5f * s, exhCenter.y - 4.5f * s))
            drawCircle(Color(0xFF0F172A), 4.5f * s, Offset(4.5f * s, exhCenter.y - 4.5f * s))
            drawCircle(Color(0xFF0F172A), 4.5f * s, Offset(-4.5f * s, exhCenter.y + 4.5f * s))
            drawCircle(Color(0xFF0F172A), 4.5f * s, Offset(4.5f * s, exhCenter.y + 4.5f * s))

            // Twin Active Rear Airbrake Flaps
            val flapLift = if (isBraking) -9f * s else 0f
            drawRoundRect(Color(0xFF020617), Offset(-w * 0.36f, -h * 0.08f + flapLift), Size(26f * s, 8f * s), CornerRadius(2f * s, 2f * s))
            drawRoundRect(Color(0xFF020617), Offset(w * 0.36f - 26f * s, -h * 0.08f + flapLift), Size(26f * s, 8f * s), CornerRadius(2f * s, 2f * s))

            // L-Shaped Modern Taillights
            val tailColor = if (isBraking) Color(0xFFFF0033) else vehicle.glowColor
            drawLine(tailColor, Offset(-w * 0.40f, h * 0.08f), Offset(-w * 0.20f, h * 0.08f), strokeWidth = 3.5f * s, cap = StrokeCap.Round)
            drawLine(tailColor, Offset(w * 0.20f, h * 0.08f), Offset(w * 0.40f, h * 0.08f), strokeWidth = 3.5f * s, cap = StrokeCap.Round)
        }
    }

    // ==========================================
    // 5. HYPER MUSCLE (Supercharger Blower, Smoked Taillights)
    // ==========================================
    private fun drawHyperMuscleBlower(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val rollDeg = (-steer * 8.0f) + (driftAngle * 0.75f)
        val w = 116f * s
        val h = 65f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(rollDeg, Offset(0f, 0f))
        }) {
            drawCarShadow(w, h)
            if (isNitro) drawNitroJets(0f, h * 0.46f, 26f * s, 65f * s, vehicle.glowColor, animTime)

            // Massive Wide Rear Drag Radials
            drawRacingSlicks(-w * 0.45f, w * 0.45f, h * 0.15f, 22f * s, 40f * s, s, isGlowing = isBraking || isDrifting)

            // Squared Muscular Quarter Panels
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(vehicle.primaryColor, vehicle.secondaryColor),
                    startY = -h * 0.12f,
                    endY = h * 0.38f
                ),
                topLeft = Offset(-w * 0.45f, -h * 0.10f),
                size = Size(w * 0.90f, h * 0.48f),
                cornerRadius = CornerRadius(6f * s, 6f * s)
            )

            // Supercharger Blower Scoop (Protruding High from Hood)
            val blowerCenter = Offset(0f, -h * 0.38f)
            drawRoundRect(Color(0xFFCBD5E1), Offset(-15f * s, -h * 0.46f), Size(30f * s, 18f * s), CornerRadius(4f * s, 4f * s))
            // Triple Red Butterfly Valves
            for (b in -1..1) {
                drawCircle(Color(0xFFDC2626), 3.2f * s, Offset(b * 8f * s, -h * 0.40f))
            }

            // Retro Smoked Full-Width LED Honeycomb Light Blade
            val bladeColor = if (isBraking) Color(0xFFFF0033) else vehicle.glowColor
            drawRoundRect(Color(0xFF0F172A), Offset(-w * 0.40f, h * 0.05f), Size(w * 0.80f, 10f * s), CornerRadius(2f * s, 2f * s))
            drawRoundRect(bladeColor, Offset(-w * 0.38f, h * 0.07f), Size(w * 0.76f, 6f * s), CornerRadius(2f * s, 2f * s))

            // Dual 4-Inch Slash-Cut Center Blast Pipes
            drawExhaustPipes(0f, h * 0.28f, 20f * s, s, isGlowing = isBraking || isDrifting)
        }
    }

    // ==========================================
    // 6. MOTOGP / SUPERBIKE PROTOTYPE
    // ==========================================
    private fun drawMotoGPPrototype(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val leanDeg = (-steer * 34f) + (driftAngle * 0.60f)
        val w = 58f * s
        val h = 88f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(leanDeg, Offset(0f, h * 0.30f))
        }) {
            drawBikeShadow(w, h)
            if (isNitro) drawNitroJets(w * 0.22f, h * 0.32f, 11f * s, 48f * s, vehicle.glowColor, animTime)

            // High-Grip Rear Motorcycle Slick Tire
            drawMotorcycleSlick(0f, h * 0.30f, 24f * s, 46f * s, s, isGlowing = isBraking || isDrifting)

            // Aluminum Swingarm & Gold Öhlins Suspension Monoshock
            drawLine(Color(0xFFCBD5E1), Offset(-12f * s, h * 0.18f), Offset(-8f * s, h * 0.34f), strokeWidth = 5f * s)
            drawRoundRect(Color(0xFFEAB308), Offset(-14f * s, h * 0.16f), Size(5f * s, 14f * s), CornerRadius(2f * s, 2f * s))

            // Aerodynamic Tail Cowl
            val tailPath = scratchPathA.apply {
                reset()
                moveTo(-16f * s, h * 0.18f)
                lineTo(0f, -h * 0.06f)
                lineTo(16f * s, h * 0.18f)
                close()
            }
            drawPath(tailPath, brush = Brush.verticalGradient(colors = listOf(vehicle.primaryColor, vehicle.secondaryColor), startY = -h * 0.06f, endY = h * 0.18f))

            // Biplane Carbon Aero Winglets
            drawLine(Color(0xFF0F172A), Offset(-24f * s, -h * 0.04f), Offset(-12f * s, 0f), strokeWidth = 3.5f * s)
            drawLine(Color(0xFF0F172A), Offset(24f * s, -h * 0.04f), Offset(12f * s, 0f), strokeWidth = 3.5f * s)

            // Undertail Akrapovic Titanium Exhaust with Heat Blueing
            drawRoundRect(Color(0xFF64748B), Offset(8f * s, h * 0.16f), Size(9f * s, 18f * s), CornerRadius(3f * s, 3f * s))
            drawRoundRect(Color(0xFF38BDF8), Offset(9f * s, h * 0.30f), Size(7f * s, 4f * s), CornerRadius(1.5f * s, 1.5f * s))

            // MotoGP Rider with Aerodynamic Speed Hump & Helmet
            val riderShift = steer * 10f * s
            drawOval(Color(0xFF0F172A), Offset(-18f * s + riderShift, -h * 0.30f), Size(36f * s, 40f * s))
            // Leather Speed Hump
            drawRoundRect(vehicle.primaryColor, Offset(-12f * s + riderShift, -h * 0.22f), Size(24f * s, 22f * s), CornerRadius(6f * s, 6f * s))
            // Racing Helmet with Iridium Visor
            drawCircle(vehicle.accentColor, 12f * s, Offset(riderShift, -h * 0.38f))
            drawRoundRect(Color(0xFF00E5FF), Offset(-8f * s + riderShift, -h * 0.42f), Size(16f * s, 6f * s), CornerRadius(2f * s, 2f * s))

            // Knee Down Slider Puck with Friction Sparks
            if (abs(steer) > 0.25f) {
                val side = if (steer > 0) 1f else -1f
                val puckX = side * 24f * s + riderShift
                drawCircle(Color.White, 3.5f * s, Offset(puckX, h * 0.26f))
                for (p in 1..4) {
                    val sparkAngle = (p * 45f)
                    drawCircle(Color(0xFFFFD700), 1.6f * s, Offset(puckX + sin(sparkAngle) * 8f * s, h * 0.26f + p * 2.5f * s))
                }
            }
        }
    }

    // ==========================================
    // 7. CYBER LIGHTCYCLE (Tron Hubless Glowing Wheel)
    // ==========================================
    private fun drawCyberLightcycle(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val leanDeg = (-steer * 28f) + (driftAngle * 0.55f)
        val w = 62f * s
        val h = 86f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(leanDeg, Offset(0f, h * 0.30f))
        }) {
            drawBikeShadow(w * 1.1f, h)
            if (isNitro) {
                // Wide horizontal plasma vector jet
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color.White, Color(0xFF00E5FF), Color.Transparent)),
                    topLeft = Offset(-14f * s, h * 0.32f),
                    size = Size(28f * s, 50f * s),
                    cornerRadius = CornerRadius(8f * s, 8f * s)
                )
            }

            // Iconic Hubless Hollow Rear Wheel
            val wheelCenter = Offset(0f, h * 0.28f)
            // Outer tire ring
            drawCircle(Color(0xFF0A0F1D), 22f * s, wheelCenter, style = Stroke(width = 8f * s))
            // Inner glowing neon rim ring
            val rimColor = vehicle.glowColor
            drawCircle(rimColor, 17f * s, wheelCenter, style = Stroke(width = 3.5f * s))
            // Rotating neon rim light blades
            for (blade in 0..3) {
                val angle = animTime * 15f + blade * 90f
                drawLine(rimColor, wheelCenter, Offset(wheelCenter.x + sin(angle) * 16f * s, wheelCenter.y + sin(angle + 1.5f) * 16f * s), strokeWidth = 2f * s)
            }

            // Enclosed Aerodynamic Cyber Monocoque Shell
            val shellPath = scratchPathA.apply {
                reset()
                moveTo(-20f * s, h * 0.24f)
                lineTo(-14f * s, -h * 0.30f)
                lineTo(14f * s, -h * 0.30f)
                lineTo(20f * s, h * 0.24f)
                close()
            }
            drawPath(shellPath, brush = Brush.verticalGradient(listOf(vehicle.secondaryColor, Color(0xFF020617))))
            // Neon Chassis Edge Traces
            drawPath(shellPath, color = vehicle.primaryColor, style = Stroke(width = 2.5f * s))

            // Prone Cybernetic Rider with Illuminated Spine
            val riderCenter = Offset(0f, -h * 0.12f)
            drawRoundRect(Color(0xFF0A0F1D), Offset(-15f * s, -h * 0.28f), Size(30f * s, 36f * s), CornerRadius(10f * s, 10f * s))
            // Glowing Cyber Spine Segments
            for (seg in 0..5) {
                drawCircle(vehicle.accentColor, 2.2f * s, Offset(0f, -h * 0.24f + seg * 5.5f * s))
            }
            // Streamlined Cyber Helmet with Glowing Neon Eye Visor
            drawRoundRect(Color(0xFF020617), Offset(-10f * s, -h * 0.38f), Size(20f * s, 14f * s), CornerRadius(5f * s, 5f * s))
            drawRoundRect(vehicle.accentColor, Offset(-7f * s, -h * 0.35f), Size(14f * s, 3f * s), CornerRadius(1f * s, 1f * s))
        }
    }

    // ==========================================
    // 8. POWER CHOPPER / CRUISER (Raked Forks, Fat Tire, Slash Pipes)
    // ==========================================
    private fun drawPowerChopperCruiser(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val leanDeg = (-steer * 24f) + (driftAngle * 0.50f)
        val w = 64f * s
        val h = 90f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(leanDeg, Offset(0f, h * 0.30f))
        }) {
            drawBikeShadow(w * 1.15f, h)
            if (isNitro) drawNitroJets(18f * s, h * 0.30f, 14f * s, 55f * s, vehicle.glowColor, animTime)

            // Massive 300mm Fat Drag Rear Tire
            drawMotorcycleSlick(0f, h * 0.30f, 32f * s, 44f * s, s)

            // Bobbed Steel Rear Fender
            drawRoundRect(vehicle.primaryColor, Offset(-18f * s, h * 0.14f), Size(36f * s, 16f * s), CornerRadius(8f * s, 8f * s))

            // Staggered Slash-Cut Chrome Exhausts with Heat Insulation Tape
            drawLine(Color(0xFFD4D4D8), Offset(14f * s, h * 0.10f), Offset(18f * s, h * 0.32f), strokeWidth = 5.5f * s)
            drawLine(Color(0xFFD4D4D8), Offset(19f * s, h * 0.14f), Offset(23f * s, h * 0.36f), strokeWidth = 5.5f * s)

            // Exposed Double-Cradle Tubular Steel Chassis
            drawLine(Color(0xFF475569), Offset(-12f * s, -h * 0.05f), Offset(-12f * s, h * 0.20f), strokeWidth = 3.5f * s)
            drawLine(Color(0xFF475569), Offset(12f * s, -h * 0.05f), Offset(12f * s, h * 0.20f), strokeWidth = 3.5f * s)

            // High-Rise Drag Handlebars with Chrome Bar-End Mirrors
            drawLine(Color(0xFFCBD5E1), Offset(-24f * s, -h * 0.32f), Offset(24f * s, -h * 0.32f), strokeWidth = 3f * s)

            // Upright Cruiser Rider in Leather Jacket
            val riderShift = steer * 6f * s
            drawRoundRect(Color(0xFF1E293B), Offset(-18f * s + riderShift, -h * 0.24f), Size(36f * s, 34f * s), CornerRadius(8f * s, 8f * s))
            // Cruiser Helmet
            drawCircle(vehicle.accentColor, 12f * s, Offset(riderShift, -h * 0.34f))
            drawRoundRect(Color(0xFF0F172A), Offset(-8f * s + riderShift, -h * 0.36f), Size(16f * s, 5f * s), CornerRadius(2f * s, 2f * s))
        }
    }

    // ==========================================
    // 9. NAKED STREETFIGHTER (Exposed Trellis Frame & Insectoid Headlight)
    // ==========================================
    private fun drawNakedStreetfighter(
        scope: DrawScope,
        vehicle: Vehicle,
        cx: Float,
        cy: Float,
        s: Float,
        steer: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        animTime: Float,
        isGhost: Boolean,
        driftAngle: Float = 0f,
        isDrifting: Boolean = false
    ) {
        val leanDeg = (-steer * 32f) + (driftAngle * 0.60f)
        val w = 60f * s
        val h = 86f * s

        scope.withTransform({
            translate(cx, cy)
            rotate(leanDeg, Offset(0f, h * 0.30f))
        }) {
            drawBikeShadow(w, h)
            if (isNitro) drawNitroJets(12f * s, h * 0.34f, 13f * s, 50f * s, vehicle.glowColor, animTime)

            // Rear Slick Tire
            drawMotorcycleSlick(0f, h * 0.30f, 26f * s, 44f * s, s)

            // Stripped-Down High-Output Engine Block & Neon Orange Tubular Trellis Subframe
            val trellisColor = vehicle.accentColor
            drawLine(trellisColor, Offset(-16f * s, h * 0.04f), Offset(0f, h * 0.22f), strokeWidth = 3.5f * s)
            drawLine(trellisColor, Offset(16f * s, h * 0.04f), Offset(0f, h * 0.22f), strokeWidth = 3.5f * s)
            drawLine(trellisColor, Offset(-14f * s, h * 0.14f), Offset(14f * s, h * 0.14f), strokeWidth = 3f * s)

            // Low-Slung Stubby Slash-Cut Underbelly Exhaust Box
            drawRoundRect(Color(0xFF1E293B), Offset(6f * s, h * 0.20f), Size(16f * s, 12f * s), CornerRadius(3f * s, 3f * s))

            // Angular Muscular Fuel Tank
            val tankPath = scratchPathA.apply {
                reset()
                moveTo(-18f * s, h * 0.04f)
                lineTo(-14f * s, -h * 0.18f)
                lineTo(14f * s, -h * 0.18f)
                lineTo(18f * s, h * 0.04f)
                close()
            }
            drawPath(tankPath, brush = Brush.verticalGradient(listOf(vehicle.primaryColor, vehicle.secondaryColor)))

            // Wide Motocross Aluminum Handlebars
            drawLine(Color(0xFF94A3B8), Offset(-25f * s, -h * 0.26f), Offset(25f * s, -h * 0.26f), strokeWidth = 3f * s)

            // Forward-Aggressive Streetfighter Rider
            val riderShift = steer * 8f * s
            drawRoundRect(Color(0xFF0F172A), Offset(-16f * s + riderShift, -h * 0.28f), Size(32f * s, 34f * s), CornerRadius(8f * s, 8f * s))
            drawCircle(vehicle.primaryColor, 11f * s, Offset(riderShift, -h * 0.36f))
            drawRoundRect(Color(0xFFFFD700), Offset(-7f * s + riderShift, -h * 0.39f), Size(14f * s, 4f * s), CornerRadius(1.5f * s, 1.5f * s))
        }
    }

    // ==========================================
    // SHARED HELPER DRAW METHODS
    // ==========================================
    private fun DrawScope.drawCarShadow(w: Float, h: Float) {
        val r = (w * 0.65f).coerceAtLeast(1f)
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xBB000000), Color(0x44000000), Color.Transparent),
                center = Offset(0f, h * 0.44f),
                radius = r
            ),
            topLeft = Offset(-w * 0.62f, h * 0.30f),
            size = Size(w * 1.24f, h * 0.38f)
        )
    }

    private fun DrawScope.drawBikeShadow(w: Float, h: Float) {
        val r = (w * 0.55f).coerceAtLeast(1f)
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xAA000000), Color(0x33000000), Color.Transparent),
                center = Offset(0f, h * 0.38f),
                radius = r
            ),
            topLeft = Offset(-w * 0.50f, h * 0.32f),
            size = Size(w * 1.0f, h * 0.24f)
        )
    }

    private fun DrawScope.drawNitroJets(
        xOffset: Float,
        yStart: Float,
        flameWidth: Float,
        flameLen: Float,
        glowColor: Color,
        animTime: Float
    ) {
        val flicker = sin(animTime * 50f) * 6f
        val totalLen = (flameLen + flicker).coerceAtLeast(4f)
        val flameBrush = Brush.verticalGradient(
            colors = listOf(Color.White, glowColor, Color(0xFF38BDF8), Color.Transparent),
            startY = yStart,
            endY = yStart + totalLen
        )

        if (xOffset == 0f) {
            val path = scratchPathB.apply {
                reset()
                moveTo(-flameWidth * 0.5f, yStart)
                lineTo(0f, yStart + totalLen)
                lineTo(flameWidth * 0.5f, yStart)
                close()
            }
            drawPath(path, brush = flameBrush)
        } else {
            val pLeft = scratchPathB.apply {
                reset()
                moveTo(-xOffset - flameWidth * 0.5f, yStart)
                lineTo(-xOffset, yStart + totalLen)
                lineTo(-xOffset + flameWidth * 0.5f, yStart)
                close()
            }
            val pRight = scratchPathC.apply {
                reset()
                moveTo(xOffset - flameWidth * 0.5f, yStart)
                lineTo(xOffset, yStart + totalLen)
                lineTo(xOffset + flameWidth * 0.5f, yStart)
                close()
            }
            drawPath(pLeft, brush = flameBrush)
            drawPath(pRight, brush = flameBrush)
        }
    }

    private fun DrawScope.drawRacingSlicks(leftX: Float, rightX: Float, y: Float, tireW: Float, tireH: Float, s: Float, isGlowing: Boolean = false) {
        // Left Tire
        drawRoundRect(Color(0xFF0F172A), Offset(leftX - tireW * 0.5f, y), Size(tireW, tireH), CornerRadius(4f * s, 4f * s))
        // Right Tire
        drawRoundRect(Color(0xFF0F172A), Offset(rightX - tireW * 0.5f, y), Size(tireW, tireH), CornerRadius(4f * s, 4f * s))

        // White APEX sidewall stencil accent
        drawLine(Color(0x88E2E8F0), Offset(leftX - tireW * 0.5f + 2f * s, y + 4f * s), Offset(leftX - tireW * 0.5f + 2f * s, y + tireH - 4f * s), strokeWidth = 1.2f * s)
        drawLine(Color(0x88E2E8F0), Offset(rightX + tireW * 0.5f - 2f * s, y + 4f * s), Offset(rightX + tireW * 0.5f - 2f * s, y + tireH - 4f * s), strokeWidth = 1.2f * s)

        // Disc Brake Rotors (Brembo Red / Glowing Orange during drift or braking)
        val rotorColor = if (isGlowing) Color(0xFFFF5722) else Color(0xFFEF4444)
        if (isGlowing) {
            drawCircle(Color(0x66FF6D00), 7f * s, Offset(leftX, y + tireH * 0.45f))
            drawCircle(Color(0x66FF6D00), 7f * s, Offset(rightX, y + tireH * 0.45f))
        }
        drawCircle(rotorColor, 3.8f * s, Offset(leftX, y + tireH * 0.45f))
        drawCircle(rotorColor, 3.8f * s, Offset(rightX, y + tireH * 0.45f))
    }

    private fun DrawScope.drawExposedFormulaSlick(x: Float, y: Float, tireW: Float, tireH: Float, s: Float, isGlowing: Boolean = false) {
        drawRoundRect(Color(0xFF020617), Offset(x - tireW * 0.5f, y), Size(tireW, tireH), CornerRadius(5f * s, 5f * s))
        // Yellow Pirelli Sidewall Ring
        val ringColor = if (isGlowing) Color(0xFFFF5722) else Color(0xFFEAB308)
        drawRoundRect(ringColor, Offset(x - tireW * 0.5f + 1f * s, y + 2f * s), Size(tireW - 2f * s, tireH - 4f * s), CornerRadius(4f * s, 4f * s), style = Stroke(width = 1.5f * s))
    }

    private fun DrawScope.drawMotorcycleSlick(x: Float, y: Float, tireW: Float, tireH: Float, s: Float, isGlowing: Boolean = false) {
        drawRoundRect(Color(0xFF0F172A), Offset(x - tireW * 0.5f, y), Size(tireW, tireH), CornerRadius(6f * s, 6f * s))
        // Directional Tread Grooves
        for (i in -1..1) {
            drawLine(Color(0xFF334155), Offset(x - 5f * s, y + tireH * 0.35f + i * 8f * s), Offset(x + 5f * s, y + tireH * 0.45f + i * 8f * s), strokeWidth = 1.8f * s)
        }
        if (isGlowing) {
            // Hot rear tire contact patch glow
            drawCircle(Color(0x55FF5722), 6f * s, Offset(x, y + tireH * 0.70f))
        }
    }

    private fun DrawScope.drawExhaustPipes(centerX: Float, y: Float, width: Float, s: Float, isGlowing: Boolean = false) {
        val halfW = width * 0.5f
        drawCircle(Color(0xFF334155), 4.5f * s, Offset(centerX - halfW * 0.45f, y))
        drawCircle(Color(0xFF334155), 4.5f * s, Offset(centerX + halfW * 0.45f, y))
        // Titanium Heat Blueing Rim
        val rimColor = if (isGlowing) Color(0xFFFF9100) else Color(0xFF38BDF8)
        drawCircle(rimColor, 4.5f * s, Offset(centerX - halfW * 0.45f, y), style = Stroke(width = 1.2f * s))
        drawCircle(rimColor, 4.5f * s, Offset(centerX + halfW * 0.45f, y), style = Stroke(width = 1.2f * s))
        if (isGlowing) {
            drawCircle(Color(0xFFFFEA00), 2.5f * s, Offset(centerX - halfW * 0.45f, y + 4f * s))
            drawCircle(Color(0xFFFFEA00), 2.5f * s, Offset(centerX + halfW * 0.45f, y + 4f * s))
        }
    }
}
