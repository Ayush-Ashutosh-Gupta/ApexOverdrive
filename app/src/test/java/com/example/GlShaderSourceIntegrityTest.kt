package com.example

import com.example.engine.gl.GlShaders
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards GLSL ES 1.00 sources against undeclared-identifier regressions that
 * silently disable whole shader programs at runtime (e.g. the world/vehicle
 * program returning id 0 when WORLD_FRAG referenced OCEAN_FRAG's Nsoft).
 */
class GlShaderSourceIntegrityTest {

    private fun shaderSource(field: String): String {
        val f = GlShaders::class.java.getDeclaredField(field)
        f.isAccessible = true
        return f.get(null) as String
    }

    private val shaderFields = listOf(
        "WORLD_VERT", "WORLD_FRAG",
        "SKY_VERT", "SKY_FRAG",
        "PARTICLE_VERT", "PARTICLE_FRAG",
        "OCEAN_VERT", "OCEAN_FRAG"
    )

    @Test
    fun nsoftIsNeverUsedByAShaderThatDoesNotDeclareIt() {
        val declaration = Regex("""\bvec3\s+Nsoft\b""")
        val usage = Regex("""\bNsoft\b""")
        for (field in shaderFields) {
            val src = shaderSource(field)
            val declared = declaration.containsMatchIn(src)
            val used = usage.containsMatchIn(src)
            if (declared) {
                assertTrue("$field declares Nsoft but does not use it", used)
            } else {
                assertFalse("$field uses Nsoft without declaring it", used)
            }
        }
        assertTrue("OCEAN_FRAG must still declare Nsoft", declaration.containsMatchIn(shaderSource("OCEAN_FRAG")))
    }

    @Test
    fun worldFragmentLightingUsesItsOwnNormal() {
        val worldFrag = shaderSource("WORLD_FRAG")
        assertTrue(worldFrag.contains("vec3 N = normalize(vWorldNormal);"))
        assertTrue(worldFrag.contains("dot(N, L)"))
        assertFalse(worldFrag.contains("Nsoft"))
    }

    @Test
    fun allShaderSourcesAreNonEmpty() {
        for (field in shaderFields) {
            val src = shaderSource(field)
            assertTrue("$field is empty", src.trim().isNotEmpty())
            assertTrue("$field missing main()", src.contains("void main()"))
        }
    }
}
