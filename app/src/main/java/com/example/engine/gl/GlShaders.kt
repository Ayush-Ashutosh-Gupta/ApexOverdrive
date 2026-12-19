package com.example.engine.gl

import android.opengl.GLES20
import android.util.Log

class WorldProgram(val programId: Int) {
    val aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
    val aNormal = GLES20.glGetAttribLocation(programId, "aNormal")
    val aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
    val aColor = GLES20.glGetAttribLocation(programId, "aColor")

    val uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
    val uModelMatrix = GLES20.glGetUniformLocation(programId, "uModelMatrix")
    val uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
    val uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
    val uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
    val uSkyAmbient = GLES20.glGetUniformLocation(programId, "uSkyAmbient")
    val uGroundAmbient = GLES20.glGetUniformLocation(programId, "uGroundAmbient")
    val uFogColor = GLES20.glGetUniformLocation(programId, "uFogColor")
    val uFogDensity = GLES20.glGetUniformLocation(programId, "uFogDensity")
    val uWetness = GLES20.glGetUniformLocation(programId, "uWetness")
    val uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
    val uEmissionScale = GLES20.glGetUniformLocation(programId, "uEmissionScale")
    val uLightningFlash = GLES20.glGetUniformLocation(programId, "uLightningFlash")
    val uSpecularScale = GLES20.glGetUniformLocation(programId, "uSpecularScale")
    val uTexture = GLES20.glGetUniformLocation(programId, "uTexture")
    val uFadeDist = GLES20.glGetUniformLocation(programId, "uFadeDist")
}

class SkyProgram(val programId: Int) {
    val aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
    val uInvViewProj = GLES20.glGetUniformLocation(programId, "uInvViewProj")
    val uSkyTop = GLES20.glGetUniformLocation(programId, "uSkyTop")
    val uSkyBottom = GLES20.glGetUniformLocation(programId, "uSkyBottom")
    val uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
    val uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
    val uTime = GLES20.glGetUniformLocation(programId, "uTime")
    val uNightStars = GLES20.glGetUniformLocation(programId, "uNightStars")
    val uAurora = GLES20.glGetUniformLocation(programId, "uAurora")
    val uRetroSun = GLES20.glGetUniformLocation(programId, "uRetroSun")
    val uLightningFlash = GLES20.glGetUniformLocation(programId, "uLightningFlash")
}

class ParticleProgram(val programId: Int) {
    val aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
    val aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
    val aColor = GLES20.glGetAttribLocation(programId, "aColor")
    val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    val uTexture = GLES20.glGetUniformLocation(programId, "uTexture")
}

class OceanProgram(val programId: Int) {
    val aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
    val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    val uGridOrigin = GLES20.glGetUniformLocation(programId, "uGridOrigin")
    val uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
    val uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
    val uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
    val uSkyHorizon = GLES20.glGetUniformLocation(programId, "uSkyHorizon")
    val uDeepColor = GLES20.glGetUniformLocation(programId, "uDeepColor")
    val uShallowColor = GLES20.glGetUniformLocation(programId, "uShallowColor")
    val uFogColor = GLES20.glGetUniformLocation(programId, "uFogColor")
    val uTime = GLES20.glGetUniformLocation(programId, "uTime")
    val uWave1 = GLES20.glGetUniformLocation(programId, "uWave1") // (amp, freqX, freqZ, speed)
    val uWave2 = GLES20.glGetUniformLocation(programId, "uWave2")
    val uWave3 = GLES20.glGetUniformLocation(programId, "uWave3")
    val uFoamThreshold = GLES20.glGetUniformLocation(programId, "uFoamThreshold")
}

object GlShaders {
    private const val TAG = "ApexGlShaders"

    private const val WORLD_VERT = """
        attribute vec3 aPosition;
        attribute vec3 aNormal;
        attribute vec2 aTexCoord;
        attribute vec4 aColor;

        uniform mat4 uMvpMatrix;
        uniform mat4 uModelMatrix;

        varying vec3 vWorldPos;
        varying vec3 vWorldNormal;
        varying vec2 vTexCoord;
        varying vec4 vColor;

        void main() {
            vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
            vWorldPos = worldPos.xyz;
            vWorldNormal = normalize((uModelMatrix * vec4(aNormal, 0.0)).xyz);
            vTexCoord = aTexCoord;
            vColor = aColor;
            gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
        }
    """

