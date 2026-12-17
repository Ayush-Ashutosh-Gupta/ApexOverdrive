package com.example.engine.gl

import com.example.engine.gl.VehicleSculptPrimitives.LoftPoint
import com.example.engine.gl.VehicleSculptPrimitives.U0
import com.example.engine.gl.VehicleSculptPrimitives.U1
import com.example.engine.gl.VehicleSculptPrimitives.V0
import com.example.engine.gl.VehicleSculptPrimitives.V1
import com.example.engine.gl.VehicleSculptPrimitives.addEllipsoid
import com.example.engine.gl.VehicleSculptPrimitives.addSmoothLoft
import com.example.engine.gl.VehicleSculptPrimitives.addTube
import com.example.engine.gl.VehicleSculptPrimitives.buildSculptedWheel
import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.Vehicle
import com.example.model.VehicleStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds sculpted, smooth-shaded 3D car meshes across all 5 car [VehicleStyle]s
 * with multi-station lofted bodies, recessed wheel arches, curved glass greenhouses,
 * aerodynamic kits, Brembo brake calipers, and revolved multi-spoke wheels.
 */
internal object CarMeshSculptor {

    fun build(v: Vehicle, lod: VehicleLod): Vehicle3DMeshSet {
        val isLod0 = lod == VehicleLod.LOD0
        val body = MeshBuilder(
            initialVertices = if (isLod0) 2400 else 1200,
            initialIndices = if (isLod0) 4800 else 2400
        )
        val brakes = MeshBuilder(initialVertices = 160, initialIndices = 320)

        val pr = v.primaryColor.red; val pg = v.primaryColor.green; val pb = v.primaryColor.blue
        val sr = v.secondaryColor.red; val sg = v.secondaryColor.green; val sb = v.secondaryColor.blue
        val ar = v.accentColor.red; val ag = v.accentColor.green; val ab = v.accentColor.blue

        val halfW = when (v.style) {
            VehicleStyle.HYPERCAR -> 1.03f
            VehicleStyle.SUPERCAR -> 0.99f
            VehicleStyle.MUSCLE -> 0.97f
            VehicleStyle.SPEEDSTER -> 0.93f
            else -> 0.95f
        }
        val halfL = when (v.style) {
            VehicleStyle.HYPERCAR -> 2.40f
            VehicleStyle.MUSCLE -> 2.34f
            VehicleStyle.SPEEDSTER -> 2.20f
            else -> 2.26f
        }
        val deckH = when (v.style) {
            VehicleStyle.MUSCLE -> 0.54f
            VehicleStyle.COUPE -> 0.48f
            VehicleStyle.HYPERCAR -> 0.42f
            else -> 0.45f
        }
        val wheelR = if (v.style == VehicleStyle.MUSCLE) 0.355f else 0.34f
        val frontAxleZ = halfL * 0.58f
        val rearAxleZ = -halfL * 0.60f

        // 1. Sculpted Multi-Station Lofted Main Body Shell
        emitLoftedCarShell(body, v.style, halfW, halfL, deckH, frontAxleZ, rearAxleZ, wheelR, pr, pg, pb, sr, sg, sb, isLod0)

        // 2. Wheel-Well Liner Tubs, Sculpted Fender Arch Flares & Stationary Brake Calipers
        val wx = halfW * 0.91f
        val axlePairs = arrayOf(
            Triple(frontAxleZ, wheelR * 1.15f, 1.0f),
            Triple(rearAxleZ, wheelR * 1.18f, 1.16f)
        )
        for ((az, archR, wScale) in axlePairs) {
            for (side in intArrayOf(-1, 1)) {
                emitWheelArchDetail(
                    body = body,
                    sideSign = side,
                    hubX = side * wx,
                    hubY = wheelR,
                    axleZ = az,
                    archR = archR,
                    wheelHalfW = 0.16f * wScale,
                    pr = pr, pg = pg, pb = pb,
                    ar = ar, ag = ag, ab = ab,
                    isLod0 = isLod0
                )
            }
        }

        // 3. Carbon Aero Splitter, Recessed Grille, Side Skirts & Diffuser Strakes
        emitAeroUnderbody(body, v.style, halfW, halfL, deckH, sr, sg, sb, ar, ag, ab, isLod0)

        // 4. Curved Greenhouse Canopy (or Speedster Open Cockpit + Twin Nacelles & Roll Hoops)
        emitGreenhouseOrCockpit(body, v.style, halfW, halfL, deckH, pr, pg, pb, sr, sg, sb, ar, ag, ab, isLod0)

        // 5. Racing Accent Livery, Side Scoops & Style-Specific Aero / Hood Scoops / Spoilers
        emitStyleSpecificDetail(body, v.style, halfW, halfL, deckH, pr, pg, pb, sr, sg, sb, ar, ag, ab, isLod0)

        // 6. Sculpted Wing Mirrors on Stalks
        emitMirrors(body, v.style, halfW, deckH, sr, sg, sb, isLod0)

        // 7. Tubular Exhaust Tips & Projector Headlights + LED DRLs
        val exhausts = emitExhaustsAndHeadlights(body, v.style, halfW, halfL, sr, sg, sb, isLod0)

        // 8. Sculpted Taillight LED Array (separate brakeLightMesh)
        emitTaillightCluster(brakes, v.style, halfW, halfL, deckH)

        // 9. Revolved Toroidal Wheels + Multi-Spoke Alloys + Ventilated Brake Rotors
        val wheelSides = if (isLod0) 24 else 12
        val spokeCount = when (v.style) {
            VehicleStyle.HYPERCAR, VehicleStyle.SUPERCAR -> 5
            VehicleStyle.MUSCLE -> 5
            else -> 6
        }
        val alloyR = if (v.style == VehicleStyle.MUSCLE) 0.84f else 0.78f
        val alloyG = if (v.style == VehicleStyle.MUSCLE) 0.86f else 0.81f
        val alloyB = if (v.style == VehicleStyle.MUSCLE) 0.90f else 0.85f
        val wheelMesh = buildSculptedWheel(
            radius = wheelR,
            halfWidth = 0.16f,
            ar = ar, ag = ag, ab = ab,
            radialSides = wheelSides,
            spokeCount = spokeCount,
            hubless = false,
            whitewall = false,
            alloyR = alloyR, alloyG = alloyG, alloyB = alloyB
        )

        val mounts = listOf(
            WheelMount(-wx, wheelR, frontAxleZ, isFront = true),
            WheelMount(wx, wheelR, frontAxleZ, isFront = true),
            WheelMount(-wx, wheelR, rearAxleZ, isFront = false, widthScale = 1.16f),
            WheelMount(wx, wheelR, rearAxleZ, isFront = false, widthScale = 1.16f)
        )

        return Vehicle3DMeshSet(
            bodyMesh = body.build(),
            brakeLightMesh = brakes.build(),
            wheelMesh = wheelMesh,
            wheelMounts = mounts,
            exhaustOffsets = exhausts,
            shadowHalfWidth = halfW * 1.18f,
            shadowHalfLength = halfL * 1.12f
        )
    }

