package com.example.engine.gl.vehicle

import com.example.model.Aircraft
import com.example.model.Boat
import com.example.model.Vehicle
import com.example.model.VehicleType
import kotlin.math.max

/**
 * Collision box in model space, aligned to the visible GLB mesh extents.
 * X = width, Y = height, Z = length (+Z forward).
 */
data class VehicleCollisionBox(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float
) {
    val halfWidth: Float get() = (maxX - minX) * 0.5f
    val halfHeight: Float get() = (maxY - minY) * 0.5f
    val halfLength: Float get() = (maxZ - minZ) * 0.5f
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
}

enum class VehicleCollisionClass {
    CAR,
    BIKE,
    PLANE,
    BOAT
}

/**
 * Builds fair collision boxes from real mesh extents, with class-aware safety limits.
 * Boxes are centred on the actual body (X/Z) and sit on the ground plane (Y min).
 */
object VehicleBounds {

    // Extra margin (metres) so visible bumper/mirror tips still register a hit.
    const val HIT_TOLERANCE_M = 0.03f

    private data class ClassLimits(
        val minHalfWidth: Float,
        val maxHalfWidth: Float,
        val minHalfLength: Float,
        val maxHalfLength: Float,
        val minHalfHeight: Float,
        val maxHalfHeight: Float
    )

    private val LIMITS = mapOf(
        VehicleCollisionClass.CAR to ClassLimits(0.70f, 1.32f, 1.60f, 3.00f, 0.45f, 1.80f),
        VehicleCollisionClass.BIKE to ClassLimits(0.18f, 0.64f, 0.70f, 1.60f, 0.45f, 1.90f),
        VehicleCollisionClass.PLANE to ClassLimits(1.00f, 14.00f, 2.00f, 16.00f, 0.60f, 6.00f),
        VehicleCollisionClass.BOAT to ClassLimits(0.60f, 3.20f, 1.50f, 10.00f, 0.40f, 3.50f)
    )

    fun collisionClassFor(type: VehicleType): VehicleCollisionClass = when (type) {
        VehicleType.CAR -> VehicleCollisionClass.CAR
        VehicleType.BIKE -> VehicleCollisionClass.BIKE
        VehicleType.PLANE -> VehicleCollisionClass.PLANE
    }

    fun fromGlbExtents(
        collisionClass: VehicleCollisionClass,
        meshMinX: Float,
        meshMaxX: Float,
        meshMinY: Float,
        meshMaxY: Float,
        meshMinZ: Float,
        meshMaxZ: Float
    ): VehicleCollisionBox {
        val limits = LIMITS.getValue(collisionClass)
        val rawHalfW = ((meshMaxX - meshMinX) * 0.5f).let { if (it.isFinite() && it > 0f) it else limits.minHalfWidth }
        val rawHalfL = ((meshMaxZ - meshMinZ) * 0.5f).let { if (it.isFinite() && it > 0f) it else limits.minHalfLength }
        val rawHalfH = ((meshMaxY - meshMinY) * 0.5f).let { if (it.isFinite() && it > 0f) it else limits.minHalfHeight }
        val halfW = (rawHalfW + HIT_TOLERANCE_M).coerceIn(limits.minHalfWidth, limits.maxHalfWidth)
        val halfL = (rawHalfL + HIT_TOLERANCE_M).coerceIn(limits.minHalfLength, limits.maxHalfLength)
        val halfH = (rawHalfH + HIT_TOLERANCE_M).coerceIn(limits.minHalfHeight, limits.maxHalfHeight)
        val cx = if ((meshMinX + meshMaxX).isFinite()) (meshMinX + meshMaxX) * 0.5f else 0f
        val cz = if ((meshMinZ + meshMaxZ).isFinite()) (meshMinZ + meshMaxZ) * 0.5f else 0f
        val groundY = if (meshMinY.isFinite()) meshMinY.coerceAtMost(meshMaxY) else 0f
        return VehicleCollisionBox(
            minX = cx - halfW,
            maxX = cx + halfW,
            minY = groundY,
            maxY = groundY + halfH * 2f,
            minZ = cz - halfL,
            maxZ = cz + halfL
        )
    }

