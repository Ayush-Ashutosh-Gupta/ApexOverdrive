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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds sculpted, articulated 3D motorcycle + rider meshes across all 5 bike styles
 * (`SUPERBIKE`, `MOTOGP`, `STREETFIGHTER`, `CHOPPER`, `LIGHTCYCLE`).
 *
 * Outputs separated `frontForkMesh` (articulated steering head) and `riderMesh`
 * (pelvis-pivoted corner-leaning rider in sculpted leathers + oval visor helmet).
 */
internal object BikeMeshSculptor {

    fun build(v: Vehicle, lod: VehicleLod): Vehicle3DMeshSet {
        val isLod0 = lod == VehicleLod.LOD0
        val body = MeshBuilder(initialVertices = if (isLod0) 1400 else 720, initialIndices = if (isLod0) 2800 else 1440)
        val fork = MeshBuilder(initialVertices = if (isLod0) 560 else 280, initialIndices = if (isLod0) 1120 else 560)
        val rider = MeshBuilder(initialVertices = if (isLod0) 900 else 440, initialIndices = if (isLod0) 1800 else 880)
        val brakes = MeshBuilder(initialVertices = 96, initialIndices = 192)

        val pr = v.primaryColor.red; val pg = v.primaryColor.green; val pb = v.primaryColor.blue
        val sr = v.secondaryColor.red; val sg = v.secondaryColor.green; val sb = v.secondaryColor.blue
        val ar = v.accentColor.red; val ag = v.accentColor.green; val ab = v.accentColor.blue

        val style = v.style
        val isLightcycle = style == VehicleStyle.LIGHTCYCLE
        val isChopper = style == VehicleStyle.CHOPPER

        val wheelR = 0.33f
        val frontZ = when (style) {
            VehicleStyle.CHOPPER -> 1.06f
            VehicleStyle.LIGHTCYCLE -> 0.90f
            else -> 0.80f
        }
        val rearZ = when (style) {
            VehicleStyle.CHOPPER -> -0.84f
            VehicleStyle.LIGHTCYCLE -> -0.86f
            else -> -0.78f
        }
        val forkPivotY = when (style) {
            VehicleStyle.CHOPPER -> 0.88f
            VehicleStyle.LIGHTCYCLE -> 0.64f
            else -> 0.82f
        }
        val forkPivotZ = when (style) {
            VehicleStyle.CHOPPER -> 0.60f
            VehicleStyle.LIGHTCYCLE -> 0.72f
            else -> 0.56f
        }
        val riderPivotY = if (isChopper) 0.86f else 0.92f
        val riderPivotZ = if (isChopper) -0.18f else -0.12f

        val tubeSides = if (isLod0) 8 else 5

        // 1. Chassis Frame, Engine Block, Swingarm & Exhausts
        emitChassisAndEngine(body, style, rearZ, wheelR, pr, pg, pb, sr, sg, sb, ar, ag, ab, tubeSides, isLod0)

        // 2. Style-Specific Bodywork (Sculpted Fairing / Teardrop Tank / Lightcycle Arch / MotoGP Aero Winglets)
        val exhausts = emitBikeBodywork(body, style, frontZ, rearZ, pr, pg, pb, sr, sg, sb, ar, ag, ab, tubeSides, isLod0)

        // 3. Articulated Front Fork, Triple Clamps, Handlebars, Front Fender & Headlight
        emitFrontFork(fork, style, wheelR, frontZ, forkPivotY, forkPivotZ, pr, pg, pb, sr, sg, sb, ar, ag, ab, tubeSides, isLod0)

        // 4. Articulated Sculpted Anatomical Rider + Visor Helmet
        emitRider(rider, style, riderPivotY, riderPivotZ, forkPivotY, forkPivotZ, pr, pg, pb, sr, sg, sb, ar, ag, ab, isLod0)

        // 5. Taillight LED Assembly
        val tailZ = when (style) {
            VehicleStyle.CHOPPER -> -0.96f
            VehicleStyle.LIGHTCYCLE -> -1.04f
            else -> -0.98f
        }
        val tailY = if (isChopper) 0.68f else 0.84f
        brakes.addBox(0f, tailY, tailZ, 0.09f, 0.032f, 0.025f, 1.0f, 0.08f, 0.12f, 1.92f, U0, V0, U1, V1)
        if (style == VehicleStyle.MOTOGP || style == VehicleStyle.SUPERBIKE || isLightcycle) {
            brakes.addBox(-0.08f, tailY - 0.02f, tailZ + 0.04f, 0.025f, 0.045f, 0.045f, 1.0f, 0.12f, 0.12f, 1.92f, U0, V0, U1, V1)
            brakes.addBox(0.08f, tailY - 0.02f, tailZ + 0.04f, 0.025f, 0.045f, 0.045f, 1.0f, 0.12f, 0.12f, 1.92f, U0, V0, U1, V1)
        }

        // 6. Sculpted Motorcycle Tire + Multi-Spoke Alloy Rim + Rotor
        val wheelSides = if (isLod0) 24 else 12
        val wheelMesh = buildSculptedWheel(
            radius = wheelR,
            halfWidth = 0.11f,
            ar = ar, ag = ag, ab = ab,
            radialSides = wheelSides,
            spokeCount = if (isChopper) 7 else 5,
            hubless = isLightcycle,
            whitewall = isChopper,
            alloyR = if (isChopper) 0.88f else 0.78f,
            alloyG = if (isChopper) 0.90f else 0.80f,
            alloyB = if (isChopper) 0.94f else 0.85f
        )

        val mounts = listOf(
            WheelMount(0f, wheelR, frontZ, isFront = true, radiusScale = if (isChopper) 1.06f else 1f, widthScale = if (isChopper) 0.85f else 1f),
            WheelMount(0f, wheelR, rearZ, isFront = false, widthScale = if (isChopper) 1.42f else 1.30f)
        )

        return Vehicle3DMeshSet(
            bodyMesh = body.build(),
            brakeLightMesh = brakes.build(),
            wheelMesh = wheelMesh,
            frontForkMesh = fork.build(),
            riderMesh = rider.build(),
            wheelMounts = mounts,
            exhaustOffsets = exhausts,
            shadowHalfWidth = if (isChopper) 0.54f else 0.48f,
            shadowHalfLength = if (isChopper) 1.48f else 1.36f,
            frontForkPivotY = forkPivotY,
            frontForkPivotZ = forkPivotZ,
            riderPivotY = riderPivotY,
            riderPivotZ = riderPivotZ
        )
    }

