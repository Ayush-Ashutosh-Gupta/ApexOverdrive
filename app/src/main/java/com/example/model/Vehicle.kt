package com.example.model

import androidx.compose.ui.graphics.Color

enum class VehicleType {
    CAR,
    BIKE,
    PLANE
}

enum class VehicleStyle {
    SUPERCAR,
    HYPERCAR,
    COUPE,
    SPEEDSTER,
    MUSCLE,
    SUPERBIKE,
    LIGHTCYCLE,
    CHOPPER,
    STREETFIGHTER,
    MOTOGP
}

data class Vehicle(
    val id: String,
    val name: String,
    val type: VehicleType,
    val style: VehicleStyle,
    val description: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val accentColor: Color,
    val glowColor: Color,
    // Stats normalized between 0.6f and 1.0f (or actual physics parameters)
    val topSpeedKmh: Float,
    val acceleration: Float, // 0.0 to 1.0
    val handling: Float,     // 0.0 to 1.0 (steering responsiveness & grip)
    val braking: Float,      // 0.0 to 1.0
    val nitroBoost: Float    // 0.0 to 1.0 (boost multiplier)
)

object VehicleCatalog {
    val cars: List<Vehicle> = listOf(
        Vehicle(
            id = "car_01",
            name = "Apex Firestorm",
            type = VehicleType.CAR,
            style = VehicleStyle.SUPERCAR,
            description = "Balanced crimson track beast with titanium spoiler and high downforce.",
            primaryColor = Color(0xFFE50914),
            secondaryColor = Color(0xFF1F1F1F),
            accentColor = Color(0xFFFFD700),
            glowColor = Color(0xFFFF3366),
            topSpeedKmh = 280f,
            acceleration = 0.82f,
            handling = 0.85f,
            braking = 0.80f,
            nitroBoost = 0.85f
        ),
        Vehicle(
            id = "car_02",
            name = "Volt GT",
            type = VehicleType.CAR,
            style = VehicleStyle.HYPERCAR,
            description = "All-electric lightning machine with instant torque and cyber neon accents.",
            primaryColor = Color(0xFF00E5FF),
            secondaryColor = Color(0xFF0A192F),
            accentColor = Color(0xFF76FF03),
            glowColor = Color(0xFF00E5FF),
            topSpeedKmh = 295f,
            acceleration = 0.96f,
            handling = 0.78f,
            braking = 0.88f,
            nitroBoost = 0.80f
        ),
        Vehicle(
            id = "car_03",
            name = "Shadow Phantom",
            type = VehicleType.CAR,
            style = VehicleStyle.COUPE,
            description = "Matte obsidian stealth body tuned for extreme straight-line velocity.",
            primaryColor = Color(0xFF1E293B),
            secondaryColor = Color(0xFF0F172A),
            accentColor = Color(0xFF94A3B8),
            glowColor = Color(0xFF64748B),
            topSpeedKmh = 315f,
            acceleration = 0.75f,
            handling = 0.70f,
            braking = 0.74f,
            nitroBoost = 0.90f
        ),
        Vehicle(
            id = "car_04",
            name = "Sunburst RS",
            type = VehicleType.CAR,
            style = VehicleStyle.SPEEDSTER,
            description = "Radiant amber roadster with dual exhaust ports and explosive nitro tank.",
            primaryColor = Color(0xFFFFB300),
            secondaryColor = Color(0xFF263238),
            accentColor = Color(0xFFFF3D00),
            glowColor = Color(0xFFFFD54F),
            topSpeedKmh = 275f,
            acceleration = 0.86f,
            handling = 0.82f,
            braking = 0.82f,
            nitroBoost = 0.98f
        ),
        Vehicle(
            id = "car_05",
            name = "Viper Stryker",
            type = VehicleType.CAR,
            style = VehicleStyle.SUPERCAR,
            description = "Toxic venom green drift specialist built to carve tight chicanes effortlessly.",
            primaryColor = Color(0xFF00E676),
            secondaryColor = Color(0xFF1B5E20),
            accentColor = Color(0xFFCCFF90),
            glowColor = Color(0xFF00E676),
            topSpeedKmh = 270f,
            acceleration = 0.80f,
            handling = 0.98f,
            braking = 0.90f,
            nitroBoost = 0.78f
        ),
        Vehicle(
            id = "car_06",
            name = "Cobalt Bullet",
            type = VehicleType.CAR,
            style = VehicleStyle.COUPE,
            description = "Deep royal sapphire racer known for rock-solid stability at high speeds.",
            primaryColor = Color(0xFF1565C0),
            secondaryColor = Color(0xFF0D47A1),
            accentColor = Color(0xFF82B1FF),
            glowColor = Color(0xFF448AFF),
            topSpeedKmh = 288f,
            acceleration = 0.84f,
            handling = 0.86f,
            braking = 0.84f,
            nitroBoost = 0.82f
        ),
        Vehicle(
            id = "car_07",
            name = "Inferno Track-X",
            type = VehicleType.CAR,
            style = VehicleStyle.MUSCLE,
            description = "Blazing orange aerodynamic beast with high grip rear diffuser.",
            primaryColor = Color(0xFFFF5722),
            secondaryColor = Color(0xFF212121),
            accentColor = Color(0xFFFFAB91),
            glowColor = Color(0xFFFF7043),
            topSpeedKmh = 285f,
            acceleration = 0.90f,
            handling = 0.78f,
            braking = 0.82f,
            nitroBoost = 0.88f
        ),
        Vehicle(
            id = "car_08",
            name = "Polaris Whiteout",
            type = VehicleType.CAR,
            style = VehicleStyle.HYPERCAR,
            description = "Pearl white endurance prototype with carbon ceramic instant brakes.",
            primaryColor = Color(0xFFF8FAFC),
            secondaryColor = Color(0xFF334155),
            accentColor = Color(0xFF38BDF8),
            glowColor = Color(0xFFE2E8F0),
            topSpeedKmh = 292f,
            acceleration = 0.85f,
            handling = 0.88f,
            braking = 0.96f,
            nitroBoost = 0.84f
        ),
        Vehicle(
            id = "car_09",
            name = "Midnight Ronin",
            type = VehicleType.CAR,
            style = VehicleStyle.SUPERCAR,
            description = "Underground violet tuner with tuned suspension and rapid corner exit speed.",
            primaryColor = Color(0xFF8E24AA),
            secondaryColor = Color(0xFF4A148C),
            accentColor = Color(0xFFEA80FC),
            glowColor = Color(0xFFBA68C8),
            topSpeedKmh = 282f,
            acceleration = 0.87f,
            handling = 0.92f,
            braking = 0.83f,
            nitroBoost = 0.88f
        ),
        Vehicle(
            id = "car_10",
            name = "Retro Horizon",
            type = VehicleType.CAR,
            style = VehicleStyle.SPEEDSTER,
            description = "Synthwave pink classic with twin turbos and iconic 80s popup aesthetic.",
            primaryColor = Color(0xFFFF1493),
            secondaryColor = Color(0xFF2A0845),
            accentColor = Color(0xFF00FFFF),
            glowColor = Color(0xFFFF69B4),
            topSpeedKmh = 300f,
            acceleration = 0.83f,
            handling = 0.84f,
            braking = 0.78f,
            nitroBoost = 0.95f
        )
    )

