package com.example.model

import androidx.compose.ui.graphics.Color

enum class StuntSegmentType {
    START_PAD,
    STRAIGHT,
    RAMP,
    GAP,
    LANDING_PAD,
    NARROW_BEAM,
    CURVE,
    BANKED_CURVE,
    VERTICAL_LOOP,
    CORKSCREW,
    CHECKPOINT_GATE,
    FINISH_PLATFORM
}

data class StuntSegment(
    val id: String,
    val type: StuntSegmentType,
    val lengthMeters: Float,
    val halfWidthMeters: Float = 7.4f,
    val elevationDeltaMeters: Float = 0f,
    val curveAngleDeg: Float = 0f,
    val bankingDeg: Float = 0f,
    val loopRadiusMeters: Float = 0f,
    val corkscrewTwistDeg: Float = 0f,
    val hasBoostPad: Boolean = false,
    val hasCheckpoint: Boolean = false
)

enum class StuntObstacleMotion {
    SWEEPER_X,
    PISTON_Y,
    PENDULUM_ARC,
    GATE_BLADE
}

data class StuntDynamicObstacle(
    val id: String,
    val segmentId: String,
    val segmentT: Float = 0.5f,
    val motion: StuntObstacleMotion,
    val halfWidthM: Float = 1.6f,
    val halfHeightM: Float = 1.3f,
    val halfDepthM: Float = 1.1f,
    val amplitudeM: Float = 5.0f,
    val speedHz: Float = 0.45f,
    val phaseOffsetRad: Float = 0f,
    val baseHeightOffsetM: Float = 1.3f
)

data class StuntCourse(
    val id: String,
    val name: String,
    val subtitle: String,
    val location: String,
    val description: String,
    val difficulty: Difficulty,
    val scenery: SceneryType,
    val surfaceType: SurfaceType,
    val isNight: Boolean,
    val skyColorTop: Color,
    val skyColorBottom: Color,
    val fogColor: Color,
    val fogDensity: Float,
    val sunColor: Color,
    val accentColor: Color,
    val deckColor: Color,
    val railColor: Color,
    val bronzeScore: Int,
    val silverScore: Int,
    val goldScore: Int,
    val parTimeSec: Float,
    val targetTricks: Int,
    val highlights: List<String>,
    val segments: List<StuntSegment>,
    val dynamicObstacles: List<StuntDynamicObstacle> = emptyList()
) {
    /** Converts course palette into a compatible Track shell so existing sky & texture generators work seamlessly. */
    fun toVisualTrackTemplate(): Track {
        return Track(
            id = id,
            name = name,
            location = location,
            description = description,
            difficulty = difficulty,
            laps = 1,
            skyColorTop = skyColorTop,
            skyColorBottom = skyColorBottom,
            roadColor1 = deckColor,
            roadColor2 = deckColor,
            curbColor1 = accentColor,
            curbColor2 = Color(0xFFF1F5F9),
            laneLineColor = Color(0xFFE2E8F0),
            groundColor1 = Color(0xFF1A2233),
            groundColor2 = Color(0xFF121826),
            horizonFeaturesColor = accentColor,
            patterns = listOf(TrackSegmentPattern(120, 0f, 0f)),
            scenery = scenery,
            surfaceType = surfaceType,
            barrierStyle = if (isNight) BarrierStyle.NEON_RAIL else BarrierStyle.ARMCO_GUARDRAIL,
            fogColor = fogColor,
            fogDensity = fogDensity,
            sunColor = sunColor,
            isNight = isNight
        )
    }
}

