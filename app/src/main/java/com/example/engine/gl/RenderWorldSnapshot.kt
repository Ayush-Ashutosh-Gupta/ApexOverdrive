package com.example.engine.gl

import com.example.model.Vehicle
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pre-allocated snapshot holding simulation state + deterministic camera state.
 * Supports zero-allocation cyclic interpolation between previous and current fixed-step states.
 */
class RenderRivalSnapshot {
    var active: Boolean = false
    var vehicle: Vehicle? = null
    var trackZ: Float = 0f
    var lateralX: Float = 0f
    var speedKmh: Float = 0f
    var rollDeg: Float = 0f
    var wheelSpinRad: Float = 0f
    var isBraking: Boolean = false
}

class RenderWorldSnapshot(maxRivals: Int = 8) {
    var trackLength: Float = 80000f
    var runTime: Float = 0f
    var countdownSec: Float = 0f
    var isCountdown: Boolean = false
    var isRaceFinished: Boolean = false
    var cameraShake: Float = 0f

    // Player pose & telemetry
    var playerZ: Float = 0f
    var playerX: Float = 0f
    var hasWorldPose: Boolean = false
    var worldX: Float = 0f
    var worldY: Float = 0f
    var worldZ: Float = 0f
    var headingRad: Float = 0f
    var speedKmh: Float = 0f
    var steerInput: Float = 0f
    var rollDeg: Float = 0f
    var pitchDeg: Float = 0f
    var driftAngle: Float = 0f
    var suspensionOffset: Float = 0f
    var wheelSpinRad: Float = 0f
    var isBraking: Boolean = false
    var isNitroActive: Boolean = false
    var isDrifting: Boolean = false
    var isDriftBoostActive: Boolean = false
    var isOnKerb: Boolean = false
    var isOffTrack: Boolean = false
    var integrityPercent: Float = 100f
    var isWrecked: Boolean = false
    var collisionEventId: Int = 0
    var collisionSeverityOrdinal: Int = 0
    var impactX: Float = 0f
    var impactY: Float = 0f
    var impactZ: Float = 0f

    // Fixed-timestep deterministic camera pose
    var hasCameraState: Boolean = false
    var camPosX: Float = 0f
    var camPosY: Float = 3f
    var camPosZ: Float = -6f
    var camTargetX: Float = 0f
    var camTargetY: Float = 1f
    var camTargetZ: Float = 10f
    var camUpX: Float = 0f
    var camUpY: Float = 1f
    var camUpZ: Float = 0f
    var camFovDeg: Float = 56f

    // Rivals (fixed-size pool)
    val rivals = Array(maxRivals) { RenderRivalSnapshot() }
    var rivalCount: Int = 0

    // Ghost pose
    var hasGhost: Boolean = false
    var ghostZ: Float = 0f
    var ghostX: Float = 0f
    var ghostSteer: Float = 0f
    var ghostSpeedKmh: Float = 0f
    var ghostVehicle: Vehicle? = null