    private const val WORLD_FRAG = """
        precision mediump float;

        varying vec3 vWorldPos;
        varying vec3 vWorldNormal;
        varying vec2 vTexCoord;
        varying vec4 vColor;

        uniform vec3 uCameraPos;
        uniform vec3 uSunDir;
        uniform vec3 uSunColor;
        uniform vec3 uSkyAmbient;
        uniform vec3 uGroundAmbient;
        uniform vec3 uFogColor;
        uniform float uFogDensity;
        uniform float uWetness;
        uniform float uAlpha;
        uniform float uEmissionScale;
        uniform float uLightningFlash;
        uniform float uSpecularScale;
        uniform float uFadeDist;
        uniform sampler2D uTexture;

        void main() {
            vec4 tex = texture2D(uTexture, vTexCoord);
            vec3 albedo = tex.rgb * vColor.rgb;
            float matMode = vColor.a;

            vec3 toCam = uCameraPos - vWorldPos;
            float dist = length(toCam);
            vec3 V = toCam / max(dist, 0.0001);

            vec3 litColor;
            if (matMode >= 1.2) {
                // Emissive lights, neon signage, brake bars, headlights, lava
                litColor = albedo * (1.25 * uEmissionScale);
            } else {
                vec3 N = normalize(vWorldNormal);
                vec3 L = normalize(uSunDir);
                float ndl = max(dot(N, L), 0.0);
                float hemi = clamp(N.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 ambient = mix(uGroundAmbient, uSkyAmbient, hemi);

                vec3 H = normalize(L + V);
                float ndh = max(dot(N, H), 0.0);
                float gloss = clamp(matMode, 0.0, 1.0);
                float shininess = mix(10.0, 84.0, gloss);
                float specScale = clamp(uSpecularScale, 0.25, 1.25);
                float specPower = pow(ndh, shininess) * mix(0.08, 1.05, gloss) * specScale;
                // Wet asphalt / ice reflection boost
                specPower += pow(ndh, 36.0) * uWetness * 0.55 * step(0.35, matMode) * specScale;

                // Subtle automotive Fresnel rim clearcoat reflection on curved glossy panels
                float fresnel = pow(1.0 - max(dot(N, V), 0.0), 3.0);
                vec3 clearcoatRim = mix(uGroundAmbient, uSkyAmbient + uSunColor * 0.35, hemi) * (fresnel * 0.36 * smoothstep(0.55, 0.96, gloss) * specScale);

                vec3 flashBoost = vec3(uLightningFlash * 0.65);
                litColor = albedo * (ambient + (uSunColor + flashBoost) * ndl) + (uSunColor + flashBoost) * specPower + clearcoatRim;
            }

            float fogFactor = 1.0 - exp(-pow(dist * uFogDensity, 1.85));
            fogFactor = clamp(fogFactor, 0.0, 0.96);
            // Horizon fade: dissolves geometry smoothly into the sky before the draw-distance cut.
            if (uFadeDist > 0.0) {
                fogFactor = max(fogFactor, smoothstep(uFadeDist * 0.55, uFadeDist, dist));
                fogFactor = clamp(fogFactor, 0.0, 1.0);
            }
            vec3 finalColor = mix(litColor, uFogColor + vec3(uLightningFlash * 0.35), fogFactor);
            // Highlight shoulder: keeps whites readable instead of clipping to flat 1.0.
            finalColor = min(finalColor, vec3(0.72)) + 0.28 * (1.0 - exp(-max(finalColor - vec3(0.72), vec3(0.0)) / 0.28));
            gl_FragColor = vec4(finalColor, uAlpha);
        }
    """

    private const val SKY_VERT = """
        attribute vec2 aPosition;
        varying vec2 vNdc;
        void main() {
            vNdc = aPosition;
            gl_Position = vec4(aPosition, 0.9999, 1.0);
        }
    """

