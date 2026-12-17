package com.example.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Fixed-capacity pre-allocated 3D billboard particle & projected vehicle shadow batcher.
 * Zero heap allocations per frame.
 */
class ParticlePool3D(val maxParticles: Int = 180) {

    // Per-particle state in flat parallel arrays (cache-friendly, zero GC)
    private val active = BooleanArray(maxParticles)
    private val px = FloatArray(maxParticles)
    private val py = FloatArray(maxParticles)
    private val pz = FloatArray(maxParticles)
    private val vx = FloatArray(maxParticles)
    private val vy = FloatArray(maxParticles)
    private val vz = FloatArray(maxParticles)
    private val life = FloatArray(maxParticles)
    private val maxLife = FloatArray(maxParticles)
    private val size = FloatArray(maxParticles)
    private val pr = FloatArray(maxParticles)
    private val pg = FloatArray(maxParticles)
    private val pb = FloatArray(maxParticles)
    private val pa = FloatArray(maxParticles)

    private var cursor = 0
    private val rng = Random(99)

    // Quad capacity = maxParticles + up to 16 vehicle contact shadows
    private val maxQuads = maxParticles + 16
    private val floatsPerVert = 9 // x, y, z, u, v, r, g, b, a
    private val vertexData = FloatArray(maxQuads * 4 * floatsPerVert)
    val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(vertexData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    val indexBuffer: ShortBuffer = ByteBuffer.allocateDirect(maxQuads * 6 * 2)
        .order(ByteOrder.nativeOrder())
        .asShortBuffer()
        .apply {
            for (q in 0 until maxQuads) {
                val base = (q * 4).toShort()
                put(base); put((base + 1).toShort()); put((base + 2).toShort())
                put(base); put((base + 2).toShort()); put((base + 3).toShort())
            }
            position(0)
        }

    var queuedVertexFloats: Int = 0
        private set
    var queuedIndexCount: Int = 0
        private set

    fun spawn(
        x: Float, y: Float, z: Float,
        velX: Float, velY: Float, velZ: Float,
        lifetime: Float, radius: Float,
        r: Float, g: Float, b: Float, a: Float,
        activeCap: Int = maxParticles
    ) {
        val cap = activeCap.coerceIn(1, maxParticles)
        val i = cursor % cap
        cursor = (i + 1) % cap
        active[i] = true
        px[i] = x + (rng.nextFloat() - 0.5f) * 0.25f
        py[i] = y
        pz[i] = z + (rng.nextFloat() - 0.5f) * 0.25f
        vx[i] = velX + (rng.nextFloat() - 0.5f) * 0.6f
        vy[i] = velY + rng.nextFloat() * 0.5f
        vz[i] = velZ + (rng.nextFloat() - 0.5f) * 0.6f
        life[i] = lifetime
        maxLife[i] = lifetime.coerceAtLeast(0.05f)
        size[i] = radius
        pr[i] = r; pg[i] = g; pb[i] = b; pa[i] = a
    }

    fun update(dt: Float) {
        for (i in 0 until maxParticles) {
            if (!active[i]) continue
            life[i] -= dt
            if (life[i] <= 0f) {
                active[i] = false
                continue
            }
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            pz[i] += vz[i] * dt
            size[i] += dt * 0.85f
        }
    }

    fun beginFrame() {
        queuedVertexFloats = 0
        queuedIndexCount = 0
    }

    fun addGroundShadowQuad(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        fx: Float, fy: Float, fz: Float,
        ux: Float, uy: Float, uz: Float,
        halfW: Float, halfL: Float,
        alpha: Float
    ) {
        addTintedGroundQuad(
            cx, cy, cz,
            rx, ry, rz,
            fx, fy, fz,
            ux, uy, uz,
            halfW, halfL,
            0.01f, 0.01f, 0.02f, alpha, lift = 0.035f
        )
    }

    fun addTintedGroundQuad(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        fx: Float, fy: Float, fz: Float,
        ux: Float, uy: Float, uz: Float,
        halfW: Float, halfL: Float,
        r: Float, g: Float, b: Float,
        alpha: Float,
        lift: Float = 0.045f
    ) {
        if (queuedIndexCount + 6 > maxQuads * 6) return
        val bx = cx + ux * lift
        val by = cy + uy * lift
        val bz = cz + uz * lift

        emitQuadVertices(
            bx - rx * halfW - fx * halfL, by - ry * halfW - fy * halfL, bz - rz * halfW - fz * halfL, 0f, 1f,
            bx - rx * halfW + fx * halfL, by - ry * halfW + fy * halfL, bz - rz * halfW + fz * halfL, 0f, 0f,
            bx + rx * halfW + fx * halfL, by + ry * halfW + fy * halfL, bz + rz * halfW + fz * halfL, 1f, 0f,
            bx + rx * halfW - fx * halfL, by + ry * halfW - fy * halfL, bz + rz * halfW - fz * halfL, 1f, 1f,
            r, g, b, alpha
        )
    }

    fun appendActiveParticles(camX: Float, camY: Float, camZ: Float) {
        for (i in 0 until maxParticles) {
            if (!active[i]) continue
            if (queuedIndexCount + 6 > maxQuads * 6) break

            val t = (life[i] / maxLife[i]).coerceIn(0f, 1f)
            val alpha = pa[i] * t
            if (alpha < 0.02f) continue

            // Camera-facing billboard right/up vectors
            val dx = camX - px[i]
            val dy = camY - py[i]
            val dz = camZ - pz[i]
            val horizLen = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4f)
            val rx = dz / horizLen
            val rz = -dx / horizLen
            val ux = -dx * dy / (horizLen * horizLen + dy * dy).coerceAtLeast(1e-4f)
            val uy = horizLen / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
            val uz = -dz * dy / (horizLen * horizLen + dy * dy).coerceAtLeast(1e-4f)

            val rad = size[i]
            val cx = px[i]; val cy = py[i]; val cz = pz[i]
            emitQuadVertices(
                cx - rx * rad - ux * rad, cy - uy * rad, cz - rz * rad - uz * rad, 0f, 1f,
                cx - rx * rad + ux * rad, cy + uy * rad, cz - rz * rad + uz * rad, 0f, 0f,
                cx + rx * rad + ux * rad, cy + uy * rad, cz + rz * rad + uz * rad, 1f, 0f,
                cx + rx * rad - ux * rad, cy - uy * rad, cz + rz * rad - uz * rad, 1f, 1f,
                pr[i], pg[i], pb[i], alpha
            )
        }
    }

