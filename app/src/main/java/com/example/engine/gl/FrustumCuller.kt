package com.example.engine.gl

import kotlin.math.sqrt

/**
 * Extracts 6 normalized view frustum planes (Gribb-Hartmann method) from a column-major
 * 4x4 View-Projection matrix and performs zero-allocation sphere frustum culling.
 */
class FrustumCuller {
    // 6 planes x 4 floats (a, b, c, d)
    private val planes = FloatArray(24)

    fun extractPlanes(vp: FloatArray) {
        // Left: row3 + row0
        setPlane(0, vp[3] + vp[0], vp[7] + vp[4], vp[11] + vp[8], vp[15] + vp[12])
        // Right: row3 - row0
        setPlane(1, vp[3] - vp[0], vp[7] - vp[4], vp[11] - vp[8], vp[15] - vp[12])
        // Bottom: row3 + row1
        setPlane(2, vp[3] + vp[1], vp[7] + vp[5], vp[11] + vp[9], vp[15] + vp[13])
        // Top: row3 - row1
        setPlane(3, vp[3] - vp[1], vp[7] - vp[5], vp[11] - vp[9], vp[15] - vp[13])
        // Near: row3 + row2
        setPlane(4, vp[3] + vp[2], vp[7] + vp[6], vp[11] + vp[10], vp[15] + vp[14])
        // Far: row3 - row2
        setPlane(5, vp[3] - vp[2], vp[7] - vp[6], vp[11] - vp[10], vp[15] - vp[14])
    }

    private fun setPlane(idx: Int, a: Float, b: Float, c: Float, d: Float) {
        val len = sqrt(a * a + b * b + c * c).coerceAtLeast(1e-6f)
        val base = idx * 4
        planes[base] = a / len
        planes[base + 1] = b / len
        planes[base + 2] = c / len
        planes[base + 3] = d / len
    }

    fun isSphereVisible(cx: Float, cy: Float, cz: Float, radius: Float): Boolean {
        for (p in 0 until 6) {
            val base = p * 4
            val dist = planes[base] * cx + planes[base + 1] * cy + planes[base + 2] * cz + planes[base + 3]
            if (dist < -radius) return false
        }
        return true
    }
}
