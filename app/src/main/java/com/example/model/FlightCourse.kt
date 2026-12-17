package com.example.model

import androidx.compose.ui.graphics.Color

enum class FlightChallengeType(
    val displayName: String,
    val objectiveSummary: String
) {
    FREE_FLIGHT("Free Flight", "Take off cleanly, explore coastal peaks & fly rings at your own pace"),
    AEROBATIC_CHALLENGE("Aerobatic Challenge", "Perform barrel rolls, loops & knife-edge passes through aerial gates"),
    AIR_RACE("Air Race", "Thread high-speed sky pylons & rings against par time"),
    CANYON_FLIGHT("Canyon Flight", "Navigate tight rocky gorge walls below canyon rim altitude"),
    AIRPORT_OPERATIONS("Airport Ops", "Depart Runway 09, fly the traffic pattern & execute a clean landing"),
    PRECISION_LANDING("Precision Landing", "Stabilize flaps & gear on final approach and touch down softly on target")
}

data class FlightCourse(
    val id: String,
    val name: String,
    val location: String,
    val description: String,
    val challengeType: FlightChallengeType,
    val difficulty: Difficulty,
    val runwayLengthM: Float,
    val runwayWidthM: Float,
    val maxWingspanM: Float,
    val requiresAerobatic: Boolean,
    val requiresCanyonSafe: Boolean,
    val gateCount: Int,
    val parTimeSec: Float,
    val bronzeScore: Int,
    val silverScore: Int,
    val goldScore: Int,
    val startAirborne: Boolean,
    val skyTopColor: Color,
    val skyBottomColor: Color,
    val fogColor: Color,
    val terrainColor: Color,
    val terrainSecondaryColor: Color,
    val accentColor: Color,
    val highlights: List<String>
) {
    fun isAircraftCompatible(aircraft: Aircraft): Boolean {
        if (requiresAerobatic && !aircraft.aerobaticCapable) return false
        if (requiresCanyonSafe && !aircraft.canyonSafe) return false
        if (aircraft.wingspanM > maxWingspanM) return false
        if (!startAirborne && aircraft.minRunwayM > runwayLengthM) return false
        return true
    }

    fun incompatibilityReason(aircraft: Aircraft): String? {
        if (requiresAerobatic && !aircraft.aerobaticCapable) {
            return "Requires aerobatic-rated aircraft (heavy airliners/turboprops excluded)"
        }
        if (requiresCanyonSafe && !aircraft.canyonSafe) {
            return "Too wide/heavy for narrow canyon gorge walls"
        }
        if (aircraft.wingspanM > maxWingspanM) {
            return "Wingspan ${aircraft.wingspanM.toInt()}m exceeds ${maxWingspanM.toInt()}m clearance"
        }
        if (!startAirborne && aircraft.minRunwayM > runwayLengthM) {
            return "Requires ${aircraft.minRunwayM.toInt()}m runway (strip is ${runwayLengthM.toInt()}m)"
        }
        return null
    }
}

