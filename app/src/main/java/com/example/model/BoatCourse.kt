package com.example.model

import androidx.compose.ui.graphics.Color

enum class OceanTheme(val displayName: String) {
    TROPICAL("TROPICAL LAGOON"),
    OFFSHORE("OPEN OCEAN SWELLS"),
    HARBOUR("TECHNICAL HARBOUR")
}

data class BoatWaypoint(
    val x: Float,
    val z: Float,
    val gateRadiusM: Float = 28f,
    val label: String = ""
)

data class BoatIsland(
    val x: Float,
    val z: Float,
    val radiusM: Float,
    val heightM: Float,
    val isHarbourDock: Boolean = false,
    val halfWidthM: Float = radiusM,
    val halfLengthM: Float = radiusM,
    val yawDeg: Float = 0f,
    val isRockyStack: Boolean = false,
    val hasLighthouse: Boolean = false
)

data class BoatBridge(
    val x: Float,
    val z: Float,
    val yawDeg: Float,
    val spanWidthM: Float,
    val clearanceY: Float = 16f
)

data class BoatWaveConfig(
    val amp1: Float,
    val freq1X: Float,
    val freq1Z: Float,
    val speed1: Float,
    val amp2: Float,
    val freq2X: Float,
    val freq2Z: Float,
    val speed2: Float,
    val amp3: Float,
    val freq3X: Float,
    val freq3Z: Float,
    val speed3: Float,
    val foamThreshold: Float
)

data class BoatCourse(
    val id: String,
    val name: String,
    val location: String,
    val description: String,
    val theme: OceanTheme,
    val difficulty: Difficulty,
    val laps: Int,
    val goldTimeMs: Long,
    val silverTimeMs: Long,
    val bronzeTimeMs: Long,
    val waveConfig: BoatWaveConfig,
    val skyTopColor: Color,
    val skyBottomColor: Color,
    val fogColor: Color,
    val deepWaterColor: Color,
    val shallowWaterColor: Color,
    val accentColor: Color,
    val highlights: List<String>,
    val waypoints: List<BoatWaypoint>,
    val islands: List<BoatIsland>,
    val bridges: List<BoatBridge> = emptyList()
)

