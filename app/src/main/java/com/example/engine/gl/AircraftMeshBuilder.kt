package com.example.engine.gl

import android.opengl.GLES20
import android.opengl.Matrix
import com.example.model.Aircraft
import com.example.model.AircraftAirframeStyle
import com.example.model.AircraftCategory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class PropMount(
    val offsetX: Float,
    val offsetY: Float,
    val offsetZ: Float,
    val radius: Float
)

data class CpuAircraftModel(
    val aircraftId: String,
    val bodyMesh: CpuMeshData,
    val gearMesh: CpuMeshData,
    val emissiveMesh: CpuMeshData,
    val propMesh: CpuMeshData?,
    val propMounts: List<PropMount>,
    val showroomScale: Float,
    val engineGlowZ: Float,
    val engineGlowPositions: List<FloatArray>
)

class GpuAircraftModel(
    val aircraftId: String,
    val showroomScale: Float,
    val bodyVbo: Int,
    val bodyIbo: Int,
    val bodyIndexCount: Int,
    val gearVbo: Int,
    val gearIbo: Int,
    val gearIndexCount: Int,
    val emissiveVbo: Int,
    val emissiveIbo: Int,
    val emissiveIndexCount: Int,
    val propVbo: Int,
    val propIbo: Int,
    val propIndexCount: Int,
    val propMounts: List<PropMount>
) {
    fun release() {
        val ids = IntArray(8)
        var n = 0
        if (bodyVbo != 0) ids[n++] = bodyVbo
        if (bodyIbo != 0) ids[n++] = bodyIbo
        if (gearVbo != 0) ids[n++] = gearVbo
        if (gearIbo != 0) ids[n++] = gearIbo
        if (emissiveVbo != 0) ids[n++] = emissiveVbo
        if (emissiveIbo != 0) ids[n++] = emissiveIbo
        if (propVbo != 0) ids[n++] = propVbo
        if (propIbo != 0) ids[n++] = propIbo
        if (n > 0) {
            GLES20.glDeleteBuffers(n, ids, 0)
        }
    }
}

/**
 * Procedural OpenGL ES 2.0 3D aircraft builder & drawer.
 * Generates detailed category- and style-accurate airframes in metric world scale (+Z = nose forward, +Y = up),
 * with normalized showroom scaling so everything from ultralight biplanes to 68m quadjets inspects crisply.
 * Only 1 active GpuAircraftModel is held in GPU memory at a time.
 */
object AircraftMeshBuilder {

    fun buildCpuModel(aircraft: Aircraft): CpuAircraftModel {
        val body = MeshBuilder(1600, 3200)
        val gear = MeshBuilder(420, 840)
        val emissive = MeshBuilder(320, 640)

        val pr = aircraft.primaryColor.red
        val pg = aircraft.primaryColor.green
        val pb = aircraft.primaryColor.blue
        val sr = aircraft.secondaryColor.red
        val sg = aircraft.secondaryColor.green
        val sb = aircraft.secondaryColor.blue
        val ar = aircraft.accentColor.red
        val ag = aircraft.accentColor.green
        val ab = aircraft.accentColor.blue

        val halfSpan = aircraft.wingspanM * 0.5f
        val halfLen = aircraft.lengthM * 0.5f
        val fuseRad = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT -> (aircraft.lengthM * 0.085f).coerceIn(0.42f, 0.72f)
            AircraftCategory.TURBOPROP_BIZJET -> (aircraft.lengthM * 0.072f).coerceIn(0.68f, 1.25f)
            AircraftCategory.NON_COMBAT_JET -> (aircraft.lengthM * 0.062f).coerceIn(0.65f, 1.05f)
            AircraftCategory.PASSENGER_CARGO -> (aircraft.lengthM * 0.066f).coerceIn(1.65f, 3.85f)
        }

        val matPaint = 0.48f
        val matMetal = 0.85f
        val matGlass = 0.90f
        val matEmissive = 1.85f

        // 1. Sculpted Lofted Fuselage (nose at +halfLen, tail at -halfLen)
        val noseZ = halfLen
        val tailZ = -halfLen
        val stations = when (aircraft.style) {
            AircraftAirframeStyle.OPEN_BIPLANE,
            AircraftAirframeStyle.AEROBATIC_MONOPLANE,
            AircraftAirframeStyle.HIGH_WING_STOL -> arrayOf(
                floatArrayOf(1.00f, 0.22f, 0.22f, 0.0f),
                floatArrayOf(0.84f, 0.76f, 0.74f, 0.02f),
                floatArrayOf(0.45f, 1.00f, 0.98f, 0.04f),
                floatArrayOf(0.05f, 0.96f, 0.95f, 0.02f),
                floatArrayOf(-0.48f, 0.68f, 0.72f, 0.05f),
                floatArrayOf(-0.96f, 0.28f, 0.34f, 0.12f)
            )
            AircraftAirframeStyle.STEALTH_TECH_JET,
            AircraftAirframeStyle.DELTA_DEMO_JET,
            AircraftAirframeStyle.FORWARD_SWEPT_PROTOTYPE,
            AircraftAirframeStyle.TWIN_TAIL_JET_TRAINER -> arrayOf(
                floatArrayOf(1.00f, 0.14f, 0.12f, -0.05f),
                floatArrayOf(0.76f, 0.72f, 0.56f, 0.02f),
                floatArrayOf(0.32f, 1.08f, 0.84f, 0.05f),
                floatArrayOf(-0.18f, 1.04f, 0.82f, 0.04f),
                floatArrayOf(-0.68f, 0.82f, 0.66f, 0.06f),
                floatArrayOf(-1.00f, 0.58f, 0.46f, 0.08f)
            )
            AircraftAirframeStyle.WIDEBODY_TWINJET,
            AircraftAirframeStyle.QUAD_JET_AIRLINER,
            AircraftAirframeStyle.REGIONAL_AIRLINER,
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> arrayOf(
                floatArrayOf(1.00f, 0.16f, 0.15f, -0.22f),
                floatArrayOf(0.88f, 0.72f, 0.68f, -0.04f),
                floatArrayOf(0.65f, 0.98f, 1.02f, 0.03f),
                floatArrayOf(0.00f, 1.00f, 1.02f, 0.04f),
                floatArrayOf(-0.55f, 0.92f, 0.95f, 0.10f),
                floatArrayOf(-0.98f, 0.36f, 0.42f, 0.42f)
            )
            else -> arrayOf(
                floatArrayOf(1.00f, 0.18f, 0.17f, -0.10f),
                floatArrayOf(0.80f, 0.82f, 0.78f, 0.00f),
                floatArrayOf(0.35f, 1.00f, 1.00f, 0.03f),
                floatArrayOf(-0.15f, 0.96f, 0.96f, 0.04f),
                floatArrayOf(-0.65f, 0.68f, 0.72f, 0.12f),
                floatArrayOf(-1.00f, 0.28f, 0.32f, 0.24f)
            )
        }