    private const val SKY_FRAG = """
        precision mediump float;
        varying vec2 vNdc;

        uniform mat4 uInvViewProj;
        uniform vec3 uSkyTop;
        uniform vec3 uSkyBottom;
        uniform vec3 uSunDir;
        uniform vec3 uSunColor;
        uniform float uTime;
        uniform float uNightStars;
        uniform float uAurora;
        uniform float uRetroSun;
        uniform float uLightningFlash;

        float hash21(vec2 p) {
            p = fract(p * vec2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        void main() {
            vec4 farPt = uInvViewProj * vec4(vNdc, 1.0, 1.0);
            vec3 dir = normalize(farPt.xyz / max(farPt.w, 0.0001));
            float h = clamp(dir.y, 0.0, 1.0);

            vec3 sky = mix(uSkyBottom, uSkyTop, pow(h, 0.55));

            // Sun / Moon Glow Halo
            float sunAmt = max(dot(dir, normalize(uSunDir)), 0.0);
            sky += uSunColor * (pow(sunAmt, 8.0) * 0.22 + pow(sunAmt, 180.0) * 0.52);

            // Retro Synthwave Horizon Striped Sun
            if (uRetroSun > 0.5 && dir.y > -0.04 && dir.y < 0.38) {
                float disc = max(dot(dir, normalize(vec3(uSunDir.x, 0.14, uSunDir.z))), 0.0);
                if (disc > 0.978) {
                    float stripe = fract((dir.y + 0.02) * 32.0);
                    if (stripe > 0.28 || dir.y > 0.18) {
                        vec3 sunGrad = mix(vec3(1.0, 0.25, 0.55), vec3(1.0, 0.92, 0.25), clamp(dir.y * 3.5, 0.0, 1.0));
                        sky = mix(sky, sunGrad, 0.92);
                    }
                }
            }

            // Starfield on Night & Space Tracks
            if (uNightStars > 0.5 && dir.y > 0.03) {
                vec2 starUv = vec2(atan(dir.z, dir.x) * 28.0, dir.y * 42.0);
                vec2 cell = floor(starUv);
                float rnd = hash21(cell);
                if (rnd > 0.972) {
                    vec2 f = fract(starUv) - 0.5;
                    float d = length(f);
                    float twinkle = 0.65 + 0.35 * sin(uTime * 3.0 + rnd * 40.0);
                    float star = smoothstep(0.26, 0.02, d) * twinkle * smoothstep(0.03, 0.22, dir.y);
                    sky += vec3(0.85, 0.92, 1.0) * star;
                }
            }

            // Aurora Borealis Ribbons
            if (uAurora > 0.5 && dir.y > 0.08 && dir.y < 0.58) {
                float wave = sin(dir.x * 5.0 + uTime * 0.6) * 0.5 + cos(dir.z * 4.0 - uTime * 0.4) * 0.5;
                float band = exp(-pow((dir.y - (0.28 + wave * 0.08)) * 9.0, 2.0));
                sky += vec3(0.08, 0.92, 0.58) * band * 0.45;
            }

            // Thin wind-streaked cirrus bands on daytime skies
            if (uNightStars < 0.5) {
                float az = atan(dir.z, dir.x);
                float bandY = dir.y * 7.5 + sin(az * 2.0 + uTime * 0.02) * 0.35;
                float n = sin(az * 6.0 + bandY * 1.7) * sin(az * 4.0 - bandY * 2.1 + 1.3);
                float streak = smoothstep(0.25, 0.75, n) * smoothstep(0.02, 0.16, dir.y) * (1.0 - smoothstep(0.34, 0.62, dir.y));
                vec3 cloudCol = mix(uSkyBottom, vec3(1.0), 0.55);
                sky = mix(sky, cloudCol, streak * 0.26);
            }

            // Subtle horizon softness or lightning
            sky += vec3(uLightningFlash * 0.48) * (1.0 - h * 0.5);
            gl_FragColor = vec4(sky, 1.0);
        }
    """

    private const val PARTICLE_VERT = """
        attribute vec3 aPosition;
        attribute vec2 aTexCoord;
        attribute vec4 aColor;
        uniform mat4 uViewProj;
        varying vec2 vTexCoord;
        varying vec4 vColor;
        void main() {
            vTexCoord = aTexCoord;
            vColor = aColor;
            gl_Position = uViewProj * vec4(aPosition, 1.0);
        }
    """

    private const val PARTICLE_FRAG = """
        precision mediump float;
        varying vec2 vTexCoord;
        varying vec4 vColor;
        uniform sampler2D uTexture;
        void main() {
            vec4 tex = texture2D(uTexture, vTexCoord);
            float alpha = tex.a * vColor.a;
            if (alpha < 0.02) discard;
            gl_FragColor = vec4(tex.rgb * vColor.rgb, alpha);
        }
    """

    private const val OCEAN_VERT = """
        attribute vec2 aPosition;

        uniform mat4 uViewProj;
        uniform vec2 uGridOrigin;
        uniform float uTime;
        uniform vec4 uWave1;
        uniform vec4 uWave2;
        uniform vec4 uWave3;

        varying vec3 vWorldPos;
        varying vec3 vNormal;
        varying float vWaveHeight;

        void main() {
            float wx = aPosition.x + uGridOrigin.x;
            float wz = aPosition.y + uGridOrigin.y;

            float p1 = wx * uWave1.y + wz * uWave1.z + uTime * uWave1.w;
            float p2 = wx * uWave2.y + wz * uWave2.z - uTime * uWave2.w;
            float p3 = wx * uWave3.y + wz * uWave3.z + uTime * uWave3.w;

            float s1 = sin(p1); float c1 = cos(p1);
            float c2 = cos(p2); float s2 = sin(p2);
            float s3 = sin(p3); float c3 = cos(p3);

            float h = uWave1.x * s1 + uWave2.x * c2 + uWave3.x * s3;
            float dhx = uWave1.x * uWave1.y * c1 - uWave2.x * uWave2.y * s2 + uWave3.x * uWave3.y * c3;
            float dhz = uWave1.x * uWave1.z * c1 - uWave2.x * uWave2.z * s2 + uWave3.x * uWave3.z * c3;

            vec3 worldPos = vec3(wx, h, wz);
            vWorldPos = worldPos;
            vNormal = normalize(vec3(-dhx, 1.0, -dhz));
            vWaveHeight = h;
            gl_Position = uViewProj * vec4(worldPos, 1.0);
        }
    """