    private fun emitLoftedCarShell(
        mb: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        deckH: Float,
        frontAxleZ: Float,
        rearAxleZ: Float,
        wheelR: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        isLod0: Boolean
    ) {
        // Station normalized Z from rear (-1.0) to front (+1.0)
        val zNorms = if (isLod0) {
            floatArrayOf(-1.00f, -0.92f, -0.76f, -0.60f, -0.44f, -0.22f, 0.02f, 0.28f, 0.48f, 0.62f, 0.76f, 0.90f, 1.00f)
        } else {
            floatArrayOf(-1.00f, -0.80f, -0.58f, -0.25f, 0.15f, 0.52f, 0.80f, 1.00f)
        }

        val stations = ArrayList<List<LoftPoint>>(zNorms.size)
        val groundClearance = if (style == VehicleStyle.MUSCLE) 0.22f else 0.17f

        for (zn in zNorms) {
            val z = zn * halfL

            // Width envelope: pinched waist on hypercar/supercar, muscular haunches over rear axle
            val noseTaper = if (zn > 0.58f) {
                val t = (zn - 0.58f) / 0.42f
                1f - t * t * (if (style == VehicleStyle.MUSCLE) 0.12f else 0.22f)
            } else 1f
            val rearTaper = if (zn < -0.75f) {
                val t = (-0.75f - zn) / 0.25f
                1f - t * t * (if (style == VehicleStyle.HYPERCAR) 0.10f else 0.07f)
            } else 1f
            val waistPinch = if (zn in -0.35f..0.38f && (style == VehicleStyle.HYPERCAR || style == VehicleStyle.SUPERCAR)) {
                val midT = 1f - abs(zn - 0.02f) / 0.40f
                1f - 0.065f * midT.coerceIn(0f, 1f)
            } else 1f
            val fenderFlare = run {
                val dF = abs(z - frontAxleZ)
                val dR = abs(z - rearAxleZ)
                val flareF = (1f - (dF / 0.50f)).coerceIn(0f, 1f) * 0.045f
                val flareR = (1f - (dR / 0.55f)).coerceIn(0f, 1f) * 0.065f
                1f + max(flareF, flareR)
            }

            val wMid = halfW * noseTaper * rearTaper * waistPinch * fenderFlare
            val wTop = wMid * (if (style == VehicleStyle.MUSCLE) 0.88f else 0.82f)
            val wBot = wMid * 0.90f

            // Lift the lower sill up slightly inside the wheel arch envelopes so wheels never intersect solid floor walls
            val dfAxle = abs(z - frontAxleZ)
            val drAxle = abs(z - rearAxleZ)
            val archLiftF = if (dfAxle < wheelR * 0.95f) sqrt((wheelR * wheelR * 0.95f - dfAxle * dfAxle).coerceAtLeast(0f)) * 0.55f else 0f
            val archLiftR = if (drAxle < wheelR * 1.00f) sqrt((wheelR * wheelR * 1.00f - drAxle * drAxle).coerceAtLeast(0f)) * 0.58f else 0f
            val yBot = groundClearance + max(archLiftF, archLiftR) * 0.48f

            // Hood & deck height profile (aerodynamic nose droop, sculpted rear haunch rise)
            val hoodSlope = when {
                zn > 0.25f -> {
                    val t = (zn - 0.25f) / 0.75f
                    val drop = if (style == VehicleStyle.MUSCLE) 0.14f else 0.30f
                    1f - drop * (t * t)
                }
                zn < -0.45f -> {
                    val t = (-0.45f - zn) / 0.55f
                    1.0f + 0.08f * sin(t * PI.toFloat() * 0.7f)
                }
                else -> 1f
            }
            val haunchArchBoost = run {
                val bf = (1f - abs(z - frontAxleZ) / 0.65f).coerceIn(0f, 1f) * 0.055f
                val br = (1f - abs(z - rearAxleZ) / 0.70f).coerceIn(0f, 1f) * 0.075f
                max(bf, br)
            }

            val yDeck = groundClearance + deckH * hoodSlope + haunchArchBoost
            val yCrown = yDeck + (if (style == VehicleStyle.MUSCLE) 0.045f else 0.032f)
            val yShoulder = yBot + (yDeck - yBot) * 0.74f
            val yBelly = yBot + (yDeck - yBot) * 0.26f

            val paintMat = 0.92f
            val skirtMat = 0.45f
            val dr = sr * 0.35f + 0.06f; val dg = sg * 0.35f + 0.06f; val db = sb * 0.35f + 0.07f

            // 10-point CCW cross-section ring starting from bottom center, up right side (+X), across crown, down left side (-X)
            val ring = listOf(
                LoftPoint(0f, yBot, z, dr, dg, db, 0.25f),                             // 0: bottom center
                LoftPoint(wBot * 0.72f, yBot + 0.01f, z, dr, dg, db, skirtMat),        // 1: bottom-right sill
                LoftPoint(wMid * 0.98f, yBelly, z, pr * 0.92f, pg * 0.92f, pb * 0.92f, paintMat), // 2: right lower skirt
                LoftPoint(wMid, yShoulder, z, pr, pg, pb, paintMat),                   // 3: right fender flare
                LoftPoint(wTop, yDeck, z, pr * 1.03f, pg * 1.03f, pb * 1.03f, paintMat), // 4: right shoulder crease
                LoftPoint(0f, yCrown, z, (pr * 1.06f).coerceAtMost(1f), (pg * 1.06f).coerceAtMost(1f), (pb * 1.06f).coerceAtMost(1f), paintMat), // 5: hood/deck crown
                LoftPoint(-wTop, yDeck, z, pr * 1.03f, pg * 1.03f, pb * 1.03f, paintMat), // 6: left shoulder crease
                LoftPoint(-wMid, yShoulder, z, pr, pg, pb, paintMat),                  // 7: left fender flare
                LoftPoint(-wMid * 0.98f, yBelly, z, pr * 0.92f, pg * 0.92f, pb * 0.92f, paintMat), // 8: left lower skirt
                LoftPoint(-wBot * 0.72f, yBot + 0.01f, z, dr, dg, db, skirtMat)        // 9: bottom-left sill
            )
            stations.add(ring)
        }

        addSmoothLoft(mb, stations, closedLoop = true, capStart = true, capEnd = true)
    }

