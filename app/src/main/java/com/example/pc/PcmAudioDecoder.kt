package com.example.pc

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decodes local WAV, MP3, OGG, or M4A audio files into 44,100 Hz 16-bit signed mono PCM
 * so main-menu soundboard effects can be mixed live with phone microphone audio and streamed
 * over Wi-Fi to the PC Game Voice Chat receiver.
 */
object PcmAudioDecoder {

    const val TARGET_SAMPLE_RATE = 44100
    private const val MAX_CLIP_SECONDS = 45
    private const val MAX_TARGET_SAMPLES = TARGET_SAMPLE_RATE * MAX_CLIP_SECONDS

    fun decodeToMono44100(file: File): ShortArray? {
        if (!file.exists() || file.length() < 64L) return null
        val header = ByteArray(12)
        runCatching {
            file.inputStream().use { it.read(header) }
        }
        val isWav = header.size >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'A'.code.toByte() &&
            header[10] == 'V'.code.toByte() &&
            header[11] == 'E'.code.toByte()

        if (isWav) {
            decodeWav(file)?.let { return it }
        }
        return decodeViaMediaCodec(file)
    }

    internal fun decodeWav(file: File): ShortArray? {
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.size < 44) return@runCatching null
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

            var channels = 1
            var sampleRate = TARGET_SAMPLE_RATE
            var bitsPerSample = 16
            var audioFormat = 1
            var dataOffset = -1
            var dataSize = 0

            var offset = 12
            while (offset + 8 <= bytes.size) {
                val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
                val chunkSize = buf.getInt(offset + 4)
                val bodyStart = offset + 8
                if (chunkSize < 0 || bodyStart > bytes.size) break

                when (chunkId) {
                    "fmt " -> {
                        if (bodyStart + 16 <= bytes.size) {
                            audioFormat = buf.getShort(bodyStart).toInt() and 0xFFFF
                            channels = (buf.getShort(bodyStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                            sampleRate = buf.getInt(bodyStart + 4).coerceIn(8000, 192000)
                            bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
                        }
                    }

                    "data" -> {
                        dataOffset = bodyStart
                        dataSize = min(chunkSize, bytes.size - bodyStart)
                        break
                    }
                }
                val paddedSize = chunkSize + (chunkSize and 1)
                offset = bodyStart + paddedSize
            }

            if (dataOffset < 0 || dataSize <= 0) return@runCatching null
            if (audioFormat != 1 || (bitsPerSample != 8 && bitsPerSample != 16)) {
                return@runCatching null
            }

            val mono = bytesToMonoShorts(
                pcmBytes = bytes.copyOfRange(dataOffset, dataOffset + dataSize),
                channels = channels,
                bitsPerSample = bitsPerSample,
            )
            resampleMono(mono, sampleRate, TARGET_SAMPLE_RATE)
        }.getOrNull()
    }

    private fun decodeViaMediaCodec(file: File): ShortArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return runCatching {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || trackFormat == null) return@runCatching null
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return@runCatching null
            extractor.selectTrack(audioTrackIndex)

            val activeCodec = MediaCodec.createDecoderByType(mime).apply {
                configure(trackFormat, null, null, 0)
                start()
            }
            codec = activeCodec

            var sourceSampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_SAMPLE_RATE
            var sourceChannels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var sourceBits = 16

            val pcmOut = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxRawBytes = MAX_TARGET_SAMPLES * 4 * 2

            while (!outputDone && pcmOut.size() < maxRawBytes) {
                if (!inputDone) {
                    val inIdx = activeCodec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = activeCodec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0) {
                                activeCodec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                activeCodec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = activeCodec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        activeCodec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }

                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = activeCodec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            sourceBits = if (outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_8BIT) 8 else 16
                        }
                    }
                }
            }

            val rawBytes = pcmOut.toByteArray()
            if (rawBytes.isEmpty()) return@runCatching null
            val mono = bytesToMonoShorts(rawBytes, sourceChannels, sourceBits)
            resampleMono(mono, sourceSampleRate, TARGET_SAMPLE_RATE)
        }.also {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }.getOrNull()
    }

    private fun bytesToMonoShorts(
        pcmBytes: ByteArray,
        channels: Int,
        bitsPerSample: Int,
    ): ShortArray {
        val bytesPerSample = if (bitsPerSample == 8) 1 else 2
        val frameStride = bytesPerSample * channels
        val frameCount = pcmBytes.size / frameStride
        val out = ShortArray(frameCount)
        val bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

        for (i in 0 until frameCount) {
            var sum = 0
            val base = i * frameStride
            for (ch in 0 until channels) {
                val sampleOffset = base + ch * bytesPerSample
                val sample = if (bitsPerSample == 8) {
                    ((pcmBytes[sampleOffset].toInt() and 0xFF) - 128) shl 8
                } else {
                    bb.getShort(sampleOffset).toInt()
                }
                sum += sample
            }
            out[i] = (sum / channels).coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun resampleMono(
        input: ShortArray,
        fromRate: Int,
        toRate: Int,
    ): ShortArray {
        if (input.isEmpty() || fromRate == toRate) {
            return if (input.size <= MAX_TARGET_SAMPLES) input else input.copyOf(MAX_TARGET_SAMPLES)
        }
        val ratio = fromRate.toDouble() / toRate.toDouble()
        val outLen = min((input.size / ratio).toInt().coerceAtLeast(1), MAX_TARGET_SAMPLES)
        val out = ShortArray(outLen)
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, input.lastIndex)
            val idx1 = (idx0 + 1).coerceIn(0, input.lastIndex)
            val frac = srcPos - idx0
            val sample = input[idx0] * (1.0 - frac) + input[idx1] * frac
            out[i] = sample.toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }
}