    /** Measured LOD0 GLB extents for every bundled vehicle, used by physics before renderer init. */
    private val GLB_EXTENTS: Map<String, FloatArray> = mapOf(
        "car_01" to floatArrayOf(-1.040f, 1.040f, -0.013f, 1.335f, -2.465f, 2.385f),
        "car_02" to floatArrayOf(-1.070f, 1.070f, -0.012f, 1.355f, -2.515f, 2.435f),
        "car_03" to floatArrayOf(-1.011f, 1.011f, -0.012f, 1.423f, -2.435f, 2.355f),
        "car_04" to floatArrayOf(-1.011f, 1.011f, -0.012f, 1.400f, -2.375f, 2.295f),
        "car_05" to floatArrayOf(-1.050f, 1.050f, -0.013f, 1.315f, -2.485f, 2.405f),
        "car_06" to floatArrayOf(-1.001f, 1.001f, -0.012f, 1.405f, -2.400f, 2.320f),
        "car_07" to floatArrayOf(-1.064f, 1.064f, -0.014f, 1.424f, -2.525f, 2.445f),
        "car_08" to floatArrayOf(-1.089f, 1.089f, -0.012f, 1.365f, -2.525f, 2.445f),
        "car_09" to floatArrayOf(-1.040f, 1.040f, -0.013f, 1.345f, -2.455f, 2.375f),
        "car_10" to floatArrayOf(-0.984f, 0.984f, -0.012f, 1.443f, -2.335f, 2.290f),
        "bike_01" to floatArrayOf(-0.393f, 0.393f, 0.003f, 1.466f, -1.090f, 1.108f),
        "bike_02" to floatArrayOf(-0.408f, 0.408f, 0.003f, 1.491f, -1.130f, 1.133f),
        "bike_03" to floatArrayOf(-0.354f, 0.354f, 0.002f, 1.344f, -1.182f, 1.173f),
        "bike_04" to floatArrayOf(-0.372f, 0.372f, 0.003f, 1.431f, -1.095f, 1.103f),
        "bike_05" to floatArrayOf(-0.406f, 0.406f, 0.003f, 1.381f, -1.106f, 1.306f),
        "bike_06" to floatArrayOf(-0.396f, 0.396f, 0.003f, 1.576f, -1.080f, 1.108f),
        "bike_07" to floatArrayOf(-0.372f, 0.372f, 0.003f, 1.446f, -1.080f, 1.108f),
        "bike_08" to floatArrayOf(-0.354f, 0.354f, 0.003f, 1.344f, -1.242f, 1.232f),
        "bike_09" to floatArrayOf(-0.393f, 0.393f, 0.003f, 1.471f, -1.090f, 1.108f),
        "bike_10" to floatArrayOf(-0.396f, 0.396f, 0.003f, 1.576f, -1.080f, 1.108f)
    )

    fun glbExtentsFor(vehicleId: String): FloatArray? = GLB_EXTENTS[vehicleId]?.copyOf()

    fun forVehicle(vehicle: Vehicle): VehicleCollisionBox {
        val cls = collisionClassFor(vehicle.type)
        val ext = GLB_EXTENTS[vehicle.id]
        if (ext != null) {
            return fromGlbExtents(cls, ext[0], ext[1], ext[2], ext[3], ext[4], ext[5])
        }
        val limits = LIMITS.getValue(cls)
        return VehicleCollisionBox(
            minX = -limits.minHalfWidth, maxX = limits.minHalfWidth,
            minY = 0f, maxY = limits.minHalfHeight * 2f,
            minZ = -limits.minHalfLength, maxZ = limits.minHalfLength
        )
    }

    fun forAircraft(aircraft: Aircraft): VehicleCollisionBox {
        val halfW = max(1f, aircraft.wingspanM * 0.5f)
        val halfL = max(2f, aircraft.lengthM * 0.5f)
        val limits = LIMITS.getValue(VehicleCollisionClass.PLANE)
        return VehicleCollisionBox(
            minX = -halfW.coerceIn(limits.minHalfWidth, limits.maxHalfWidth),
            maxX = halfW.coerceIn(limits.minHalfWidth, limits.maxHalfWidth),
            minY = 0f,
            maxY = limits.minHalfHeight * 2f,
            minZ = -halfL.coerceIn(limits.minHalfLength, limits.maxHalfLength),
            maxZ = halfL.coerceIn(limits.minHalfLength, limits.maxHalfLength)
        )
    }

    fun forBoat(boat: Boat): VehicleCollisionBox {
        val limits = LIMITS.getValue(VehicleCollisionClass.BOAT)
        val halfW = (boat.beamWidthM * 0.5f).coerceIn(limits.minHalfWidth, limits.maxHalfWidth)
        val halfL = (boat.hullLengthM * 0.5f).coerceIn(limits.minHalfLength, limits.maxHalfLength)
        return VehicleCollisionBox(
            minX = -halfW, maxX = halfW,
            minY = 0f, maxY = limits.minHalfHeight * 2f,
            minZ = -halfL, maxZ = halfL
        )
    }
}