    private fun emitWheelArchDetail(
        body: MeshBuilder,
        sideSign: Int,
        hubX: Float,
        hubY: Float,
        axleZ: Float,
        archR: Float,
        wheelHalfW: Float,
        pr: Float, pg: Float, pb: Float,
        ar: Float, ag: Float, ab: Float,
        isLod0: Boolean
    ) {
        // Dark inner wheel-well arch liner hugging top half of wheel envelope
        val segs = if (isLod0) 10 else 4
        val outerLipX = hubX + sideSign * (wheelHalfW * 0.92f)
        val innerTubX = hubX - sideSign * (wheelHalfW * 1.10f)
        val rInner = archR * 0.95f
        val rFlareOuter = archR * 1.09f

        for (i in 0 until segs) {
            val a0 = -0.15f + (i.toFloat() / segs) * (PI.toFloat() + 0.30f)
            val a1 = -0.15f + ((i + 1).toFloat() / segs) * (PI.toFloat() + 0.30f)
            val y0 = (hubY + sin(a0) * rInner).coerceAtLeast(0.18f)
            val z0 = axleZ + cos(a0) * rInner
            val y1 = (hubY + sin(a1) * rInner).coerceAtLeast(0.18f)
            val z1 = axleZ + cos(a1) * rInner

            // Fender arch flare outer lip strip (body color)
            val fy0 = (hubY + sin(a0) * rFlareOuter).coerceAtLeast(0.20f)
            val fz0 = axleZ + cos(a0) * rFlareOuter
            val fy1 = (hubY + sin(a1) * rFlareOuter).coerceAtLeast(0.20f)
            val fz1 = axleZ + cos(a1) * rFlareOuter

            if (sideSign > 0) {
                // Dark inner barrel liner facing down/inward (-radial)
                body.addQuad(
                    innerTubX, y0, z0, U0, V0,
                    outerLipX, y0, z0, U1, V0,
                    outerLipX, y1, z1, U1, V1,
                    innerTubX, y1, z1, U0, V1,
                    0f, -sin((a0 + a1) * 0.5f), -cos((a0 + a1) * 0.5f),
                    0.06f, 0.065f, 0.075f, 0.15f
                )
                // Exterior painted arch lip (+X)
                body.addQuad(
                    outerLipX, y0, z0, U0, V0,
                    outerLipX, fy0, fz0, U1, V0,
                    outerLipX, fy1, fz1, U1, V1,
                    outerLipX, y1, z1, U0, V1,
                    1f, 0.15f, 0f,
                    pr * 0.94f, pg * 0.94f, pb * 0.94f, 0.92f
                )
            } else {
                body.addQuad(
                    outerLipX, y0, z0, U0, V0,
                    innerTubX, y0, z0, U1, V0,
                    innerTubX, y1, z1, U1, V1,
                    outerLipX, y1, z1, U0, V1,
                    0f, -sin((a0 + a1) * 0.5f), -cos((a0 + a1) * 0.5f),
                    0.06f, 0.065f, 0.075f, 0.15f
                )
                body.addQuad(
                    outerLipX, fy0, fz0, U0, V0,
                    outerLipX, y0, z0, U1, V0,
                    outerLipX, y1, z1, U1, V1,
                    outerLipX, fy1, fz1, U0, V1,
                    -1f, 0.15f, 0f,
                    pr * 0.94f, pg * 0.94f, pb * 0.94f, 0.92f
                )
            }
        }

        // Stationary painted Brembo brake caliper mounted at 11 o'clock inside the spinning wheel
        if (isLod0) {
            body.addBox(
                cx = hubX + sideSign * (wheelHalfW * 0.24f),
                cy = hubY + archR * 0.30f,
                cz = axleZ - archR * 0.22f,
                hx = wheelHalfW * 0.18f,
                hy = 0.065f,
                hz = 0.085f,
                r = ar, g = ag, b = ab,
                matMode = 0.85f,
                uMin = U0, vMin = V0, uMax = U1, vMax = V1
            )
        }
    }