        val sides = if (aircraft.style == AircraftAirframeStyle.STEALTH_TECH_JET) 6 else 10
        addLoftedTube(
            mb = body,
            stations = stations,
            halfLen = halfLen,
            rxBase = fuseRad,
            ryBase = fuseRad,
            sides = sides,
            pr = pr, pg = pg, pb = pb,
            sr = sr, sg = sg, sb = sb,
            matMode = matPaint
        )

        // Cockpit Canopy / Flight Deck Windshield
        val cockpitZ = when (aircraft.category) {
            AircraftCategory.PASSENGER_CARGO -> halfLen * 0.78f
            AircraftCategory.NON_COMBAT_JET -> halfLen * 0.32f
            AircraftCategory.TURBOPROP_BIZJET -> halfLen * 0.46f
            AircraftCategory.AEROBATIC_LIGHT -> halfLen * 0.05f
        }
        val cockpitY = fuseRad * if (aircraft.category == AircraftCategory.PASSENGER_CARGO) 0.52f else 0.78f
        val cockpitLen = (aircraft.lengthM * 0.14f).coerceIn(0.9f, 3.8f)
        val cockpitW = fuseRad * 0.56f
        val cockpitH = fuseRad * if (aircraft.category == AircraftCategory.NON_COMBAT_JET) 0.52f else 0.40f
        addCanopyBubble(body, cockpitZ, cockpitY, cockpitW, cockpitH, cockpitLen, matGlass)

        // Accent racing stripe along fuselage sides
        body.addBox(
            cx = 0f, cy = fuseRad * 0.08f, cz = 0f,
            hx = fuseRad * 0.99f, hy = fuseRad * 0.14f, hz = halfLen * 0.68f,
            r = ar, g = ag, b = ab, matMode = matPaint
        )

        // 2. Main Wings (swept / forward-swept / delta / biplane / high-wing)
        val wingY = when (aircraft.style) {
            AircraftAirframeStyle.HIGH_WING_STOL,
            AircraftAirframeStyle.TWIN_BOOM_UTILITY,
            AircraftAirframeStyle.REGIONAL_TURBOPROP,
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> fuseRad * 0.76f
            AircraftAirframeStyle.OPEN_BIPLANE -> -fuseRad * 0.42f
            AircraftAirframeStyle.AEROBATIC_MONOPLANE -> 0.0f
            else -> -fuseRad * 0.28f
        }
        val wingRootZ = when (aircraft.category) {
            AircraftCategory.PASSENGER_CARGO -> halfLen * 0.06f
            AircraftCategory.NON_COMBAT_JET -> -halfLen * 0.08f
            else -> halfLen * 0.14f
        }
        val rootChord = (aircraft.lengthM * 0.26f).coerceIn(1.35f, 11.5f)
        val tipChord = when (aircraft.style) {
            AircraftAirframeStyle.DELTA_DEMO_JET -> rootChord * 0.22f
            AircraftAirframeStyle.HIGH_WING_STOL,
            AircraftAirframeStyle.OPEN_BIPLANE -> rootChord * 0.88f
            else -> rootChord * 0.42f
        }
        val sweepBackZ = when (aircraft.style) {
            AircraftAirframeStyle.FORWARD_SWEPT_PROTOTYPE -> -halfSpan * 0.34f
            AircraftAirframeStyle.DELTA_DEMO_JET -> halfSpan * 0.85f
            AircraftAirframeStyle.SWEPT_BIZJET,
            AircraftAirframeStyle.LONG_RANGE_BIZJET,
            AircraftAirframeStyle.STEALTH_TECH_JET,
            AircraftAirframeStyle.WIDEBODY_TWINJET,
            AircraftAirframeStyle.QUAD_JET_AIRLINER -> halfSpan * 0.42f
            AircraftAirframeStyle.TWIN_TAIL_JET_TRAINER,
            AircraftAirframeStyle.REGIONAL_AIRLINER,
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> halfSpan * 0.30f
            else -> halfSpan * 0.06f
        }
        val dihedralY = when (aircraft.style) {
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> -halfSpan * 0.05f
            AircraftAirframeStyle.HIGH_WING_STOL -> halfSpan * 0.03f
            AircraftAirframeStyle.REGIONAL_AIRLINER,
            AircraftAirframeStyle.WIDEBODY_TWINJET,
            AircraftAirframeStyle.QUAD_JET_AIRLINER -> halfSpan * 0.07f
            else -> halfSpan * 0.04f
        }
        val wingThick = (rootChord * 0.09f).coerceIn(0.11f, 0.72f)