object StuntCourseCatalog {
    val courses: List<StuntCourse> = listOf(
        // 1. SKYLINE LAUNCH — High-altitude futuristic city ramps, chasm gaps, narrow beams & banked skyline bowl
        StuntCourse(
            id = "stunt_01",
            name = "Skyline Launch",
            subtitle = "Megacity Sky-Deck Run",
            location = "Neo-Zenith Skyline, 240m ASL",
            description = "Boost off towering rooftop kickers across open city chasms, thread a narrow sky-beam, and stick the mega finale jump.",
            difficulty = Difficulty.AMATEUR,
            scenery = SceneryType.CITY_SKYSCRAPERS,
            surfaceType = SurfaceType.DRY_ASPHALT,
            isNight = true,
            skyColorTop = Color(0xFF060B1E),
            skyColorBottom = Color(0xFF18315A),
            fogColor = Color(0xFF0E1D3B),
            fogDensity = 0.0014f,
            sunColor = Color(0xFF7DD3FC),
            accentColor = Color(0xFF38BDF8),
            deckColor = Color(0xFF2B3447),
            railColor = Color(0xFF0EA5E9),
            bronzeScore = 3500,
            silverScore = 7500,
            goldScore = 12500,
            parTimeSec = 52f,
            targetTricks = 5,
            highlights = listOf("3 SKYLINE GAPS", "NARROW SKY-BEAM", "125° BANKED BOWL"),
            segments = listOf(
                StuntSegment("s1_start", StuntSegmentType.START_PAD, lengthMeters = 50f, halfWidthMeters = 9.4f),
                StuntSegment("s1_acc", StuntSegmentType.STRAIGHT, lengthMeters = 78f, halfWidthMeters = 8.4f, hasBoostPad = true),
                StuntSegment("s1_ramp1", StuntSegmentType.RAMP, lengthMeters = 36f, halfWidthMeters = 8.0f, elevationDeltaMeters = 10.4f, hasBoostPad = true),
                StuntSegment("s1_gap1", StuntSegmentType.GAP, lengthMeters = 36f, halfWidthMeters = 8.8f, elevationDeltaMeters = -6.0f),
                StuntSegment("s1_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 64f, halfWidthMeters = 10.6f, hasCheckpoint = true),
                StuntSegment("s1_beam", StuntSegmentType.NARROW_BEAM, lengthMeters = 92f, halfWidthMeters = 3.30f, elevationDeltaMeters = 2.0f),
                StuntSegment("s1_cp_pre2", StuntSegmentType.CHECKPOINT_GATE, lengthMeters = 48f, halfWidthMeters = 8.4f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s1_ramp2", StuntSegmentType.RAMP, lengthMeters = 38f, halfWidthMeters = 8.2f, elevationDeltaMeters = 11.4f, hasBoostPad = true),
                StuntSegment("s1_gap2", StuntSegmentType.GAP, lengthMeters = 42f, halfWidthMeters = 9.4f, elevationDeltaMeters = -7.0f),
                StuntSegment("s1_land2", StuntSegmentType.LANDING_PAD, lengthMeters = 64f, halfWidthMeters = 10.8f, hasCheckpoint = true),
                StuntSegment("s1_bank", StuntSegmentType.BANKED_CURVE, lengthMeters = 156f, halfWidthMeters = 8.8f, curveAngleDeg = 125f, bankingDeg = 24f, hasBoostPad = true),
                StuntSegment("s1_runup", StuntSegmentType.STRAIGHT, lengthMeters = 68f, halfWidthMeters = 8.4f, hasBoostPad = true),
                StuntSegment("s1_final_ramp", StuntSegmentType.RAMP, lengthMeters = 42f, halfWidthMeters = 8.4f, elevationDeltaMeters = 13.8f, hasBoostPad = true),
                StuntSegment("s1_final_gap", StuntSegmentType.GAP, lengthMeters = 48f, halfWidthMeters = 10.4f, elevationDeltaMeters = -8.0f),
                StuntSegment("s1_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 78f, halfWidthMeters = 12.2f)
            )
        ),

        // 2. LOOP BREAKER — Vertical 360 loop-the-loop, corkscrew twist ribbon & high-speed stunt arena
        StuntCourse(
            id = "stunt_02",
            name = "Loop Breaker",
            subtitle = "Gravity-Defying Test Arena",
            location = "Aegis Cyber Proving Grounds",
            description = "Maintain apex throttle into a full 360-degree vertical loop, carve a corkscrew helix, and chain aerial combos.",
            difficulty = Difficulty.PRO,
            scenery = SceneryType.NEON_GRID,
            surfaceType = SurfaceType.ORBITAL_MAGLEV,
            isNight = true,
            skyColorTop = Color(0xFF0A0524),
            skyColorBottom = Color(0xFF31105E),
            fogColor = Color(0xFF1A093A),
            fogDensity = 0.0013f,
            sunColor = Color(0xFFF472B6),
            accentColor = Color(0xFFF43F5E),
            deckColor = Color(0xFF231D3D),
            railColor = Color(0xFFA855F7),
            bronzeScore = 5000,
            silverScore = 9800,
            goldScore = 15500,
            parTimeSec = 58f,
            targetTricks = 7,
            highlights = listOf("360° VERTICAL LOOP", "360° CORKSCREW", "ORBITAL CHASM RAMPS"),
            segments = listOf(
                StuntSegment("s2_start", StuntSegmentType.START_PAD, lengthMeters = 48f, halfWidthMeters = 9.2f),
                StuntSegment("s2_runup", StuntSegmentType.STRAIGHT, lengthMeters = 92f, halfWidthMeters = 8.4f, hasBoostPad = true),
                StuntSegment("s2_loop", StuntSegmentType.VERTICAL_LOOP, lengthMeters = 150.8f, halfWidthMeters = 7.4f, loopRadiusMeters = 24f),
                StuntSegment("s2_loop_exit", StuntSegmentType.LANDING_PAD, lengthMeters = 58f, halfWidthMeters = 9.2f, hasCheckpoint = true),
                StuntSegment("s2_sweeper", StuntSegmentType.BANKED_CURVE, lengthMeters = 148f, halfWidthMeters = 8.6f, curveAngleDeg = 115f, bankingDeg = 28f, hasBoostPad = true),
                StuntSegment("s2_kicker", StuntSegmentType.RAMP, lengthMeters = 36f, halfWidthMeters = 8.2f, elevationDeltaMeters = 10.6f, hasBoostPad = true),
                StuntSegment("s2_gap1", StuntSegmentType.GAP, lengthMeters = 38f, halfWidthMeters = 9.2f, elevationDeltaMeters = -6.5f),
                StuntSegment("s2_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 62f, halfWidthMeters = 10.6f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s2_cork", StuntSegmentType.CORKSCREW, lengthMeters = 136f, halfWidthMeters = 8.0f, elevationDeltaMeters = 4.0f, curveAngleDeg = 32f, corkscrewTwistDeg = 360f),
                StuntSegment("s2_post_cork", StuntSegmentType.CHECKPOINT_GATE, lengthMeters = 54f, halfWidthMeters = 8.8f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s2_final_ramp", StuntSegmentType.RAMP, lengthMeters = 40f, halfWidthMeters = 8.4f, elevationDeltaMeters = 12.6f, hasBoostPad = true),
                StuntSegment("s2_final_gap", StuntSegmentType.GAP, lengthMeters = 44f, halfWidthMeters = 10.0f, elevationDeltaMeters = -7.0f),
                StuntSegment("s2_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 78f, halfWidthMeters = 12.0f)
            )
        ),

        // 3. CANYON GAUNTLET — Suspended steel gorge spans, split kickers, precision beams & mega canyon leap
        StuntCourse(
            id = "stunt_03",
            name = "Canyon Gauntlet",
            subtitle = "Red-Rock Abyss Challenge",
            location = "Diablo Gorge Mesa",
            description = "Thread suspended steel girders over sheer canyon drops, survive rough mesa landings, and soar 54 meters across Diablo Gorge.",
            difficulty = Difficulty.MASTER,
            scenery = SceneryType.GOLDEN_DUNES,
            surfaceType = SurfaceType.RALLY_GRAVEL,
            isNight = false,
            skyColorTop = Color(0xFF1D4ED8),
            skyColorBottom = Color(0xFFF59E0B),
            fogColor = Color(0xFFD97706),
            fogDensity = 0.0012f,
            sunColor = Color(0xFFFFEDD5),
            accentColor = Color(0xFFF97316),
            deckColor = Color(0xFF47372B),
            railColor = Color(0xFFEA580C),
            bronzeScore = 5500,
            silverScore = 10800,
            goldScore = 16500,
            parTimeSec = 60f,
            targetTricks = 7,
            highlights = listOf("54M GORGE CHASM", "CURVED STEEL BEAMS", "BANKED MESA TURN"),
            segments = listOf(
                StuntSegment("s3_start", StuntSegmentType.START_PAD, lengthMeters = 48f, halfWidthMeters = 9.0f),
                StuntSegment("s3_sprint", StuntSegmentType.STRAIGHT, lengthMeters = 74f, halfWidthMeters = 8.0f, hasBoostPad = true),
                StuntSegment("s3_ramp1", StuntSegmentType.RAMP, lengthMeters = 36f, halfWidthMeters = 7.8f, elevationDeltaMeters = 10.8f, hasBoostPad = true),
                StuntSegment("s3_gap1", StuntSegmentType.GAP, lengthMeters = 40f, halfWidthMeters = 8.8f, elevationDeltaMeters = -7.0f),
                StuntSegment("s3_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 62f, halfWidthMeters = 10.4f, hasCheckpoint = true),
                StuntSegment("s3_beam_curve", StuntSegmentType.NARROW_BEAM, lengthMeters = 96f, halfWidthMeters = 3.15f, curveAngleDeg = 68f, bankingDeg = 8f),
                StuntSegment("s3_hairpin", StuntSegmentType.BANKED_CURVE, lengthMeters = 132f, halfWidthMeters = 8.0f, curveAngleDeg = -115f, bankingDeg = 26f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s3_ramp2", StuntSegmentType.RAMP, lengthMeters = 36f, halfWidthMeters = 7.8f, elevationDeltaMeters = 9.6f, hasBoostPad = true),
                StuntSegment("s3_gap2", StuntSegmentType.GAP, lengthMeters = 38f, halfWidthMeters = 9.0f, elevationDeltaMeters = -5.5f),
                StuntSegment("s3_land2", StuntSegmentType.LANDING_PAD, lengthMeters = 58f, halfWidthMeters = 10.0f, hasCheckpoint = true),
                StuntSegment("s3_beam2", StuntSegmentType.NARROW_BEAM, lengthMeters = 76f, halfWidthMeters = 3.10f, elevationDeltaMeters = 1.5f),
                StuntSegment("s3_runup", StuntSegmentType.STRAIGHT, lengthMeters = 64f, halfWidthMeters = 8.0f, hasBoostPad = true),
                StuntSegment("s3_final_ramp", StuntSegmentType.RAMP, lengthMeters = 44f, halfWidthMeters = 8.4f, elevationDeltaMeters = 15.0f, hasBoostPad = true),
                StuntSegment("s3_final_gap", StuntSegmentType.GAP, lengthMeters = 54f, halfWidthMeters = 10.6f, elevationDeltaMeters = -9.5f),
                StuntSegment("s3_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 78f, halfWidthMeters = 12.2f)
            )
        ),

        // 4. GRAVITY RUSH — Double 360 vertical loop complex with sweeping deck hazards
        StuntCourse(
            id = "stunt_04",
            name = "Gravity Rush",
            subtitle = "Twin-Loop Reactor Deck",
            location = "Helios Orbital Platform",
            description = "Chain back-to-back 360-degree vertical loops, dodge high-speed deck sweepers, and blast off the reactor kicker.",
            difficulty = Difficulty.PRO,
            scenery = SceneryType.NEON_GRID,
            surfaceType = SurfaceType.ORBITAL_MAGLEV,
            isNight = true,
            skyColorTop = Color(0xFF040B1C),
            skyColorBottom = Color(0xFF1D4ED8),
            fogColor = Color(0xFF0C1E44),
            fogDensity = 0.0013f,
            sunColor = Color(0xFF38BDF8),
            accentColor = Color(0xFF06B6D4),
            deckColor = Color(0xFF1E293B),
            railColor = Color(0xFF22D3EE),
            bronzeScore = 6200,
            silverScore = 11500,
            goldScore = 17500,
            parTimeSec = 62f,
            targetTricks = 8,
            highlights = listOf("DOUBLE 360° LOOPS", "SWEEPER HAZARDS", "MAGLEV KICKER"),
            segments = listOf(
                StuntSegment("s4_start", StuntSegmentType.START_PAD, lengthMeters = 50f, halfWidthMeters = 9.2f),
                StuntSegment("s4_acc1", StuntSegmentType.STRAIGHT, lengthMeters = 96f, halfWidthMeters = 8.6f, hasBoostPad = true),
                StuntSegment("s4_loop1", StuntSegmentType.VERTICAL_LOOP, lengthMeters = 144.5f, halfWidthMeters = 7.6f, loopRadiusMeters = 23f),
                StuntSegment("s4_mid_straight", StuntSegmentType.STRAIGHT, lengthMeters = 110f, halfWidthMeters = 8.8f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s4_loop2", StuntSegmentType.VERTICAL_LOOP, lengthMeters = 157.0f, halfWidthMeters = 7.6f, loopRadiusMeters = 25f),
                StuntSegment("s4_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 62f, halfWidthMeters = 9.4f, hasCheckpoint = true),
                StuntSegment("s4_bank", StuntSegmentType.BANKED_CURVE, lengthMeters = 145f, halfWidthMeters = 8.8f, curveAngleDeg = 105f, bankingDeg = 26f, hasBoostPad = true),
                StuntSegment("s4_ramp", StuntSegmentType.RAMP, lengthMeters = 42f, halfWidthMeters = 8.4f, elevationDeltaMeters = 13.5f, hasBoostPad = true),
                StuntSegment("s4_gap", StuntSegmentType.GAP, lengthMeters = 46f, halfWidthMeters = 10.2f, elevationDeltaMeters = -7.5f),
                StuntSegment("s4_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 80f, halfWidthMeters = 12.2f)
            ),
            dynamicObstacles = listOf(
                StuntDynamicObstacle(
                    id = "s4_obs_sw1",
                    segmentId = "s4_mid_straight",
                    segmentT = 0.45f,
                    motion = StuntObstacleMotion.SWEEPER_X,
                    halfWidthM = 1.65f,
                    halfHeightM = 1.35f,
                    halfDepthM = 1.15f,
                    amplitudeM = 5.4f,
                    speedHz = 0.44f,
                    phaseOffsetRad = 0.2f
                ),
                StuntDynamicObstacle(
                    id = "s4_obs_sw2",
                    segmentId = "s4_land1",
                    segmentT = 0.62f,
                    motion = StuntObstacleMotion.SWEEPER_X,
                    halfWidthM = 1.6f,
                    halfHeightM = 1.3f,
                    halfDepthM = 1.1f,
                    amplitudeM = 5.6f,
                    speedHz = 0.52f,
                    phaseOffsetRad = 2.1f
                )
            )
        ),

        // 5. PRECISION X — Narrow sky-beams, piston crushers & rotating gate blockers
        StuntCourse(
            id = "stunt_05",
            name = "Precision X",
            subtitle = "Razor Beam Gauntlet",
            location = "Vanguard Spire Matrix",
            description = "Thread narrow high-altitude steel girders, time moving piston gates cleanly, and nail pinpoint mesa landings.",
            difficulty = Difficulty.MASTER,
            scenery = SceneryType.CITY_SKYSCRAPERS,
            surfaceType = SurfaceType.DRY_ASPHALT,
            isNight = true,
            skyColorTop = Color(0xFF090D16),
            skyColorBottom = Color(0xFF164E63),
            fogColor = Color(0xFF0F2938),
            fogDensity = 0.0014f,
            sunColor = Color(0xFF67E8F9),
            accentColor = Color(0xFF10B981),
            deckColor = Color(0xFF283344),
            railColor = Color(0xFF34D399),
            bronzeScore = 6400,
            silverScore = 11800,
            goldScore = 17800,
            parTimeSec = 60f,
            targetTricks = 7,
            highlights = listOf("TWIN NARROW BEAMS", "PISTON BLOCKERS", "SPINNING GATE BLADE"),
            segments = listOf(
                StuntSegment("s5_start", StuntSegmentType.START_PAD, lengthMeters = 48f, halfWidthMeters = 9.0f),
                StuntSegment("s5_acc", StuntSegmentType.STRAIGHT, lengthMeters = 74f, halfWidthMeters = 8.4f, hasBoostPad = true),
                StuntSegment("s5_beam1", StuntSegmentType.NARROW_BEAM, lengthMeters = 92f, halfWidthMeters = 3.25f, elevationDeltaMeters = 2.0f),
                StuntSegment("s5_cp1", StuntSegmentType.CHECKPOINT_GATE, lengthMeters = 64f, halfWidthMeters = 8.6f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s5_ramp1", StuntSegmentType.RAMP, lengthMeters = 36f, halfWidthMeters = 8.0f, elevationDeltaMeters = 10.5f, hasBoostPad = true),
                StuntSegment("s5_gap1", StuntSegmentType.GAP, lengthMeters = 38f, halfWidthMeters = 9.2f, elevationDeltaMeters = -6.0f),
                StuntSegment("s5_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 68f, halfWidthMeters = 10.4f, hasCheckpoint = true),
                StuntSegment("s5_beam2", StuntSegmentType.NARROW_BEAM, lengthMeters = 96f, halfWidthMeters = 3.20f, curveAngleDeg = -55f, bankingDeg = 6f),
                StuntSegment("s5_runup", StuntSegmentType.STRAIGHT, lengthMeters = 78f, halfWidthMeters = 8.6f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s5_final_ramp", StuntSegmentType.RAMP, lengthMeters = 42f, halfWidthMeters = 8.4f, elevationDeltaMeters = 13.6f, hasBoostPad = true),
                StuntSegment("s5_final_gap", StuntSegmentType.GAP, lengthMeters = 46f, halfWidthMeters = 10.2f, elevationDeltaMeters = -7.5f),
                StuntSegment("s5_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 78f, halfWidthMeters = 12.2f)
            ),
            dynamicObstacles = listOf(
                StuntDynamicObstacle(
                    id = "s5_obs_piston1",
                    segmentId = "s5_cp1",
                    segmentT = 0.55f,
                    motion = StuntObstacleMotion.PISTON_Y,
                    halfWidthM = 2.4f,
                    halfHeightM = 1.15f,
                    halfDepthM = 1.2f,
                    amplitudeM = 3.8f,
                    speedHz = 0.52f,
                    phaseOffsetRad = 0f,
                    baseHeightOffsetM = 1.15f
                ),
                StuntDynamicObstacle(
                    id = "s5_obs_gate",
                    segmentId = "s5_runup",
                    segmentT = 0.52f,
                    motion = StuntObstacleMotion.GATE_BLADE,
                    halfWidthM = 4.6f,
                    halfHeightM = 0.65f,
                    halfDepthM = 0.85f,
                    amplitudeM = 0f,
                    speedHz = 0.36f,
                    phaseOffsetRad = 0.5f,
                    baseHeightOffsetM = 2.6f
                )
            )
        ),

        // 6. SKYFALL — Stratospheric step-down kickers, massive chasm drops & pendulum hammers
        StuntCourse(
            id = "stunt_06",
            name = "Skyfall",
            subtitle = "Mega-Drop Stratosphere",
            location = "Aether Alpine Peaks",
            description = "Drop hundreds of feet off massive step-down kickers, weave beneath swinging pendulums, and clear the 58-meter abyss.",
            difficulty = Difficulty.MASTER,
            scenery = SceneryType.ALPINE_PINES,
            surfaceType = SurfaceType.RALLY_GRAVEL,
            isNight = false,
            skyColorTop = Color(0xFF0F172A),
            skyColorBottom = Color(0xFF60A5FA),
            fogColor = Color(0xFF475569),
            fogDensity = 0.0011f,
            sunColor = Color(0xFFFEF08A),
            accentColor = Color(0xFFFB923C),
            deckColor = Color(0xFF334155),
            railColor = Color(0xFFF59E0B),
            bronzeScore = 6800,
            silverScore = 12500,
            goldScore = 18800,
            parTimeSec = 58f,
            targetTricks = 8,
            highlights = listOf("58M SKYFALL DROP", "PENDULUM HAMMERS", "3 MEGA KICKERS"),
            segments = listOf(
                StuntSegment("s6_start", StuntSegmentType.START_PAD, lengthMeters = 52f, halfWidthMeters = 9.4f, elevationDeltaMeters = 8f),
                StuntSegment("s6_acc", StuntSegmentType.STRAIGHT, lengthMeters = 80f, halfWidthMeters = 8.6f, hasBoostPad = true),
                StuntSegment("s6_ramp1", StuntSegmentType.RAMP, lengthMeters = 42f, halfWidthMeters = 8.4f, elevationDeltaMeters = 14.0f, hasBoostPad = true),
                StuntSegment("s6_gap1", StuntSegmentType.GAP, lengthMeters = 50f, halfWidthMeters = 10.2f, elevationDeltaMeters = -14.5f),
                StuntSegment("s6_land1", StuntSegmentType.LANDING_PAD, lengthMeters = 74f, halfWidthMeters = 11.4f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s6_curve", StuntSegmentType.BANKED_CURVE, lengthMeters = 148f, halfWidthMeters = 8.8f, curveAngleDeg = 95f, bankingDeg = 25f, hasBoostPad = true),
                StuntSegment("s6_ramp2", StuntSegmentType.RAMP, lengthMeters = 42f, halfWidthMeters = 8.4f, elevationDeltaMeters = 13.5f, hasBoostPad = true),
                StuntSegment("s6_gap2", StuntSegmentType.GAP, lengthMeters = 48f, halfWidthMeters = 10.4f, elevationDeltaMeters = -13.0f),
                StuntSegment("s6_land2", StuntSegmentType.LANDING_PAD, lengthMeters = 76f, halfWidthMeters = 11.4f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s6_final_ramp", StuntSegmentType.RAMP, lengthMeters = 46f, halfWidthMeters = 8.8f, elevationDeltaMeters = 16.0f, hasBoostPad = true),
                StuntSegment("s6_final_gap", StuntSegmentType.GAP, lengthMeters = 58f, halfWidthMeters = 11.2f, elevationDeltaMeters = -16.5f),
                StuntSegment("s6_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 82f, halfWidthMeters = 12.6f)
            ),
            dynamicObstacles = listOf(
                StuntDynamicObstacle(
                    id = "s6_obs_pend1",
                    segmentId = "s6_land1",
                    segmentT = 0.58f,
                    motion = StuntObstacleMotion.PENDULUM_ARC,
                    halfWidthM = 1.4f,
                    halfHeightM = 1.4f,
                    halfDepthM = 1.2f,
                    amplitudeM = 6.2f,
                    speedHz = 0.42f,
                    phaseOffsetRad = 0f,
                    baseHeightOffsetM = 1.3f
                ),
                StuntDynamicObstacle(
                    id = "s6_obs_sw",
                    segmentId = "s6_land2",
                    segmentT = 0.55f,
                    motion = StuntObstacleMotion.SWEEPER_X,
                    halfWidthM = 1.7f,
                    halfHeightM = 1.35f,
                    halfDepthM = 1.15f,
                    amplitudeM = 6.0f,
                    speedHz = 0.48f,
                    phaseOffsetRad = 1.57f
                )
            )
        ),

        // 7. CHAOS CIRCUIT — All stunt elements combined: Loop + Corkscrew + Narrow Beam + 32° Banking + Dynamic Obstacles
        StuntCourse(
            id = "stunt_07",
            name = "Chaos Circuit",
            subtitle = "Ultimate Overdrive Arena",
            location = "Apex Crucible Complex",
            description = "Every hazard in the book: a 360 loop, twisted corkscrew helix, 32-degree speedway banking, razor beam, pistons, and blades.",
            difficulty = Difficulty.MASTER,
            scenery = SceneryType.VOLCANO_LAVA,
            surfaceType = SurfaceType.DRY_ASPHALT,
            isNight = true,
            skyColorTop = Color(0xFF14070B),
            skyColorBottom = Color(0xFF7F1D1D),
            fogColor = Color(0xFF450A0A),
            fogDensity = 0.0013f,
            sunColor = Color(0xFFFCA5A5),
            accentColor = Color(0xFFEF4444),
            deckColor = Color(0xFF271F26),
            railColor = Color(0xFFF97316),
            bronzeScore = 7600,
            silverScore = 14200,
            goldScore = 21500,
            parTimeSec = 72f,
            targetTricks = 10,
            highlights = listOf("LOOP + CORKSCREW", "32° HIGH BANKING", "FULL OBSTACLE GAUNTLET"),
            segments = listOf(
                StuntSegment("s7_start", StuntSegmentType.START_PAD, lengthMeters = 50f, halfWidthMeters = 9.2f),
                StuntSegment("s7_acc1", StuntSegmentType.STRAIGHT, lengthMeters = 94f, halfWidthMeters = 8.6f, hasBoostPad = true),
                StuntSegment("s7_loop", StuntSegmentType.VERTICAL_LOOP, lengthMeters = 150.8f, halfWidthMeters = 7.6f, loopRadiusMeters = 24f),
                StuntSegment("s7_cp1", StuntSegmentType.LANDING_PAD, lengthMeters = 70f, halfWidthMeters = 9.6f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s7_cork", StuntSegmentType.CORKSCREW, lengthMeters = 140f, halfWidthMeters = 8.2f, elevationDeltaMeters = 4.0f, curveAngleDeg = 35f, corkscrewTwistDeg = 360f),
                StuntSegment("s7_cp2", StuntSegmentType.CHECKPOINT_GATE, lengthMeters = 74f, halfWidthMeters = 9.2f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s7_hibank", StuntSegmentType.BANKED_CURVE, lengthMeters = 156f, halfWidthMeters = 8.8f, curveAngleDeg = 128f, bankingDeg = 32f, hasBoostPad = true),
                StuntSegment("s7_beam", StuntSegmentType.NARROW_BEAM, lengthMeters = 84f, halfWidthMeters = 3.25f, elevationDeltaMeters = 2.0f),
                StuntSegment("s7_runup", StuntSegmentType.STRAIGHT, lengthMeters = 76f, halfWidthMeters = 8.8f, hasCheckpoint = true, hasBoostPad = true),
                StuntSegment("s7_final_ramp", StuntSegmentType.RAMP, lengthMeters = 44f, halfWidthMeters = 8.6f, elevationDeltaMeters = 14.8f, hasBoostPad = true),
                StuntSegment("s7_final_gap", StuntSegmentType.GAP, lengthMeters = 52f, halfWidthMeters = 10.8f, elevationDeltaMeters = -8.5f),
                StuntSegment("s7_finish", StuntSegmentType.FINISH_PLATFORM, lengthMeters = 82f, halfWidthMeters = 12.6f)
            ),
            dynamicObstacles = listOf(
                StuntDynamicObstacle(
                    id = "s7_obs_sw",
                    segmentId = "s7_cp1",
                    segmentT = 0.56f,
                    motion = StuntObstacleMotion.SWEEPER_X,
                    halfWidthM = 1.65f,
                    halfHeightM = 1.35f,
                    halfDepthM = 1.15f,
                    amplitudeM = 5.8f,
                    speedHz = 0.50f,
                    phaseOffsetRad = 0.4f
                ),
                StuntDynamicObstacle(
                    id = "s7_obs_piston",
                    segmentId = "s7_cp2",
                    segmentT = 0.52f,
                    motion = StuntObstacleMotion.PISTON_Y,
                    halfWidthM = 2.5f,
                    halfHeightM = 1.2f,
                    halfDepthM = 1.2f,
                    amplitudeM = 3.8f,
                    speedHz = 0.54f,
                    phaseOffsetRad = 1.1f,
                    baseHeightOffsetM = 1.2f
                ),
                StuntDynamicObstacle(
                    id = "s7_obs_gate",
                    segmentId = "s7_runup",
                    segmentT = 0.54f,
                    motion = StuntObstacleMotion.GATE_BLADE,
                    halfWidthM = 4.6f,
                    halfHeightM = 0.65f,
                    halfDepthM = 0.9f,
                    amplitudeM = 0f,
                    speedHz = 0.40f,
                    phaseOffsetRad = 0f,
                    baseHeightOffsetM = 2.65f
                )
            )
        )
    )

    fun getCourseById(id: String): StuntCourse {
        return courses.firstOrNull { it.id == id } ?: courses.first()
    }
}
