package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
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
    val gain: Double = 0.45,
    val isSleighBell: Boolean = false
)

/**
 * Pure on-device warm marimba / bell PCM audio synthesizer.
 * Plays gentle toddler-friendly chimes and celebration melodies without harsh alarm beeps.
 * When Christmas mode is active, layers cheerful shimmering sleigh-bell harmonics onto chimes.
 */
class ChimeAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val playLock = Any()
    private var activePlayJob: Job? = null

    @Volatile
    var isMuted: Boolean = false

    fun playCue(cue: ChimeCue) {
        if (isMuted) return
        val baseNotes = when (cue) {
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
        val notes = if (isChristmasMode && cue != ChimeCue.LULLABY) {
            baseNotes + listOf(
                Note(2093.0, 120, 140, 0.14, isSleighBell = true),
                Note(2637.0, 230, 170, 0.14, isSleighBell = true)
            )
        } else {
            baseNotes
        }
        playNotesAsync(notes)
    }

    fun playStarPopChime(cueKey: String) {
        if (isMuted) return
        val baseCue = ChimeCue.fromKey(cueKey)
        val notes = if (isChristmasMode && baseCue != ChimeCue.LULLABY) {
            // Cheerful sleigh-bell sparkle ("jingle, jingle, ring!")
            listOf(
                Note(659.25, 0, 140, 0.40),                     // E5
                Note(659.25, 110, 140, 0.40),                   // E5
                Note(783.99, 220, 200, 0.44),                   // G5
                Note(1046.50, 330, 380, 0.44),                  // C6
                Note(2349.32, 0, 120, 0.17, isSleighBell = true),
                Note(2637.02, 110, 130, 0.18, isSleighBell = true),
                Note(3135.96, 220, 190, 0.18, isSleighBell = true),
                Note(3520.00, 330, 260, 0.16, isSleighBell = true)
            )
        } else {
            when (baseCue) {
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
        val base = listOf(
            Note(523.25, 0, 150, 0.36),
            Note(659.25, 85, 150, 0.38),
            Note(783.99, 170, 170, 0.40),
            Note(1046.50, 255, 340, 0.42)
        )
        val notes = if (isChristmasMode) {
            base + listOf(
                Note(2637.02, 170, 160, 0.16, isSleighBell = true),
                Note(3135.96, 260, 240, 0.18, isSleighBell = true)
            )
        } else {
            base
        }
        playNotesAsync(notes)
    }

    fun playRoutineCelebration(onTime: Boolean) {
        if (isMuted) return
        val notes = if (isChristmasMode) {
            if (onTime) {
                // Festive holiday sleigh-bell celebration motif
                listOf(
                    Note(659.25, 0, 150, 0.42),    // E5
                    Note(659.25, 140, 150, 0.42),  // E5
                    Note(659.25, 280, 260, 0.44),  // E5
                    Note(659.25, 510, 150, 0.42),  // E5
                    Note(783.99, 650, 170, 0.44),  // G5
                    Note(523.25, 810, 170, 0.42),  // C5
                    Note(587.33, 960, 170, 0.42),  // D5
                    Note(659.25, 1120, 520, 0.48), // E5
                    Note(1046.50, 1120, 520, 0.34),// C6 harmony
                    // Rhythmic sleigh-bell jingle shimmer overlay
                    Note(2637.02, 0, 130, 0.17, isSleighBell = true),
                    Note(2637.02, 140, 130, 0.17, isSleighBell = true),
                    Note(3135.96, 280, 200, 0.20, isSleighBell = true),
                    Note(2637.02, 510, 130, 0.17, isSleighBell = true),
                    Note(3135.96, 650, 150, 0.18, isSleighBell = true),
                    Note(3520.00, 1120, 340, 0.20, isSleighBell = true)
                )
            } else {
                listOf(
                    Note(523.25, 0, 200, 0.38),
                    Note(659.25, 160, 220, 0.40),
                    Note(783.99, 320, 420, 0.42),
                    Note(2637.02, 160, 150, 0.15, isSleighBell = true),
                    Note(3135.96, 320, 260, 0.17, isSleighBell = true)
                )
            }
        } else if (onTime) {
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

    fun playSleighBellPreview() {
        if (isMuted) return
        playNotesAsync(
            listOf(
                Note(659.25, 0, 160, 0.34),
                Note(783.99, 110, 200, 0.36),
                Note(1046.50, 220, 320, 0.38),
                Note(2637.02, 0, 140, 0.18, isSleighBell = true),
                Note(3135.96, 110, 170, 0.18, isSleighBell = true),
                Note(3520.00, 220, 240, 0.18, isSleighBell = true)
            )
        )
    }

    private fun playNotesAsync(notes: List<Note>) {
        synchronized(playLock) {
            activePlayJob?.cancel()
            activePlayJob = scope.launch {
                try {
                    val sampleRate = 22050
                    val totalMs = notes.maxOfOrNull { it.startMs + it.durationMs } ?: 400
                    val totalSamples = ((totalMs + 40) * sampleRate) / 1000
                    val mixBuffer = DoubleArray(totalSamples)

                    for (note in notes) {
                        ensureActive()
                        val startSample = (note.startMs * sampleRate) / 1000
                        val durSamples = (note.durationMs * sampleRate) / 1000
                        for (i in 0 until durSamples) {
                            val idx = startSample + i
                            if (idx >= totalSamples) break
                            val t = i.toDouble() / sampleRate.toDouble()
                            val wave = if (note.isSleighBell) {
                                // Metallic sleigh-bell inharmonic chime cluster with crisp shimmer decay
                                val attack = (i.toDouble() / (sampleRate * 0.004)).coerceAtMost(1.0)
                                val decay = exp(-t * 14.5)
                                val shimmer = 0.72 + 0.28 * sin(2.0 * PI * 32.0 * t)
                                val partials = sin(2.0 * PI * note.frequencyHz * t) +
                                    0.65 * sin(2.0 * PI * (note.frequencyHz * 1.498) * t) +
                                    0.45 * sin(2.0 * PI * (note.frequencyHz * 2.13) * t) +
                                    0.28 * sin(2.0 * PI * (note.frequencyHz * 2.76) * t)
                                partials * shimmer * attack * decay * note.gain * 0.48
                            } else {
                                val attack = (i.toDouble() / (sampleRate * 0.012)).coerceAtMost(1.0)
                                val decay = exp(-t * 6.5)
                                // Warm marimba-like timbre: fundamental + soft 2nd & 3rd harmonics
                                val tone = sin(2.0 * PI * note.frequencyHz * t) +
                                    0.28 * sin(2.0 * PI * note.frequencyHz * 2.0 * t) * exp(-t * 10.0) +
                                    0.10 * sin(2.0 * PI * note.frequencyHz * 3.0 * t) * exp(-t * 15.0)
                                tone * attack * decay * note.gain
                            }
                            mixBuffer[idx] += wave
                        }
                    }

                    ensureActive()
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
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w("ChimeAudioEngine", "Audio playback skipped: ${e.message}")
                }
            }
        }
    }

    fun release() {
        synchronized(playLock) {
            activePlayJob?.cancel()
            activePlayJob = null
        }
        scope.cancel()
    }

    companion object {
        @Volatile
        var isChristmasMode: Boolean = false
    }
}