        // Left & Right Main Wings
        addSweptWingHalf(
            mb = body, sideSign = 1f,
            rootX = fuseRad * 0.45f, rootY = wingY, rootZ = wingRootZ,
            tipX = halfSpan, tipY = wingY + dihedralY, tipZ = wingRootZ - sweepBackZ,
            rootChord = rootChord, tipChord = tipChord, thick = wingThick,
            r = pr, g = pg, b = pb, accentR = ar, accentG = ag, accentB = ab, matMode = matPaint
        )
        addSweptWingHalf(
            mb = body, sideSign = -1f,
            rootX = fuseRad * 0.45f, rootY = wingY, rootZ = wingRootZ,
            tipX = halfSpan, tipY = wingY + dihedralY, tipZ = wingRootZ - sweepBackZ,
            rootChord = rootChord, tipChord = tipChord, thick = wingThick,
            r = pr, g = pg, b = pb, accentR = ar, accentG = ag, accentB = ab, matMode = matPaint
        )

        // Biplane Upper Wing + Struts
        if (aircraft.style == AircraftAirframeStyle.OPEN_BIPLANE) {
            val upperY = fuseRad * 1.48f
            addSweptWingHalf(
                mb = body, sideSign = 1f,
                rootX = 0f, rootY = upperY, rootZ = wingRootZ + 0.25f,
                tipX = halfSpan * 1.02f, tipY = upperY + 0.14f, tipZ = wingRootZ + 0.08f,
                rootChord = rootChord * 0.92f, tipChord = tipChord * 0.90f, thick = wingThick * 0.9f,
                r = sr, g = sg, b = sb, accentR = ar, accentG = ag, accentB = ab, matMode = matPaint
            )
            addSweptWingHalf(
                mb = body, sideSign = -1f,
                rootX = 0f, rootY = upperY, rootZ = wingRootZ + 0.25f,
                tipX = halfSpan * 1.02f, tipY = upperY + 0.14f, tipZ = wingRootZ + 0.08f,
                rootChord = rootChord * 0.92f, tipChord = tipChord * 0.90f, thick = wingThick * 0.9f,
                r = sr, g = sg, b = sb, accentR = ar, accentG = ag, accentB = ab, matMode = matPaint
            )
            // Interplane struts
            val strutX = halfSpan * 0.62f
            body.addBox(strutX, (wingY + upperY) * 0.5f, wingRootZ, 0.06f, (upperY - wingY) * 0.5f, 0.08f, 0.25f, 0.27f, 0.30f, matMetal)
            body.addBox(-strutX, (wingY + upperY) * 0.5f, wingRootZ, 0.06f, (upperY - wingY) * 0.5f, 0.08f, 0.25f, 0.27f, 0.30f, matMetal)
        }

        // Wingtip navigation strobes (red port = +X or left, green starboard = -X or right; remember +Z forward, Up=+Y -> Right=(-1,0,0) in OpenGL or +X left)
        val tipLightZ = wingRootZ - sweepBackZ
        val tipLightY = wingY + dihedralY
        val navSize = (aircraft.wingspanM * 0.015f).coerceIn(0.10f, 0.42f)
        // Left wingtip (+X in local right-handed with +Z forward? Let's place red on +X and green on -X)
        emissive.addBox(halfSpan, tipLightY, tipLightZ, navSize, navSize, navSize * 1.3f, 1.0f, 0.15f, 0.15f, matEmissive)
        emissive.addBox(-halfSpan, tipLightY, tipLightZ, navSize, navSize, navSize * 1.3f, 0.15f, 1.0f, 0.35f, matEmissive)

        // Winglets / tip fences on swept-wing and transport airframes (low-cost high-detail silhouette cue)
        val hasWinglets = when (aircraft.style) {
            AircraftAirframeStyle.SWEPT_BIZJET,
            AircraftAirframeStyle.LONG_RANGE_BIZJET,
            AircraftAirframeStyle.REGIONAL_AIRLINER,
            AircraftAirframeStyle.WIDEBODY_TWINJET,
            AircraftAirframeStyle.QUAD_JET_AIRLINER,
            AircraftAirframeStyle.REGIONAL_TURBOPROP,
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER,
            AircraftAirframeStyle.TWIN_TAIL_JET_TRAINER,
            AircraftAirframeStyle.FORWARD_SWEPT_PROTOTYPE -> true
            else -> false
        }
        if (hasWinglets) {
            val wingletH = (aircraft.wingspanM * 0.046f).coerceIn(0.30f, 2.35f)
            val wingletChord = (tipChord * 0.72f).coerceIn(0.24f, 2.6f)
            for (sign in intArrayOf(-1, 1)) {
                addVerticalFin(
                    body,
                    sign * halfSpan, tipLightY, tipLightZ + wingletChord * 0.15f,
                    wingletH, wingletChord, sign * 0.20f,
                    ar, ag, ab, matPaint
                )
            }
        }

