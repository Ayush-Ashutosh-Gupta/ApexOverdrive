package com.example.model

import androidx.compose.ui.graphics.Color

enum class BoatHullType(val displayName: String) {
    SPEEDBOAT("SPEEDBOAT"),
    HYDROPLANE("HYDROPLANE"),
    OFFSHORE("OFFSHORE"),
    JET_BOAT("JET BOAT")
}

data class Boat(
    val id: String,
    val name: String,
    val tagline: String,
    val description: String,
    val hullType: BoatHullType,
    val topSpeedKmh: Float,
    val acceleration: Float,       // 0.0 to 1.0
    val handling: Float,           // 0.0 to 1.0 (velocity alignment & lateral carve grip)
    val waterStability: Float,     // 0.0 to 1.0 (resistance to wave roll/pitch disturbance)
    val turnResponsiveness: Float, // 0.0 to 1.0 (rudder/jet nozzle turn rate & snap)
    val hullLengthM: Float,
    val beamWidthM: Float,
    val hullColor: Color,
    val deckColor: Color,
    val accentColor: Color,
    val showroomScale: Float = 1.0f
)

object BoatCatalog {
    val boats: List<Boat> = listOf(
        Boat(
            id = "boat_01",
            name = "Apex Speedboat V8",
            tagline = "RAPID PLANING • HIGH TOP SPEED",
            description = "Sleek deep-V racing hull with supercharged V8 stern drive for blistering straightaways and sharp acceleration.",
            hullType = BoatHullType.SPEEDBOAT,
            topSpeedKmh = 162f,
            acceleration = 0.94f,
            handling = 0.80f,
            waterStability = 0.74f,
            turnResponsiveness = 0.82f,
            hullLengthM = 7.4f,
            beamWidthM = 2.45f,
            hullColor = Color(0xFFE50914),
            deckColor = Color(0xFFF8FAFC),
            accentColor = Color(0xFF00E5FF),
            showroomScale = 0.68f
        ),
        Boat(
            id = "boat_02",
            name = "Tempest Hydroplane",
            tagline = "EXTREME VELOCITY • EXPERT CONTROL",
            description = "Twin-sponson picklefork F1 hydroplane riding on a cushion of air. Unmatched speed, demanding wave control.",
            hullType = BoatHullType.HYDROPLANE,
            topSpeedKmh = 192f,
            acceleration = 0.86f,
            handling = 0.58f,
            waterStability = 0.46f,
            turnResponsiveness = 0.72f,
            hullLengthM = 8.1f,
            beamWidthM = 3.10f,
            hullColor = Color(0xFFFFB300),
            deckColor = Color(0xFF111827),
            accentColor = Color(0xFFFF3D00),
            showroomScale = 0.62f
        ),
        Boat(
            id = "boat_03",
            name = "Poseidon Offshore 42",
            tagline = "WAVE BREAKER • BALANCED ENDURANCE",
            description = "Long twin-hull offshore powerboat engineered to slice straight through towering open-ocean swells with composure.",
            hullType = BoatHullType.OFFSHORE,
            topSpeedKmh = 152f,
            acceleration = 0.78f,
            handling = 0.85f,
            waterStability = 0.96f,
            turnResponsiveness = 0.76f,
            hullLengthM = 9.2f,
            beamWidthM = 2.85f,
            hullColor = Color(0xFF0F172A),
            deckColor = Color(0xFFE2E8F0),
            accentColor = Color(0xFF38BDF8),
            showroomScale = 0.58f
        ),
        Boat(
            id = "boat_04",
            name = "Vortex Jet Pro",
            tagline = "RAZOR AGILITY • THRUST VECTORING",
            description = "Compact hydro-jet sprint boat with instant thrust vectoring to snap cleanly around tight harbour buoys and piers.",
            hullType = BoatHullType.JET_BOAT,
            topSpeedKmh = 144f,
            acceleration = 0.90f,
            handling = 0.96f,
            waterStability = 0.82f,
            turnResponsiveness = 0.98f,
            hullLengthM = 6.2f,
            beamWidthM = 2.35f,
            hullColor = Color(0xFF00E676),
            deckColor = Color(0xFF0F2922),
            accentColor = Color(0xFF76FF03),
            showroomScale = 0.76f
        )
    )

    fun getBoatById(id: String): Boat {
        return boats.firstOrNull { it.id == id } ?: boats.first()
    }
}
