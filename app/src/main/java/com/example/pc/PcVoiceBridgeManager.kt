package com.example.pc

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import com.example.data.model.SoundEffectEntity
import com.example.data.storage.OfflineAudioCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.sqrt

data class PcLinkState(
    val isRunning: Boolean = false,
    val isMicActive: Boolean = false,
    val isMicMuted: Boolean = false,
    val hasMicPermission: Boolean = false,
    val mixMainMenuSfxToPc: Boolean = true,
    val monitorSfxLocallyOnPhone: Boolean = true,
    val micGain: Float = 1.0f,
    val sfxGain: Float = 1.0f,
    val wifiIp: String = "",
    val webPort: Int = 8767,
    val tcpPcmPort: Int = 8766,
    val connectedClients: Int = 0,
    val activePcSfxCount: Int = 0,
    val lastPlayedToPcTitle: String? = null,
    val micDiagnostics: String = "Standby",
    val errorMessage: String? = null,
) {
    val pcWebUrl: String
        get() = if (isRunning && wifiIp.isNotBlank()) "http://$wifiIp:$webPort" else ""

    val tcpStreamAddress: String
        get() = if (isRunning && wifiIp.isNotBlank()) "$wifiIp:$tcpPcmPort" else ""
}

/**
 * Wi-Fi Virtual Microphone & Soundboard VC Bridge (v2.1):
 * - Non-blocking per-client outbound audio queues so Wi-Fi stalls never block AudioRecord.
 * - Clean AudioRecord initialization with backoff + VOICE_RECOGNITION/MIC fallback + NoiseSuppressor.
 * - Isolated `micLevelFlow` so high-frequency VU updates never trigger app-wide Compose lag.
 * - Supports real-time Pause/Resume, Repeat, and Master Volume syncing for streamed SFX.
 */