        // Airliner cabin window strip and cargo door panel
        if (aircraft.category == AircraftCategory.PASSENGER_CARGO) {
            val winMat = matGlass * 0.85f
            val windowCount = if (aircraft.lengthM > 30f) 10 else 7
            for (i in 0 until windowCount) {
                val wz = halfLen * (0.44f - i * (0.80f / (windowCount - 1)))
                for (sign in floatArrayOf(-1f, 1f)) {
                    body.addBox(
                        sign * fuseRad * 0.985f, fuseRad * 0.28f, wz,
                        0.032f, fuseRad * 0.058f, halfLen * 0.018f,
                        0.070f, 0.105f, 0.155f, winMat
                    )
                }
            }
            if (aircraft.style == AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER) {
                for (sign in floatArrayOf(-1f, 1f)) {
                    body.addBox(
                        sign * fuseRad * 0.975f, -fuseRad * 0.08f, -halfLen * 0.02f,
                        0.04f, fuseRad * 0.22f, halfLen * 0.13f,
                        0.80f, 0.83f, 0.88f, matMetal
                    )
                }
            }
        }

        // Side intake trunks for fighter/trainer/demo jets that do not use podded nacelles
        val usesPoddedEngines = aircraft.style == AircraftAirframeStyle.SWEPT_BIZJET ||
            aircraft.style == AircraftAirframeStyle.LONG_RANGE_BIZJET ||
            aircraft.category == AircraftCategory.PASSENGER_CARGO
        if (aircraft.category == AircraftCategory.NON_COMBAT_JET && !usesPoddedEngines) {
            for (sign in floatArrayOf(-1f, 1f)) {
                val ix = sign * fuseRad * 0.68f
                body.addBox(
                    ix, -fuseRad * 0.08f, halfLen * 0.20f,
                    fuseRad * 0.24f, fuseRad * 0.22f, halfLen * 0.18f,
                    sr * 0.9f, sg * 0.9f, sb * 0.9f, matMetal
                )
                body.addBox(
                    ix, -fuseRad * 0.08f, halfLen * 0.385f,
                    fuseRad * 0.25f, fuseRad * 0.23f, halfLen * 0.018f,
                    0.06f, 0.07f, 0.09f, matMetal
                )
                body.addBox(
                    ix, -fuseRad * 0.08f, halfLen * 0.405f,
                    fuseRad * 0.20f, fuseRad * 0.18f, halfLen * 0.012f,
                    0.015f, 0.018f, 0.025f, matGlass
                )
            }
        }

        // Dorsal VHF antenna, belly transponder fin and pitot probes (always cheap, add crisp scale detail)
        body.addBox(0f, fuseRad * 0.98f + fuseRad * 0.14f, -halfLen * 0.28f, 0.05f, fuseRad * 0.16f, halfLen * 0.030f, sr, sg, sb, matPaint)
        body.addBox(0f, -fuseRad * 0.96f - fuseRad * 0.08f, halfLen * 0.08f, 0.04f, fuseRad * 0.10f, halfLen * 0.028f, sr, sg, sb, matMetal)
        if (aircraft.category != AircraftCategory.PASSENGER_CARGO) {
            for (sign in floatArrayOf(-1f, 1f)) {
                body.addBox(
                    sign * fuseRad * 0.36f, -fuseRad * 0.06f, noseZ - halfLen * 0.055f,
                    0.028f, 0.028f, halfLen * 0.055f,
                    0.72f, 0.75f, 0.80f, matMetal
                )
            }
        }

        // 3. Empennage (Vertical & Horizontal Tail)
        val tailH = (aircraft.lengthM * 0.16f).coerceIn(1.05f, 8.8f)
        val tailSpan = (halfSpan * 0.38f).coerceIn(1.25f, 10.5f)
        val tailRootZ = tailZ + (aircraft.lengthM * 0.12f).coerceIn(0.8f, 5.5f)
        val tailBaseY = fuseRad * 0.28f