    fun copyFrom(other: RenderWorldSnapshot) {
        trackLength = other.trackLength
        runTime = other.runTime
        countdownSec = other.countdownSec
        isCountdown = other.isCountdown
        isRaceFinished = other.isRaceFinished
        cameraShake = other.cameraShake

        playerZ = other.playerZ
        playerX = other.playerX
        hasWorldPose = other.hasWorldPose
        worldX = other.worldX
        worldY = other.worldY
        worldZ = other.worldZ
        headingRad = other.headingRad
        speedKmh = other.speedKmh
        steerInput = other.steerInput
        rollDeg = other.rollDeg
        pitchDeg = other.pitchDeg
        driftAngle = other.driftAngle
        suspensionOffset = other.suspensionOffset
        wheelSpinRad = other.wheelSpinRad
        isBraking = other.isBraking
        isNitroActive = other.isNitroActive
        isDrifting = other.isDrifting
        isDriftBoostActive = other.isDriftBoostActive
        isOnKerb = other.isOnKerb
        isOffTrack = other.isOffTrack
        integrityPercent = other.integrityPercent
        isWrecked = other.isWrecked
        collisionEventId = other.collisionEventId
        collisionSeverityOrdinal = other.collisionSeverityOrdinal
        impactX = other.impactX
        impactY = other.impactY
        impactZ = other.impactZ

        hasCameraState = other.hasCameraState
        camPosX = other.camPosX
        camPosY = other.camPosY
        camPosZ = other.camPosZ
        camTargetX = other.camTargetX
        camTargetY = other.camTargetY
        camTargetZ = other.camTargetZ
        camUpX = other.camUpX
        camUpY = other.camUpY
        camUpZ = other.camUpZ
        camFovDeg = other.camFovDeg

        rivalCount = other.rivalCount
        for (i in 0 until rivalCount) {
            val src = other.rivals[i]
            val dst = rivals[i]
            dst.active = src.active
            dst.vehicle = src.vehicle
            dst.trackZ = src.trackZ
            dst.lateralX = src.lateralX
            dst.speedKmh = src.speedKmh
            dst.rollDeg = src.rollDeg
            dst.wheelSpinRad = src.wheelSpinRad
            dst.isBraking = src.isBraking
        }

        hasGhost = other.hasGhost
        ghostZ = other.ghostZ
        ghostX = other.ghostX
        ghostSteer = other.ghostSteer
        ghostSpeedKmh = other.ghostSpeedKmh
        ghostVehicle = other.ghostVehicle
    }