class PcVoiceBridgeManager(
    private val context: Context,
    private val cacheManager: OfflineAudioCacheManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(
        PcLinkState(
            hasMicPermission = checkMicPermission(),
            wifiIp = findLocalIpv4Address().orEmpty(),
        ),
    )
    val state: StateFlow<PcLinkState> = _state.asStateFlow()

    // Dedicated high-frequency VU meter flow so UI screens outside the meter never recompose
    private val _micLevelFlow = MutableStateFlow(0f)
    val micLevelFlow: StateFlow<Float> = _micLevelFlow.asStateFlow()

    var getFavoritesSnapshot: () -> List<SoundEffectEntity> = { emptyList() }
    var getLibraryCatalogSnapshot: () -> List<SoundEffectEntity> = { emptyList() }
    var onRemoteTriggerSound: (String) -> String? = { null }
    var onRemoteStopAll: () -> Unit = {}

    private class ActiveSfxClip(
        val id: String,
        val title: String,
        val samples: ShortArray,
        @Volatile var loop: Boolean,
        val pitchStep: Double,
        var cursor: Double = 0.0,
    )

    private inner class StreamClient(
        val socket: Socket,
        val output: OutputStream,
    ) {
        // 30 frames * 20ms = 600ms max buffer; drop oldest frame if congested to stay real-time
        val queue = ArrayBlockingQueue<ByteArray>(30)
        @Volatile var closed = false

        val writerJob: Job = scope.launch {
            try {
                while (isActive && !closed && !socket.isClosed) {
                    val frame = queue.take()
                    if (closed || frame.isEmpty()) break
                    output.write(frame)
                    if (queue.isEmpty()) {
                        output.flush()
                    }
                }
            } catch (_: Exception) {
                // Client disconnected
            } finally {
                close()
            }
        }

        fun enqueueFrame(frame: ByteArray) {
            if (closed) return
            if (!queue.offer(frame)) {
                queue.poll()
                queue.offer(frame)
            }
        }

        fun close() {
            if (closed) return
            closed = true
            queue.clear()
            queue.offer(ByteArray(0))
            runCatching { socket.close() }
            streamClients.remove(this)
            updateClientCount()
        }
    }

    private val activeSfx = CopyOnWriteArrayList<ActiveSfxClip>()
    private val decodedPcmCache = object : LinkedHashMap<String, ShortArray>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ShortArray>?): Boolean = size > 24
    }
    private val streamClients = CopyOnWriteArrayList<StreamClient>()

    @Volatile private var isSfxPaused = false
    @Volatile private var masterVolume = 1.0f

    private var mixerJob: Job? = null
    private var tcpAcceptJob: Job? = null
    private var webAcceptJob: Job? = null
    private var tcpServerSocket: ServerSocket? = null
    private var webServerSocket: ServerSocket? = null

    fun checkMicPermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun refreshNetworkAndPermission() {
        val granted = checkMicPermission()
        val ip = findLocalIpv4Address().orEmpty()
        _state.update {
            it.copy(
                hasMicPermission = granted,
                wifiIp = ip,
            )
        }
    }

    fun start(
        preferredTcpPort: Int = 8766,
        preferredWebPort: Int = 8767,
    ) {
        if (_state.value.isRunning) {
            refreshNetworkAndPermission()
            return
        }
        val hasMic = checkMicPermission()
        val ip = findLocalIpv4Address() ?: "127.0.0.1"

        val tcpSocket = runCatching {
            ServerSocket(preferredTcpPort).apply { reuseAddress = true }
        }.getOrElse {
            runCatching { ServerSocket(0) }.getOrNull()
        }
        val webSocket = runCatching {
            ServerSocket(preferredWebPort).apply { reuseAddress = true }
        }.getOrElse {
            runCatching { ServerSocket(0) }.getOrNull()
        }

        if (tcpSocket == null || webSocket == null) {
            runCatching { tcpSocket?.close() }
            runCatching { webSocket?.close() }
            _state.update {
                it.copy(
                    isRunning = false,
                    micDiagnostics = "Port unavailable",
                    errorMessage = "Could not open Wi-Fi audio bridge ports.",
                )
            }
            return
        }

        tcpServerSocket = tcpSocket
        webServerSocket = webSocket

        _state.update {
            it.copy(
                isRunning = true,
                hasMicPermission = hasMic,
                wifiIp = ip,
                tcpPcmPort = tcpSocket.localPort,
                webPort = webSocket.localPort,
                micDiagnostics = if (hasMic) "Initializing mic..." else "SFX-only (allow Mic)",
                errorMessage = null,
            )
        }

        tcpAcceptJob = scope.launch {
            while (isActive && !tcpSocket.isClosed) {
                val client = runCatching { tcpSocket.accept() }.getOrNull() ?: break
                runCatching {
                    client.tcpNoDelay = true
                    client.keepAlive = true
                    client.sendBufferSize = 16384
                }
                val stream = runCatching { client.getOutputStream() }.getOrNull()
                if (stream != null) {
                    streamClients.add(StreamClient(client, stream))
                    updateClientCount()
                } else {
                    runCatching { client.close() }
                }
            }
        }

        webAcceptJob = scope.launch {
            while (isActive && !webSocket.isClosed) {
                val client = runCatching { webSocket.accept() }.getOrNull() ?: break
                launch { handleWebClient(client) }
            }
        }

        mixerJob = scope.launch {
            runAudioMixLoop()
        }
    }

    fun stop() {
        mixerJob?.cancel()
        mixerJob = null
        tcpAcceptJob?.cancel()
        tcpAcceptJob = null
        webAcceptJob?.cancel()
        webAcceptJob = null

        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
        runCatching { webServerSocket?.close() }
        webServerSocket = null

        streamClients.toList().forEach { it.close() }
        streamClients.clear()
        activeSfx.clear()
        isSfxPaused = false
        _micLevelFlow.value = 0f

        _state.update {
            it.copy(
                isRunning = false,
                isMicActive = false,
                connectedClients = 0,
                activePcSfxCount = 0,
                micDiagnostics = "Standby",
            )
        }
    }

    fun setMicMuted(muted: Boolean) {
        _state.update {
            it.copy(
                isMicMuted = muted,
                micDiagnostics = if (muted) "Mic muted" else it.micDiagnostics,
            )
        }
        if (muted) {
            _micLevelFlow.value = 0f
        }
    }

    fun setMixMainMenuSfxToPc(enabled: Boolean) {
        _state.update { it.copy(mixMainMenuSfxToPc = enabled) }
    }

    fun setMonitorSfxLocallyOnPhone(enabled: Boolean) {
        _state.update { it.copy(monitorSfxLocallyOnPhone = enabled) }
    }

    fun setMicGain(gain: Float) {
        _state.update { it.copy(micGain = gain.coerceIn(0f, 2.0f)) }
    }

    fun setSfxGain(gain: Float) {
        _state.update { it.copy(sfxGain = gain.coerceIn(0f, 2.0f)) }
    }

    fun setMasterVolume(vol: Float) {
        masterVolume = vol.coerceIn(0f, 1f)
    }

    fun setSfxPaused(paused: Boolean) {
        isSfxPaused = paused
    }

    fun setLoopingForActive(loop: Boolean) {
        activeSfx.forEach { it.loop = loop }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun enqueueSoundForPc(
        sound: SoundEffectEntity,
        pitchRate: Float = 1.0f,
        loop: Boolean = false,
        overlapMode: Boolean = true,
    ) {
        val current = _state.value
        if (!current.isRunning || !current.mixMainMenuSfxToPc) return

        isSfxPaused = false
        if (!overlapMode) {
            activeSfx.clear()
        } else {
            activeSfx.removeAll { it.id == sound.id }
        }

        scope.launch {
            val samples = resolveDecodedSamples(sound) ?: return@launch
            activeSfx.add(
                ActiveSfxClip(
                    id = sound.id,
                    title = sound.title,
                    samples = samples,
                    loop = loop,
                    pitchStep = pitchRate.coerceIn(0.5f, 2.0f).toDouble(),
                ),
            )
            _state.update {
                it.copy(
                    activePcSfxCount = activeSfx.size,
                    lastPlayedToPcTitle = sound.title,
                )
            }
        }
    }

    fun stopSoundForPc(soundId: String) {
        activeSfx.removeAll { it.id == soundId }
        _state.update { it.copy(activePcSfxCount = activeSfx.size) }
    }

    fun stopAllSfxForPc() {
        activeSfx.clear()
        isSfxPaused = false
        _state.update { it.copy(activePcSfxCount = 0) }
    }

    private suspend fun resolveDecodedSamples(sound: SoundEffectEntity): ShortArray? {
        synchronized(decodedPcmCache) {
            decodedPcmCache[sound.id]?.let { return it }
        }

        var localFile = sound.localFilePath?.let { File(it) }
            ?.takeIf { it.exists() && it.length() > 64L }

        if (localFile == null && sound.sourceUrl.isNotBlank()) {
            val downloadedPath = cacheManager.downloadAndCacheSound(sound).getOrNull()?.first
            if (downloadedPath != null) {
                localFile = File(downloadedPath)
            }
        }

        val file = localFile ?: return null
        val decoded = PcmAudioDecoder.decodeToMono44100(file) ?: return null
        synchronized(decodedPcmCache) {
            decodedPcmCache[sound.id] = decoded
        }
        return decoded
    }

    @SuppressLint("MissingPermission")
    private fun runAudioMixLoop() {
        val frameSamples = 882 // 20 ms at 44,100 Hz
        val micShortBuf = ShortArray(frameSamples)

        var audioRecord: AudioRecord? = null
        var noiseSuppressor: NoiseSuppressor? = null
        var echoCanceler: AcousticEchoCanceler? = null
        var micInitialized = false
        var lastInitAttemptMs = 0L

        fun releaseRecorder() {
            runCatching { noiseSuppressor?.release() }
            noiseSuppressor = null
            runCatching { echoCanceler?.release() }
            echoCanceler = null
            runCatching {
                audioRecord?.stop()
                audioRecord?.release()
            }
            audioRecord = null
            micInitialized = false
            _micLevelFlow.value = 0f
            _state.update { it.copy(isMicActive = false) }
        }

        fun ensureMicRecorder(): AudioRecord? {
            val permNow = checkMicPermission()
            val st = _state.value
            if (permNow != st.hasMicPermission) {
                _state.update { it.copy(hasMicPermission = permNow) }
            }

            val wantMic = permNow && !st.isMicMuted
            if (!wantMic) {
                if (audioRecord != null) {
                    releaseRecorder()
                }
                val diag = if (!permNow) "Permission needed (SFX-only)" else "Mic muted"
                if (st.micDiagnostics != diag) {
                    _state.update { it.copy(micDiagnostics = diag) }
                }
                return null
            }

            if (audioRecord != null && micInitialized) {
                return audioRecord
            }

            // Rate-limit failed retries (never spin 50x/sec creating AudioRecord!)
            val now = System.currentTimeMillis()
            if (now - lastInitAttemptMs < 1500L) {
                return null
            }
            lastInitAttemptMs = now

            val minBuf = AudioRecord.getMinBufferSize(
                PcmAudioDecoder.TARGET_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(frameSamples * 6)

            val candidateSources = listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            )

            for (source in candidateSources) {
                val recorder = runCatching {
                    AudioRecord(
                        source,
                        PcmAudioDecoder.TARGET_SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf,
                    )
                }.getOrNull()

                if (recorder != null && recorder.state == AudioRecord.STATE_INITIALIZED) {
                    val started = runCatching { recorder.startRecording(); true }.getOrDefault(false)
                    if (started) {
                        audioRecord = recorder
                        micInitialized = true
                        runCatching {
                            if (NoiseSuppressor.isAvailable()) {
                                noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                            }
                            if (AcousticEchoCanceler.isAvailable()) {
                                echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                            }
                        }
                        _state.update {
                            it.copy(
                                isMicActive = true,
                                micDiagnostics = "Mic Live (44.1kHz PCM)",
                            )
                        }
                        return recorder
                    }
                }
                runCatching { recorder?.release() }
            }

            _state.update {
                it.copy(
                    isMicActive = false,
                    micDiagnostics = "Mic busy — retrying...",
                )
            }
            return null
        }

        try {
            var nextFrameDeadlineNs = System.nanoTime()
            var levelSmoothed = 0f
            var tickCounter = 0

            while (_state.value.isRunning && mixerJob?.isActive == true) {
                val rec = ensureMicRecorder()
                val st = _state.value

                var micSamplesRead = 0
                if (rec != null) {
                    val readResult = rec.read(micShortBuf, 0, frameSamples)
                    if (readResult < 0) {
                        // AudioRecord error (e.g., audio focus/hardware interrupted) -> clean recovery
                        releaseRecorder()
                        _state.update { it.copy(micDiagnostics = "Reconnecting mic...") }
                    } else {
                        micSamplesRead = readResult
                    }
                    nextFrameDeadlineNs = System.nanoTime() + 20_000_000L
                } else {
                    nextFrameDeadlineNs += 20_000_000L
                    val sleepMs = (nextFrameDeadlineNs - System.nanoTime()) / 1_000_000L
                    if (sleepMs > 0) {
                        runCatching { Thread.sleep(sleepMs.coerceAtMost(25L)) }
                    } else if (sleepMs < -100L) {
                        nextFrameDeadlineNs = System.nanoTime()
                    }
                }

                var sumSquares = 0.0
                val finishedClips = mutableListOf<ActiveSfxClip>()
                val micGain = if (rec != null && !st.isMicMuted) st.micGain else 0f
                val effectiveSfxGain = if (st.mixMainMenuSfxToPc && !isSfxPaused) {
                    st.sfxGain * masterVolume
                } else {
                    0f
                }

                val hasClients = streamClients.isNotEmpty()
                val frameOut = if (hasClients) ByteArray(frameSamples * 2) else null

                for (i in 0 until frameSamples) {
                    val rawMic = if (i < micSamplesRead) micShortBuf[i].toFloat() else 0f
                    val scaledMic = rawMic * micGain
                    sumSquares += (scaledMic * scaledMic).toDouble()

                    var sfxSum = 0f
                    if (!isSfxPaused && activeSfx.isNotEmpty()) {
                        for (clip in activeSfx) {
                            val idx = clip.cursor.toInt()
                            if (idx in clip.samples.indices) {
                                sfxSum += clip.samples[idx].toFloat()
                                clip.cursor += clip.pitchStep
                                if (clip.cursor >= clip.samples.size) {
                                    if (clip.loop) {
                                        clip.cursor = 0.0
                                    } else {
                                        finishedClips.add(clip)
                                    }
                                }
                            } else {
                                finishedClips.add(clip)
                            }
                        }
                    }

                    if (frameOut != null) {
                        val combined = scaledMic + sfxSum * effectiveSfxGain
                        // Gentle soft limiter above ±28,000 prevents harsh digital crackle when talking over loud SFX
                        val limited = if (abs(combined) > 28000f) {
                            val excess = abs(combined) - 28000f
                            val sign = if (combined >= 0f) 1f else -1f
                            sign * (28000f + excess / (1f + excess / 4767f))
                        } else {
                            combined
                        }
                        val mixed = limited.toInt().coerceIn(-32768, 32767)
                        frameOut[i * 2] = (mixed and 0xFF).toByte()
                        frameOut[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
                    }
                }

                if (finishedClips.isNotEmpty()) {
                    activeSfx.removeAll(finishedClips.toSet())
                    _state.update { it.copy(activePcSfxCount = activeSfx.size) }
                }

                tickCounter++
                if (tickCounter % 4 == 0) {
                    val rms = sqrt(sumSquares / frameSamples.toDouble()).toFloat() / 8500f
                    levelSmoothed = (levelSmoothed * 0.55f + rms.coerceIn(0f, 1f) * 0.45f)
                    _micLevelFlow.value = if (rec != null) levelSmoothed else 0f
                }

                if (frameOut != null && streamClients.isNotEmpty()) {
                    for (client in streamClients) {
                        client.enqueueFrame(frameOut)
                    }
                }
            }
        } finally {
            releaseRecorder()
        }
    }

    private fun updateClientCount() {
        _state.update { it.copy(connectedClients = streamClients.size) }
    }

    private fun handleWebClient(client: Socket) {
        try {
            client.soTimeout = 4000
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine()
            if (requestLine == null) {
                runCatching { client.close() }
                return
            }
            val pathPart = requestLine.split(" ").getOrNull(1) ?: "/"
            val path = pathPart.substringBefore("?")
            val query = pathPart.substringAfter("?", "")

            when (path) {
                "/stream.wav" -> {
                    runCatching {
                        client.soTimeout = 0
                        client.tcpNoDelay = true
                        client.keepAlive = true
                    }
                    val out = client.getOutputStream()
                    val headers = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: audio/wav\r\n" +
                            "Cache-Control: no-store, no-cache\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: keep-alive\r\n\r\n"
                        ).toByteArray(Charsets.UTF_8)
                    out.write(headers)
                    out.write(buildStreamingWavHeader())
                    out.flush()
                    streamClients.add(StreamClient(client, out))
                    updateClientCount()
                    return
                }

                "/ping" -> {
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true,"version":"2.1"}""")
                    runCatching { client.close() }
                }

                "/install-linux.sh" -> {
                    val st = _state.value
                    val host = st.wifiIp.ifBlank { "127.0.0.1" }
                    val installer = buildLinuxInstallScript(
                        host = host,
                        tcpPort = st.tcpPcmPort,
                        httpPort = st.webPort,
                    )
                    val bytes = installer.toByteArray(Charsets.UTF_8)
                    val header = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/x-shellscript; charset=utf-8\r\n" +
                            "Content-Disposition: attachment; filename=\"install-linux.sh\"\r\n" +
                            "Content-Length: ${bytes.size}\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.UTF_8)
                    client.getOutputStream().write(header)
                    client.getOutputStream().write(bytes)
                    client.getOutputStream().flush()
                    runCatching { client.close() }
                }

                "/pc-receiver.py" -> {
                    val st = _state.value
                    val host = st.wifiIp.ifBlank { "127.0.0.1" }
                    val script = buildPythonPcClientScript(
                        host = host,
                        tcpPort = st.tcpPcmPort,
                        httpPort = st.webPort,
                    )
                    val bytes = script.toByteArray(Charsets.UTF_8)
                    val header = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/x-python; charset=utf-8\r\n" +
                            "Content-Disposition: attachment; filename=\"soundvault_pc.py\"\r\n" +
                            "Content-Length: ${bytes.size}\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(Charsets.UTF_8)
                    client.getOutputStream().write(header)
                    client.getOutputStream().write(bytes)
                    client.getOutputStream().flush()
                    runCatching { client.close() }
                }

                "/sounds" -> {
                    val params = parseQueryParams(query)
                    val scope = params["scope"]?.lowercase() ?: "favorites"
                    val q = params["q"]?.trim()?.lowercase().orEmpty()
                    val limit = params["limit"]?.toIntOrNull()?.coerceIn(1, 300) ?: 180

                    val sourceList = if (scope == "all" || q.isNotBlank()) {
                        val all = getLibraryCatalogSnapshot().ifEmpty { getFavoritesSnapshot() }
                        val filtered = if (q.isBlank()) {
                            all
                        } else {
                            all.filter { s ->
                                s.title.lowercase().contains(q) ||
                                    s.category.lowercase().contains(q)
                            }
                        }
                        filtered.sortedByDescending { it.isFavorite }.take(limit)
                    } else {
                        getFavoritesSnapshot()
                    }

                    val jsonArr = JSONArray()
                    sourceList.forEach { s ->
                        jsonArr.put(
                            JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("category", s.category)
                                put("format", s.format)
                                put("isFavorite", s.isFavorite)
                            },
                        )
                    }
                    writeSimpleHttpResponse(client, "200 OK", "application/json", jsonArr.toString())
                    runCatching { client.close() }
                }

                "/play" -> {
                    val idParam = query.split("&")
                        .firstOrNull { it.startsWith("id=") }
                        ?.substringAfter("id=")
                        ?.let { URLDecoder.decode(it, "UTF-8") }
                        .orEmpty()
                    val playedTitle = onRemoteTriggerSound(idParam)
                    val json = if (playedTitle != null) {
                        """{"ok":true,"played":"${escapeJson(playedTitle)}"}"""
                    } else {
                        """{"ok":false,"error":"Sound not found"}"""
                    }
                    writeSimpleHttpResponse(
                        client,
                        if (playedTitle != null) "200 OK" else "404 Not Found",
                        "application/json",
                        json,
                    )
                    runCatching { client.close() }
                }

                "/stop" -> {
                    onRemoteStopAll()
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true}""")
                    runCatching { client.close() }
                }

                "/status" -> {
                    val st = _state.value
                    val obj = JSONObject().apply {
                        put("version", "2.1")
                        put("isRunning", st.isRunning)
                        put("isMicActive", st.isMicActive)
                        put("isMicMuted", st.isMicMuted)
                        put("mixMainMenuSfxToPc", st.mixMainMenuSfxToPc)
                        put("connectedClients", st.connectedClients)
                        put("activePcSfxCount", st.activePcSfxCount)
                        put("lastPlayedToPcTitle", st.lastPlayedToPcTitle ?: "")
                        put("micDiagnostics", st.micDiagnostics)
                        put("sampleRate", PcmAudioDecoder.TARGET_SAMPLE_RATE)
                    }
                    writeSimpleHttpResponse(client, "200 OK", "application/json", obj.toString())
                    runCatching { client.close() }
                }

                else -> {
                    writeSimpleHttpResponse(client, "200 OK", "text/html; charset=utf-8", buildPcWebReceiverHtml())
                    runCatching { client.close() }
                }
            }
        } catch (_: Exception) {
            runCatching { client.close() }
        }
    }

    private fun buildStreamingWavHeader(): ByteArray {
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        val sampleRate = PcmAudioDecoder.TARGET_SAMPLE_RATE
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val streamDataSize = 0x7FFF0000

        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + streamDataSize)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1.toShort())
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(streamDataSize)
        return bb.array()
    }

    private fun writeSimpleHttpResponse(
        socket: Socket,
        status: String,
        contentType: String,
        body: String,
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
        writer.write("HTTP/1.1 $status\r\n")
        writer.write("Content-Type: $contentType\r\n")
        writer.write("Content-Length: ${bytes.size}\r\n")
        writer.write("Access-Control-Allow-Origin: *\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.flush()
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
    }

    private fun buildPcWebReceiverHtml(): String {
        val st = _state.value
        val host = st.wifiIp.ifBlank { "127.0.0.1" }
        val httpPort = st.webPort
        val sounds = getFavoritesSnapshot()
        val padsHtml = sounds.joinToString("\n") { s ->
            val id = escapeHtml(s.id)
            val title = escapeHtml(s.title)
            val cat = escapeHtml(s.category)
            """<button class="pad" onclick="triggerPad('$id')"><span class="cat">$cat</span><span class="name">$title</span><span class="pill">PLAY IN VC</span></button>"""
        }
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>SoundVault PC v2.1 — Install &amp; Wi-Fi Game Mic</title>
              <style>
                :root { color-scheme: dark; }
                * { box-sizing: border-box; }
                body { margin: 0; padding: 28px 20px 56px; background: radial-gradient(circle at top right, rgba(0,229,255,.12), transparent 36%), radial-gradient(circle at top left, rgba(255,99,55,.14), transparent 34%), #0b0d14; color: #f3f5fa; font-family: system-ui, -apple-system, sans-serif; max-width: 1040px; margin-inline: auto; }
                .hero { background: linear-gradient(135deg, #171b29, #111520); border: 1px solid #2b3248; border-radius: 20px; padding: 22px; margin-bottom: 18px; }
                .row { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; justify-content: space-between; }
                .badge { display: inline-block; font-family: ui-monospace, monospace; font-size: 11px; letter-spacing: .08em; color: #00e5ff; background: rgba(0,229,255,.12); border: 1px solid rgba(0,229,255,.28); padding: 4px 10px; border-radius: 999px; margin-bottom: 8px; }
                h1 { margin: 0 0 6px 0; font-size: 24px; }
                .sub { color: #a0aac2; font-size: 14px; margin: 0; }
                .btn { background: #ff6337; color: #fff; border: 0; padding: 10px 15px; border-radius: 12px; font-weight: 700; cursor: pointer; text-decoration: none; font-size: 13px; }
                .btn-cyan { background: #00e5ff; color: #061419; }
                .btn-dark { background: #23293c; color: #f3f4f8; border: 1px solid #39415c; }
                .panel { background: #141824; border: 1px solid #272e43; border-radius: 18px; padding: 18px; margin-bottom: 18px; }
                .tabs { display: flex; flex-wrap: wrap; gap: 8px; margin: 12px 0; }
                .tab { background: #1d2334; color: #9ea8c2; border: 1px solid #303750; padding: 8px 14px; border-radius: 10px; font-weight: 600; cursor: pointer; }
                .tab.active { background: #ff6337; color: #fff; border-color: #ff6337; }
                .os-panel { display: none; }
                .os-panel.active { display: block; }
                .cmd { background: #090b10; border: 1px solid #2a3147; border-radius: 12px; padding: 12px 14px; display: flex; align-items: center; justify-content: space-between; gap: 10px; font-family: ui-monospace, monospace; font-size: 12.5px; color: #00e5ff; overflow-x: auto; margin: 8px 0; }
                select { background: #1c2132; color: #fff; border: 1px solid #38405c; border-radius: 10px; padding: 9px 12px; min-width: 240px; }
                .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(124px, 1fr)); gap: 10px; }
                .pad { aspect-ratio: 1 / 1; background: #181c2b; border: 1px solid #333a54; border-radius: 16px; color: #fff; padding: 12px; display: flex; flex-direction: column; justify-content: space-between; align-items: center; cursor: pointer; }
                .pad:hover { border-color: #ff6337; }
                .pad:active { transform: scale(0.96); }
                .cat { font-size: 10px; color: #00e5ff; font-family: monospace; text-transform: uppercase; }
                .name { font-size: 13px; font-weight: 700; text-align: center; }
                .pill { font-size: 10px; background: #ff6337; color: #fff; border-radius: 999px; padding: 4px 10px; font-weight: 700; }
                code { color: #00e5ff; }
              </style>
            </head>
            <body>
              <div class="hero">
                <span class="badge">v2.1 LIVE ON WI-FI • $host:$httpPort</span>
                <div class="row">
                  <div>
                    <h1>SoundVault PC Edition</h1>
                    <p class="sub">Install on Linux, Windows, or macOS — or connect live below for Phone Mic + Soundboard in PC Game VC.</p>
                  </div>
                  <div class="row">
                    <button id="connectBtn" class="btn btn-cyan" onclick="toggleAudio()">Connect &amp; Listen in Browser</button>
                    <button class="btn" onclick="fetch('/stop')">Stop All</button>
                  </div>
                </div>
              </div>

              <div class="panel">
                <strong>Install SoundVault PC Desktop App</strong>
                <div class="tabs">
                  <button class="tab active" onclick="showOs('linux', this)">Linux (PipeWire / Pulse)</button>
                  <button class="tab" onclick="showOs('windows', this)">Windows (VB-Cable)</button>
                  <button class="tab" onclick="showOs('macos', this)">macOS</button>
                </div>
                <div id="os-linux" class="os-panel active">
                  <div class="cmd">
                    <code id="cmd-linux">curl -fsSL http://$host:$httpPort/install-linux.sh | bash</code>
                    <button class="btn" onclick="copyCmd('cmd-linux', this)">Copy</button>
                  </div>
                  <p class="sub">Works on Ubuntu, Zorin OS, Fedora, Arch, and SteamOS. Auto-creates <code>SoundVault_Phone_Mic</code>.</p>
                </div>
                <div id="os-windows" class="os-panel">
                  <div class="cmd">
                    <code id="cmd-win">pip install sounddevice &amp;&amp; curl -o soundvault_pc.py http://$host:$httpPort/pc-receiver.py &amp;&amp; python soundvault_pc.py</code>
                    <button class="btn" onclick="copyCmd('cmd-win', this)">Copy</button>
                  </div>
                  <p class="sub">Install VB-Audio Virtual Cable, pick <code>CABLE Input</code> in SoundVault PC, and choose <code>CABLE Output</code> as your mic in game VC.</p>
                </div>
                <div id="os-macos" class="os-panel">
                  <div class="cmd">
                    <code id="cmd-mac">pip3 install sounddevice &amp;&amp; curl -o soundvault_pc.py http://$host:$httpPort/pc-receiver.py &amp;&amp; python3 soundvault_pc.py</code>
                    <button class="btn" onclick="copyCmd('cmd-mac', this)">Copy</button>
                  </div>
                  <p class="sub">Route output into BlackHole 2ch or VB-Cable Mac to pipe Phone Mic + Soundboard into game voice chat.</p>
                </div>
                <div style="margin-top:12px;display:flex;flex-wrap:wrap;gap:8px;">
                  <a class="btn btn-dark" href="/install-linux.sh" download="install-linux.sh">Download install-linux.sh</a>
                  <a class="btn btn-dark" href="/pc-receiver.py" download="soundvault_pc.py">Download soundvault_pc.py</a>
                </div>
              </div>

              <div class="panel">
                <div class="row">
                  <div>
                    <strong>Browser Audio Output Routing</strong>
                    <p class="sub">Select <code>SoundVault_Sink</code> (Linux) or <code>CABLE Input</code> (Windows) in Chrome/Edge to send browser audio directly to VC.</p>
                  </div>
                  <div>
                    <select id="sinkSelect" onchange="applyOutputDevice()">
                      <option value="">Default PC Output</option>
                    </select>
                  </div>
                </div>
                <p id="statusLine" class="sub" style="margin-top:10px;color:#00e5ff;">Stream standby — click Connect above or run the desktop installer.</p>
                <audio id="liveAudio" crossorigin="anonymous"></audio>
              </div>

              <div class="panel">
                <div class="row" style="margin-bottom:12px;">
                  <strong>Soundboard &amp; Full 4,100+ Library</strong>
                  <div class="row" style="gap:8px;">
                    <input id="padSearch" placeholder="Search 4,100+ sounds..." oninput="debouncedLoadPads()" style="background:#090b10;border:1px solid #303750;color:#fff;border-radius:10px;padding:8px 12px;min-width:210px;" />
                    <button id="scopeBtn" class="btn btn-dark" onclick="toggleScope()">Showing: Favorites</button>
                  </div>
                </div>
                <div id="padGrid" class="grid">$padsHtml</div>
              </div>

              <script>
                const audio = document.getElementById('liveAudio');
                const btn = document.getElementById('connectBtn');
                const statusLine = document.getElementById('statusLine');
                const sinkSelect = document.getElementById('sinkSelect');
                const padGrid = document.getElementById('padGrid');
                const padSearch = document.getElementById('padSearch');
                const scopeBtn = document.getElementById('scopeBtn');
                let connected = false;
                let scopeMode = 'favorites';
                let searchTimer = null;

                function toggleScope() {
                  scopeMode = scopeMode === 'favorites' ? 'all' : 'favorites';
                  scopeBtn.textContent = scopeMode === 'all' ? 'Showing: All 4,100+ Sounds' : 'Showing: Favorites';
                  loadPads();
                }

                function debouncedLoadPads() {
                  clearTimeout(searchTimer);
                  searchTimer = setTimeout(loadPads, 220);
                }

                async function loadPads() {
                  try {
                    const q = (padSearch.value || '').trim();
                    const effectiveScope = q.length > 0 ? 'all' : scopeMode;
                    const res = await fetch('/sounds?scope=' + encodeURIComponent(effectiveScope) + '&q=' + encodeURIComponent(q) + '&limit=160');
                    const items = await res.json();
                    padGrid.innerHTML = '';
                    items.forEach(s => {
                      const b = document.createElement('button');
                      b.className = 'pad';
                      b.onclick = () => triggerPad(s.id);
                      const cat = document.createElement('span');
                      cat.className = 'cat';
                      cat.textContent = s.category || 'SFX';
                      const name = document.createElement('span');
                      name.className = 'name';
                      name.textContent = s.title || 'Sound';
                      const pill = document.createElement('span');
                      pill.className = 'pill';
                      pill.textContent = 'PLAY IN VC';
                      b.append(cat, name, pill);
                      padGrid.appendChild(b);
                    });
                  } catch (e) {}
                }

                function showOs(os, tabEl) {
                  document.querySelectorAll('.tab').forEach(t => t.classList.remove('active'));
                  document.querySelectorAll('.os-panel').forEach(p => p.classList.remove('active'));
                  tabEl.classList.add('active');
                  document.getElementById('os-' + os).classList.add('active');
                }

                function copyCmd(elId, button) {
                  navigator.clipboard.writeText(document.getElementById(elId).textContent);
                  const old = button.textContent;
                  button.textContent = 'Copied!';
                  setTimeout(() => button.textContent = old, 1400);
                }

                async function loadOutputs() {
                  if (!navigator.mediaDevices || !navigator.mediaDevices.enumerateDevices) return;
                  try {
                    const devices = await navigator.mediaDevices.enumerateDevices();
                    const outputs = devices.filter(d => d.kind === 'audiooutput');
                    sinkSelect.innerHTML = '<option value="">Default PC Output</option>';
                    outputs.forEach(d => {
                      const opt = document.createElement('option');
                      opt.value = d.deviceId;
                      opt.textContent = d.label || ('Output ' + d.deviceId.slice(0, 6));
                      const low = opt.textContent.toLowerCase();
                      if (low.includes('cable input') || low.includes('soundvault')) opt.selected = true;
                      sinkSelect.appendChild(opt);
                    });
                  } catch (e) {}
                }

                async function applyOutputDevice() {
                  if (audio.setSinkId && sinkSelect.value) {
                    try {
                      await audio.setSinkId(sinkSelect.value);
                      statusLine.textContent = 'Routed audio output to selected PC device.';
                    } catch (e) {
                      statusLine.textContent = 'Use Desktop App (soundvault-pc / soundvault_pc.py) for automatic virtual mic routing.';
                    }
                  }
                }

                async function toggleAudio() {
                  if (!connected) {
                    await loadOutputs();
                    audio.src = '/stream.wav?t=' + Date.now();
                    await applyOutputDevice();
                    await audio.play();
                    connected = true;
                    btn.textContent = 'Disconnect Browser Audio';
                    statusLine.textContent = 'LIVE: Receiving phone microphone + main-menu sound effects over Wi-Fi!';
                  } else {
                    audio.pause();
                    audio.removeAttribute('src');
                    audio.load();
                    connected = false;
                    btn.textContent = 'Connect & Listen in Browser';
                    statusLine.textContent = 'Disconnected.';
                  }
                }

                function triggerPad(id) {
                  fetch('/play?id=' + encodeURIComponent(id));
                }

                loadOutputs();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    fun buildLinuxInstallScript(
        host: String,
        tcpPort: Int,
        httpPort: Int,
    ): String {
        return """
            #!/usr/bin/env bash
            set -euo pipefail
            PHONE_IP="${'$'}{1:-$host}"
            HTTP_PORT="${'$'}{2:-$httpPort}"
            PCM_PORT="${'$'}{3:-$tcpPort}"
            INSTALL_DIR="${'$'}HOME/.local/share/soundvault-pc"
            BIN_DIR="${'$'}HOME/.local/bin"
            DESKTOP_DIR="${'$'}HOME/.local/share/applications"

            echo "==> Installing SoundVault PC Edition v2.1 for Linux (PipeWire / PulseAudio)..."
            if command -v apt-get >/dev/null 2>&1; then
              sudo apt-get update -qq
              sudo apt-get install -y python3 python3-venv python3-tk libportaudio2 pulseaudio-utils curl
            elif command -v dnf >/dev/null 2>&1; then
              sudo dnf install -y python3 python3-tkinter portaudio pulseaudio-utils curl
            elif command -v pacman >/dev/null 2>&1; then
              sudo pacman -Sy --noconfirm python python-tk portaudio libpulse curl
            fi

            mkdir -p "${'$'}INSTALL_DIR" "${'$'}BIN_DIR" "${'$'}DESKTOP_DIR"
            curl -fsSL "http://${'$'}{PHONE_IP}:${'$'}{HTTP_PORT}/pc-receiver.py" -o "${'$'}INSTALL_DIR/soundvault_pc.py"
            python3 -m venv "${'$'}INSTALL_DIR/venv"
            "${'$'}INSTALL_DIR/venv/bin/pip" install --quiet --upgrade pip sounddevice

            cat > "${'$'}BIN_DIR/soundvault-pc" <<EOF
            #!/usr/bin/env bash
            exec "${'$'}INSTALL_DIR/venv/bin/python" "${'$'}INSTALL_DIR/soundvault_pc.py" --host "${'$'}PHONE_IP" --pcm-port "${'$'}PCM_PORT" --http-port "${'$'}HTTP_PORT" "\${'$'}@"
            EOF
            chmod +x "${'$'}BIN_DIR/soundvault-pc"

            cat > "${'$'}DESKTOP_DIR/soundvault-pc.desktop" <<EOF
            [Desktop Entry]
            Type=Application
            Name=SoundVault PC Edition
            Comment=Wi-Fi Phone Mic & Soundboard for Linux Game VC
            Exec=${'$'}BIN_DIR/soundvault-pc
            Terminal=false
            Categories=AudioVideo;Audio;
            EOF

            echo "Done! Run 'soundvault-pc' and set Mic = 'SoundVault_Phone_Mic' in Discord/Steam/Game VC."
        """.trimIndent()
    }

    fun buildPythonPcClientScript(
        host: String,
        tcpPort: Int,
        httpPort: Int,
    ): String {
        return """
            #!/usr/bin/env python3
            \"\"\"
            SoundVault PC Companion Receiver v2.1 (Linux PipeWire/PulseAudio, Windows VB-Cable, macOS)
            Creates SoundVault_Phone_Mic BEFORE initializing audio drivers, auto-reconnects over Wi-Fi,
            and streams low-latency 44.1kHz PCM mic + soundboard audio into Discord/Steam/OBS.
            \"\"\"
            import os
            import platform
            import shutil
            import socket
            import subprocess
            import sys
            import time

            PHONE_IP = "$host"
            PCM_PORT = $tcpPort
            HTTP_PORT = $httpPort
            SAMPLE_RATE = ${PcmAudioDecoder.TARGET_SAMPLE_RATE}
            CHANNELS = 1
            FRAME_BYTES = 1764
            IS_LINUX = platform.system() == "Linux"

            def setup_linux_virtual_mic():
                if not IS_LINUX or not shutil.which("pactl"):
                    return
                try:
                    sinks = subprocess.check_output(["pactl", "list", "short", "sinks"], text=True)
                    if "SoundVault_Sink" not in sinks:
                        subprocess.check_call(["pactl", "load-module", "module-null-sink", "sink_name=SoundVault_Sink", 'sink_properties=device.description="SoundVault_Virtual_Speaker"'])
                    sources = subprocess.check_output(["pactl", "list", "short", "sources"], text=True)
                    if "SoundVault_Virtual_Mic" not in sources:
                        subprocess.check_call(["pactl", "load-module", "module-remap-source", "master=SoundVault_Sink.monitor", "source_name=SoundVault_Virtual_Mic", 'source_properties=device.description="SoundVault_Phone_Mic"'])
                    os.environ["PULSE_SINK"] = "SoundVault_Sink"
                except Exception:
                    pass

            if IS_LINUX:
                setup_linux_virtual_mic()

            import sounddevice as sd

            def pick_output_device():
                devices = sd.query_devices()
                preferred_tokens = ["soundvault_sink", "cable input", "pulse", "pipewire", "blackhole"]
                default_choice = sd.default.device[1]
                for token in preferred_tokens:
                    found = False
                    for idx, dev in enumerate(devices):
                        if dev["max_output_channels"] > 0 and token in dev["name"].lower():
                            default_choice = idx
                            found = True
                            break
                    if found:
                        break
                print("\nAvailable PC Audio Output Devices:")
                for idx, dev in enumerate(devices):
                    if dev["max_output_channels"] > 0:
                        print(f"  [{idx}] {dev['name']}")
                raw = input(f"\nSelect output device index [{default_choice}]: ").strip()
                return int(raw) if raw else default_choice

            def main():
                if IS_LINUX:
                    print("Linux Virtual Mic active: SoundVault_Phone_Mic (PipeWire/PulseAudio)")
                host = input(f"Phone Wi-Fi IP [{PHONE_IP}]: ").strip() or PHONE_IP
                port_str = input(f"TCP PCM Port [{PCM_PORT}]: ").strip()
                port = int(port_str) if port_str else PCM_PORT
                out_dev = pick_output_device()

                print(f"\nConnecting to SoundVault Phone Mic & VC at {host}:{port}...")
                while True:
                    sock = None
                    try:
                        sock = socket.create_connection((host, port), timeout=5)
                        sock.settimeout(4.0)
                        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                        sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
                        print("CONNECTED! Phone mic + Soundboard effects are live in PC VC.")
                        print(f"Installer & Web Console: http://{host}:{HTTP_PORT}")
                        with sd.RawOutputStream(
                            samplerate=SAMPLE_RATE,
                            channels=CHANNELS,
                            dtype="int16",
                            device=out_dev,
                            blocksize=882,
                            latency="low",
                        ) as stream:
                            while True:
                                buf = bytearray()
                                while len(buf) < FRAME_BYTES:
                                    chunk = sock.recv(FRAME_BYTES - len(buf))
                                    if not chunk:
                                        raise ConnectionError("Phone closed stream.")
                                    buf.extend(chunk)
                                stream.write(bytes(buf))
                    except KeyboardInterrupt:
                        raise
                    except Exception as exc:
                        print(f"Connection interrupted ({exc}) — reconnecting in 1.5s...")
                        time.sleep(1.5)
                    finally:
                        if sock is not None:
                            try:
                                sock.close()
                            except Exception:
                                pass

            if __name__ == "__main__":
                try:
                    main()
                except KeyboardInterrupt:
                    print("\nDisconnected from SoundVault.")
                except Exception as exc:
                    print(f"Error: {exc}")
                    sys.exit(1)
        """.trimIndent()
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val ifaceScore = when {
                    name.startsWith("wlan") -> 100
                    name.startsWith("swlan") || name.startsWith("ap") -> 90
                    name.startsWith("eth") || name.startsWith("en") -> 80
                    name.startsWith("rndis") || name.startsWith("usb") -> 70
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") || name.startsWith("ppp") -> 5
                    else -> 30
                }
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val lanBonus = if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) 20 else 0
                        candidates += (ifaceScore + lanBonus) to ip
                    }
                }
            }
            candidates.maxByOrNull { it.first }?.second
        }.getOrNull()
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) {
                null
            } else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                k to v
            }
        }.toMap()
    }

    private fun escapeHtml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun escapeJson(input: String): String = input
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}