        when (aircraft.style) {
            AircraftAirframeStyle.TWIN_TAIL_JET_TRAINER,
            AircraftAirframeStyle.STEALTH_TECH_JET -> {
                // Twin canted vertical stabilizers
                val cantX = fuseRad * 0.72f
                addVerticalFin(body, cantX, tailBaseY, tailRootZ, tailH * 0.85f, rootChord * 0.65f, 0.24f, sr, sg, sb, matPaint)
                addVerticalFin(body, -cantX, tailBaseY, tailRootZ, tailH * 0.85f, rootChord * 0.65f, -0.24f, sr, sg, sb, matPaint)
                addSweptWingHalf(body, 1f, fuseRad * 0.4f, tailBaseY, tailRootZ, tailSpan, tailBaseY, tailRootZ - tailSpan * 0.4f, rootChord * 0.48f, rootChord * 0.22f, wingThick * 0.65f, pr, pg, pb, ar, ag, ab, matPaint)
                addSweptWingHalf(body, -1f, fuseRad * 0.4f, tailBaseY, tailRootZ, tailSpan, tailBaseY, tailRootZ - tailSpan * 0.4f, rootChord * 0.48f, rootChord * 0.22f, wingThick * 0.65f, pr, pg, pb, ar, ag, ab, matPaint)
            }
            AircraftAirframeStyle.TWIN_BOOM_UTILITY -> {
                val boomX = halfSpan * 0.32f
                body.addBox(boomX, wingY * 0.8f, tailZ * 0.35f, fuseRad * 0.22f, fuseRad * 0.22f, halfLen * 0.60f, sr, sg, sb, matPaint)
                body.addBox(-boomX, wingY * 0.8f, tailZ * 0.35f, fuseRad * 0.22f, fuseRad * 0.22f, halfLen * 0.60f, sr, sg, sb, matPaint)
                addVerticalFin(body, boomX, wingY * 0.8f, tailRootZ, tailH * 0.78f, rootChord * 0.55f, 0f, ar, ag, ab, matPaint)
                addVerticalFin(body, -boomX, wingY * 0.8f, tailRootZ, tailH * 0.78f, rootChord * 0.55f, 0f, ar, ag, ab, matPaint)
                body.addBox(0f, wingY * 0.8f + tailH * 0.68f, tailRootZ - 0.3f, boomX + 0.35f, 0.08f, rootChord * 0.26f, pr, pg, pb, matPaint)
            }
            AircraftAirframeStyle.REGIONAL_TURBOPROP,
            AircraftAirframeStyle.SWEPT_BIZJET,
            AircraftAirframeStyle.LONG_RANGE_BIZJET,
            AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> {
                // High T-tail
                addVerticalFin(body, 0f, tailBaseY, tailRootZ, tailH, rootChord * 0.72f, 0f, sr, sg, sb, matPaint)
                val tTailY = tailBaseY + tailH * 0.92f
                val tTailZ = tailRootZ - tailH * 0.42f
                addSweptWingHalf(body, 1f, 0.05f, tTailY, tTailZ, tailSpan, tTailY - 0.1f, tTailZ - tailSpan * 0.35f, rootChord * 0.45f, rootChord * 0.22f, wingThick * 0.65f, pr, pg, pb, ar, ag, ab, matPaint)
                addSweptWingHalf(body, -1f, 0.05f, tTailY, tTailZ, tailSpan, tTailY - 0.1f, tTailZ - tailSpan * 0.35f, rootChord * 0.45f, rootChord * 0.22f, wingThick * 0.65f, pr, pg, pb, ar, ag, ab, matPaint)
            }
            else -> {
                // Conventional central vertical fin + low/mid horizontal stabilizer
                addVerticalFin(body, 0f, tailBaseY, tailRootZ, tailH, rootChord * 0.68f, 0f, ar, ag, ab, matPaint)
                val hSweep = if (aircraft.category == AircraftCategory.AEROBATIC_LIGHT) 0.12f else 0.38f
                addSweptWingHalf(body, 1f, fuseRad * 0.2f, tailBaseY, tailRootZ, tailSpan, tailBaseY + 0.08f, tailRootZ - tailSpan * hSweep, rootChord * 0.48f, rootChord * 0.24f, wingThick * 0.65f, sr, sg, sb, ar, ag, ab, matPaint)
                addSweptWingHalf(body, -1f, fuseRad * 0.2f, tailBaseY, tailRootZ, tailSpan, tailBaseY + 0.08f, tailRootZ - tailSpan * hSweep, rootChord * 0.48f, rootChord * 0.24f, wingThick * 0.65f, sr, sg, sb, ar, ag, ab, matPaint)
            }
        }

        // 4. Engines, Nacelles, Exhausts & Propellers
        val propMounts = ArrayList<PropMount>(2)
        val engineGlows = ArrayList<FloatArray>(4)

