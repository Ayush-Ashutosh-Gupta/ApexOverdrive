package com.example.engine.gl

import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.Vehicle
import com.example.model.VehicleType

class WheelMount(
    val x: Float,
    val y: Float,
    val z: Float,
    val isFront: Boolean,
    val radiusScale: Float = 1f,
    val widthScale: Float = 1f
)

class Vehicle3DMeshSet(
    val bodyMesh: CpuMeshData,
    val brakeLightMesh: CpuMeshData,
    val wheelMesh: CpuMeshData,
    val wheelMounts: List<WheelMount>,
    val exhaustOffsets: List<Triple<Float, Float, Float>>,
    val shadowHalfWidth: Float,
    val shadowHalfLength: Float,
    val frontForkMesh: CpuMeshData? = null,
    val riderMesh: CpuMeshData? = null,
    val frontForkPivotY: Float = 0.82f,
    val frontForkPivotZ: Float = 0.56f,
    val riderPivotY: Float = 0.92f,
    val riderPivotZ: Float = -0.12f
)

/**
 * Sculpted procedural fallback mesh builder ([com.example.engine.gl.vehicle.ModelSource.TEMP_PROCEDURAL_FALLBACK])
 * used when artist-authored glTF 2.0 (.glb) models referenced in `vehicle_manifest.json`
 * are not yet present in `app/src/main/assets/vehicles/`.
 *
 * Delegates to [CarMeshSculptor] and [BikeMeshSculptor] to produce smooth-shaded lofted
 * bodywork, curved glass canopies, recessed wheel arches, articulated bike forks/riders,
 * multi-spoke wheels with brake rotors, and genuine `LOD0` / `LOD1` detail reduction.
 */
object VehicleMeshBuilder {

    fun buildForVehicle(vehicle: Vehicle, lod: VehicleLod = VehicleLod.LOD0): Vehicle3DMeshSet {
        return if (vehicle.type == VehicleType.CAR) {
            CarMeshSculptor.build(vehicle, lod)
        } else {
            BikeMeshSculptor.build(vehicle, lod)
        }
    }
}