    /**
     * Smoothly interpolates [prev] -> [curr] at fraction [alphaRaw] in [0f, 1f],
     * safely handling track-loop wrap-around and wheel-angle wrap-around with zero allocations.
     */
    fun interpolateFrom(prev: RenderWorldSnapshot, curr: RenderWorldSnapshot, alphaRaw: Float) {
        val a = alphaRaw.coerceIn(0f, 1f)
        if (a >= 0.999f || absDiff(curr.runTime, prev.runTime) > 0.25f) {
            copyFrom(curr)
            return
        }
        val tLen = curr.trackLength.coerceAtLeast(1f)
        trackLength = tLen
        runTime = prev.runTime + (curr.runTime - prev.runTime) * a
        countdownSec = prev.countdownSec + (curr.countdownSec - prev.countdownSec) * a
        isCountdown = curr.isCountdown
        isRaceFinished = curr.isRaceFinished
        cameraShake = prev.cameraShake + (curr.cameraShake - prev.cameraShake) * a

        playerZ = lerpCyclic(prev.playerZ, curr.playerZ, a, tLen)
        playerX = prev.playerX + (curr.playerX - prev.playerX) * a
        hasWorldPose = curr.hasWorldPose
        if (hasWorldPose && prev.hasWorldPose) {
            worldX = prev.worldX + (curr.worldX - prev.worldX) * a
            worldY = prev.worldY + (curr.worldY - prev.worldY) * a
            worldZ = prev.worldZ + (curr.worldZ - prev.worldZ) * a
            headingRad = lerpAngleRad(prev.headingRad, curr.headingRad, a)
        } else {
            worldX = curr.worldX
            worldY = curr.worldY
            worldZ = curr.worldZ
            headingRad = curr.headingRad
        }
        speedKmh = prev.speedKmh + (curr.speedKmh - prev.speedKmh) * a
        steerInput = prev.steerInput + (curr.steerInput - prev.steerInput) * a
        rollDeg = prev.rollDeg + (curr.rollDeg - prev.rollDeg) * a
        pitchDeg = prev.pitchDeg + (curr.pitchDeg - prev.pitchDeg) * a
        driftAngle = prev.driftAngle + (curr.driftAngle - prev.driftAngle) * a
        suspensionOffset = prev.suspensionOffset + (curr.suspensionOffset - prev.suspensionOffset) * a
        wheelSpinRad = lerpCyclic(prev.wheelSpinRad, curr.wheelSpinRad, a, WHEEL_WRAP_RAD)
        isBraking = curr.isBraking
        isNitroActive = curr.isNitroActive
        isDrifting = curr.isDrifting
        isDriftBoostActive = curr.isDriftBoostActive
        isOnKerb = curr.isOnKerb
        isOffTrack = curr.isOffTrack
        integrityPercent = prev.integrityPercent + (curr.integrityPercent - prev.integrityPercent) * a
        isWrecked = curr.isWrecked
        collisionEventId = curr.collisionEventId
        collisionSeverityOrdinal = curr.collisionSeverityOrdinal
        impactX = curr.impactX
        impactY = curr.impactY
        impactZ = curr.impactZ

        hasCameraState = prev.hasCameraState && curr.hasCameraState
        if (hasCameraState) {
            camPosX = prev.camPosX + (curr.camPosX - prev.camPosX) * a
            camPosY = prev.camPosY + (curr.camPosY - prev.camPosY) * a
            camPosZ = prev.camPosZ + (curr.camPosZ - prev.camPosZ) * a
            camTargetX = prev.camTargetX + (curr.camTargetX - prev.camTargetX) * a
            camTargetY = prev.camTargetY + (curr.camTargetY - prev.camTargetY) * a
            camTargetZ = prev.camTargetZ + (curr.camTargetZ - prev.camTargetZ) * a
            val ux = prev.camUpX + (curr.camUpX - prev.camUpX) * a
            val uy = prev.camUpY + (curr.camUpY - prev.camUpY) * a
            val uz = prev.camUpZ + (curr.camUpZ - prev.camUpZ) * a
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
            camUpX = ux / uLen
            camUpY = uy / uLen
            camUpZ = uz / uLen
            camFovDeg = prev.camFovDeg + (curr.camFovDeg - prev.camFovDeg) * a
        } else {
            camPosX = curr.camPosX; camPosY = curr.camPosY; camPosZ = curr.camPosZ
            camTargetX = curr.camTargetX; camTargetY = curr.camTargetY; camTargetZ = curr.camTargetZ
            camUpX = curr.camUpX; camUpY = curr.camUpY; camUpZ = curr.camUpZ
            camFovDeg = curr.camFovDeg
        }

        val count = minOf(curr.rivalCount, rivals.size)
        rivalCount = count
        for (i in 0 until count) {
            val sCurr = curr.rivals[i]
            val dst = rivals[i]
            val sPrev = if (i < prev.rivalCount && prev.rivals[i].vehicle?.id == sCurr.vehicle?.id) {
                prev.rivals[i]
            } else {
                sCurr
            }
            dst.active = sCurr.active
            dst.vehicle = sCurr.vehicle
            dst.trackZ = lerpCyclic(sPrev.trackZ, sCurr.trackZ, a, tLen)
            dst.lateralX = sPrev.lateralX + (sCurr.lateralX - sPrev.lateralX) * a
            dst.speedKmh = sPrev.speedKmh + (sCurr.speedKmh - sPrev.speedKmh) * a
            dst.rollDeg = sPrev.rollDeg + (sCurr.rollDeg - sPrev.rollDeg) * a
            dst.wheelSpinRad = lerpCyclic(sPrev.wheelSpinRad, sCurr.wheelSpinRad, a, WHEEL_WRAP_RAD)
            dst.isBraking = sCurr.isBraking
        }

        hasGhost = curr.hasGhost
        ghostVehicle = curr.ghostVehicle
        if (hasGhost && prev.hasGhost) {
            ghostZ = lerpCyclic(prev.ghostZ, curr.ghostZ, a, tLen)
            ghostX = prev.ghostX + (curr.ghostX - prev.ghostX) * a
            ghostSteer = prev.ghostSteer + (curr.ghostSteer - prev.ghostSteer) * a
            ghostSpeedKmh = prev.ghostSpeedKmh + (curr.ghostSpeedKmh - prev.ghostSpeedKmh) * a
        } else {
            ghostZ = curr.ghostZ
            ghostX = curr.ghostX
            ghostSteer = curr.ghostSteer
            ghostSpeedKmh = curr.ghostSpeedKmh
        }
    }