        if (aircraft.isPropeller) {
            val propRadius = (aircraft.wingspanM * 0.125f).coerceIn(0.85f, 1.85f)
            if (aircraft.engineCount == 1) {
                val nosePropZ = if (aircraft.style == AircraftAirframeStyle.TWIN_BOOM_UTILITY) -halfLen * 0.42f else noseZ + 0.14f
                body.addBox(0f, 0.02f, nosePropZ, fuseRad * 0.22f, fuseRad * 0.22f, 0.24f, ar, ag, ab, matMetal)
                propMounts.add(PropMount(0f, 0.02f, nosePropZ + 0.18f, propRadius))
            } else {
                val engX = halfSpan * 0.34f
                val engY = wingY - fuseRad * 0.10f
                val engZ = wingRootZ + rootChord * 0.42f
                for (sign in intArrayOf(-1, 1)) {
                    val nx = sign * engX
                    body.addBox(nx, engY, engZ, fuseRad * 0.42f, fuseRad * 0.42f, rootChord * 0.48f, sr, sg, sb, matMetal)
                    propMounts.add(PropMount(nx, engY, engZ + rootChord * 0.50f, propRadius * 0.85f))
                }
            }
        } else {
            // Jet nacelles / afterburners
            when {
                aircraft.style == AircraftAirframeStyle.SWEPT_BIZJET || aircraft.style == AircraftAirframeStyle.LONG_RANGE_BIZJET -> {
                    val engX = fuseRad * 1.28f
                    val engY = fuseRad * 0.35f
                    val engZ = -halfLen * 0.46f
                    val engR = fuseRad * 0.42f
                    val engL = halfLen * 0.24f
                    for (sign in intArrayOf(-1, 1)) {
                        body.addBox(sign * engX, engY, engZ, engR, engR, engL, 0.22f, 0.25f, 0.30f, matMetal)
                        emissive.addBox(sign * engX, engY, engZ - engL, engR * 0.65f, engR * 0.65f, 0.16f, 0.25f, 0.72f, 1.0f, matEmissive)
                        engineGlows.add(floatArrayOf(sign * engX, engY, engZ - engL))
                    }
                }
                aircraft.category == AircraftCategory.PASSENGER_CARGO -> {
                    val podOffsets = if (aircraft.engineCount >= 4) floatArrayOf(0.32f, 0.58f) else floatArrayOf(0.34f)
                    for (frac in podOffsets) {
                        val ex = halfSpan * frac
                        val ez = wingRootZ - ex * 0.28f + rootChord * 0.24f
                        val ey = wingY - fuseRad * 0.42f
                        val er = fuseRad * 0.38f
                        val el = er * 2.15f
                        for (sign in intArrayOf(-1, 1)) {
                            body.addBox(sign * ex, ey, ez, er, er, el, 0.82f, 0.85f, 0.90f, matMetal)
                            body.addBox(sign * ex, ey, ez + el * 0.75f, er * 1.03f, er * 1.03f, el * 0.25f, 0.20f, 0.24f, 0.30f, matMetal)
                            emissive.addBox(sign * ex, ey, ez - el, er * 0.68f, er * 0.68f, 0.18f, 0.95f, 0.52f, 0.18f, matEmissive)
                            engineGlows.add(floatArrayOf(sign * ex, ey, ez - el))
                        }
                    }
                }
                else -> {
                    // Non-combat jet tailpipe exhaust(s)
                    val nozzleSpread = if (aircraft.engineCount >= 2) fuseRad * 0.44f else 0f
                    val nozzleR = fuseRad * (if (aircraft.engineCount >= 2) 0.34f else 0.46f)
                    if (nozzleSpread > 0f) {
                        for (sign in intArrayOf(-1, 1)) {
                            body.addBox(sign * nozzleSpread, 0.05f, tailZ + 0.1f, nozzleR, nozzleR, 0.65f, 0.18f, 0.20f, 0.25f, matMetal)
                            emissive.addBox(sign * nozzleSpread, 0.05f, tailZ - 0.55f, nozzleR * 0.74f, nozzleR * 0.74f, 0.24f, 0.30f, 0.78f, 1.0f, matEmissive)
                            engineGlows.add(floatArrayOf(sign * nozzleSpread, 0.05f, tailZ - 0.55f))
                        }
                    } else {
                        body.addBox(0f, 0.05f, tailZ + 0.1f, nozzleR, nozzleR, 0.65f, 0.18f, 0.20f, 0.25f, matMetal)
                        emissive.addBox(0f, 0.05f, tailZ - 0.55f, nozzleR * 0.74f, nozzleR * 0.74f, 0.24f, 0.30f, 0.78f, 1.0f, matEmissive)
                        engineGlows.add(floatArrayOf(0f, 0.05f, tailZ - 0.55f))
                    }
                }
            }
        }

        // 5. Retractable / Fixed Tricycle or Taildragger Landing Gear
        val gearDropY = (fuseRad * 1.48f).coerceIn(0.65f, 3.8f)
        val wheelR = (gearDropY * 0.24f).coerceIn(0.22f, 0.92f)
        val mainGearX = (halfSpan * 0.22f).coerceIn(fuseRad * 1.15f, halfSpan * 0.32f)
        val mainGearZ = wingRootZ - rootChord * 0.15f
        val noseGearZ = halfLen * 0.64f
        val strutHalfW = (wheelR * 0.22f).coerceIn(0.05f, 0.26f)

        // Main left & right gear struts + dark tires
        for (sign in intArrayOf(-1, 1)) {
            gear.addBox(sign * mainGearX, -gearDropY * 0.52f, mainGearZ, strutHalfW, gearDropY * 0.50f, strutHalfW, 0.62f, 0.65f, 0.70f, matMetal)
            gear.addBox(sign * mainGearX, -gearDropY, mainGearZ, wheelR * 0.45f, wheelR, wheelR, 0.12f, 0.13f, 0.15f, 0.15f)
        }
        // Nose wheel
        gear.addBox(0f, -gearDropY * 0.52f, noseGearZ, strutHalfW * 0.85f, gearDropY * 0.50f, strutHalfW * 0.85f, 0.62f, 0.65f, 0.70f, matMetal)
        gear.addBox(0f, -gearDropY, noseGearZ, wheelR * 0.38f, wheelR * 0.85f, wheelR * 0.85f, 0.12f, 0.13f, 0.15f, 0.15f)

        // Propeller disc / crossed blades mesh centered at origin
        val propCpu = if (propMounts.isNotEmpty()) {
            val pbMesh = MeshBuilder(96, 192)
            val rProp = propMounts[0].radius
            pbMesh.addBox(0f, 0f, 0f, rProp, rProp * 0.09f, 0.04f, 0.16f, 0.18f, 0.22f, matMetal)
            pbMesh.addBox(0f, 0f, 0f, rProp * 0.09f, rProp, 0.04f, 0.16f, 0.18f, 0.22f, matMetal)
            pbMesh.addBox(0f, 0f, 0.06f, rProp * 0.12f, rProp * 0.12f, 0.14f, ar, ag, ab, matMetal)
            pbMesh.build()
        } else null

        val maxDim = maxOf(aircraft.wingspanM, aircraft.lengthM).coerceAtLeast(6f)
        val showroomScale = (4.85f / maxDim).coerceIn(0.065f, 0.56f)

