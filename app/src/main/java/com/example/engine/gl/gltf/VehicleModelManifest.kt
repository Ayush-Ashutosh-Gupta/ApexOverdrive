package com.example.engine.gl.gltf

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.model.Vehicle
import com.example.model.VehicleCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

data class TransformCorrection(
    val scale: Float = 1.0f,
    val yawOffsetDeg: Float = 0.0f,
    val heightOffset: Float = 0.0f
)

data class VehicleNodeBindings(
    val chassis: Set<String> = setOf("Chassis"),
    val bodyPaint: Set<String> = setOf("BodyPaint"),
    val secondaryTrim: Set<String> = setOf("SecondaryTrim"),
    val accentTrim: Set<String> = setOf("AccentTrim"),
    val glass: Set<String> = setOf("Glass", "Windscreen"),
    val headlights: Set<String> = setOf("Headlights"),
    val brakeLights: Set<String> = setOf("BrakeLights"),
    val frontFork: Set<String> = setOf("FrontFork", "FrontAssembly", "Handlebars"),
    val rider: Set<String> = setOf("Rider", "Rider_Root", "Rider_Torso", "Rider_Head"),
    val wheelFL: Set<String> = setOf("Wheel_FL"),
    val wheelFR: Set<String> = setOf("Wheel_FR"),
    val wheelRL: Set<String> = setOf("Wheel_RL"),
    val wheelRR: Set<String> = setOf("Wheel_RR"),
    val wheelF: Set<String> = setOf("Wheel_F"),
    val wheelR: Set<String> = setOf("Wheel_R"),
    val exhausts: Set<String> = setOf("Exhaust_L", "Exhaust_R"),
    val propellers: Set<String> = emptySet(),
    val spinners: Set<String> = emptySet(),
    val rotors: Set<String> = emptySet(),
    val gearL: Set<String> = emptySet(),
    val gearR: Set<String> = emptySet(),
    val gearNose: Set<String> = emptySet(),
    val wingL: Set<String> = emptySet(),
    val wingR: Set<String> = emptySet()
)

data class VehicleManifestEntry(
    val vehicleId: String,
    val name: String,
    val category: String,
    val style: String,
    val baseModelAsset: String,
    val lod1ModelAsset: String,
    val variantId: String,
    val liveryTextureAsset: String?,
    val useCatalogColors: Boolean,
    val transformCorrection: TransformCorrection,
    val nodeBindings: VehicleNodeBindings
)

data class MissingVehicleAsset(
    val vehicleId: String,
    val vehicleName: String,
    val missingLod0Path: String,
    val missingLod1Path: String,
    val missingLiveryTexturePath: String?
)

