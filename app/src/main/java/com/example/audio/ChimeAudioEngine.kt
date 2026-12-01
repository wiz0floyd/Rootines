package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class ChimeCue(val key: String, val label: String) {
    CHIME("chime", "Marimba Chime"),
    TWINKLE("twinkle", "Star Twinkle"),
    BUBBLES("bubbles", "Happy Bubbles"),
    LULLABY("lullaby", "Sleepy Bell"),
    FANFARE("fanfare", "Sunny Fanfare");

    companion object {
        fun fromKey(key: String): ChimeCue =
            entries.firstOrNull { it.key == key } ?: CHIME
    }
}

private data class Note(
    val frequencyHz: Double,
    val startMs: Int,
    val durationMs: Int,
    val gain: Double = 0.45
)

/**
 * Pure on-device warm marimba / bell PCM audio synthesizer.
 * Plays gentle toddler-friendly chimes and celebration melodies without harsh alarm beeps.
 */
class ChimeAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    var isMuted: Boolean = false

    fun playCue(cue: ChimeCue) {
        if (isMuted) return
        val notes = when (cue) {
            ChimeCue.CHIME -> listOf(
                Note(523.25, 0, 260, 0.42),   // C5
                Note(659.25, 110, 300, 0.44), // E5
                Note(783.99, 220, 420, 0.45)  // G5
            )
            ChimeCue.TWINKLE -> listOf(
                Note(783.99, 0, 220, 0.36),   // G5
                Note(1046.50, 95, 260, 0.38), // C6
                Note(1318.51, 190, 420, 0.35) // E6
            )
            ChimeCue.BUBBLES -> listOf(
                Note(440.00, 0, 140, 0.38),   // A4
                Note(587.33, 85, 160, 0.40),  // D5
                Note(783.99, 170, 200, 0.42), // G5
                Note(1046.50, 260, 280, 0.38) // C6
            )
            ChimeCue.LULLABY -> listOf(
                Note(392.00, 0, 420, 0.34),   // G4
                Note(493.88, 220, 440, 0.34), // B4
                Note(587.33, 440, 560, 0.32)  // D5
            )
            ChimeCue.FANFARE -> listOf(
                Note(523.25, 0, 180, 0.42),   // C5
                Note(659.25, 120, 180, 0.42), // E5
                Note(783.99, 240, 180, 0.44), // G5
                Note(1046.50, 360, 480, 0.48) // C6
            )
        }
        playNotesAsync(notes)
    }

    fun playStarPopChime(cueKey: String) {
        if (isMuted) return
        val baseCue = ChimeCue.fromKey(cueKey)
        val notes = when (baseCue) {
            ChimeCue.LULLABY -> listOf(
                Note(523.25, 0, 260, 0.34),
                Note(659.25, 140, 320, 0.36),
                Note(783.99, 280, 460, 0.34)
            )
            else -> listOf(
                Note(587.33, 0, 150, 0.40),   // D5
                Note(783.99, 95, 170, 0.42),  // G5
                Note(987.77, 190, 200, 0.44), // B5
                Note(1174.66, 290, 380, 0.42) // D6
            )
        }
        playNotesAsync(notes)
    }

    fun playWarningChime() {
        if (isMuted) return
        playNotesAsync(
            listOf(
                Note(659.25, 0, 240, 0.32),   // E5
                Note(523.25, 180, 320, 0.30)  // C5
            )
        )
    }

    fun playOvertimeStartChime() {
        if (isMuted) return
        // Single warm, gentle wooden chime at 00:00 to signal overtime without startling
        playNotesAsync(
            listOf(
                Note(587.33, 0, 260, 0.34),   // D5
                Note(440.00, 170, 380, 0.34)  // A4
            )
        )
    }

    fun playBookTrimmedCue() {
        if (isMuted) return
        // Soft, gentle descending wooden sigh — never harsh or alarming
        playNotesAsync(
            listOf(
                Note(493.88, 0, 220, 0.30),   // B4
                Note(392.00, 180, 340, 0.28)  // G4
            )
        )
    }

    fun playBookRestoredCue() {
        if (isMuted) return
        // Cheerful ascending sparkle when moving fast earns a book back
        playNotesAsync(
            listOf(
                Note(523.25, 0, 150, 0.36),
                Note(659.25, 85, 150, 0.38),
                Note(783.99, 170, 170, 0.40),
                Note(1046.50, 255, 340, 0.42)
            )
        )
    }

    fun playRoutineCelebration(onTime: Boolean) {
        if (isMuted) return
        val notes = if (onTime) {
            listOf(
                Note(523.25, 0, 180, 0.42),    // C5
                Note(659.25, 130, 180, 0.42),  // E5
                Note(783.99, 260, 180, 0.44),  // G5
                Note(1046.50, 390, 220, 0.46), // C6
                Note(987.77, 560, 180, 0.42),  // B5
                Note(1046.50, 700, 620, 0.48), // C6
                Note(1318.51, 700, 620, 0.30)  // E6 harmony
            )
        } else {
            listOf(
                Note(440.00, 0, 220, 0.36),
                Note(523.25, 160, 240, 0.38),
                Note(659.25, 320, 440, 0.40)
            )
        }
        playNotesAsync(notes)
    }

    private fun playNotesAsync(notes: List<Note>) {
        scope.launch {
            try {
                val sampleRate = 22050
                val totalMs = notes.maxOfOrNull { it.startMs + it.durationMs } ?: 400
                val totalSamples = ((totalMs + 40) * sampleRate) / 1000
                val mixBuffer = DoubleArray(totalSamples)

                for (note in notes) {
                    val startSample = (note.startMs * sampleRate) / 1000
                    val durSamples = (note.durationMs * sampleRate) / 1000
                    for (i in 0 until durSamples) {
                        val idx = startSample + i
                        if (idx >= totalSamples) break
                        val t = i.toDouble() / sampleRate.toDouble()
                        val attack = (i.toDouble() / (sampleRate * 0.012)).coerceAtMost(1.0)
                        val decay = exp(-t * 6.5)
                        // Warm marimba-like timbre: fundamental + soft 2nd & 3rd harmonics
                        val wave = sin(2.0 * PI * note.frequencyHz * t) +
                            0.28 * sin(2.0 * PI * note.frequencyHz * 2.0 * t) * exp(-t * 10.0) +
                            0.10 * sin(2.0 * PI * note.frequencyHz * 3.0 * t) * exp(-t * 15.0)
                        mixBuffer[idx] += wave * attack * decay * note.gain
                    }
                }

                val pcm = ShortArray(totalSamples) { idx ->
                    val clamped = mixBuffer[idx].coerceIn(-0.95, 0.95)
                    (clamped * Short.MAX_VALUE).toInt().toShort()
                }

                val byteSize = pcm.size * 2
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(byteSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    kotlinx.coroutines.delay(totalMs.toLong() + 120L)
                } finally {
                    try {
                        track.stop()
                    } catch (_: Exception) {
                    }
                    track.release()
                }
            } catch (e: Exception) {
                Log.w("ChimeAudioEngine", "Audio playback skipped: ${e.message}")
            }
        }
    }

    fun release() {
        scope.cancel()
    }
}