    private const val OCEAN_FRAG = """
        precision mediump float;

        varying vec3 vWorldPos;
        varying vec3 vNormal;
        varying float vWaveHeight;

        uniform vec3 uCameraPos;
        uniform vec3 uSunDir;
        uniform vec3 uSunColor;
        uniform vec3 uSkyHorizon;
        uniform vec3 uDeepColor;
        uniform vec3 uShallowColor;
        uniform vec3 uFogColor;
        uniform float uTime;
        uniform float uFoamThreshold;

        void main() {
            vec3 toCam = uCameraPos - vWorldPos;
            float dist = length(toCam);
            vec3 V = toCam / max(dist, 0.0001);

            // Distance-damped micro-ripple normal detail for close-up crispness
            float detailFade = clamp(1.0 - dist / 420.0, 0.0, 1.0);
            float rx = cos(vWorldPos.x * 0.42 + uTime * 2.2) * 0.08 * detailFade;
            float rz = sin(vWorldPos.z * 0.48 - uTime * 2.5) * 0.08 * detailFade;
            vec3 N = normalize(vec3(vNormal.x + rx, vNormal.y, vNormal.z + rz));

            vec3 L = normalize(uSunDir);
            vec3 H = normalize(L + V);
            vec3 Nsoft = normalize(mix(N, vec3(0.0, 1.0, 0.0), 0.94));

            float fresnel = pow(1.0 - max(dot(Nsoft, V), 0.0), 3.4);
            float crestRaw = clamp(vWaveHeight / max(uFoamThreshold, 0.2) * 0.35 + 0.45, 0.0, 1.0);
            float crestBlend = crestRaw * crestRaw * (3.0 - 2.0 * crestRaw);
            float patch = sin(vWorldPos.x * 0.031 + vWorldPos.z * 0.017 + uTime * 0.5) * sin(vWorldPos.x * 0.023 - vWorldPos.z * 0.041 - uTime * 0.4);
            vec3 waterBase = mix(uDeepColor, uShallowColor, crestBlend * (0.14 + 0.09 * patch));

            float ndl = max(dot(Nsoft, L), 0.0);
            vec3 waterLit = waterBase * (0.62 + 0.46 * ndl);

            // Sky reflection + sparkling sun specular highlight
            vec3 reflected = mix(waterLit, uSkyHorizon * 0.90, clamp(fresnel * 0.64, 0.0, 0.62));
            float spec = pow(max(dot(Nsoft, H), 0.0), 220.0) * 0.26 * (0.35 + 0.65 * detailFade);
            vec3 color = reflected + uSunColor * spec;

            // Whitecap crest foam
            float foamWave = sin(vWorldPos.x * 0.18 + vWorldPos.z * 0.22 + uTime * 1.6);
            float foamMask = smoothstep(uFoamThreshold * 0.70, uFoamThreshold * 1.25, vWaveHeight + foamWave * 0.10);
            color = mix(color, vec3(0.92, 0.97, 1.0), foamMask * 0.32 * detailFade);

            float fog = 1.0 - exp(-pow(dist * 0.00145, 1.8));
            fog = clamp(fog, 0.0, 0.97);
            gl_FragColor = vec4(mix(color, uFogColor, fog), 1.0);
        }
    """

    fun createWorldProgram(): WorldProgram = WorldProgram(compileProgram(WORLD_VERT, WORLD_FRAG))
    fun createSkyProgram(): SkyProgram = SkyProgram(compileProgram(SKY_VERT, SKY_FRAG))
    fun createParticleProgram(): ParticleProgram = ParticleProgram(compileProgram(PARTICLE_VERT, PARTICLE_FRAG))
    fun createOceanProgram(): OceanProgram = OceanProgram(compileProgram(OCEAN_VERT, OCEAN_FRAG))

    private fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES20.glGetProgramInfoLog(prog)}")
            GLES20.glDeleteProgram(prog)
            return 0
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
        }
        return shader
    }
}