object BoatCourseCatalog {
    val courses: List<BoatCourse> = listOf(
        BoatCourse(
            id = "boat_course_01",
            name = "Tropical Paradise",
            location = "Coral Atoll Lagoon",
            description = "Sunlit turquoise lagoon winding around sandy palm islands with clean sightlines and gentle swells.",
            theme = OceanTheme.TROPICAL,
            difficulty = Difficulty.BEGINNER,
            laps = 2,
            goldTimeMs = 78_000L,
            silverTimeMs = 94_000L,
            bronzeTimeMs = 115_000L,
            waveConfig = BoatWaveConfig(
                amp1 = 0.48f, freq1X = 0.022f, freq1Z = 0.014f, speed1 = 1.65f,
                amp2 = 0.24f, freq2X = -0.019f, freq2Z = 0.031f, speed2 = 2.15f,
                amp3 = 0.10f, freq3X = 0.052f, freq3Z = -0.045f, speed3 = 2.95f,
                foamThreshold = 0.56f
            ),
            skyTopColor = Color(0xFF0A4D8C),
            skyBottomColor = Color(0xFF7CE8FF),
            fogColor = Color(0xFF8BE2F5),
            deepWaterColor = Color(0xFF035E7B),
            shallowWaterColor = Color(0xFF0EC5C8),
            accentColor = Color(0xFF22D3EE),
            highlights = listOf("CALM LAGOON CHOP", "PALM ATOLL ISLANDS", "2 LAPS • WIDE GATES"),
            waypoints = listOf(
                BoatWaypoint(0f, 0f, 30f, "START / FINISH"),
                BoatWaypoint(0f, 175f, 30f, "LAGOON STRAIGHT"),
                BoatWaypoint(105f, 325f, 32f, "PALM BEND"),
                BoatWaypoint(265f, 370f, 32f, "REEF SWEEP"),
                BoatWaypoint(410f, 275f, 32f, "CORAL ARCH"),
                BoatWaypoint(445f, 110f, 30f, "BACK BAY"),
                BoatWaypoint(330f, -65f, 32f, "ISLAND SLALOM"),
                BoatWaypoint(140f, -135f, 30f, "FINAL RETURN")
            ),
            islands = listOf(
                BoatIsland(x = 205f, z = 125f, radiusM = 74f, heightM = 18f, hasLighthouse = true),
                BoatIsland(x = -125f, z = 215f, radiusM = 48f, heightM = 14f),
                BoatIsland(x = 535f, z = 250f, radiusM = 58f, heightM = 19f),
                BoatIsland(x = 265f, z = 510f, radiusM = 52f, heightM = 15f),
                BoatIsland(x = -110f, z = -120f, radiusM = 42f, heightM = 11f),
                BoatIsland(x = 395f, z = -185f, radiusM = 46f, heightM = 14f)
            )
        ),
        BoatCourse(
            id = "boat_course_02",
            name = "Offshore Circuit",
            location = "Atlantic Bluewater",
            description = "Deep open-ocean swells that lift your bow airborne over towering crests between jagged sea stacks.",
            theme = OceanTheme.OFFSHORE,
            difficulty = Difficulty.AMATEUR,
            laps = 2,
            goldTimeMs = 92_000L,
            silverTimeMs = 112_000L,
            bronzeTimeMs = 136_000L,
            waveConfig = BoatWaveConfig(
                amp1 = 1.38f, freq1X = 0.017f, freq1Z = 0.019f, speed1 = 1.85f,
                amp2 = 0.64f, freq2X = -0.028f, freq2Z = 0.024f, speed2 = 2.40f,
                amp3 = 0.24f, freq3X = 0.056f, freq3Z = 0.048f, speed3 = 3.20f,
                foamThreshold = 1.28f
            ),
            skyTopColor = Color(0xFF0A244D),
            skyBottomColor = Color(0xFF4CA8D8),
            fogColor = Color(0xFF569AC4),
            deepWaterColor = Color(0xFF052A54),
            shallowWaterColor = Color(0xFF0D719C),
            accentColor = Color(0xFF38BDF8),
            highlights = listOf("TALL OCEAN SWELLS", "CREST JUMPS", "SEA STACK SLALOM"),
            waypoints = listOf(
                BoatWaypoint(0f, 0f, 34f, "OFFSHORE START"),
                BoatWaypoint(10f, 235f, 34f, "SWELL CHUTE"),
                BoatWaypoint(-125f, 430f, 34f, "BREAKER LEFT"),
                BoatWaypoint(45f, 610f, 36f, "NORTH CAP"),
                BoatWaypoint(300f, 595f, 36f, "ATLANTIC RUN"),
                BoatWaypoint(475f, 415f, 34f, "STACK APEX"),
                BoatWaypoint(430f, 175f, 34f, "TROUGH DASH"),
                BoatWaypoint(245f, -75f, 34f, "HOME SWELL")
            ),
            islands = listOf(
                BoatIsland(x = 185f, z = 285f, radiusM = 82f, heightM = 34f, isRockyStack = true),
                BoatIsland(x = -240f, z = 250f, radiusM = 46f, heightM = 28f, isRockyStack = true),
                BoatIsland(x = 175f, z = 740f, radiusM = 58f, heightM = 36f, isRockyStack = true, hasLighthouse = true),
                BoatIsland(x = 595f, z = 270f, radiusM = 54f, heightM = 30f, isRockyStack = true),
                BoatIsland(x = 125f, z = -200f, radiusM = 44f, heightM = 24f, isRockyStack = true)
            )
        ),
        BoatCourse(
            id = "boat_course_03",
            name = "Harbour Rush",
            location = "Port Meridian Docks",
            description = "Technical industrial shipping basin featuring concrete quays, twin bridges, tight pier hairpins, and sheltered chop.",
            theme = OceanTheme.HARBOUR,
            difficulty = Difficulty.PRO,
            laps = 3,
            goldTimeMs = 104_000L,
            silverTimeMs = 124_000L,
            bronzeTimeMs = 148_000L,
            waveConfig = BoatWaveConfig(
                amp1 = 0.56f, freq1X = 0.030f, freq1Z = 0.025f, speed1 = 2.05f,
                amp2 = 0.34f, freq2X = -0.038f, freq2Z = 0.032f, speed2 = 2.75f,
                amp3 = 0.16f, freq3X = 0.072f, freq3Z = -0.062f, speed3 = 3.55f,
                foamThreshold = 0.64f
            ),
            skyTopColor = Color(0xFF0F2A4A),
            skyBottomColor = Color(0xFFE0A56A),
            fogColor = Color(0xFF9DB7CC),
            deepWaterColor = Color(0xFF0A3248),
            shallowWaterColor = Color(0xFF156178),
            accentColor = Color(0xFFF59E0B),
            highlights = listOf("TIGHT PIER HAIRPINS", "UNDER-BRIDGE PASS", "3 TECHNICAL LAPS"),
            waypoints = listOf(
                BoatWaypoint(0f, 0f, 24f, "QUAY START"),
                BoatWaypoint(0f, 165f, 24f, "BRIDGE GATE"),
                BoatWaypoint(130f, 285f, 25f, "PIER HAIRPIN"),
                BoatWaypoint(305f, 220f, 25f, "CRANE CHANNEL"),
                BoatWaypoint(355f, 60f, 24f, "SOUTH BASIN"),
                BoatWaypoint(215f, -30f, 25f, "DOCK CHICANE"),
                BoatWaypoint(240f, -195f, 25f, "SHIPYARD TURN"),
                BoatWaypoint(60f, -190f, 24f, "HARBOUR FINISH")
            ),
            islands = listOf(
                BoatIsland(
                    x = 138f, z = 95f, radiusM = 46f, heightM = 7f,
                    isHarbourDock = true, halfWidthM = 44f, halfLengthM = 78f
                ),
                BoatIsland(
                    x = -92f, z = 110f, radiusM = 40f, heightM = 6f,
                    isHarbourDock = true, halfWidthM = 34f, halfLengthM = 130f
                ),
                BoatIsland(
                    x = 455f, z = 140f, radiusM = 42f, heightM = 7f,
                    isHarbourDock = true, halfWidthM = 36f, halfLengthM = 135f
                ),
                BoatIsland(
                    x = 152f, z = -112f, radiusM = 28f, heightM = 6f,
                    isHarbourDock = true, halfWidthM = 36f, halfLengthM = 34f,
                    hasLighthouse = true
                ),
                BoatIsland(
                    x = -98f, z = -155f, radiusM = 36f, heightM = 6f,
                    isHarbourDock = true, halfWidthM = 32f, halfLengthM = 85f
                ),
                BoatIsland(
                    x = 348f, z = -155f, radiusM = 36f, heightM = 6f,
                    isHarbourDock = true, halfWidthM = 32f, halfLengthM = 85f
                )
            ),
            bridges = listOf(
                BoatBridge(x = 0f, z = 148f, yawDeg = 0f, spanWidthM = 110f, clearanceY = 14f),
                BoatBridge(x = 305f, z = 135f, yawDeg = 18f, spanWidthM = 118f, clearanceY = 14f)
            )
        )
    )

    fun getCourseById(id: String): BoatCourse {
        return courses.firstOrNull { it.id == id } ?: courses.first()
    }
}