    private fun emitAeroUnderbody(
        body: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        deckH: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        isLod0: Boolean
    ) {
        val carbonR = 0.11f; val carbonG = 0.12f; val carbonB = 0.14f

        // Sculpted front carbon splitter blade + endplates
        val splitterZ = halfL * 0.98f
        body.addBox(0f, 0.16f, splitterZ, halfW * 0.92f, 0.028f, 0.16f, carbonR, carbonG, carbonB, 0.55f, U0, V0, U1, V1)
        if (style == VehicleStyle.HYPERCAR || style == VehicleStyle.SUPERCAR) {
            body.addBox(-halfW * 0.91f, 0.23f, splitterZ - 0.02f, 0.022f, 0.07f, 0.15f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
            body.addBox(halfW * 0.91f, 0.23f, splitterZ - 0.02f, 0.022f, 0.07f, 0.15f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
        }

        // Recessed front radiator grille mesh pocket
        val grilleW = if (style == VehicleStyle.MUSCLE) halfW * 0.68f else halfW * 0.54f
        val grilleH = if (style == VehicleStyle.MUSCLE) 0.12f else 0.085f
        body.addBox(0f, 0.28f, halfL + 0.01f, grilleW, grilleH, 0.025f, 0.06f, 0.07f, 0.08f, 0.25f, U0, V0, U1, V1)

        // Side carbon aero skirts between wheel arches
        body.addBox(-halfW * 0.96f, 0.19f, -0.02f, 0.06f, 0.032f, halfL * 0.36f, carbonR, carbonG, carbonB, 0.55f, U0, V0, U1, V1)
        body.addBox(halfW * 0.96f, 0.19f, -0.02f, 0.06f, 0.032f, halfL * 0.36f, carbonR, carbonG, carbonB, 0.55f, U0, V0, U1, V1)
        if (isLod0) {
            // Side skirt accent pinstripes
            body.addBox(-halfW * 1.00f, 0.21f, -0.02f, 0.015f, 0.015f, halfL * 0.34f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
            body.addBox(halfW * 1.00f, 0.21f, -0.02f, 0.015f, 0.015f, halfL * 0.34f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
        }

        // Rear carbon diffuser housing + vertical aero strakes
        val diffZ = -halfL + 0.02f
        body.addBox(0f, 0.23f, diffZ, halfW * 0.76f, 0.09f, 0.14f, 0.08f, 0.09f, 0.11f, 0.45f, U0, V0, U1, V1)
        val finPositions = if (isLod0) floatArrayOf(-0.50f, -0.18f, 0.18f, 0.50f) else floatArrayOf(-0.42f, 0.42f)
        for (fx in finPositions) {
            body.addBox(fx * halfW, 0.23f, diffZ - 0.03f, 0.022f, 0.10f, 0.18f, carbonR, carbonG, carbonB, 0.55f, U0, V0, U1, V1)
        }

        // Side cooling intake vents
        body.addBox(-halfW * 0.95f, 0.24f + deckH * 0.55f, -0.35f, 0.045f, 0.10f, 0.34f, sr * 0.4f + 0.05f, sg * 0.4f + 0.05f, sb * 0.4f + 0.06f, 0.35f, U0, V0, U1, V1)
        body.addBox(halfW * 0.95f, 0.24f + deckH * 0.55f, -0.35f, 0.045f, 0.10f, 0.34f, sr * 0.4f + 0.05f, sg * 0.4f + 0.05f, sb * 0.4f + 0.06f, 0.35f, U0, V0, U1, V1)
    }

    private fun emitGreenhouseOrCockpit(
        body: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        deckH: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        isLod0: Boolean
    ) {
        val baseY = 0.17f + deckH
        val glassR = 0.06f; val glassG = 0.10f; val glassB = 0.15f
        val glassMat = 0.96f

        if (style == VehicleStyle.SPEEDSTER) {
            // Open cockpit dark leather tub
            body.addBox(0f, baseY - 0.01f, -0.18f, halfW * 0.62f, 0.04f, 0.66f, 0.10f, 0.11f, 0.13f, 0.25f, U0, V0, U1, V1)

            // Twin bucket seat headrests
            for (sx in floatArrayOf(-0.34f, 0.34f)) {
                addEllipsoid(body, sx, baseY + 0.14f, -0.40f, 0.13f, 0.16f, 0.09f, if (isLod0) 4 else 3, if (isLod0) 8 else 6, 0.14f, 0.15f, 0.18f, 0.35f)
                // Twin brushed chrome roll hoops behind seats
                addTube(body, sx - 0.11f, baseY + 0.04f, -0.54f, 0.025f, 0.025f, sx - 0.07f, baseY + 0.29f, -0.56f, 0.022f, 0.022f, 6, 0.84f, 0.87f, 0.92f, 0.9f)
                addTube(body, sx + 0.11f, baseY + 0.04f, -0.54f, 0.025f, 0.025f, sx + 0.07f, baseY + 0.29f, -0.56f, 0.022f, 0.022f, 6, 0.84f, 0.87f, 0.92f, 0.9f)
                addTube(body, sx - 0.07f, baseY + 0.29f, -0.56f, 0.022f, 0.022f, sx + 0.07f, baseY + 0.29f, -0.56f, 0.022f, 0.022f, 6, 0.84f, 0.87f, 0.92f, 0.9f)
                // Sculpted painted rear speedster nacelles / aero humps
                val humpStations = listOf(
                    nacelleRing(sx, -1.55f, baseY - 0.02f, 0.18f, 0.06f, pr, pg, pb),
                    nacelleRing(sx, -1.10f, baseY + 0.01f, 0.22f, 0.13f, pr, pg, pb),
                    nacelleRing(sx, -0.62f, baseY + 0.02f, 0.20f, 0.15f, pr, pg, pb)
                )
                addSmoothLoft(body, humpStations, closedLoop = true, capStart = true, capEnd = true)
            }

            // Swept wrap-around curved glass windscreen
            val wsStations = listOf(
                windshieldArc(0.08f, baseY + 0.22f, halfW * 0.62f, 0.03f, glassR, glassG, glassB, glassMat),
                windshieldArc(0.36f, baseY + 0.13f, halfW * 0.69f, 0.04f, glassR, glassG, glassB, glassMat),
                windshieldArc(0.66f, baseY - 0.02f, halfW * 0.72f, 0.04f, glassR, glassG, glassB, glassMat)
            )
            addSmoothLoft(body, wsStations, closedLoop = true, capStart = true, capEnd = true)
            return
        }

        // Closed Coupe / Supercar / Hypercar / Muscle teardrop curved greenhouse
        val cabH = when (style) {
            VehicleStyle.HYPERCAR -> 0.34f
            VehicleStyle.SUPERCAR -> 0.36f
            VehicleStyle.MUSCLE -> 0.41f
            else -> 0.39f
        }
        val rearCabZ = if (style == VehicleStyle.HYPERCAR) -1.32f else -1.16f
        val frontCabZ = if (style == VehicleStyle.HYPERCAR) 0.74f else 0.64f

        val canopyStations = listOf(
            // Rear fastback taper meeting rear deck
            canopyRing(rearCabZ, baseY - 0.02f, halfW * 0.56f, 0.06f, pr * 0.4f + glassR, pg * 0.4f + glassG, pb * 0.4f + glassB, glassMat),
            canopyRing(-0.78f, baseY, halfW * 0.66f, cabH * 0.78f, glassR, glassG, glassB, glassMat),
            canopyRing(-0.28f, baseY, halfW * 0.72f, cabH, glassR, glassG, glassB, glassMat),
            canopyRing(0.12f, baseY, halfW * 0.70f, cabH * 0.94f, glassR, glassG, glassB, glassMat),
            canopyRing(frontCabZ, baseY - 0.03f, halfW * 0.64f, 0.05f, glassR, glassG, glassB, glassMat)
        )
        addSmoothLoft(body, canopyStations, closedLoop = true, capStart = true, capEnd = true)

        // Contoured Painted Roof Panel + Pillars
        val roofStations = listOf(
            canopyRing(-0.72f, baseY + cabH * 0.74f, halfW * 0.46f, cabH * 0.14f, pr, pg, pb, 0.92f),
            canopyRing(-0.28f, baseY + cabH * 0.94f, halfW * 0.52f, cabH * 0.11f, pr, pg, pb, 0.92f),
            canopyRing(0.06f, baseY + cabH * 0.89f, halfW * 0.49f, cabH * 0.10f, pr, pg, pb, 0.92f)
        )
        addSmoothLoft(body, roofStations, closedLoop = true, capStart = true, capEnd = true)

        if (isLod0) {
            // Crisp body/carbon A-pillars framing windshield
            val pillarColR = sr * 0.25f + 0.08f
            val pillarColG = sg * 0.25f + 0.08f
            val pillarColB = sb * 0.25f + 0.10f
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(
                    body,
                    s * halfW * 0.62f, baseY, frontCabZ - 0.06f, 0.028f, 0.028f,
                    s * halfW * 0.49f, baseY + cabH * 0.93f, 0.06f, 0.026f, 0.026f,
                    sides = 5, r = pillarColR, g = pillarColG, b = pillarColB, matMode = 0.65f
                )
            }
        }
    }

    private fun canopyRing(z: Float, yBase: Float, halfW: Float, h: Float, r: Float, g: Float, b: Float, mat: Float): List<LoftPoint> {
        val wTop = halfW * 0.72f
        val yMid = yBase + h * 0.58f
        val yRoof = yBase + h
        return listOf(
            LoftPoint(0f, yBase, z, r, g, b, mat),
            LoftPoint(halfW, yBase + 0.02f, z, r, g, b, mat),
            LoftPoint(halfW * 0.88f, yMid, z, r, g, b, mat),
            LoftPoint(wTop, yRoof * 0.995f, z, r, g, b, mat),
            LoftPoint(0f, yRoof, z, r * 1.15f, g * 1.15f, b * 1.15f, mat),
            LoftPoint(-wTop, yRoof * 0.995f, z, r, g, b, mat),
            LoftPoint(-halfW * 0.88f, yMid, z, r, g, b, mat),
            LoftPoint(-halfW, yBase + 0.02f, z, r, g, b, mat)
        )
    }

    private fun windshieldArc(z: Float, yBase: Float, halfW: Float, h: Float, r: Float, g: Float, b: Float, mat: Float): List<LoftPoint> =
        listOf(
            LoftPoint(0f, yBase, z, r, g, b, mat),
            LoftPoint(halfW, yBase - 0.05f, z - 0.14f, r, g, b, mat),
            LoftPoint(halfW * 0.82f, yBase + h * 0.65f, z - 0.12f, r, g, b, mat),
            LoftPoint(0f, yBase + h, z, r * 1.1f, g * 1.1f, b * 1.1f, mat),
            LoftPoint(-halfW * 0.82f, yBase + h * 0.65f, z - 0.12f, r, g, b, mat),
            LoftPoint(-halfW, yBase - 0.05f, z - 0.14f, r, g, b, mat)
        )

    private fun nacelleRing(cx: Float, z: Float, yBase: Float, rx: Float, h: Float, r: Float, g: Float, b: Float): List<LoftPoint> =
        listOf(
            LoftPoint(cx, yBase, z, r * 0.9f, g * 0.9f, pbColor(b), 0.90f),
            LoftPoint(cx + rx, yBase + h * 0.3f, z, r, g, b, 0.92f),
            LoftPoint(cx + rx * 0.6f, yBase + h * 0.88f, z, r * 1.04f, g * 1.04f, b * 1.04f, 0.92f),
            LoftPoint(cx, yBase + h, z, (r * 1.06f).coerceAtMost(1f), (g * 1.06f).coerceAtMost(1f), (b * 1.06f).coerceAtMost(1f), 0.92f),
            LoftPoint(cx - rx * 0.6f, yBase + h * 0.88f, z, r * 1.04f, g * 1.04f, b * 1.04f, 0.92f),
            LoftPoint(cx - rx, yBase + h * 0.3f, z, r, g, b, 0.92f)
        )

    private fun pbColor(b: Float): Float = b * 0.9f

    private fun emitStyleSpecificDetail(
        body: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        deckH: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        isLod0: Boolean
    ) {
        val deckY = 0.17f + deckH
        // Hood twin racing accent stripes / center nose accent
        body.addBox(0f, deckY * 0.93f, halfL * 0.56f, 0.12f, 0.018f, 0.72f, ar, ag, ab, 0.85f, U0, V0, U1, V1)

        when (style) {
            VehicleStyle.HYPERCAR -> {
                // Center Le Mans Aero Shark Fin + Roof Intake Snorkel
                body.addBox(0f, deckY + 0.38f, -0.45f, 0.08f, 0.06f, 0.32f, 0.12f, 0.13f, 0.16f, 0.65f, U0, V0, U1, V1)
                body.addBox(0f, deckY + 0.24f, -1.32f, 0.025f, 0.18f, 0.68f, sr, sg, sb, 0.88f, U0, V0, U1, V1)
                // Swan-neck high downforce dual-plane GT wing + endplates
                emitSculptedWing(body, wingY = deckY + 0.42f, wingZ = -halfL + 0.28f, halfW = halfW * 1.03f, deckY = deckY, sr = sr, sg = sg, sb = sb, ar = ar, ag = ag, ab = ab, dualElement = isLod0, isLod0 = isLod0)
                // Front aero canards (dive planes)
                if (isLod0) {
                    for (s in floatArrayOf(-1f, 1f)) {
                        body.addBox(s * halfW * 0.88f, 0.31f, halfL * 0.82f, 0.08f, 0.015f, 0.16f, ar, ag, ab, 0.82f, U0, V0, U1, V1)
                    }
                }
            }

            VehicleStyle.SUPERCAR -> {
                // Rear engine bay louvered slats
                val louvers = if (isLod0) 4 else 2
                for (i in 0 until louvers) {
                    val lz = -1.10f - i * 0.20f
                    body.addBox(0f, deckY + 0.05f, lz, 0.42f, 0.022f, 0.065f, 0.11f, 0.12f, 0.14f, 0.5f, U0, V0, U1, V1)
                }
                emitSculptedWing(body, wingY = deckY + 0.31f, wingZ = -halfL + 0.26f, halfW = halfW * 0.96f, deckY = deckY, sr = sr, sg = sg, sb = sb, ar = ar, ag = ag, ab = ab, dualElement = false, isLod0 = isLod0)
            }

            VehicleStyle.COUPE -> {
                // Sculpted GT trunk ducktail spoiler lip
                body.addBox(0f, deckY + 0.10f, -halfL + 0.18f, halfW * 0.82f, 0.06f, 0.14f, ar, ag, ab, 0.88f, U0, V0, U1, V1)
            }

            VehicleStyle.SPEEDSTER -> {
                // Compact rear carbon kick-tail lip
                body.addBox(0f, deckY + 0.08f, -halfL + 0.16f, halfW * 0.84f, 0.05f, 0.12f, 0.12f, 0.13f, 0.15f, 0.65f, U0, V0, U1, V1)
            }

            VehicleStyle.MUSCLE -> {
                // Prominent raised supercharger power-bulge hood scoop with chrome intake mouth
                body.addBox(0f, deckY + 0.07f, 0.92f, 0.28f, 0.07f, 0.56f, sr, sg, sb, 0.85f, U0, V0, U1, V1)
                body.addBox(0f, deckY + 0.08f, 1.48f, 0.24f, 0.045f, 0.03f, 0.82f, 0.85f, 0.90f, 0.90f, U0, V0, U1, V1)
                // Full-width muscle dual racing stripes + rear blade spoiler
                body.addBox(-0.22f, deckY + 0.02f, -1.55f, 0.11f, 0.015f, 0.52f, ar, ag, ab, 0.88f, U0, V0, U1, V1)
                body.addBox(0.22f, deckY + 0.02f, -1.55f, 0.11f, 0.015f, 0.52f, ar, ag, ab, 0.88f, U0, V0, U1, V1)
                body.addBox(0f, deckY + 0.11f, -halfL + 0.16f, halfW * 0.88f, 0.07f, 0.11f, sr, sg, sb, 0.85f, U0, V0, U1, V1)
            }

            else -> Unit
        }
    }

    private fun emitSculptedWing(
        body: MeshBuilder,
        wingY: Float,
        wingZ: Float,
        halfW: Float,
        deckY: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        dualElement: Boolean,
        isLod0: Boolean
    ) {
        // Wing struts angled cleanly down to rear deck
        for (sx in floatArrayOf(-halfW * 0.44f, halfW * 0.44f)) {
            addTube(body, sx, deckY + 0.01f, wingZ + 0.06f, 0.026f, 0.065f, sx, wingY, wingZ, 0.024f, 0.055f, 4, 0.13f, 0.14f, 0.16f, 0.55f)
        }
        // Cambered airfoil main plane (multi-station loft across span for realistic sweep)
        val spanPts = if (isLod0) floatArrayOf(-halfW, -halfW * 0.5f, 0f, halfW * 0.5f, halfW) else floatArrayOf(-halfW, 0f, halfW)
        val wingStations = spanPts.map { x ->
            val sweepZ = wingZ - abs(x) * 0.06f
            val liftY = wingY + abs(x) * 0.02f
            listOf(
                LoftPoint(x, liftY, sweepZ + 0.13f, sr, sg, sb, 0.82f),
                LoftPoint(x, liftY + 0.032f, sweepZ + 0.02f, sr * 1.05f, sg * 1.05f, sb * 1.05f, 0.88f),
                LoftPoint(x, liftY + 0.025f, sweepZ - 0.14f, sr, sg, sb, 0.85f),
                LoftPoint(x, liftY - 0.015f, sweepZ - 0.13f, 0.12f, 0.13f, 0.15f, 0.55f),
                LoftPoint(x, liftY - 0.018f, sweepZ + 0.04f, 0.12f, 0.13f, 0.15f, 0.55f)
            )
        }
        addSmoothLoft(body, wingStations, closedLoop = true, capStart = true, capEnd = true)

        if (dualElement) {
            body.addBox(0f, wingY + 0.075f, wingZ - 0.13f, halfW * 0.94f, 0.018f, 0.065f, 0.12f, 0.13f, 0.15f, 0.7f, U0, V0, U1, V1)
        }
        // Sculpted accent endplates
        for (s in floatArrayOf(-1f, 1f)) {
            body.addBox(s * halfW, wingY - 0.01f, wingZ - 0.07f, 0.022f, 0.11f, 0.22f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
        }
    }

    private fun emitMirrors(
        body: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        deckH: Float,
        sr: Float, sg: Float, sb: Float,
        isLod0: Boolean
    ) {
        val my = 0.17f + deckH + 0.065f
        val mz = 0.42f
        val segs = if (isLod0) 6 else 4
        for (s in floatArrayOf(-1f, 1f)) {
            val baseX = s * (halfW * 0.84f)
            val headX = s * (halfW + 0.09f)
            addTube(body, baseX, my - 0.04f, mz + 0.02f, 0.018f, 0.025f, headX - s * 0.04f, my, mz, 0.016f, 0.020f, 4, 0.14f, 0.15f, 0.18f, 0.55f)
            addEllipsoid(body, headX, my + 0.01f, mz, 0.08f, 0.042f, 0.055f, 2, segs, sr, sg, sb, 0.88f)
        }
    }

    private fun emitExhaustsAndHeadlights(
        body: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        sr: Float, sg: Float, sb: Float,
        isLod0: Boolean
    ): List<Triple<Float, Float, Float>> {
        val tubeSegs = if (isLod0) 10 else 6
        val rearZ = -halfL + 0.02f
        val offsets = when (style) {
            VehicleStyle.HYPERCAR -> listOf(-0.22f, 0.22f)
            else -> listOf(-0.42f, -0.30f, 0.30f, 0.42f)
        }
        val radius = if (style == VehicleStyle.HYPERCAR) 0.062f else 0.048f
        val exhaustY = if (style == VehicleStyle.HYPERCAR) 0.38f else 0.26f

        for (ex in offsets) {
            addTube(body, ex, exhaustY, rearZ + 0.10f, radius, radius, ex, exhaustY, rearZ - 0.08f, radius * 0.95f, radius * 0.95f, tubeSegs, 0.78f, 0.82f, 0.88f, 0.92f)
            // Dark recessed pipe bore
            addTube(body, ex, exhaustY, rearZ - 0.06f, radius * 0.65f, radius * 0.65f, ex, exhaustY, rearZ - 0.088f, radius * 0.65f, radius * 0.65f, tubeSegs, 0.04f, 0.04f, 0.05f, 0.10f)
        }

        // Sleek sculpted projector headlights + DRL blades wrapping front corners
        val hlZ = halfL * 0.91f
        val hlY = if (style == VehicleStyle.MUSCLE) 0.43f else 0.36f
        for (s in floatArrayOf(-1f, 1f)) {
            val hx = s * halfW * 0.60f
            body.addBox(hx, hlY, hlZ, 0.15f, 0.042f, 0.08f, 0.14f, 0.15f, 0.18f, 0.8f, U0, V0, U1, V1)
            // Luminous Xenon/LED DRL projector core
            body.addBox(hx, hlY + 0.005f, hlZ + 0.06f, 0.13f, 0.028f, 0.035f, 0.92f, 0.97f, 1.0f, 1.90f, U0, V0, U1, V1)
            body.addBox(hx + s * 0.08f, hlY - 0.025f, hlZ + 0.03f, 0.07f, 0.015f, 0.055f, 0.85f, 0.95f, 1.0f, 1.80f, U0, V0, U1, V1)
        }

        return if (style == VehicleStyle.HYPERCAR) {
            listOf(Triple(-0.22f, exhaustY, rearZ - 0.12f), Triple(0.22f, exhaustY, rearZ - 0.12f))
        } else {
            listOf(Triple(-0.36f, exhaustY, rearZ - 0.12f), Triple(0.36f, exhaustY, rearZ - 0.12f))
        }
    }

    private fun emitTaillightCluster(
        brakes: MeshBuilder,
        style: VehicleStyle,
        halfW: Float,
        halfL: Float,
        deckH: Float
    ) {
        val tailY = 0.24f + deckH * 0.72f
        val tailZ = -halfL - 0.01f
        for (s in floatArrayOf(-1f, 1f)) {
            brakes.addBox(s * halfW * 0.56f, tailY, tailZ, 0.20f, 0.035f, 0.03f, 1.0f, 0.08f, 0.12f, 1.90f, U0, V0, U1, V1)
            brakes.addBox(s * halfW * 0.64f, tailY + 0.035f, tailZ + 0.01f, 0.14f, 0.016f, 0.03f, 1.0f, 0.18f, 0.15f, 1.90f, U0, V0, U1, V1)
        }
        if (style == VehicleStyle.HYPERCAR || style == VehicleStyle.SPEEDSTER) {
            // Full-width horizon LED blade + F1 center rain light
            brakes.addBox(0f, tailY, tailZ, halfW * 0.42f, 0.020f, 0.025f, 1.0f, 0.06f, 0.10f, 1.90f, U0, V0, U1, V1)
            brakes.addBox(0f, 0.22f, -halfL - 0.04f, 0.04f, 0.04f, 0.03f, 1.0f, 0.05f, 0.08f, 1.95f, U0, V0, U1, V1)
        }
    }
}