        return CpuAircraftModel(
            aircraftId = aircraft.id,
            bodyMesh = body.build(),
            gearMesh = gear.build(),
            emissiveMesh = emissive.build(),
            propMesh = propCpu,
            propMounts = propMounts,
            showroomScale = showroomScale,
            engineGlowZ = tailZ,
            engineGlowPositions = engineGlows
        )
    }

    fun uploadToGpu(aircraft: Aircraft): GpuAircraftModel {
        val cpu = buildCpuModel(aircraft)
        val (bV, bI) = uploadMesh(cpu.bodyMesh)
        val (gV, gI) = uploadMesh(cpu.gearMesh)
        val (eV, eI) = uploadMesh(cpu.emissiveMesh)
        var pV = 0
        var pI = 0
        var pCount = 0
        cpu.propMesh?.let { pm ->
            val pair = uploadMesh(pm)
            pV = pair.first
            pI = pair.second
            pCount = pm.indexCount
        }
        return GpuAircraftModel(
            aircraftId = cpu.aircraftId,
            showroomScale = cpu.showroomScale,
            bodyVbo = bV, bodyIbo = bI, bodyIndexCount = cpu.bodyMesh.indexCount,
            gearVbo = gV, gearIbo = gI, gearIndexCount = cpu.gearMesh.indexCount,
            emissiveVbo = eV, emissiveIbo = eI, emissiveIndexCount = cpu.emissiveMesh.indexCount,
            propVbo = pV, propIbo = pI, propIndexCount = pCount,
            propMounts = cpu.propMounts
        )
    }

    private fun uploadMesh(cpu: CpuMeshData): Pair<Int, Int> {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return ids[0] to ids[1]
    }

    private fun addLoftedTube(
        mb: MeshBuilder,
        stations: Array<FloatArray>,
        halfLen: Float,
        rxBase: Float,
        ryBase: Float,
        sides: Int,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        matMode: Float
    ) {
        val ringVerts = ArrayList<IntArray>(stations.size)
        val step = (2.0 * PI / sides).toFloat()
        for (st in stations) {
            val z = st[0] * halfLen
            val rx = st[1] * rxBase
            val ry = st[2] * ryBase
            val yOff = st[3] * ryBase
            val ring = IntArray(sides + 1)
            for (i in 0..sides) {
                val a = i * step
                val nx = cos(a)
                val ny = sin(a)
                val vx = nx * rx
                val vy = ny * ry + yOff
                // Lower belly uses secondary color, upper fuselage uses primary color
                val useSec = ny < -0.15f
                val r = if (useSec) sr else pr
                val g = if (useSec) sg else pg
                val b = if (useSec) sb else pb
                ring[i] = mb.addVertex(vx, vy, z, nx, ny, 0f, i / sides.toFloat(), 0.5f, r, g, b, matMode)
            }
            ringVerts.add(ring)
        }
        for (sIdx in 0 until ringVerts.size - 1) {
            val r0 = ringVerts[sIdx]
            val r1 = ringVerts[sIdx + 1]
            for (i in 0 until sides) {
                // Stations ordered front (+Z) -> back (-Z), outward CCW winding
                mb.addTriangle(r0[i], r0[i + 1], r1[i])
                mb.addTriangle(r0[i + 1], r1[i + 1], r1[i])
            }
        }
    }

    private fun addCanopyBubble(
        mb: MeshBuilder,
        cz: Float, cy: Float,
        hx: Float, hy: Float, hz: Float,
        matMode: Float
    ) {
        mb.addBox(0f, cy, cz, hx, hy, hz, 0.14f, 0.34f, 0.58f, matMode, topR = 0.24f, topG = 0.56f, topB = 0.88f)
    }

    private fun addSweptWingHalf(
        mb: MeshBuilder,
        sideSign: Float,
        rootX: Float, rootY: Float, rootZ: Float,
        tipX: Float, tipY: Float, tipZ: Float,
        rootChord: Float, tipChord: Float, thick: Float,
        r: Float, g: Float, b: Float,
        accentR: Float, accentG: Float, accentB: Float,
        matMode: Float
    ) {
        val rx = sideSign * rootX
        val tx = sideSign * tipX
        val rLeZ = rootZ + rootChord * 0.5f
        val rTeZ = rootZ - rootChord * 0.5f
        val tLeZ = tipZ + tipChord * 0.5f
        val tTeZ = tipZ - tipChord * 0.5f
        val halfT = thick * 0.5f

        val dX = tx - rx
        val dY = tipY - rootY
        val wLen = sqrt(dX * dX + dY * dY).coerceAtLeast(1e-4f)
        val ny = abs(dX) / wLen
        val nx = -sideSign * (dY / wLen)

        if (sideSign > 0f) {
            // Top surface (+X side)
            mb.addQuad(
                rx, rootY + halfT, rLeZ, 0f, 0f,
                tx, tipY + halfT * 0.6f, tLeZ, 1f, 0f,
                tx, tipY + halfT * 0.6f, tTeZ, 1f, 1f,
                rx, rootY + halfT, rTeZ, 0f, 1f,
                nx, ny, 0f, r, g, b, matMode
            )
            // Bottom surface
            mb.addQuad(
                rx, rootY - halfT, rTeZ, 0f, 1f,
                tx, tipY - halfT * 0.6f, tTeZ, 1f, 1f,
                tx, tipY - halfT * 0.6f, tLeZ, 1f, 0f,
                rx, rootY - halfT, rLeZ, 0f, 0f,
                -nx, -ny, 0f, r * 0.78f, g * 0.78f, b * 0.78f, matMode
            )
        } else {
            // Top surface (-X side)
            mb.addQuad(
                tx, tipY + halfT * 0.6f, tLeZ, 1f, 0f,
                rx, rootY + halfT, rLeZ, 0f, 0f,
                rx, rootY + halfT, rTeZ, 0f, 1f,
                tx, tipY + halfT * 0.6f, tTeZ, 1f, 1f,
                nx, ny, 0f, r, g, b, matMode
            )
            // Bottom surface
            mb.addQuad(
                tx, tipY - halfT * 0.6f, tTeZ, 1f, 1f,
                rx, rootY - halfT, rTeZ, 0f, 1f,
                rx, rootY - halfT, rLeZ, 0f, 0f,
                tx, tipY - halfT * 0.6f, tLeZ, 1f, 0f,
                -nx, -ny, 0f, r * 0.78f, g * 0.78f, b * 0.78f, matMode
            )
        }
        // Winglet / tip accent block
        mb.addBox(
            cx = tx,
            cy = tipY + halfT * 0.8f,
            cz = (tLeZ + tTeZ) * 0.5f,
            hx = 0.08f,
            hy = halfT * 2.2f,
            hz = tipChord * 0.45f,
            r = accentR, g = accentG, b = accentB, matMode = matMode
        )
    }

    private fun addVerticalFin(
        mb: MeshBuilder,
        x: Float, baseY: Float, rootZ: Float,
        height: Float, chord: Float, cantX: Float,
        r: Float, g: Float, b: Float,
        matMode: Float
    ) {
        val topX = x + cantX * height
        val topY = baseY + height
        val sweep = chord * 0.45f
        val rLe = rootZ + chord * 0.5f
        val rTe = rootZ - chord * 0.5f
        val tLe = rootZ - sweep + chord * 0.25f
        val tTe = rootZ - sweep - chord * 0.22f
        val thick = (chord * 0.07f).coerceIn(0.05f, 0.25f)

        // +X face
        mb.addQuad(
            x + thick, baseY, rTe, 0f, 1f,
            x + thick, baseY, rLe, 1f, 1f,
            topX + thick * 0.6f, topY, tLe, 1f, 0f,
            topX + thick * 0.6f, topY, tTe, 0f, 0f,
            1f, 0f, 0f, r, g, b, matMode
        )
        // -X face
        mb.addQuad(
            x - thick, baseY, rLe, 1f, 1f,
            x - thick, baseY, rTe, 0f, 1f,
            topX - thick * 0.6f, topY, tTe, 0f, 0f,
            topX - thick * 0.6f, topY, tLe, 1f, 0f,
            -1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f, matMode
        )
    }
}