object FlightCourseCatalog {
    val courses: List<FlightCourse> = listOf(
        FlightCourse(
            id = "flight_01",
            name = "Azure Coast Horizon",
            location = "Solstice Island Airfield",
            description = "Open-sky island runway with coastal mountains, ocean horizon, and optional exploration rings.",
            challengeType = FlightChallengeType.FREE_FLIGHT,
            difficulty = Difficulty.AMATEUR,
            runwayLengthM = 2200f,
            runwayWidthM = 64f,
            maxWingspanM = 75f,
            requiresAerobatic = false,
            requiresCanyonSafe = false,
            gateCount = 8,
            parTimeSec = 110f,
            bronzeScore = 1500,
            silverScore = 3200,
            goldScore = 5500,
            startAirborne = false,
            skyTopColor = Color(0xFF0B3B78),
            skyBottomColor = Color(0xFF7DD3FC),
            fogColor = Color(0xFF8CCCF0),
            terrainColor = Color(0xFF2D6A4F),
            terrainSecondaryColor = Color(0xFF1B4332),
            accentColor = Color(0xFF38BDF8),
            highlights = listOf("ALL 16 AIRCRAFT", "2200M COASTAL RUNWAY", "OPEN SKYLINE")
        ),
        FlightCourse(
            id = "flight_02",
            name = "Sunburst Aerobatic Box",
            location = "Coral Bay Display Zone",
            description = "Showpiece coastal airspace calibrated for 360° barrel rolls, loops, and inverted gate passes.",
            challengeType = FlightChallengeType.AEROBATIC_CHALLENGE,
            difficulty = Difficulty.PRO,
            runwayLengthM = 1100f,
            runwayWidthM = 48f,
            maxWingspanM = 18f,
            requiresAerobatic = true,
            requiresCanyonSafe = false,
            gateCount = 10,
            parTimeSec = 78f,
            bronzeScore = 3200,
            silverScore = 6400,
            goldScore = 10200,
            startAirborne = true,
            skyTopColor = Color(0xFF1E3A8A),
            skyBottomColor = Color(0xFFF59E0B),
            fogColor = Color(0xFFF5B062),
            terrainColor = Color(0xFF3F6212),
            terrainSecondaryColor = Color(0xFF1E3A5F),
            accentColor = Color(0xFFF43F5E),
            highlights = listOf("LOOPS & ROLLS", "STUNT RING BOX", "AEROBATICS ONLY")
        ),
        FlightCourse(
            id = "flight_03",
            name = "Archipelago Pylon Cup",
            location = "Redline Island Slalom",
            description = "High-speed sea-level pylon circuit demanding tight coordinated bank turns and throttle discipline.",
            challengeType = FlightChallengeType.AIR_RACE,
            difficulty = Difficulty.PRO,
            runwayLengthM = 1400f,
            runwayWidthM = 52f,
            maxWingspanM = 28f,
            requiresAerobatic = false,
            requiresCanyonSafe = false,
            gateCount = 12,
            parTimeSec = 72f,
            bronzeScore = 3800,
            silverScore = 7200,
            goldScore = 11000,
            startAirborne = true,
            skyTopColor = Color(0xFF0F172A),
            skyBottomColor = Color(0xFF0284C7),
            fogColor = Color(0xFF3898D6),
            terrainColor = Color(0xFF285E61),
            terrainSecondaryColor = Color(0xFF0C4A6E),
            accentColor = Color(0xFFFACC15),
            highlights = listOf("12 TIMED GATES", "HIGH-BANK SLALOM", "MAX SPAN 28M")
        ),
        FlightCourse(
            id = "flight_04",
            name = "Sierra Gorge Gauntlet",
            location = "Redrock Deep Canyon",
            description = "Thread narrow sunlit sandstone canyon walls with zero room for wide-body wingspans.",
            challengeType = FlightChallengeType.CANYON_FLIGHT,
            difficulty = Difficulty.MASTER,
            runwayLengthM = 950f,
            runwayWidthM = 40f,
            maxWingspanM = 16f,
            requiresAerobatic = false,
            requiresCanyonSafe = true,
            gateCount = 11,
            parTimeSec = 68f,
            bronzeScore = 4000,
            silverScore = 7800,
            goldScore = 12000,
            startAirborne = true,
            skyTopColor = Color(0xFF1D4ED8),
            skyBottomColor = Color(0xFFFB923C),
            fogColor = Color(0xFFE08D50),
            terrainColor = Color(0xFF9A3412),
            terrainSecondaryColor = Color(0xFF7C2D12),
            accentColor = Color(0xFFF97316),
            highlights = listOf("TIGHT GORGE WALLS", "LOW-ALTITUDE RINGS", "COMPACT WINGSPAN")
        ),
        FlightCourse(
            id = "flight_05",
            name = "Meridian International",
            location = "Metro Hub — Runway 09L",
            description = "Full-length 2600m commercial tarmac built for every aircraft from STOL bush planes to 310-ton quadjets.",
            challengeType = FlightChallengeType.AIRPORT_OPERATIONS,
            difficulty = Difficulty.AMATEUR,
            runwayLengthM = 2600f,
            runwayWidthM = 74f,
            maxWingspanM = 75f,
            requiresAerobatic = false,
            requiresCanyonSafe = false,
            gateCount = 6,
            parTimeSec = 105f,
            bronzeScore = 2500,
            silverScore = 5200,
            goldScore = 8400,
            startAirborne = false,
            skyTopColor = Color(0xFF0F294E),
            skyBottomColor = Color(0xFF93C5FD),
            fogColor = Color(0xFFA7CCF4),
            terrainColor = Color(0xFF334155),
            terrainSecondaryColor = Color(0xFF1E293B),
            accentColor = Color(0xFF10B981),
            highlights = listOf("2600M WIDE RUNWAY", "TAKEOFF -> LANDING", "HEAVY JET READY")
        ),
        FlightCourse(
            id = "flight_06",
            name = "Highland ILS Approach",
            location = "Glacier Ridge Airbase",
            description = "Start on final approach: deploy gear and flaps, track the glide-slope gates, and stick a smooth touchdown.",
            challengeType = FlightChallengeType.PRECISION_LANDING,
            difficulty = Difficulty.MASTER,
            runwayLengthM = 2000f,
            runwayWidthM = 66f,
            maxWingspanM = 75f,
            requiresAerobatic = false,
            requiresCanyonSafe = false,
            gateCount = 5,
            parTimeSec = 60f,
            bronzeScore = 3000,
            silverScore = 6200,
            goldScore = 9800,
            startAirborne = true,
            skyTopColor = Color(0xFF1E293B),
            skyBottomColor = Color(0xFFCBD5E1),
            fogColor = Color(0xFFB4C2D4),
            terrainColor = Color(0xFF475569),
            terrainSecondaryColor = Color(0xFFE2E8F0),
            accentColor = Color(0xFF22D3EE),
            highlights = listOf("GLIDESLOPE GATES", "GEAR + FLAPS FLARE", "TOUCHDOWN ZONE")
        )
    )

    fun getCourseById(id: String): FlightCourse {
        return courses.firstOrNull { it.id == id } ?: courses.first()
    }
}
