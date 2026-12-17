package com.example.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.sqrt

/**
 * Interleaved vertex format (12 floats = 48 bytes per vertex):
 *  0..2 : position (x, y, z)
 *  3..5 : normal   (nx, ny, nz)
 *  6..7 : uv       (u, v)
 *  8..10: color    (r, g, b)
 *  11   : matMode  (0.0 = matte terrain, 0.45 = asphalt/clearcoat, 0.85 = metallic/gloss, >= 1.5 = emissive unlit)
 */
class MeshBuilder(initialVertices: Int = 2048, initialIndices: Int = 4096) {
    private var floats = FloatArray(initialVertices * FLOATS_PER_VERTEX)
    private var indices = ShortArray(initialIndices)
    var vertexCount: Int = 0
        private set
    var indexCount: Int = 0
        private set

    fun addVertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float,
        matMode: Float
    ): Int {
        if (vertexCount >= 65000) return vertexCount - 1
        val needed = (vertexCount + 1) * FLOATS_PER_VERTEX
        if (needed > floats.size) {
            floats = floats.copyOf(floats.size * 2)
        }
        val base = vertexCount * FLOATS_PER_VERTEX
        floats[base] = x
        floats[base + 1] = y
        floats[base + 2] = z
        floats[base + 3] = nx
        floats[base + 4] = ny
        floats[base + 5] = nz
        floats[base + 6] = u
        floats[base + 7] = v
        floats[base + 8] = r
        floats[base + 9] = g
        floats[base + 10] = b
        floats[base + 11] = matMode
        return vertexCount++
    }

    fun addTriangle(i0: Int, i1: Int, i2: Int) {
        if (indexCount + 3 > indices.size) {
            indices = indices.copyOf(indices.size * 2)
        }
        indices[indexCount++] = i0.toShort()
        indices[indexCount++] = i1.toShort()
        indices[indexCount++] = i2.toShort()
    }

    fun addQuad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float,
        matMode: Float
    ) {
        val i0 = addVertex(x0, y0, z0, nx, ny, nz, u0, v0, r, g, b, matMode)
        val i1 = addVertex(x1, y1, z1, nx, ny, nz, u1, v1, r, g, b, matMode)
        val i2 = addVertex(x2, y2, z2, nx, ny, nz, u2, v2, r, g, b, matMode)
        val i3 = addVertex(x3, y3, z3, nx, ny, nz, u3, v3, r, g, b, matMode)
        addTriangle(i0, i1, i2)
        addTriangle(i0, i2, i3)
    }

    fun addBox(
        cx: Float, cy: Float, cz: Float,
        hx: Float, hy: Float, hz: Float,
        r: Float, g: Float, b: Float,
        matMode: Float,
        uMin: Float = 0f, vMin: Float = 0f, uMax: Float = 1f, vMax: Float = 1f,
        topR: Float = r, topG: Float = g, topB: Float = b
    ) {
        val x0 = cx - hx
        val x1 = cx + hx
        val y0 = cy - hy
        val y1 = cy + hy
        val z0 = cz - hz
        val z1 = cz + hz

        // Front (+Z)
        addQuad(x0, y0, z1, uMin, vMax, x1, y0, z1, uMax, vMax, x1, y1, z1, uMax, vMin, x0, y1, z1, uMin, vMin, 0f, 0f, 1f, r, g, b, matMode)
        // Back (-Z)
        addQuad(x1, y0, z0, uMin, vMax, x0, y0, z0, uMax, vMax, x0, y1, z0, uMax, vMin, x1, y1, z0, uMin, vMin, 0f, 0f, -1f, r, g, b, matMode)
        // Right (+X)
        addQuad(x1, y0, z1, uMin, vMax, x1, y0, z0, uMax, vMax, x1, y1, z0, uMax, vMin, x1, y1, z1, uMin, vMin, 1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f, matMode)
        // Left (-X)
        addQuad(x0, y0, z0, uMin, vMax, x0, y0, z1, uMax, vMax, x0, y1, z1, uMax, vMin, x0, y1, z0, uMin, vMin, -1f, 0f, 0f, r * 0.92f, g * 0.92f, b * 0.92f, matMode)
        // Top (+Y)
        addQuad(x0, y1, z1, uMin, vMin, x1, y1, z1, uMax, vMin, x1, y1, z0, uMax, vMax, x0, y1, z0, uMin, vMax, 0f, 1f, 0f, topR, topG, topB, matMode)
    }

    fun addOrientedBox(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float,
        hx: Float, hy: Float, hz: Float,
        r: Float, g: Float, b: Float,
        matMode: Float,
        uMin: Float = 0f, vMin: Float = 0f, uMax: Float = 1f, vMax: Float = 1f
    ) {
        fun px(lx: Float, ly: Float, lz: Float) = cx + rx * lx + ux * ly + fx * lz
        fun py(lx: Float, ly: Float, lz: Float) = cy + ry * lx + uy * ly + fy * lz
        fun pz(lx: Float, ly: Float, lz: Float) = cz + rz * lx + uz * ly + fz * lz

        // +F face
        addQuad(
            px(-hx, -hy, hz), py(-hx, -hy, hz), pz(-hx, -hy, hz), uMin, vMax,
            px(hx, -hy, hz), py(hx, -hy, hz), pz(hx, -hy, hz), uMax, vMax,
            px(hx, hy, hz), py(hx, hy, hz), pz(hx, hy, hz), uMax, vMin,
            px(-hx, hy, hz), py(-hx, hy, hz), pz(-hx, hy, hz), uMin, vMin,
            fx, fy, fz, r, g, b, matMode
        )
        // -F face
        addQuad(
            px(hx, -hy, -hz), py(hx, -hy, -hz), pz(hx, -hy, -hz), uMin, vMax,
            px(-hx, -hy, -hz), py(-hx, -hy, -hz), pz(-hx, -hy, -hz), uMax, vMax,
            px(-hx, hy, -hz), py(-hx, hy, -hz), pz(-hx, hy, -hz), uMax, vMin,
            px(hx, hy, -hz), py(hx, hy, -hz), pz(hx, hy, -hz), uMin, vMin,
            -fx, -fy, -fz, r, g, b, matMode
        )
        // +R face
        addQuad(
            px(hx, -hy, hz), py(hx, -hy, hz), pz(hx, -hy, hz), uMin, vMax,
            px(hx, -hy, -hz), py(hx, -hy, -hz), pz(hx, -hy, -hz), uMax, vMax,
            px(hx, hy, -hz), py(hx, hy, -hz), pz(hx, hy, -hz), uMax, vMin,
            px(hx, hy, hz), py(hx, hy, hz), pz(hx, hy, hz), uMin, vMin,
            rx, ry, rz, r * 0.9f, g * 0.9f, b * 0.9f, matMode
        )
        // -R face
        addQuad(
            px(-hx, -hy, -hz), py(-hx, -hy, -hz), pz(-hx, -hy, -hz), uMin, vMax,
            px(-hx, -hy, hz), py(-hx, -hy, hz), pz(-hx, -hy, hz), uMax, vMax,
            px(-hx, hy, hz), py(-hx, hy, hz), pz(-hx, hy, hz), uMax, vMin,
            px(-hx, hy, -hz), py(-hx, hy, -hz), pz(-hx, hy, -hz), uMin, vMin,
            -rx, -ry, -rz, r * 0.9f, g * 0.9f, b * 0.9f, matMode
        )
        // +U face
        addQuad(
            px(-hx, hy, hz), py(-hx, hy, hz), pz(-hx, hy, hz), uMin, vMin,
            px(hx, hy, hz), py(hx, hy, hz), pz(hx, hy, hz), uMax, vMin,
            px(hx, hy, -hz), py(hx, hy, -hz), pz(hx, hy, -hz), uMax, vMax,
            px(-hx, hy, -hz), py(-hx, hy, -hz), pz(-hx, hy, -hz), uMin, vMax,
            ux, uy, uz, (r * 1.05f).coerceAtMost(1f), (g * 1.05f).coerceAtMost(1f), (b * 1.05f).coerceAtMost(1f), matMode
        )
    }

    fun addPyramid(
        cx: Float, cy: Float, cz: Float,
        halfBase: Float, height: Float,
        r: Float, g: Float, b: Float,
        matMode: Float,
        uMin: Float = 0f, vMin: Float = 0f, uMax: Float = 1f, vMax: Float = 1f
    ) {
        val apexX = cx
        val apexY = cy + height
        val apexZ = cz
        val x0 = cx - halfBase
        val x1 = cx + halfBase
        val z0 = cz - halfBase
        val z1 = cz + halfBase

        fun emitFace(ax: Float, az: Float, bx: Float, bz: Float, shade: Float) {
            val ux = bx - ax
            val uz = bz - az
            val vx = apexX - ax
            val vy = height
            val vz = apexZ - az
            var nx = -uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= len; ny /= len; nz /= len
            val i0 = addVertex(ax, cy, az, nx, ny, nz, uMin, vMax, r * shade, g * shade, b * shade, matMode)
            val i1 = addVertex(bx, cy, bz, nx, ny, nz, uMax, vMax, r * shade, g * shade, b * shade, matMode)
            val i2 = addVertex(apexX, apexY, apexZ, nx, ny, nz, (uMin + uMax) * 0.5f, vMin, r * shade * 1.06f, g * shade * 1.06f, b * shade * 1.06f, matMode)
            addTriangle(i0, i1, i2)
        }

        emitFace(x0, z1, x1, z1, 1.0f)
        emitFace(x1, z1, x1, z0, 0.90f)
        emitFace(x1, z0, x0, z0, 0.85f)
        emitFace(x0, z0, x0, z1, 0.93f)
    }

    fun build(): CpuMeshData {
        val vSlice = floats.copyOf(vertexCount * FLOATS_PER_VERTEX)
        val iSlice = indices.copyOf(indexCount)
        return CpuMeshData(vSlice, iSlice, vertexCount, indexCount)
    }

    companion object {
        const val FLOATS_PER_VERTEX = 12
        const val BYTES_PER_VERTEX = FLOATS_PER_VERTEX * 4
    }
}

class CpuMeshData(
    val vertices: FloatArray,
    val indices: ShortArray,
    val vertexCount: Int,
    val indexCount: Int
) {
    fun toVertexBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertices)
                position(0)
            }

    fun toIndexBuffer(): ShortBuffer =
        ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(indices)
                position(0)
            }
}
