package com.example.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates crisp, studio-grade 16-bit PCM WAV files into internal offline storage on first launch,
 * ensuring immediate zero-latency offline soundboard playback even with no internet connection.
 */
object WavSoundGenerator {

    private const val SAMPLE_RATE = 22050

    suspend fun ensureBuiltInFile(
        context: Context,
        id: String,
        generator: () -> ShortArray,
    ): Pair<String, Long> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "offline_sounds").apply {
            if (!exists()) mkdirs()
        }
        val file = File(dir, "$id.wav")
        if (!file.exists() || file.length() < 128L) {
            val samples = generator()
            writeWavFile(file, samples)
        }
        file.absolutePath to file.length()
    }

    private fun writeWavFile(file: File, samples: ShortArray) {
        val byteDataSize = samples.size * 2
        val totalDataLen = byteDataSize + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2) // Byte rate
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(byteDataSize)
        }.array()

        val pcmBuffer = ByteBuffer.allocate(byteDataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in samples) {
            pcmBuffer.putShort(sample)
        }

        FileOutputStream(file).use { out ->
            out.write(header)
            out.write(pcmBuffer.array())
        }
    }

    fun generateAirhorn(): ShortArray {
        val duration = 1.15
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = when {
                t < 0.03 -> t / 0.03
                t < 0.9 -> 1.0
                else -> (duration - t) / (duration - 0.9)
            }.coerceIn(0.0, 1.0)
            val pitchBend = if (t < 0.06) 0.96 + 0.04 * (t / 0.06) else 1.0
            val f1 = 370.0 * pitchBend
            val f2 = 466.16 * pitchBend
            val f3 = 554.37 * pitchBend
            val raw = (saw(f1, t) * 0.4 + saw(f2, t) * 0.35 + saw(f3, t) * 0.25)
            clampSample(raw * env * 0.65)
        }
    }

    fun generateRimshot(): ShortArray {
        val duration = 0.95
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(42)
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            var sig = 0.0
            // Hit 1 at 0.0s (Ba)
            if (t < 0.14) {
                val lt = t
                val f = 190.0 * exp(-lt * 12.0) + 85.0
                sig += sin(2 * PI * f * lt) * exp(-lt * 22.0) * 0.9
            }
            // Hit 2 at 0.17s (Dum)
            if (t in 0.17..0.34) {
                val lt = t - 0.17
                val f = 155.0 * exp(-lt * 10.0) + 75.0
                sig += sin(2 * PI * f * lt) * exp(-lt * 18.0) * 0.95
            }
            // Crash Cymbal at 0.36s (Tss)
            if (t >= 0.36) {
                val lt = t - 0.36
                val noise = rng.nextDouble(-1.0, 1.0)
                val metallic = sin(2 * PI * 3210.0 * lt) * 0.2 + sin(2 * PI * 4890.0 * lt) * 0.2
                sig += (noise * 0.7 + metallic) * exp(-lt * 5.2) * 0.75
            }
            clampSample(sig * 0.85)
        }
    }

    fun generateSadTrombone(): ShortArray {
        val duration = 1.9
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val (freq, lt, noteLen) = when {
                t < 0.42 -> Triple(293.66, t, 0.42) // D4
                t < 0.84 -> Triple(277.18, t - 0.42, 0.42) // C#4
                t < 1.26 -> Triple(261.63, t - 0.84, 0.42) // C4
                else -> {
                    val lt = t - 1.26
                    val slide = 246.94 - (lt * 32.0) + sin(2 * PI * 6.5 * lt) * 4.5
                    Triple(slide, lt, 0.64)
                }
            }
            val env = (lt / 0.03).coerceAtMost(1.0) * ((noteLen - lt) / 0.08).coerceIn(0.0, 1.0)
            val tone = saw(freq, t) * 0.45 + sin(2 * PI * freq * t) * 0.4 + sin(2 * PI * freq * 2.0 * t) * 0.15
            clampSample(tone * env * 0.65)
        }
    }

    fun generateCoin(): ShortArray {
        val duration = 0.55
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = if (t < 0.085) 987.77 else 1318.51 // B5 -> E6
            val env = if (t < 0.085) 1.0 else exp(-(t - 0.085) * 6.5)
            val sig = pulse(freq, t, 0.5) * 0.6 + sin(2 * PI * freq * t) * 0.4
            clampSample(sig * env * 0.55)
        }
    }

    fun generatePowerUp(): ShortArray {
        val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 1318.51, 1567.98)
        val noteDur = 0.075
        val duration = notes.size * noteDur + 0.15
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val idx = (t / noteDur).toInt().coerceAtMost(notes.lastIndex)
            val freq = notes[idx]
            val env = if (t > notes.size * noteDur) exp(-(t - notes.size * noteDur) * 14.0) else 1.0
            clampSample(pulse(freq, t, 0.35) * env * 0.52)
        }
    }

    fun generateLaser(): ShortArray {
        val duration = 0.45
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 180.0 + 1700.0 * exp(-t * 14.0)
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = exp(-t * 7.5)
            clampSample((sin(phase) * 0.7 + sin(phase * 1.5) * 0.3) * env * 0.7)
        }
    }

    fun generateSciFiWarp(): ShortArray {
        val duration = 1.25
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val lfo = sin(2 * PI * 9.0 * t) * 80.0
            val freq = 220.0 + 520.0 * (t / duration).pow(1.4) + lfo
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = sin(PI * (t / duration)).coerceIn(0.0, 1.0)
            clampSample(sin(phase) * env * 0.65)
        }
    }

    fun generateExplosion(): ShortArray {
        val duration = 1.35
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(108)
        var lowPass = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val white = rng.nextDouble(-1.0, 1.0)
            val cutoff = (0.28 * exp(-t * 2.4) + 0.025).coerceIn(0.01, 0.45)
            lowPass += cutoff * (white - lowPass)
            val subFreq = 85.0 * exp(-t * 4.0) + 28.0
            val sub = sin(2 * PI * subFreq * t) * exp(-t * 3.5)
            val env = exp(-t * 2.8)
            clampSample((lowPass * 1.4 + sub * 0.7) * env * 0.85)
        }
    }

    fun generateFanfare(): ShortArray {
        val duration = 1.25
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val (freq, lt) = when {
                t < 0.16 -> 523.25 to t
                t < 0.32 -> 659.25 to t - 0.16
                t < 0.48 -> 783.99 to t - 0.32
                else -> 1046.50 to t - 0.48
            }
            val env = if (t < 0.48) {
                (lt / 0.015).coerceAtMost(1.0) * exp(-lt * 4.0)
            } else {
                (lt / 0.02).coerceAtMost(1.0) * exp(-lt * 2.6)
            }
            val brass = saw(freq, t) * 0.4 + sin(2 * PI * freq * t) * 0.6
            clampSample(brass * env * 0.65)
        }
    }

    fun generateErrorBuzzer(): ShortArray {
        val duration = 0.55
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val gate = if (t < 0.22 || t > 0.28) 1.0 else 0.0
            val sig = saw(138.0, t) * 0.5 + saw(146.0, t) * 0.5
            val env = gate * (1.0 - (t / duration) * 0.3)
            clampSample(sig * env * 0.55)
        }
    }

    fun generateBellDing(): ShortArray {
        val duration = 1.3
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val p1 = sin(2 * PI * 1046.5 * t) * exp(-t * 2.8)
            val p2 = sin(2 * PI * 2093.0 * t) * exp(-t * 4.5) * 0.45
            val p3 = sin(2 * PI * 3148.0 * t) * exp(-t * 7.0) * 0.25
            clampSample((p1 + p2 + p3) * 0.55)
        }
    }

    fun generateWaterDrop(): ShortArray {
        val duration = 0.32
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 420.0 + 1350.0 * (t / duration).pow(1.6)
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = sin(PI * (t / duration)) * exp(-t * 6.0)
            clampSample(sin(phase) * env * 0.85)
        }
    }

    fun generateThunder(): ShortArray {
        val duration = 1.8
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(77)
        var lp = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val crack = if (t < 0.12) rng.nextDouble(-1.0, 1.0) * exp(-t * 22.0) else 0.0
            val rumbleNoise = rng.nextDouble(-1.0, 1.0)
            lp += 0.04 * (rumbleNoise - lp)
            val swell = (1.0 + 0.35 * sin(2 * PI * 3.2 * t)) * exp(-t * 1.6)
            clampSample((crack * 0.8 + lp * 2.0 * swell) * 0.75)
        }
    }

    fun generateSonarPing(): ShortArray {
        val duration = 1.2
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val main = sin(2 * PI * 1180.0 * t) * exp(-t * 4.2)
            val echo = if (t > 0.42) sin(2 * PI * 1180.0 * (t - 0.42)) * exp(-(t - 0.42) * 5.0) * 0.35 else 0.0
            clampSample((main + echo) * 0.65)
        }
    }

    fun generateHeartbeat(): ShortArray {
        val duration = 0.95
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            var sig = 0.0
            if (t < 0.18) {
                val f = 75.0 * exp(-t * 10.0) + 42.0
                sig += sin(2 * PI * f * t) * exp(-t * 16.0)
            }
            if (t in 0.25..0.46) {
                val lt = t - 0.25
                val f = 68.0 * exp(-lt * 10.0) + 38.0
                sig += sin(2 * PI * f * lt) * exp(-lt * 18.0) * 0.85
            }
            clampSample(sig * 0.9)
        }
    }

    fun generateGlassShatter(): ShortArray {
        val duration = 0.8
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(303)
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val noise = rng.nextDouble(-1.0, 1.0)
            val shards = sin(2 * PI * 4210.0 * t) * 0.3 +
                sin(2 * PI * 5780.0 * t) * 0.3 +
                sin(2 * PI * 7120.0 * t) * 0.2
            val burst = if (t < 0.08 || (t in 0.11..0.19) || (t in 0.24..0.32)) 1.0 else 0.45
            val env = exp(-t * 4.5) * burst
            clampSample((noise * 0.45 + shards) * env * 0.7)
        }
    }

    fun generateDoorbell(): ShortArray {
        val duration = 1.25
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val ding = sin(2 * PI * 783.99 * t) * exp(-t * 3.5) +
                sin(2 * PI * 1567.98 * t) * exp(-t * 6.0) * 0.3
            val dong = if (t >= 0.4) {
                val lt = t - 0.4
                sin(2 * PI * 659.25 * lt) * exp(-lt * 3.0) +
                    sin(2 * PI * 1318.51 * lt) * exp(-lt * 5.5) * 0.28
            } else 0.0
            clampSample((ding + dong) * 0.55)
        }
    }

    fun generateJump(): ShortArray {
        val duration = 0.3
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 260.0 + 680.0 * (t / duration)
            phase += freq / SAMPLE_RATE
            val sq = if ((phase % 1.0) < 0.5) 1.0 else -1.0
            val env = 1.0 - (t / duration) * 0.5
            clampSample(sq * env * 0.42)
        }
    }

    fun generateSiren(): ShortArray {
        val duration = 1.3
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 660.0 + 260.0 * sin(2 * PI * 2.4 * t)
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = (t / 0.05).coerceAtMost(1.0) * ((duration - t) / 0.1).coerceIn(0.0, 1.0)
            clampSample((sin(phase) * 0.7 + saw(freq, t) * 0.3) * env * 0.58)
        }
    }

    fun generateDrumRoll(): ShortArray {
        val duration = 1.25
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(91)
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val hitPeriod = 0.075 - 0.03 * (t / duration)
            val localT = t % hitPeriod
            val hitEnv = exp(-localT * 45.0)
            val body = sin(2 * PI * 195.0 * localT) * 0.5
            val snare = rng.nextDouble(-1.0, 1.0) * 0.7
            val master = (t / 0.2).coerceAtMost(1.0) * ((duration - t) / 0.08).coerceIn(0.0, 1.0)
            clampSample((body + snare) * hitEnv * master * 0.75)
        }
    }

    fun generateVinylScratch(): ShortArray {
        val duration = 0.55
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val mod = sin(2 * PI * 11.0 * t)
            val freq = 350.0 + 420.0 * mod
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = sin(PI * (t / duration))
            clampSample((saw(freq, t) * 0.6 + sin(phase) * 0.4) * env * 0.6)
        }
    }

    fun generateSuspenseSting(): ShortArray {
        val duration = 1.45
        val count = (SAMPLE_RATE * duration).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = (t / 0.25).coerceAtMost(1.0) * exp(-t * 1.4)
            val sig = sin(2 * PI * 110.0 * t) * 0.45 +
                sin(2 * PI * 116.54 * t) * 0.45 +
                saw(55.0, t) * 0.3
            clampSample(sig * env * 0.7)
        }
    }

    fun generateComicBoing(): ShortArray {
        val duration = 0.7
        val count = (SAMPLE_RATE * duration).toInt()
        var phase = 0.0
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 240.0 + 180.0 * exp(-t * 3.0) * sin(2 * PI * 12.0 * t) + 120.0 * (t / duration)
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = exp(-t * 3.2)
            clampSample((sin(phase) * 0.75 + sin(phase * 2.0) * 0.25) * env * 0.72)
        }
    }

    fun generateApplause(): ShortArray {
        val duration = 1.6
        val count = (SAMPLE_RATE * duration).toInt()
        val rng = Random(512)
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = (t / 0.15).coerceAtMost(1.0) * ((duration - t) / 0.35).coerceIn(0.0, 1.0)
            val burst = 0.55 + 0.45 * sin(2 * PI * 14.0 * t) * sin(2 * PI * 9.3 * t)
            val clap = rng.nextDouble(-1.0, 1.0) * burst
            clampSample(clap * env * 0.55)
        }
    }

    private fun saw(freq: Double, t: Double): Double {
        val p = (freq * t) % 1.0
        return 2.0 * p - 1.0
    }

    private fun pulse(freq: Double, t: Double, duty: Double): Double {
        val p = (freq * t) % 1.0
        return if (p < duty) 1.0 else -1.0
    }

    private fun clampSample(value: Double): Short {
        return (value.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
    }
}