    companion object {
        const val WHEEL_WRAP_RAD = 628.3185f

        private fun absDiff(a: Float, b: Float): Float {
            val d = a - b
            return if (d < 0f) -d else d
        }

        fun lerpCyclic(prev: Float, curr: Float, alpha: Float, period: Float): Float {
            if (period <= 0f) return curr
            var delta = curr - prev
            val half = period * 0.5f
            if (delta < -half) delta += period
            if (delta > half) delta -= period
            val out = prev + delta * alpha
            return ((out % period) + period) % period
        }

        fun lerpAngleRad(prev: Float, curr: Float, alpha: Float): Float {
            val twoPi = (2.0 * PI).toFloat()
            var delta = (curr - prev) % twoPi
            if (delta > PI) delta -= twoPi
            if (delta < -PI) delta += twoPi
            return prev + delta * alpha
        }
    }
}

/**
 * Complete frame state pair + interpolation fraction transferred atomically
 * from the 60Hz simulation thread to the OpenGL render thread.
 */
class SimulationRenderFrame {
    val prev = RenderWorldSnapshot()
    val curr = RenderWorldSnapshot()
    var alpha: Float = 1f
    var simTick: Long = 0L
    var targetPresentNanos: Long = 0L
}

/**
 * Wait-free single-producer / single-consumer (SPSC) triple-buffer ownership exchange.
 * Guarantees the producer NEVER overwrites a slot while the consumer is reading it,
 * never publishes partial writes, and executes zero heap allocations or blocking locks.
 */
class TripleBufferExchange {
    private val slots = Array(3) { SimulationRenderFrame() }

    // Exclusive slot index owned by the producer thread (0, 1, or 2)
    private var producerIdx: Int = 0

    // Exclusive slot index owned by the consumer thread (0, 1, or 2)
    private var consumerIdx: Int = 1

    // Packed shared middle slot index (bits 0..1) + dirty flag (bit 4)
    private val sharedMiddle = AtomicInteger(encode(slotIdx = 2, dirty = false))

    fun reset(initializer: (SimulationRenderFrame) -> Unit) {
        for (i in 0 until 3) {
            initializer(slots[i])
        }
        producerIdx = 0
        consumerIdx = 1
        sharedMiddle.set(encode(slotIdx = 2, dirty = false))
    }

    /** Producer-thread only: returns the exclusively owned back slot for writing. */
    fun acquireWriteSlot(): SimulationRenderFrame = slots[producerIdx]

    /** Producer-thread only: atomically publishes the finished write slot and claims a fresh free slot. */
    fun publishWriteSlot(): SimulationRenderFrame {
        val packedNext = encode(producerIdx, dirty = true)
        val oldPacked = sharedMiddle.getAndSet(packedNext)
        producerIdx = decodeIndex(oldPacked)
        return slots[producerIdx]
    }

    /**
     * Consumer-thread only: acquires the latest published frame if a newer one is available,
     * otherwise continues owning its current stable frame without locking or blocking.
     */
    fun acquireReadSlot(): SimulationRenderFrame {
        val currentShared = sharedMiddle.get()
        if ((currentShared and DIRTY_MASK) != 0) {
            val packedGiveBack = encode(consumerIdx, dirty = false)
            val prevMiddle = sharedMiddle.getAndSet(packedGiveBack)
            consumerIdx = decodeIndex(prevMiddle)
        }
        return slots[consumerIdx]
    }

    /** Diagnostic helper for unit testing slot disjointness invariants. */
    fun debugOwnedIndicesSnapshot(): Triple<Int, Int, Int> {
        return Triple(producerIdx, decodeIndex(sharedMiddle.get()), consumerIdx)
    }

    companion object {
        private const val INDEX_MASK = 0x03
        private const val DIRTY_MASK = 0x10

        private fun encode(slotIdx: Int, dirty: Boolean): Int {
            return (slotIdx and INDEX_MASK) or (if (dirty) DIRTY_MASK else 0)
        }

        private fun decodeIndex(packed: Int): Int = packed and INDEX_MASK
    }
}