    fun uploadToBuffer() {
        vertexBuffer.clear()
        vertexBuffer.put(vertexData, 0, queuedVertexFloats)
        vertexBuffer.flip()
    }

    private fun emitQuadVertices(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        var o = queuedVertexFloats
        vertexData[o++] = x0; vertexData[o++] = y0; vertexData[o++] = z0; vertexData[o++] = u0; vertexData[o++] = v0; vertexData[o++] = r; vertexData[o++] = g; vertexData[o++] = b; vertexData[o++] = a
        vertexData[o++] = x1; vertexData[o++] = y1; vertexData[o++] = z1; vertexData[o++] = u1; vertexData[o++] = v1; vertexData[o++] = r; vertexData[o++] = g; vertexData[o++] = b; vertexData[o++] = a
        vertexData[o++] = x2; vertexData[o++] = y2; vertexData[o++] = z2; vertexData[o++] = u2; vertexData[o++] = v2; vertexData[o++] = r; vertexData[o++] = g; vertexData[o++] = b; vertexData[o++] = a
        vertexData[o++] = x3; vertexData[o++] = y3; vertexData[o++] = z3; vertexData[o++] = u3; vertexData[o++] = v3; vertexData[o++] = r; vertexData[o++] = g; vertexData[o++] = b; vertexData[o++] = a
        queuedVertexFloats = o
        queuedIndexCount += 6
    }
}