class AircraftSceneDrawer {
    private val subModelMatrix = FloatArray(16)
    private val subMvpMatrix = FloatArray(16)

    fun draw(
        wp: WorldProgram,
        gpuModel: GpuAircraftModel,
        baseModelMatrix: FloatArray,
        viewProjMatrix: FloatArray,
        propSpinDeg: Float,
        gearDeployFraction: Float,
        emissionBoost: Float = 1.0f,
        alpha: Float = 1.0f
    ) {
        GLES20.glDisable(GLES20.GL_CULL_FACE) // double-sided wings/fins look crisp from any camera angle
        GLES20.glUniform1f(wp.uAlpha, alpha)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)

        Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
        drawVbo(wp, gpuModel.bodyVbo, gpuModel.bodyIbo, gpuModel.bodyIndexCount)

        if (gearDeployFraction > 0.08f && gpuModel.gearIndexCount > 0) {
            if (gearDeployFraction < 0.98f) {
                System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
                Matrix.scaleM(subModelMatrix, 0, 1f, gearDeployFraction, gearDeployFraction)
                Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            }
            drawVbo(wp, gpuModel.gearVbo, gpuModel.gearIbo, gpuModel.gearIndexCount)
        }

        if (gpuModel.emissiveIndexCount > 0) {
            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            GLES20.glUniform1f(wp.uEmissionScale, emissionBoost)
            drawVbo(wp, gpuModel.emissiveVbo, gpuModel.emissiveIbo, gpuModel.emissiveIndexCount)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        }

        if (gpuModel.propIndexCount > 0) {
            for (i in gpuModel.propMounts.indices) {
                val mount = gpuModel.propMounts[i]
                System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
                Matrix.translateM(subModelMatrix, 0, mount.offsetX, mount.offsetY, mount.offsetZ)
                Matrix.rotateM(subModelMatrix, 0, propSpinDeg, 0f, 0f, 1f)
                Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
                drawVbo(wp, gpuModel.propVbo, gpuModel.propIbo, gpuModel.propIndexCount)
            }
        }

        GLES20.glUniform1f(wp.uAlpha, 1.0f)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
    }

    private fun drawVbo(wp: WorldProgram, vbo: Int, ibo: Int, count: Int) {
        if (vbo == 0 || ibo == 0 || count <= 0) return
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = MeshBuilder.BYTES_PER_VERTEX
        GLES20.glEnableVertexAttribArray(wp.aPosition)
        GLES20.glVertexAttribPointer(wp.aPosition, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(wp.aNormal)
        GLES20.glVertexAttribPointer(wp.aNormal, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        GLES20.glEnableVertexAttribArray(wp.aTexCoord)
        GLES20.glVertexAttribPointer(wp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)
        GLES20.glEnableVertexAttribArray(wp.aColor)
        GLES20.glVertexAttribPointer(wp.aColor, 4, GLES20.GL_FLOAT, false, stride, 8 * 4)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0)
        GLES20.glDisableVertexAttribArray(wp.aPosition)
        GLES20.glDisableVertexAttribArray(wp.aNormal)
        GLES20.glDisableVertexAttribArray(wp.aTexCoord)
        GLES20.glDisableVertexAttribArray(wp.aColor)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}