    val bikes: List<Vehicle> = listOf(
        Vehicle(
            id = "bike_01",
            name = "Kawasaki Ninja-R",
            type = VehicleType.BIKE,
            style = VehicleStyle.SUPERBIKE,
            description = "Featherweight lime green superbike with razor-sharp cornering agility.",
            primaryColor = Color(0xFF76FF03),
            secondaryColor = Color(0xFF212121),
            accentColor = Color(0xFFB2FF59),
            glowColor = Color(0xFF76FF03),
            topSpeedKmh = 290f,
            acceleration = 0.92f,
            handling = 0.95f,
            braking = 0.82f,
            nitroBoost = 0.88f
        ),
        Vehicle(
            id = "bike_02",
            name = "Hayabusa Storm",
            type = VehicleType.BIKE,
            style = VehicleStyle.SUPERBIKE,
            description = "Heavyweight speed champion in scarlet black capable of blistering top speeds.",
            primaryColor = Color(0xFFD50000),
            secondaryColor = Color(0xFF121212),
            accentColor = Color(0xFFFF5252),
            glowColor = Color(0xFFFF1744),
            topSpeedKmh = 325f,
            acceleration = 0.88f,
            handling = 0.72f,
            braking = 0.76f,
            nitroBoost = 0.92f
        ),
        Vehicle(
            id = "bike_03",
            name = "Neon Pulse",
            type = VehicleType.BIKE,
            style = VehicleStyle.LIGHTCYCLE,
            description = "Cyberpunk lightcycle with enclosed hubless wheels and luminous glow lines.",
            primaryColor = Color(0xFF00E5FF),
            secondaryColor = Color(0xFF0D1B2A),
            accentColor = Color(0xFF18FFFF),
            glowColor = Color(0xFF00E5FF),
            topSpeedKmh = 305f,
            acceleration = 0.98f,
            handling = 0.86f,
            braking = 0.85f,
            nitroBoost = 0.94f
        ),
        Vehicle(
            id = "bike_04",
            name = "Ducati Redline",
            type = VehicleType.BIKE,
            style = VehicleStyle.MOTOGP,
            description = "Purebred Italian race machine with trellis frame and roaring V4 engine.",
            primaryColor = Color(0xFFFF1744),
            secondaryColor = Color(0xFFB71C1C),
            accentColor = Color(0xFFFFFFFF),
            glowColor = Color(0xFFFF5252),
            topSpeedKmh = 300f,
            acceleration = 0.90f,
            handling = 0.92f,
            braking = 0.90f,
            nitroBoost = 0.86f
        ),
        Vehicle(
            id = "bike_05",
            name = "Ghost Cruiser",
            type = VehicleType.BIKE,
            style = VehicleStyle.CHOPPER,
            description = "Chrome and pearl white cruiser with extended rake and smooth stability.",
            primaryColor = Color(0xFFECEFF1),
            secondaryColor = Color(0xFF37474F),
            accentColor = Color(0xFF90A4AE),
            glowColor = Color(0xFFCFD8DC),
            topSpeedKmh = 265f,
            acceleration = 0.78f,
            handling = 0.75f,
            braking = 0.88f,
            nitroBoost = 0.84f
        ),
        Vehicle(
            id = "bike_06",
            name = "Dark Raven",
            type = VehicleType.BIKE,
            style = VehicleStyle.STREETFIGHTER,
            description = "Stripped-down naked streetfighter with punchy midrange throttle response.",
            primaryColor = Color(0xFF263238),
            secondaryColor = Color(0xFF102027),
            accentColor = Color(0xFFFFAB00),
            glowColor = Color(0xFFFFC107),
            topSpeedKmh = 280f,
            acceleration = 0.94f,
            handling = 0.90f,
            braking = 0.88f,
            nitroBoost = 0.80f
        ),
        Vehicle(
            id = "bike_07",
            name = "Solar Flare",
            type = VehicleType.BIKE,
            style = VehicleStyle.MOTOGP,
            description = "Vibrant gold racing bike engineered for extreme high-angle cornering.",
            primaryColor = Color(0xFFFFD600),
            secondaryColor = Color(0xFFFF6D00),
            accentColor = Color(0xFFFFEA00),
            glowColor = Color(0xFFFFD600),
            topSpeedKmh = 295f,
            acceleration = 0.89f,
            handling = 0.94f,
            braking = 0.84f,
            nitroBoost = 0.86f
        ),
        Vehicle(
            id = "bike_08",
            name = "Cyberpunk 2099",
            type = VehicleType.BIKE,
            style = VehicleStyle.LIGHTCYCLE,
            description = "Neo-Tokyo speed runner with holographic instrumentation and nitro overload.",
            primaryColor = Color(0xFFFF007F),
            secondaryColor = Color(0xFF31004A),
            accentColor = Color(0xFF00F0FF),
            glowColor = Color(0xFFFF007F),
            topSpeedKmh = 310f,
            acceleration = 0.93f,
            handling = 0.88f,
            braking = 0.82f,
            nitroBoost = 0.96f
        ),
        Vehicle(
            id = "bike_09",
            name = "Valkyrie Blue",
            type = VehicleType.BIKE,
            style = VehicleStyle.SUPERBIKE,
            description = "Ultra-lightweight magnesium frame bike with lightning lean transitions.",
            primaryColor = Color(0xFF00B0FF),
            secondaryColor = Color(0xFF002171),
            accentColor = Color(0xFF80D8FF),
            glowColor = Color(0xFF40C4FF),
            topSpeedKmh = 285f,
            acceleration = 0.91f,
            handling = 0.97f,
            braking = 0.89f,
            nitroBoost = 0.82f
        ),
        Vehicle(
            id = "bike_10",
            name = "Tsunami Wave",
            type = VehicleType.BIKE,
            style = VehicleStyle.STREETFIGHTER,
            description = "Deep oceanic blue high-RPM powerhouse with prolonged nitro duration.",
            primaryColor = Color(0xFF0288D1),
            secondaryColor = Color(0xFF01579B),
            accentColor = Color(0xFF4DD0E1),
            glowColor = Color(0xFF29B6F6),
            topSpeedKmh = 298f,
            acceleration = 0.89f,
            handling = 0.89f,
            braking = 0.86f,
            nitroBoost = 0.96f
        )
    )

    val allVehicles: List<Vehicle> = cars + bikes

    fun getVehicleById(id: String): Vehicle {
        return allVehicles.find { it.id == id } ?: cars.first()
    }
}