class VehicleManifest(
    val schemaVersion: Int,
    val pipeline: String,
    val targetAxis: String,
    val entries: Map<String, VehicleManifestEntry>
) {
    fun getEntry(vehicleId: String): VehicleManifestEntry? = entries[vehicleId]

    fun getEntry(vehicle: Vehicle): VehicleManifestEntry {
        return entries[vehicle.id] ?: VehicleManifestEntry(
            vehicleId = vehicle.id,
            name = vehicle.name,
            category = vehicle.type.name,
            style = vehicle.style.name,
            baseModelAsset = "vehicles/${stemFor(vehicle.id, vehicle.style.name, vehicle.type.name == "CAR", vehicle.type.name == "PLANE")}_lod0.glb",
            lod1ModelAsset = "vehicles/${stemFor(vehicle.id, vehicle.style.name, vehicle.type.name == "CAR", vehicle.type.name == "PLANE")}_lod1.glb",
            variantId = vehicle.id,
            liveryTextureAsset = null,
            useCatalogColors = true,
            transformCorrection = TransformCorrection(),
            nodeBindings = VehicleNodeBindings()
        )
    }

    /**
     * Checks APK `assets/` for every GLB (LOD0 & LOD1) and livery texture referenced in the manifest.
     */
    fun auditMissingAssets(assetManager: AssetManager): List<MissingVehicleAsset> {
        val missing = ArrayList<MissingVehicleAsset>(entries.size)
        for (entry in entries.values) {
            val lod0Missing = !assetExists(assetManager, entry.baseModelAsset)
            val lod1Missing = !assetExists(assetManager, entry.lod1ModelAsset)
            val liveryMissing = entry.liveryTextureAsset?.takeIf { it.isNotBlank() }?.let { !assetExists(assetManager, it) } ?: false
            if (lod0Missing || lod1Missing || liveryMissing) {
                missing.add(
                    MissingVehicleAsset(
                        vehicleId = entry.vehicleId,
                        vehicleName = entry.name,
                        missingLod0Path = if (lod0Missing) entry.baseModelAsset else "",
                        missingLod1Path = if (lod1Missing) entry.lod1ModelAsset else "",
                        missingLiveryTexturePath = if (liveryMissing) entry.liveryTextureAsset else null
                    )
                )
            }
        }
        return missing
    }

    companion object {
        private const val TAG = "ApexVehicleManifest"
    private val variantStemById: Map<String, String> = mapOf(
        "car_01" to "cars/supercar_firestorm",
        "car_02" to "cars/hypercar_volt",
        "car_03" to "cars/coupe_phantom",
        "car_04" to "cars/speedster_sunburst",
        "car_05" to "cars/supercar_viper",
        "car_06" to "cars/coupe_cobalt",
        "car_07" to "cars/muscle_inferno",
        "car_08" to "cars/hypercar_polaris",
        "car_09" to "cars/supercar_ronin",
        "car_10" to "cars/speedster_retro",
        "bike_01" to "bikes/superbike_ninja",
        "bike_02" to "bikes/superbike_hayabusa",
        "bike_03" to "bikes/lightcycle_pulse",
        "bike_04" to "bikes/motogp_redline",
        "bike_05" to "bikes/chopper_cruiser",
        "bike_06" to "bikes/streetfighter_raven",
        "bike_07" to "bikes/motogp_solar",
        "bike_08" to "bikes/lightcycle_2099",
        "bike_09" to "bikes/superbike_valkyrie",
        "bike_10" to "bikes/streetfighter_tsunami",
        "aircraft_01" to "planes/aircraft_01",
        "aircraft_02" to "planes/aircraft_02",
        "aircraft_03" to "planes/aircraft_03",
        "aircraft_04" to "planes/aircraft_04",
        "aircraft_05" to "planes/aircraft_05",
        "aircraft_06" to "planes/aircraft_06",
        "aircraft_07" to "planes/aircraft_07",
        "aircraft_08" to "planes/aircraft_08",
        "aircraft_09" to "planes/aircraft_09",
        "aircraft_10" to "planes/aircraft_10",
        "aircraft_11" to "planes/aircraft_11",
        "aircraft_12" to "planes/aircraft_12",
        "aircraft_13" to "planes/aircraft_13",
        "aircraft_14" to "planes/aircraft_14",
        "aircraft_15" to "planes/aircraft_15",
        "aircraft_16" to "planes/aircraft_16"
    )

    private fun stemFor(vehicleId: String, style: String, isCar: Boolean, isPlane: Boolean = false): String {
        val folder = when {
            isPlane || vehicleId.startsWith("aircraft_") -> "planes"
            isCar -> "cars"
            else -> "bikes"
        }
        return variantStemById[vehicleId] ?: "$folder/${style.lowercase()}"
    }

        const val MANIFEST_ASSET_PATH = "vehicles/vehicle_manifest.json"

        @Volatile
        private var cachedManifest: VehicleManifest? = null

        fun assetExists(assetManager: AssetManager, assetPath: String): Boolean {
            if (assetPath.isBlank()) return false
            return try {
                assetManager.open(assetPath).use { true }
            } catch (_: Throwable) {
                false
            }
        }

        fun load(context: Context): VehicleManifest {
            cachedManifest?.let { return it }
            synchronized(this) {
                cachedManifest?.let { return it }
                val parsed = try {
                    context.assets.open(MANIFEST_ASSET_PATH).use { stream ->
                        loadFromInputStream(stream)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Manifest load failed ($MANIFEST_ASSET_PATH), constructing fallback index", t)
                    buildDefaultCatalogManifest()
                }
                cachedManifest = parsed
                return parsed
            }
        }

        fun loadFromInputStream(stream: InputStream): VehicleManifest {
            val json = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return loadFromJson(json)
        }

        fun loadFromJson(jsonText: String): VehicleManifest {
            val root = JSONObject(jsonText)
            val schemaVersion = root.optInt("schemaVersion", 1)
            val pipeline = root.optString("pipeline", "gltf-2.0-glb")
            val targetAxis = root.optString("targetAxis", "+Y_UP_+Z_FORWARD")
            val arr = root.optJSONArray("vehicles") ?: JSONArray()
            val map = LinkedHashMap<String, VehicleManifestEntry>(arr.length())

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("vehicleId")
                if (id.isBlank()) continue
                val tcObj = obj.optJSONObject("transformCorrection")
                val tc = TransformCorrection(
                    scale = tcObj?.optDouble("scale", 1.0)?.toFloat() ?: 1.0f,
                    yawOffsetDeg = tcObj?.optDouble("yawOffsetDeg", 0.0)?.toFloat() ?: 0.0f,
                    heightOffset = tcObj?.optDouble("heightOffset", 0.0)?.toFloat() ?: 0.0f
                )
                val nbObj = obj.optJSONObject("nodeBindings")
                val nb = parseNodeBindings(nbObj)
                map[id] = VehicleManifestEntry(
                    vehicleId = id,
                    name = obj.optString("name", id),
                    category = obj.optString("category", "CAR"),
                    style = obj.optString("style", "SUPERCAR"),
                    baseModelAsset = obj.optString("baseModelAsset"),
                    lod1ModelAsset = obj.optString("lod1ModelAsset"),
                    variantId = obj.optString("variantId", id),
                    liveryTextureAsset = obj.optString("liveryTextureAsset").takeIf { it.isNotBlank() && it != "null" },
                    useCatalogColors = obj.optBoolean("useCatalogColors", true),
                    transformCorrection = tc,
                    nodeBindings = nb
                )
            }

            return VehicleManifest(
                schemaVersion = schemaVersion,
                pipeline = pipeline,
                targetAxis = targetAxis,
                entries = map
            )
        }

        fun buildDefaultCatalogManifest(): VehicleManifest {
            val map = LinkedHashMap<String, VehicleManifestEntry>(VehicleCatalog.allVehicles.size)
            for (v in VehicleCatalog.allVehicles) {
                val stem = stemFor(v.id, v.style.name, v.type.name == "CAR", v.type.name == "PLANE")
                map[v.id] = VehicleManifestEntry(
                    vehicleId = v.id,
                    name = v.name,
                    category = v.type.name,
                    style = v.style.name,
                    baseModelAsset = "vehicles/${stem}_lod0.glb",
                    lod1ModelAsset = "vehicles/${stem}_lod1.glb",
                    variantId = v.id,
                    liveryTextureAsset = null,
                    useCatalogColors = true,
                    transformCorrection = TransformCorrection(),
                    nodeBindings = VehicleNodeBindings()
                )
            }
            return VehicleManifest(1, "gltf-2.0-glb", "+Y_UP_+Z_FORWARD", map)
        }

        private fun parseNodeBindings(obj: JSONObject?): VehicleNodeBindings {
            val defaults = VehicleNodeBindings()
            if (obj == null) return defaults
            fun readSet(key: String, fallback: Set<String>): Set<String> {
                val a = obj.optJSONArray(key) ?: return fallback
                val s = LinkedHashSet<String>(a.length())
                for (i in 0 until a.length()) {
                    val item = a.optString(i)
                    if (item.isNotBlank()) s.add(item)
                }
                return if (s.isEmpty()) fallback else s
            }
            return VehicleNodeBindings(
                chassis = readSet("chassis", defaults.chassis),
                bodyPaint = readSet("bodyPaint", defaults.bodyPaint),
                secondaryTrim = readSet("secondaryTrim", defaults.secondaryTrim),
                accentTrim = readSet("accentTrim", defaults.accentTrim),
                glass = readSet("glass", defaults.glass),
                headlights = readSet("headlights", defaults.headlights),
                brakeLights = readSet("brakeLights", defaults.brakeLights),
                frontFork = readSet("frontFork", defaults.frontFork),
                rider = readSet("rider", defaults.rider),
                wheelFL = readSet("wheelFL", defaults.wheelFL),
                wheelFR = readSet("wheelFR", defaults.wheelFR),
                wheelRL = readSet("wheelRL", defaults.wheelRL),
                wheelRR = readSet("wheelRR", defaults.wheelRR),
                wheelF = readSet("wheelF", defaults.wheelF),
                wheelR = readSet("wheelR", defaults.wheelR),
                exhausts = readSet("exhausts", defaults.exhausts),
                propellers = readSet("propellers", defaults.propellers),
                spinners = readSet("spinners", defaults.spinners),
                rotors = readSet("rotors", defaults.rotors),
                gearL = readSet("gearL", defaults.gearL),
                gearR = readSet("gearR", defaults.gearR),
                gearNose = readSet("gearNose", defaults.gearNose),
                wingL = readSet("wingL", defaults.wingL),
                wingR = readSet("wingR", defaults.wingR)
            )
        }
    }
}