    private fun emitChassisAndEngine(
        body: MeshBuilder,
        style: VehicleStyle,
        rearZ: Float,
        wheelR: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        tubeSides: Int,
        isLod0: Boolean
    ) {
        val frameR = if (style == VehicleStyle.STREETFIGHTER) ar else 0.24f
        val frameG = if (style == VehicleStyle.STREETFIGHTER) ag else 0.26f
        val frameB = if (style == VehicleStyle.STREETFIGHTER) ab else 0.30f
        val frameMat = if (style == VehicleStyle.STREETFIGHTER) 0.88f else 0.72f

        // Twin swingarm beams gripping rear axle + stationary rear brake caliper
        for (s in floatArrayOf(-1f, 1f)) {
            addTube(body, s * 0.12f, 0.42f, -0.22f, 0.025f, 0.042f, s * 0.14f, wheelR, rearZ, 0.022f, 0.032f, 5, 0.62f, 0.65f, 0.70f, 0.85f)
            // Subframe tail struts
            addTube(body, s * 0.09f, 0.60f, -0.20f, 0.018f, 0.018f, s * 0.07f, 0.80f, -0.86f, 0.014f, 0.014f, 4, frameR, frameG, frameB, frameMat)
        }
        if (isLod0) {
            // Stationary rear brake caliper + spring monoshock coil
            body.addBox(0.11f, wheelR + 0.11f, rearZ + 0.05f, 0.026f, 0.045f, 0.055f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
            addTube(body, 0f, 0.44f, -0.35f, 0.030f, 0.030f, 0f, 0.64f, -0.24f, 0.030f, 0.030f, 6, ar, ag, ab, 0.82f)
        }

        // Detailed Engine Crankcase & Cylinder Bank (V-twin chrome fins on Chopper, compact inline-4/V4 on sportbikes)
        if (style == VehicleStyle.CHOPPER) {
            body.addBox(0f, 0.40f, 0.05f, 0.15f, 0.14f, 0.24f, 0.76f, 0.80f, 0.86f, 0.92f, U0, V0, U1, V1)
            // Classic V-Twin cylinders angled V forward & back
            addTube(body, 0f, 0.48f, 0.06f, 0.095f, 0.095f, 0f, 0.72f, 0.20f, 0.090f, 0.090f, tubeSides, 0.82f, 0.85f, 0.90f, 0.94f)
            addTube(body, 0f, 0.48f, 0.00f, 0.095f, 0.095f, 0f, 0.72f, -0.14f, 0.090f, 0.090f, tubeSides, 0.82f, 0.85f, 0.90f, 0.94f)
            // Long twin chrome cruiser frame cradles
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.10f, 0.30f, -0.18f, 0.020f, 0.020f, s * 0.09f, 0.86f, 0.58f, 0.020f, 0.020f, 5, 0.84f, 0.87f, 0.92f, 0.94f)
            }
        } else if (style != VehicleStyle.LIGHTCYCLE) {
            // Engine core + clutch cover + radiator
            body.addBox(0f, 0.43f, 0.06f, 0.14f, 0.16f, 0.24f, 0.22f, 0.24f, 0.28f, 0.75f, U0, V0, U1, V1)
            body.addBox(0f, 0.50f, 0.42f, 0.14f, 0.13f, 0.04f, 0.36f, 0.39f, 0.44f, 0.65f, U0, V0, U1, V1)
            // Exposed tubular trellis / twin-spar chassis rails
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.12f, 0.58f, -0.16f, 0.022f, 0.026f, s * 0.10f, 0.78f, 0.54f, 0.020f, 0.024f, 5, frameR, frameG, frameB, frameMat)
                if (style == VehicleStyle.STREETFIGHTER) {
                    addTube(body, s * 0.13f, 0.48f, -0.05f, 0.015f, 0.015f, s * 0.11f, 0.74f, 0.42f, 0.015f, 0.015f, 4, frameR, frameG, frameB, frameMat)
                }
            }
        }

        // Footpeg rearsets
        val pegZ = if (style == VehicleStyle.CHOPPER) 0.28f else -0.22f
        val pegY = if (style == VehicleStyle.CHOPPER) 0.36f else 0.42f
        for (s in floatArrayOf(-1f, 1f)) {
            addTube(body, s * 0.12f, pegY, pegZ, 0.015f, 0.015f, s * 0.25f, pegY, pegZ, 0.014f, 0.014f, 4, 0.75f, 0.78f, 0.84f, 0.88f)
        }
    }

    private fun emitBikeBodywork(
        body: MeshBuilder,
        style: VehicleStyle,
        frontZ: Float,
        rearZ: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        tubeSides: Int,
        isLod0: Boolean
    ): List<Triple<Float, Float, Float>> {
        if (style == VehicleStyle.LIGHTCYCLE) {
            // Sweeping futuristic arched Lightcycle aero shell bridging wheel hubs + glowing neon light strips
            val archStations = listOf(
                bikeShellRing(-0.96f, 0.34f, 0.78f, 0.16f, sr, sg, sb),
                bikeShellRing(-0.48f, 0.42f, 0.86f, 0.21f, sr, sg, sb),
                bikeShellRing(0.02f, 0.38f, 0.90f, 0.23f, sr, sg, sb),
                bikeShellRing(0.50f, 0.34f, 0.82f, 0.20f, sr, sg, sb),
                bikeShellRing(0.92f, 0.32f, 0.64f, 0.15f, sr, sg, sb)
            )
            addSmoothLoft(body, archStations, closedLoop = true, capStart = true, capEnd = true)

            // Twin glowing side neon energy conduits along full body arc
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.18f, 0.56f, -0.86f, 0.024f, 0.032f, s * 0.23f, 0.65f, 0.02f, 0.026f, 0.036f, 6, pr, pg, pb, 1.9f)
                addTube(body, s * 0.23f, 0.65f, 0.02f, 0.026f, 0.036f, s * 0.16f, 0.50f, 0.84f, 0.022f, 0.030f, 6, pr, pg, pb, 1.9f)
            }
            // Twin rear jet turbine nozzles
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.10f, 0.52f, -0.82f, 0.055f, 0.055f, s * 0.10f, 0.52f, -1.02f, 0.048f, 0.048f, tubeSides, 0.72f, 0.76f, 0.82f, 0.92f)
            }
            return listOf(Triple(-0.10f, 0.52f, -1.06f), Triple(0.10f, 0.52f, -1.06f))
        }

        if (style == VehicleStyle.CHOPPER) {
            // Classic sculpted chrome teardrop fuel tank
            val tankStations = listOf(
                bikeShellRing(-0.08f, 0.66f, 0.82f, 0.11f, sr, sg, sb),
                bikeShellRing(0.14f, 0.66f, 0.92f, 0.19f, pr, pg, pb),
                bikeShellRing(0.36f, 0.68f, 0.95f, 0.18f, pr, pg, pb),
                bikeShellRing(0.56f, 0.72f, 0.89f, 0.12f, ar, ag, ab)
            )
            addSmoothLoft(body, tankStations, closedLoop = true, capStart = true, capEnd = true)

            // Low solo cruiser leather saddle + rear hugged bobtail fender + vertical chrome sissy bar
            body.addBox(0f, 0.64f, -0.22f, 0.14f, 0.05f, 0.22f, 0.10f, 0.10f, 0.12f, 0.25f, U0, V0, U1, V1)
            val fenderStations = listOf(
                bikeShellRing(-0.98f, 0.56f, 0.68f, 0.12f, pr, pg, pb),
                bikeShellRing(-0.74f, 0.62f, 0.72f, 0.14f, pr, pg, pb),
                bikeShellRing(-0.46f, 0.58f, 0.68f, 0.13f, pr, pg, pb)
            )
            addSmoothLoft(body, fenderStations, closedLoop = true, capStart = true, capEnd = true)
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.08f, 0.66f, -0.78f, 0.015f, 0.015f, s * 0.06f, 1.02f, -0.92f, 0.014f, 0.014f, 5, 0.86f, 0.89f, 0.94f, 0.94f)
            }
            addTube(body, -0.06f, 1.02f, -0.92f, 0.014f, 0.014f, 0.06f, 1.02f, -0.92f, 0.014f, 0.014f, 5, 0.86f, 0.89f, 0.94f, 0.94f)

            // Twin long chrome shotgun exhaust pipes
            for (s in floatArrayOf(-1f, 1f)) {
                addTube(body, s * 0.14f, 0.42f, 0.10f, 0.034f, 0.034f, s * 0.17f, 0.36f, -0.92f, 0.038f, 0.038f, tubeSides, 0.86f, 0.89f, 0.94f, 0.95f)
            }
            return listOf(Triple(-0.17f, 0.36f, -0.96f), Triple(0.17f, 0.36f, -0.96f))
        }

        // SUPERBIKE / MOTOGP / STREETFIGHTER: Sculpted multi-station fuel tank + tail section + fairing
        val tankStations = listOf(
            bikeShellRing(-0.18f, 0.66f, 0.82f, 0.12f, pr * 0.9f, pg * 0.9f, pb * 0.9f),
            bikeShellRing(0.04f, 0.64f, 0.96f, 0.21f, pr, pg, pb),
            bikeShellRing(0.26f, 0.62f, 0.98f, 0.20f, pr, pg, pb),
            bikeShellRing(0.46f, 0.66f, 0.88f, 0.16f, sr, sg, sb)
        )
        addSmoothLoft(body, tankStations, closedLoop = true, capStart = true, capEnd = true)

        // Sculpted race seat + sharp upswept superbike tail cowl
        body.addBox(0f, 0.74f, -0.24f, 0.13f, 0.045f, 0.20f, 0.10f, 0.10f, 0.12f, 0.22f, U0, V0, U1, V1)
        val tailStations = listOf(
            bikeShellRing(-0.98f, 0.82f, 0.92f, 0.055f, ar, ag, ab),
            bikeShellRing(-0.72f, 0.76f, 0.90f, 0.12f, pr, pg, pb),
            bikeShellRing(-0.44f, 0.70f, 0.84f, 0.14f, pr, pg, pb)
        )
        addSmoothLoft(body, tailStations, closedLoop = true, capStart = true, capEnd = true)

        if (style == VehicleStyle.SUPERBIKE || style == VehicleStyle.MOTOGP) {
            // Aerodynamic full-fairing side panels, belly pan & tinted smoked bubble windscreen
            val noseStations = listOf(
                bikeShellRing(0.28f, 0.36f, 0.92f, 0.19f, sr, sg, sb),
                bikeShellRing(0.54f, 0.44f, 0.94f, 0.18f, pr, pg, pb),
                bikeShellRing(0.76f, 0.56f, 0.90f, 0.14f, pr, pg, pb),
                bikeShellRing(0.90f, 0.66f, 0.80f, 0.08f, ar, ag, ab)
            )
            addSmoothLoft(body, noseStations, closedLoop = true, capStart = true, capEnd = true)

            // Smoked bubble windscreen
            val screenStations = listOf(
                bikeShellRing(0.42f, 0.96f, 1.07f, 0.12f, 0.06f, 0.10f, 0.15f, mat = 0.96f),
                bikeShellRing(0.62f, 0.90f, 1.01f, 0.13f, 0.06f, 0.10f, 0.15f, mat = 0.96f),
                bikeShellRing(0.84f, 0.78f, 0.86f, 0.10f, 0.06f, 0.10f, 0.15f, mat = 0.96f)
            )
            addSmoothLoft(body, screenStations, closedLoop = true, capStart = true, capEnd = true)

            if (style == VehicleStyle.MOTOGP) {
                // Iconic MotoGP front carbon aero downforce winglets & ram-air nose duct
                for (s in floatArrayOf(-1f, 1f)) {
                    body.addBox(s * 0.24f, 0.74f, 0.66f, 0.11f, 0.016f, 0.12f, 0.11f, 0.12f, 0.14f, 0.65f, U0, V0, U1, V1)
                    body.addBox(s * 0.34f, 0.76f, 0.64f, 0.014f, 0.045f, 0.11f, ar, ag, ab, 0.85f, U0, V0, U1, V1)
                }
                body.addBox(0f, 0.74f, 0.89f, 0.06f, 0.032f, 0.04f, 0.05f, 0.05f, 0.06f, 0.2f, U0, V0, U1, V1)
            }
        } else {
            // STREETFIGHTER compact underbelly chin spoiler
            body.addBox(0f, 0.32f, 0.16f, 0.12f, 0.055f, 0.24f, sr, sg, sb, 0.72f, U0, V0, U1, V1)
        }

        // Upswept Titanium GP Exhaust Header & Megaphone Canister
        addTube(body, 0.13f, 0.36f, 0.05f, 0.028f, 0.028f, 0.18f, 0.42f, -0.34f, 0.032f, 0.032f, tubeSides, 0.72f, 0.68f, 0.60f, 0.90f)
        addTube(body, 0.18f, 0.42f, -0.34f, 0.042f, 0.042f, 0.19f, 0.58f, -0.78f, 0.054f, 0.054f, tubeSides, 0.78f, 0.81f, 0.86f, 0.94f)
        return listOf(Triple(0.19f, 0.58f, -0.82f))
    }

    private fun bikeShellRing(
        z: Float,
        yBot: Float,
        yTop: Float,
        halfW: Float,
        r: Float, g: Float, b: Float,
        mat: Float = 0.92f
    ): List<LoftPoint> {
        val yMid = (yBot + yTop) * 0.52f
        val yUpper = yBot + (yTop - yBot) * 0.80f
        val yLower = yBot + (yTop - yBot) * 0.22f
        return listOf(
            LoftPoint(0f, yBot, z, r * 0.85f, g * 0.85f, b * 0.85f, mat),
            LoftPoint(halfW * 0.70f, yLower, z, r * 0.92f, g * 0.92f, b * 0.92f, mat),
            LoftPoint(halfW, yMid, z, r, g, b, mat),
            LoftPoint(halfW * 0.68f, yUpper, z, r * 1.04f, g * 1.04f, b * 1.04f, mat),
            LoftPoint(0f, yTop, z, (r * 1.06f).coerceAtMost(1f), (g * 1.06f).coerceAtMost(1f), (b * 1.06f).coerceAtMost(1f), mat),
            LoftPoint(-halfW * 0.68f, yUpper, z, r * 1.04f, g * 1.04f, b * 1.04f, mat),
            LoftPoint(-halfW, yMid, z, r, g, b, mat),
            LoftPoint(-halfW * 0.70f, yLower, z, r * 0.92f, g * 0.92f, b * 0.92f, mat)
        )
    }

    /**
     * Builds front steering assembly in fork-pivot local coordinates `(0, y - pivotY, z - pivotZ)`
     * so `VehicleSceneDrawer` rotates forks, handlebars, fender, and headlight cleanly around steering head!
     */
    private fun emitFrontFork(
        fork: MeshBuilder,
        style: VehicleStyle,
        wheelR: Float,
        frontZ: Float,
        pivotY: Float,
        pivotZ: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        tubeSides: Int,
        isLod0: Boolean
    ) {
        val axleY = wheelR - pivotY
        val axleZ = frontZ - pivotZ
        val isChopper = style == VehicleStyle.CHOPPER
        val isLightcycle = style == VehicleStyle.LIGHTCYCLE

        val forkR = if (isChopper) 0.88f else if (style == VehicleStyle.MOTOGP || style == VehicleStyle.SUPERBIKE) 0.85f else 0.74f
        val forkG = if (isChopper) 0.90f else if (style == VehicleStyle.MOTOGP || style == VehicleStyle.SUPERBIKE) 0.70f else 0.76f
        val forkB = if (isChopper) 0.94f else if (style == VehicleStyle.MOTOGP || style == VehicleStyle.SUPERBIKE) 0.25f else 0.80f

        val forkHalfSpread = if (isChopper) 0.13f else 0.115f
        for (s in floatArrayOf(-1f, 1f)) {
            val sx = s * forkHalfSpread
            // Upper stanchion (anodized gold Ohlins or chrome)
            addTube(fork, sx, 0.04f, -0.02f, 0.025f, 0.025f, sx, axleY * 0.52f, axleZ * 0.52f, 0.025f, 0.025f, tubeSides, forkR, forkG, forkB, 0.92f)
            // Lower fork slider down to front axle
            addTube(fork, sx, axleY * 0.50f, axleZ * 0.50f, 0.022f, 0.022f, sx, axleY, axleZ, 0.020f, 0.020f, tubeSides, 0.24f, 0.26f, 0.30f, 0.88f)
        }

        // Triple clamps & steering stem
        fork.addBox(0f, 0.01f, -0.01f, forkHalfSpread * 1.15f, 0.020f, 0.042f, 0.16f, 0.17f, 0.20f, 0.85f, U0, V0, U1, V1)
        fork.addBox(0f, -0.14f, 0.05f, forkHalfSpread * 1.12f, 0.020f, 0.040f, 0.16f, 0.17f, 0.20f, 0.85f, U0, V0, U1, V1)

        // Hugged front mudguard over front wheel
        val fenderZ = axleZ - 0.04f
        val fenderY = axleY + wheelR + 0.04f
        if (!isLightcycle) {
            val fStations = listOf(
                bikeShellRing(fenderZ - 0.18f, fenderY - 0.04f, fenderY, 0.09f, pr, pg, pb),
                bikeShellRing(fenderZ, fenderY - 0.02f, fenderY + 0.03f, 0.095f, pr, pg, pb),
                bikeShellRing(fenderZ + 0.16f, fenderY - 0.06f, fenderY - 0.01f, 0.085f, pr, pg, pb)
            )
            addSmoothLoft(fork, fStations, closedLoop = true, capStart = true, capEnd = true)
        }

        // Handlebars + Grips (clip-ons on sportbikes, wide street bar on Streetfighter, swept cruiser bars on Chopper)
        val gripY = when {
            isChopper -> 0.22f
            style == VehicleStyle.STREETFIGHTER -> 0.12f
            else -> 0.03f
        }
        val gripZ = when {
            isChopper -> -0.18f
            style == VehicleStyle.STREETFIGHTER -> -0.06f
            else -> -0.05f
        }
        val barWidth = if (isChopper) 0.35f else if (style == VehicleStyle.STREETFIGHTER) 0.32f else 0.27f
        for (s in floatArrayOf(-1f, 1f)) {
            addTube(fork, s * 0.08f, 0.03f, -0.01f, 0.014f, 0.014f, s * barWidth, gripY, gripZ, 0.014f, 0.014f, 5, 0.72f, 0.75f, 0.80f, 0.88f)
            // Rubber grip + accent bar-end
            addTube(fork, s * (barWidth - 0.08f), gripY, gripZ, 0.019f, 0.019f, s * barWidth, gripY, gripZ, 0.019f, 0.019f, 6, 0.09f, 0.10f, 0.11f, 0.25f)
            if (isLod0 && style != VehicleStyle.MOTOGP && !isLightcycle) {
                // Compact bar mirror
                addTube(fork, s * (barWidth - 0.06f), gripY, gripZ, 0.008f, 0.008f, s * (barWidth + 0.02f), gripY + 0.11f, gripZ + 0.03f, 0.008f, 0.008f, 4, 0.18f, 0.19f, 0.22f, 0.7f)
                addEllipsoid(fork, s * (barWidth + 0.02f), gripY + 0.12f, gripZ + 0.03f, 0.048f, 0.028f, 0.024f, 2, 5, sr, sg, sb, 0.85f)
            }
        }

        // Front Brake Caliper (stationary relative to fork)
        if (isLod0 && !isLightcycle) {
            fork.addBox(forkHalfSpread * 0.85f, axleY + 0.09f, axleZ - 0.12f, 0.024f, 0.042f, 0.048f, ar, ag, ab, 0.88f, U0, V0, U1, V1)
        }

        // Emissive LED Headlight + Streetfighter cowl mask / Chopper Chrome Bucket
        val hlY = if (isChopper) -0.05f else if (isLightcycle) -0.08f else -0.06f
        val hlZ = if (isChopper) 0.14f else 0.24f
        if (style == VehicleStyle.STREETFIGHTER) {
            fork.addBox(0f, hlY, hlZ - 0.03f, 0.11f, 0.085f, 0.07f, pr, pg, pb, 0.90f, U0, V0, U1, V1)
            fork.addBox(-0.055f, hlY - 0.01f, hlZ + 0.04f, 0.042f, 0.026f, 0.022f, 0.92f, 0.97f, 1.0f, 1.92f, U0, V0, U1, V1)
            fork.addBox(0.055f, hlY - 0.01f, hlZ + 0.04f, 0.042f, 0.026f, 0.022f, 0.92f, 0.97f, 1.0f, 1.92f, U0, V0, U1, V1)
        } else if (isChopper) {
            addEllipsoid(fork, 0f, hlY, hlZ - 0.02f, 0.085f, 0.085f, 0.09f, 3, 8, 0.84f, 0.87f, 0.92f, 0.94f)
            addEllipsoid(fork, 0f, hlY, hlZ + 0.06f, 0.068f, 0.068f, 0.025f, 2, 8, 0.95f, 0.96f, 0.88f, 1.92f)
        } else {
            fork.addBox(-0.06f, hlY, hlZ, 0.045f, 0.022f, 0.03f, 0.92f, 0.97f, 1.0f, 1.92f, U0, V0, U1, V1)
            fork.addBox(0.06f, hlY, hlZ, 0.045f, 0.022f, 0.03f, 0.92f, 0.97f, 1.0f, 1.92f, U0, V0, U1, V1)
        }
    }

    /**
     * Builds smoothed anatomical rider in pelvis-pivot local coordinates `(0, y - pivotY, z - pivotZ)`
     * so `VehicleSceneDrawer` leans rider smoothly into turns without detaching legs from the tank!
     */
    private fun emitRider(
        rider: MeshBuilder,
        style: VehicleStyle,
        pivotY: Float,
        pivotZ: Float,
        forkPivotY: Float,
        forkPivotZ: Float,
        pr: Float, pg: Float, pb: Float,
        sr: Float, sg: Float, sb: Float,
        ar: Float, ag: Float, ab: Float,
        isLod0: Boolean
    ) {
        val segs = if (isLod0) 8 else 5
        val isChopper = style == VehicleStyle.CHOPPER
        val isLightcycle = style == VehicleStyle.LIGHTCYCLE

        val suitR = if (isChopper) 0.14f else sr * 0.55f + 0.08f
        val suitG = if (isChopper) 0.13f else sg * 0.55f + 0.08f
        val suitB = if (isChopper) 0.15f else sb * 0.55f + 0.10f

        // Pose waypoints in world coords, then converted to rider-pivot local space
        val hipY = (if (isChopper) 0.72f else 0.84f) - pivotY
        val hipZ = (if (isChopper) -0.24f else -0.26f) - pivotZ
        val shoulderY = (when {
            isChopper -> 1.24f
            style == VehicleStyle.STREETFIGHTER -> 1.22f
            isLightcycle -> 1.08f
            else -> 1.12f
        }) - pivotY
        val shoulderZ = (when {
            isChopper -> -0.18f
            style == VehicleStyle.STREETFIGHTER -> 0.02f
            isLightcycle -> 0.22f
            else -> 0.14f
        }) - pivotZ

        val helmY = shoulderY + (if (isChopper) 0.22f else 0.15f)
        val helmZ = shoulderZ + (if (isChopper) 0.04f else 0.16f)

        // Torso smooth anatomical tube (pelvis -> chest) + MotoGP aero back hump
        addTube(rider, 0f, hipY, hipZ, 0.14f, 0.12f, 0f, shoulderY, shoulderZ, 0.19f, 0.14f, segs, suitR, suitG, suitB, 0.42f)
        if (!isChopper) {
            // Racing suit speed hump & spine stripe
            addTube(rider, 0f, hipY + 0.08f, hipZ + 0.03f, 0.08f, 0.07f, 0f, shoulderY + 0.06f, shoulderZ - 0.06f, 0.07f, 0.09f, segs, pr, pg, pb, if (isLightcycle) 1.75f else 0.82f)
        }

        // Target handlebar grip location in rider-pivot local space
        val gripYWorld = forkPivotY + when {
            isChopper -> 0.22f
            style == VehicleStyle.STREETFIGHTER -> 0.12f
            else -> 0.03f
        }
        val gripZWorld = forkPivotZ + when {
            isChopper -> -0.18f
            style == VehicleStyle.STREETFIGHTER -> -0.06f
            else -> -0.05f
        }
        val barHalf = if (isChopper) 0.31f else if (style == VehicleStyle.STREETFIGHTER) 0.29f else 0.24f
        val gripY = gripYWorld - pivotY
        val gripZ = gripZWorld - pivotZ

        for (s in floatArrayOf(-1f, 1f)) {
            val shX = s * 0.18f
            val elbX = s * (if (isChopper) 0.24f else 0.23f)
            val elbY = (shoulderY + gripY) * 0.48f - 0.04f
            val elbZ = (shoulderZ + gripZ) * 0.50f - 0.04f

            // Upper arm + Forearm + Racing glove
            addTube(rider, shX, shoulderY, shoulderZ, 0.062f, 0.062f, elbX, elbY, elbZ, 0.052f, 0.052f, segs, suitR, suitG, suitB, 0.42f)
            addTube(rider, elbX, elbY, elbZ, 0.050f, 0.050f, s * barHalf, gripY, gripZ, 0.038f, 0.038f, segs, ar, ag, ab, 0.45f)

            // Thighs + Knees hugging tank + Shins & Boots down to footpegs
            val kneeX = s * (if (isChopper) 0.21f else 0.20f)
            val kneeY = (if (isChopper) 0.64f else 0.72f) - pivotY
            val kneeZ = (if (isChopper) 0.12f else 0.08f) - pivotZ
            val pegX = s * 0.20f
            val pegY = (if (isChopper) 0.38f else 0.44f) - pivotY
            val pegZ = (if (isChopper) 0.28f else -0.22f) - pivotZ

            addTube(rider, s * 0.10f, hipY, hipZ, 0.082f, 0.082f, kneeX, kneeY, kneeZ, 0.068f, 0.068f, segs, suitR, suitG, suitB, 0.40f)
            // Knee slider puck on sportbikes
            if (!isChopper && isLod0) {
                addEllipsoid(rider, kneeX + s * 0.03f, kneeY, kneeZ, 0.03f, 0.045f, 0.055f, 2, 5, ar, ag, ab, 0.78f)
            }
            addTube(rider, kneeX, kneeY, kneeZ, 0.062f, 0.062f, pegX, pegY, pegZ, 0.046f, 0.054f, segs, 0.11f, 0.11f, 0.13f, 0.35f)
            // Racing boot
            rider.addBox(pegX, pegY - 0.03f, pegZ + 0.05f, 0.044f, 0.040f, 0.10f, 0.10f, 0.10f, 0.12f, 0.35f, U0, V0, U1, V1)
        }

        // Sculpted Aerodynamic Racing Helmet (smooth ellipsoid + rear aero wing + curved dark visor)
        val helmR = if (isLightcycle) 0.12f else ar
        val helmG = if (isLightcycle) 0.14f else ag
        val helmB = if (isLightcycle) 0.18f else ab
        addEllipsoid(
            rider,
            0f, helmY, helmZ,
            rx = 0.132f, ry = 0.138f, rz = 0.158f,
            latRings = if (isLod0) 5 else 3,
            lonSegs = if (isLod0) 10 else 6,
            r = helmR, g = helmG, b = helmB, matMode = 0.92f
        )
        // Curved reflective visor shield on front face
        addEllipsoid(
            rider,
            0f, helmY + 0.005f, helmZ + 0.048f,
            rx = 0.118f, ry = 0.055f, rz = 0.122f,
            latRings = 3,
            lonSegs = if (isLod0) 8 else 5,
            r = 0.04f, g = 0.07f, b = 0.12f, matMode = 0.96f
        )
        if (isLightcycle && isLod0) {
            // Neon visor rim arc
            addTube(rider, -0.10f, helmY + 0.03f, helmZ + 0.09f, 0.012f, 0.012f, 0.10f, helmY + 0.03f, helmZ + 0.09f, 0.012f, 0.012f, 5, pr, pg, pb, 1.9f)
        } else if (!isChopper && isLod0) {
            // Helmet rear aero spoiler fin
            rider.addBox(0f, helmY + 0.07f, helmZ - 0.14f, 0.065f, 0.024f, 0.06f, pr, pg, pb, 0.88f, U0, V0, U1, V1)
        }
    }
}
