package com.example.engine

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

class ArcadeAudioFeedback(context: Context) {
    private val appContext = context.applicationContext
    private var toneGenerator: ToneGenerator? = null
    private var vibrator: Vibrator? = null

    @Volatile
    var soundEnabled: Boolean = true

    @Volatile
    var hapticsEnabled: Boolean = true

    @Volatile
    private var isReleased: Boolean = false

    init {
        initAudio()
        initVibrator()
    }

    private fun initAudio() {
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
        } catch (e: RuntimeException) {
            Log.w(TAG, "ToneGenerator unavailable on this device/environment", e)
            toneGenerator = null
        }
    }

    private fun initVibrator() {
        try {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Vibrator service unavailable", e)
            vibrator = null
        }
    }

    fun playCountdownBeep(highPitch: Boolean = false) {
        playToneSafe(if (highPitch) ToneGenerator.TONE_CDMA_HIGH_L else ToneGenerator.TONE_CDMA_PIP, 140)
    }

    fun playNitroBoostSound() {
        playToneSafe(ToneGenerator.TONE_DTMF_D, 220)
        vibrate(70, 190)
    }

    fun playCrashSound() {
        playToneSafe(ToneGenerator.TONE_PROP_BEEP2, 160)
        vibrate(110, 240)
    }

    fun playLapCompleteSound() {
        playToneSafe(ToneGenerator.TONE_CDMA_ALERT_NETWORK_LITE, 280)
        vibrate(60, 150)
    }

    fun playFinishCheer() {
        playToneSafe(ToneGenerator.TONE_CDMA_NETWORK_CALLWAITING, 380)
        vibrate(180, 240)
    }

    private fun playToneSafe(toneType: Int, durationMs: Int) {
        if (!soundEnabled || isReleased) return
        try {
            toneGenerator?.startTone(toneType, durationMs)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to play tone $toneType", e)
        }
    }

    fun vibrate(durationMs: Long, amplitude: Int = 180) {
        if (!hapticsEnabled || isReleased) return
        val vib = vibrator ?: return
        try {
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val clampedAmp = amplitude.coerceIn(1, 255)
                vib.vibrate(VibrationEffect.createOneShot(durationMs.coerceAtLeast(1L), clampedAmp))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs.coerceAtLeast(1L))
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Missing VIBRATE permission", e)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Vibrator invocation failed", e)
        }
    }

    fun pause() {
        try {
            toneGenerator?.stopTone()
        } catch (_: RuntimeException) {
        }
    }

    fun release() {
        isReleased = true
        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: RuntimeException) {
        } finally {
            toneGenerator = null
        }
    }

    companion object {
        private const val TAG = "ApexAudioFeedback"
    }
}
