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
import com.example.data.model.SoundFolderEntity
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
    var getFoldersSnapshot: () -> List<SoundFolderEntity> = { emptyList() }
    var getLibraryCatalogSnapshot: () -> List<SoundEffectEntity> = { emptyList() }
    var getPlaybackStateSnapshot: () -> Map<String, Any?> = { emptyMap() }
    var onRemoteTriggerSound: (String) -> String? = { null }
    var onRemoteStopAll: () -> Unit = {}
    var onRemoteToggleFavorite: (String) -> Boolean = { false }
    var onRemoteRefreshViral: () -> Unit = {}
    var onRemoteControl: (String, String) -> Unit = { _, _ -> }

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
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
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
                                micDiagnostics = "Mobile Mic LIVE -> PC (44.1kHz PCM)",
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
                    val st = _state.value
                    writeSimpleHttpResponse(
                        client,
                        "200 OK",
                        "application/json",
                        """{"ok":true,"version":"2.2","micActive":${st.isMicActive}}""",
                    )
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

                "/folders" -> {
                    val jsonArr = JSONArray()
                    getFoldersSnapshot().forEach { f ->
                        jsonArr.put(
                            JSONObject().apply {
                                put("id", f.id)
                                put("name", f.name)
                                put("iconKey", f.iconKey)
                                put("colorIndex", f.colorIndex)
                            },
                        )
                    }
                    writeSimpleHttpResponse(client, "200 OK", "application/json", jsonArr.toString())
                    runCatching { client.close() }
                }

                "/sounds" -> {
                    val params = parseQueryParams(query)
                    val scope = params["scope"]?.lowercase() ?: "favorites"
                    val q = params["q"]?.trim()?.lowercase().orEmpty()
                    val category = params["category"]?.trim().orEmpty()
                    val folderId = params["folderId"]?.trim().orEmpty()
                    val offset = params["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                    val limit = params["limit"]?.toIntOrNull()?.coerceIn(1, 300) ?: 180

                    // Preserves exact DB order (virality or fixed addedAt order) so boxes NEVER move when played!
                    val baseList = if (scope == "all" || scope == "viral" || q.isNotBlank() || (category.isNotBlank() && !category.equals("All", true))) {
                        val all = getLibraryCatalogSnapshot().ifEmpty { getFavoritesSnapshot() }
                        all.filter { s ->
                            val matchesCat = category.isBlank() || category.equals("All", true) || s.category.equals(category, true)
                            val matchesQuery = q.isBlank() || s.title.lowercase().contains(q) || s.category.lowercase().contains(q)
                            matchesCat && matchesQuery
                        }
                    } else {
                        val favs = getFavoritesSnapshot()
                        when (folderId) {
                            "", "__ALL__" -> favs
                            "__UNSORTED__" -> favs.filter { it.folderId == null }
                            else -> favs.filter { it.folderId == folderId }
                        }
                    }

                    val paged = baseList.drop(offset).take(limit)
                    val jsonArr = JSONArray()
                    paged.forEach { s ->
                        jsonArr.put(
                            JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("category", s.category)
                                put("format", s.format)
                                put("isFavorite", s.isFavorite)
                                put("folderId", s.folderId ?: "")
                                put("colorIndex", s.colorIndex)
                                put("isOffline", s.isOfflineAvailable)
                                put("viralRank", s.viralRank)
                            },
                        )
                    }
                    writeSimpleHttpResponse(client, "200 OK", "application/json", jsonArr.toString())
                    runCatching { client.close() }
                }

                "/play" -> {
                    val idParam = parseQueryParams(query)["id"].orEmpty()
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

                "/toggle-favorite" -> {
                    val idParam = parseQueryParams(query)["id"].orEmpty()
                    val nowFav = onRemoteToggleFavorite(idParam)
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true,"isFavorite":$nowFav}""")
                    runCatching { client.close() }
                }

                "/refresh-viral" -> {
                    onRemoteRefreshViral()
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true}""")
                    runCatching { client.close() }
                }

                "/control" -> {
                    val params = parseQueryParams(query)
                    val key = params["key"].orEmpty()
                    val value = params["val"].orEmpty()
                    if (key.isNotBlank()) {
                        onRemoteControl(key, value)
                    }
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true}""")
                    runCatching { client.close() }
                }

                "/stop" -> {
                    onRemoteStopAll()
                    writeSimpleHttpResponse(client, "200 OK", "application/json", """{"ok":true}""")
                    runCatching { client.close() }
                }

                "/status", "/state" -> {
                    val st = _state.value
                    val playback = getPlaybackStateSnapshot()
                    val activeSet = (playback["activePlayingIds"] as? Set<*>)?.mapNotNull { it?.toString() }.orEmpty()
                    val obj = JSONObject().apply {
                        put("version", "2.2")
                        put("isRunning", st.isRunning)
                        put("isMicActive", st.isMicActive)
                        put("isMicMuted", st.isMicMuted)
                        put("mixMainMenuSfxToPc", st.mixMainMenuSfxToPc)
                        put("monitorSfxLocallyOnPhone", st.monitorSfxLocallyOnPhone)
                        put("micGain", st.micGain.toDouble())
                        put("sfxGain", st.sfxGain.toDouble())
                        put("connectedClients", st.connectedClients)
                        put("activePcSfxCount", st.activePcSfxCount)
                        put("lastPlayedToPcTitle", st.lastPlayedToPcTitle ?: "")
                        put("micDiagnostics", st.micDiagnostics)
                        put("micLevel", _micLevelFlow.value.toDouble())
                        put("sampleRate", PcmAudioDecoder.TARGET_SAMPLE_RATE)
                        put("activePlayingIds", JSONArray(activeSet))
                        put("isPaused", playback["isPaused"] as? Boolean ?: false)
                        put("masterVolume", (playback["masterVolume"] as? Float ?: masterVolume).toDouble())
                        put("loopMode", playback["loopMode"] as? Boolean ?: false)
                        put("pitchRate", (playback["pitchRate"] as? Float ?: 1.0f).toDouble())
                        put("overlapMode", playback["overlapMode"] as? Boolean ?: true)
                        put("activeSoundTitle", playback["activeSoundTitle"] as? String ?: "")
                        put("favoritesCount", playback["favoritesCount"] as? Int ?: 0)
                        put("totalLibraryCount", playback["totalLibraryCount"] as? Int ?: 0)
                        put("lastFeedRefreshMs", playback["lastFeedRefreshMs"] as? Long ?: 0L)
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
            val colIdx = (s.colorIndex % 8).let { if (it < 0) 0 else it }
            """<button class="pad accent-$colIdx" data-id="$id" onclick="triggerPad('$id')"><span class="cat">$cat</span><span class="play-dot">&#9654;</span><span class="name">$title</span></button>"""
        }
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>SoundVault PC v2.2 — Mobile-Synced Studio</title>
              <style>
                :root { color-scheme: dark; }
                * { box-sizing: border-box; }
                body { margin: 0; background: #0e1017; color: #f3f5fa; font-family: system-ui, -apple-system, sans-serif; display: flex; min-height: 100vh; }
                .rail { width: 92px; background: #141824; border-right: 1px solid #282d40; display: flex; flex-direction: column; align-items: center; padding: 18px 8px 110px; gap: 10px; position: sticky; top: 0; height: 100vh; }
                .rail-logo { width: 44px; height: 44px; border-radius: 14px; background: linear-gradient(135deg,#ff6337,#ff8c42); display: grid; place-items: center; font-weight: 900; margin-bottom: 10px; }
                .nav-btn { width: 76px; padding: 10px 4px; border-radius: 14px; border: 1px solid transparent; background: transparent; color: #9ea8c2; cursor: pointer; font-size: 11px; font-weight: 700; display: flex; flex-direction: column; align-items: center; gap: 5px; }
                .nav-btn.active { background: rgba(255,99,55,.16); color: #ff6337; border-color: rgba(255,99,55,.45); }
                .main { flex: 1; max-width: 1120px; margin: 0 auto; padding: 20px 22px 128px; width: 100%; }
                .header { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 14px; }
                .badge { display: inline-block; font-family: ui-monospace, monospace; font-size: 11px; color: #3ddc97; background: rgba(61,220,151,.14); border: 1px solid rgba(61,220,151,.35); padding: 4px 10px; border-radius: 999px; }
                .panel { background: #161924; border: 1px solid #282d40; border-radius: 20px; padding: 16px; margin-bottom: 14px; }
                .chips { display: flex; flex-wrap: nowrap; overflow-x: auto; gap: 8px; padding-bottom: 4px; }
                .chip { background: #1e2334; color: #c7d0e6; border: 1px solid #303750; padding: 7px 13px; border-radius: 999px; font-size: 12px; font-weight: 600; cursor: pointer; white-space: nowrap; }
                .chip.active { background: #ff6337; color: #fff; border-color: #ff6337; }
                .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(112px, 1fr)); gap: 10px; }
                .pad { position: relative; aspect-ratio: 1 / 1; background: #1c2130; border: 1px solid #333a54; border-radius: 18px; color: #fff; padding: 10px; display: flex; flex-direction: column; justify-content: space-between; align-items: center; cursor: pointer; transition: border-color .15s, transform .08s; }
                .pad:hover { border-color: #ff6337; }
                .pad.playing { border: 2px solid #00e5ff; background: rgba(0,229,255,.15); }
                .pad:active { transform: scale(0.97); }
                .play-dot { width: 38px; height: 38px; border-radius: 999px; background: #ff6337; display: grid; place-items: center; font-size: 15px; color: #fff; }
                .accent-1 .play-dot { background: #00c4dc; }
                .accent-2 .play-dot { background: #f59e0b; }
                .accent-3 .play-dot { background: #10b981; }
                .accent-4 .play-dot { background: #a855f7; }
                .accent-5 .play-dot { background: #ec4899; }
                .accent-6 .play-dot { background: #3b82f6; }
                .accent-7 .play-dot { background: #84cc16; color: #111; }
                .cat { font-size: 10px; color: #9ea8c2; font-family: ui-monospace, monospace; text-transform: uppercase; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
                .name { font-size: 12px; font-weight: 700; text-align: center; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
                .fav-mini { position: absolute; top: 6px; right: 6px; background: rgba(14,16,23,.85); border: 1px solid #333a54; color: #fff; border-radius: 999px; width: 24px; height: 24px; font-size: 12px; cursor: pointer; display: grid; place-items: center; }
                .btn { background: #ff6337; color: #fff; border: 0; padding: 9px 14px; border-radius: 12px; font-weight: 700; cursor: pointer; text-decoration: none; font-size: 13px; }
                .btn-cyan { background: #00e5ff; color: #061419; }
                .btn-dark { background: #23293c; color: #f3f4f8; border: 1px solid #39415c; }
                .tab-view { display: none; }
                .tab-view.active { display: block; }
                .float-bar { position: fixed; bottom: 14px; left: 50%; transform: translateX(-50%); width: min(640px, calc(100% - 28px)); background: rgba(24,28,42,.96); border: 1.5px solid #ff6337; border-radius: 22px; padding: 10px 14px; box-shadow: 0 12px 32px rgba(0,0,0,.55); z-index: 90; }
                .float-row { display: flex; align-items: center; gap: 8px; }
                .vu { height: 10px; background: #0b0d14; border-radius: 999px; overflow: hidden; border: 1px solid #2b3248; }
                .vu-fill { height: 100%; width: 0%; background: linear-gradient(90deg,#3ddc97,#00e5ff); transition: width .08s; }
                input[type=text] { background: #0b0d14; border: 1px solid #303750; color: #fff; border-radius: 12px; padding: 10px 14px; font-size: 14px; }
                select { background: #1c2132; color: #fff; border: 1px solid #38405c; border-radius: 10px; padding: 9px 12px; }
                code { color: #00e5ff; }
                @media (max-width: 720px) {
                  body { flex-direction: column; }
                  .rail { width: 100%; height: auto; flex-direction: row; justify-content: space-around; position: static; padding: 10px; border-right: 0; border-bottom: 1px solid #282d40; }
                  .rail-logo { display: none; }
                }
              </style>
            </head>
            <body>
              <nav class="rail">
                <div class="rail-logo">SV</div>
                <button class="nav-btn active" onclick="switchTab('soundboard', this)">&#9638;<span>Soundboard</span></button>
                <button class="nav-btn" onclick="switchTab('library', this)">&#9733;<span>Viral Lib</span></button>
                <button class="nav-btn" onclick="switchTab('games', this)">&#127918;<span>Games FX</span></button>
                <button class="nav-btn" onclick="switchTab('pclink', this)">&#127908;<span>PC Mic</span></button>
              </nav>

              <main class="main">
                <div class="header">
                  <div>
                    <h1 style="margin:0;font-size:24px;">SoundVault Studio <span style="color:#ff6337;font-size:14px;">v2.2</span></h1>
                    <div style="color:#9ea8c2;font-size:12px;">Phone Mic + Myinstants Viral Feed synced at <code>$host:$httpPort</code></div>
                  </div>
                  <div style="display:flex;gap:8px;align-items:center;">
                    <span id="liveBadge" class="badge">PC VC LIVE</span>
                    <button id="connectBtn" class="btn btn-cyan" onclick="toggleAudio()">Connect Browser Audio</button>
                  </div>
                </div>

                <!-- TAB 1: SOUNDBOARD -->
                <section id="tab-soundboard" class="tab-view active">
                  <div class="panel">
                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
                      <strong style="font-size:13px;">FOLDERS</strong>
                      <button class="btn btn-dark" style="padding:5px 10px;font-size:11px;" onclick="loadSoundboardPads()">Refresh</button>
                    </div>
                    <div id="folderChips" class="chips"></div>
                  </div>
                  <div id="soundboardGrid" class="grid">$padsHtml</div>
                </section>

                <!-- TAB 2: VIRAL LIBRARY -->
                <section id="tab-library" class="tab-view">
                  <div class="panel">
                    <div style="display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-bottom:10px;">
                      <input id="libSearch" type="text" placeholder="Search 4,100+ Myinstants sounds..." style="flex:1;min-width:220px;" oninput="debouncedLoadLibrary()" />
                      <button class="btn btn-cyan" onclick="refreshViralNow()">&#8635; Refresh Viral Feed</button>
                    </div>
                    <div id="categoryChips" class="chips"></div>
                  </div>
                  <div id="libraryGrid" class="grid"></div>
                </section>

                <!-- TAB 3: GAMES FX -->
                <section id="tab-games" class="tab-view">
                  <div class="panel">
                    <strong>Audio FX &amp; Game Voice Mode</strong>
                    <div style="display:flex;flex-wrap:wrap;gap:10px;margin-top:12px;">
                      <button class="btn btn-dark" onclick="sendControl('pitch','0.75')">Pitch 0.75x</button>
                      <button class="btn btn-dark" onclick="sendControl('pitch','1.0')">Pitch 1.0x</button>
                      <button class="btn btn-dark" onclick="sendControl('pitch','1.25')">Pitch 1.25x</button>
                      <button class="btn btn-dark" onclick="sendControl('overlap','toggle')">Toggle Poly / Solo</button>
                      <button class="btn btn-dark" onclick="sendControl('monitorPhone','toggle')">Toggle Phone Speaker</button>
                    </div>
                  </div>
                  <div id="gamesQuickGrid" class="grid"></div>
                </section>

                <!-- TAB 4: PC MIC & VC -->
                <section id="tab-pclink" class="tab-view">
                  <div class="panel">
                    <strong>Mobile-Only Microphone Routing</strong>
                    <p style="color:#9ea8c2;font-size:13px;">Audio strictly flows <strong>Phone Mic + Mobile SFX &rarr; PC Virtual Mic</strong>. Zero PC speaker audio is pulled back into your mic.</p>
                    <div class="vu" style="margin:10px 0;"><div id="vuFill" class="vu-fill"></div></div>
                    <div id="micDiagText" style="font-family:ui-monospace,monospace;font-size:12px;color:#3ddc97;">Checking mic...</div>
                    <div style="display:flex;flex-wrap:wrap;gap:8px;margin-top:12px;">
                      <button class="btn btn-dark" onclick="sendControl('micMute','toggle')">Toggle Mic Mute</button>
                      <button class="btn btn-dark" onclick="sendControl('mixSfx','toggle')">Toggle SFX -> PC</button>
                      <a class="btn btn-dark" href="/install-linux.sh" download="install-linux.sh">Linux / Zorin Installer</a>
                      <a class="btn btn-dark" href="/pc-receiver.py" download="soundvault_pc.py">Desktop App (.py)</a>
                    </div>
                    <div style="margin-top:12px;">
                      <select id="sinkSelect" onchange="applyOutputDevice()"><option value="">Default PC Output</option></select>
                    </div>
                    <audio id="liveAudio" crossorigin="anonymous"></audio>
                  </div>
                </section>
              </main>

              <!-- FLOATING PLAYBACK BAR -->
              <div class="float-bar">
                <div id="floatTitle" style="font-family:ui-monospace,monospace;font-size:11px;color:#00e5ff;margin-bottom:4px;display:none;"></div>
                <div class="float-row">
                  <button id="pauseBtn" class="btn btn-dark" onclick="sendControl('pause','toggle')" title="Pause / Resume">&#10074;&#10074;</button>
                  <button id="repeatBtn" class="btn btn-dark" onclick="sendControl('repeat','toggle')" title="Repeat">&#128257;</button>
                  <input id="volSlider" type="range" min="0" max="100" value="100" style="flex:1;" oninput="sendControl('volume', (this.value/100).toFixed(2))" />
                  <span id="volLabel" style="font-family:ui-monospace,monospace;font-size:12px;min-width:36px;">100%</span>
                  <button class="btn" onclick="fetch('/stop')">Stop</button>
                </div>
              </div>

              <script>
                const CATEGORIES = ['All','Trending & Viral','Memes','Sound Effects','Games','Reactions','Anime & Manga','Movies & TV','Pranks','Music','TikTok Trends','Sports'];
                let activeFolder = '__ALL__';
                let activeCategory = 'All';
                let connected = false;
                let searchTimer = null;

                function switchTab(id, el) {
                  document.querySelectorAll('.nav-btn').forEach(b => b.classList.remove('active'));
                  document.querySelectorAll('.tab-view').forEach(t => t.classList.remove('active'));
                  el.classList.add('active');
                  document.getElementById('tab-' + id).classList.add('active');
                  if (id === 'soundboard') loadSoundboardPads();
                  if (id === 'library') loadLibraryPads();
                  if (id === 'games') loadGamesQuick();
                }

                function makePadButton(s, showFavToggle) {
                  const b = document.createElement('button');
                  b.className = 'pad accent-' + ((s.colorIndex || 0) % 8);
                  b.dataset.id = s.id;
                  b.onclick = () => triggerPad(s.id);
                  const cat = document.createElement('span');
                  cat.className = 'cat';
                  cat.textContent = s.category || 'SFX';
                  const dot = document.createElement('span');
                  dot.className = 'play-dot';
                  dot.innerHTML = '&#9654;';
                  const name = document.createElement('span');
                  name.className = 'name';
                  name.textContent = s.title || 'Sound';
                  b.append(cat, dot, name);
                  if (showFavToggle) {
                    const fav = document.createElement('button');
                    fav.className = 'fav-mini';
                    fav.innerHTML = s.isFavorite ? '&#9829;' : '&#9825;';
                    fav.style.color = s.isFavorite ? '#ff6337' : '#9ea8c2';
                    fav.onclick = (ev) => { ev.stopPropagation(); toggleFavorite(s.id, fav); };
                    b.appendChild(fav);
                  }
                  return b;
                }

                async function loadFolders() {
                  try {
                    const res = await fetch('/folders');
                    const folders = await res.json();
                    const box = document.getElementById('folderChips');
                    box.innerHTML = '';
                    const addChip = (id, label) => {
                      const c = document.createElement('button');
                      c.className = 'chip' + (activeFolder === id ? ' active' : '');
                      c.textContent = label;
                      c.onclick = () => { activeFolder = id; loadFolders(); loadSoundboardPads(); };
                      box.appendChild(c);
                    };
                    addChip('__ALL__', 'All');
                    folders.forEach(f => addChip(f.id, f.name));
                    addChip('__UNSORTED__', 'Unsorted');
                  } catch (e) {}
                }

                function initCategoryChips() {
                  const box = document.getElementById('categoryChips');
                  box.innerHTML = '';
                  CATEGORIES.forEach(cat => {
                    const c = document.createElement('button');
                    c.className = 'chip' + (activeCategory === cat ? ' active' : '');
                    c.textContent = cat;
                    c.onclick = () => { activeCategory = cat; initCategoryChips(); loadLibraryPads(); };
                    box.appendChild(c);
                  });
                }

                async function loadSoundboardPads() {
                  try {
                    const res = await fetch('/sounds?scope=favorites&folderId=' + encodeURIComponent(activeFolder) + '&limit=200');
                    const items = await res.json();
                    const grid = document.getElementById('soundboardGrid');
                    grid.innerHTML = '';
                    items.forEach(s => grid.appendChild(makePadButton(s, false)));
                  } catch (e) {}
                }

                async function loadLibraryPads() {
                  try {
                    const q = (document.getElementById('libSearch').value || '').trim();
                    const res = await fetch('/sounds?scope=viral&category=' + encodeURIComponent(activeCategory) + '&q=' + encodeURIComponent(q) + '&limit=160');
                    const items = await res.json();
                    const grid = document.getElementById('libraryGrid');
                    grid.innerHTML = '';
                    items.forEach(s => grid.appendChild(makePadButton(s, true)));
                  } catch (e) {}
                }

                async function loadGamesQuick() {
                  try {
                    const res = await fetch('/sounds?scope=favorites&limit=60');
                    const items = await res.json();
                    const grid = document.getElementById('gamesQuickGrid');
                    grid.innerHTML = '';
                    items.forEach(s => grid.appendChild(makePadButton(s, false)));
                  } catch (e) {}
                }

                function debouncedLoadLibrary() { clearTimeout(searchTimer); searchTimer = setTimeout(loadLibraryPads, 220); }
                async function refreshViralNow() { await fetch('/refresh-viral'); setTimeout(loadLibraryPads, 1200); }
                function triggerPad(id) { fetch('/play?id=' + encodeURIComponent(id)); }
                async function toggleFavorite(id, btnEl) {
                  await fetch('/toggle-favorite?id=' + encodeURIComponent(id));
                  btnEl.innerHTML = btnEl.innerHTML === '♥' ? '&#9825;' : '&#9829;';
                }
                function sendControl(key, val) { fetch('/control?key=' + encodeURIComponent(key) + '&val=' + encodeURIComponent(val)); }

                async function pollState() {
                  try {
                    const res = await fetch('/state');
                    const st = await res.json();
                    const playing = new Set(st.activePlayingIds || []);
                    document.querySelectorAll('.pad').forEach(p => p.classList.toggle('playing', playing.has(p.dataset.id)));
                    document.getElementById('vuFill').style.width = Math.min(100, Math.round((st.micLevel || 0) * 100)) + '%';
                    document.getElementById('micDiagText').textContent = (st.micDiagnostics || 'Standby') + ' | Clients: ' + st.connectedClients;
                    const pct = Math.round((st.masterVolume ?? 1) * 100);
                    document.getElementById('volSlider').value = pct;
                    document.getElementById('volLabel').textContent = pct + '%';
                    document.getElementById('repeatBtn').style.background = st.loopMode ? '#00e5ff' : '#23293c';
                    document.getElementById('repeatBtn').style.color = st.loopMode ? '#061419' : '#fff';
                    const ft = document.getElementById('floatTitle');
                    if (playing.size > 0 && st.activeSoundTitle) {
                      ft.style.display = 'block';
                      ft.textContent = (st.isPaused ? 'PAUSED • ' : 'PLAYING • ') + st.activeSoundTitle;
                    } else {
                      ft.style.display = 'none';
                    }
                  } catch (e) {}
                }

                async function applyOutputDevice() {
                  const audio = document.getElementById('liveAudio');
                  const sinkSelect = document.getElementById('sinkSelect');
                  if (audio.setSinkId && sinkSelect.value) { try { await audio.setSinkId(sinkSelect.value); } catch (e) {} }
                }

                async function toggleAudio() {
                  const audio = document.getElementById('liveAudio');
                  const btn = document.getElementById('connectBtn');
                  if (!connected) {
                    audio.src = '/stream.wav?t=' + Date.now();
                    await applyOutputDevice();
                    await audio.play();
                    connected = true;
                    btn.textContent = 'Disconnect Audio';
                  } else {
                    audio.pause(); audio.removeAttribute('src'); audio.load();
                    connected = false;
                    btn.textContent = 'Connect Browser Audio';
                  }
                }

                loadFolders();
                initCategoryChips();
                setInterval(pollState, 400);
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

            echo "==> Installing SoundVault PC Edition v2.2 for Linux (PipeWire / PulseAudio)..."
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
            Comment=Wi-Fi Phone Mic & Viral Soundboard for Linux Game VC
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
            SoundVault PC Companion Receiver v2.2 (Linux PipeWire/PulseAudio, Windows VB-Cable, macOS)
            Routes ONLY Mobile Mic + Mobile Soundboard directly into SoundVault_Phone_Mic via pacat (Linux)
            or VB-Audio CABLE Input (Windows) so zero PC desktop audio leaks into your mic.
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
                        subprocess.check_call(["pactl", "load-module", "module-null-sink", "sink_name=SoundVault_Sink", "rate=44100", "channels=1", 'sink_properties=device.description="SoundVault_Mobile_Feed"'])
                    sources = subprocess.check_output(["pactl", "list", "short", "sources"], text=True)
                    if "SoundVault_Virtual_Mic" not in sources:
                        subprocess.check_call(["pactl", "load-module", "module-remap-source", "master=SoundVault_Sink.monitor", "source_name=SoundVault_Virtual_Mic", 'source_properties=device.description="SoundVault_Phone_Mic"'])
                except Exception:
                    pass

            if IS_LINUX:
                setup_linux_virtual_mic()

            def stream_via_pacat(host, port):
                proc = subprocess.Popen(
                    ["pacat", "-p", "--device=SoundVault_Sink", "--format=s16le", f"--rate={SAMPLE_RATE}", f"--channels={CHANNELS}", "--latency-msec=20", "--client-name=SoundVault_Mobile_Mic"],
                    stdin=subprocess.PIPE,
                )
                sock = socket.create_connection((host, port), timeout=5)
                sock.settimeout(4.0)
                sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
                print("CONNECTED via direct SoundVault_Sink -> SoundVault_Phone_Mic (Mobile audio only)!")
                try:
                    while True:
                        data = sock.recv(FRAME_BYTES)
                        if not data:
                            raise ConnectionError("Phone closed stream.")
                        proc.stdin.write(data)
                        proc.stdin.flush()
                finally:
                    sock.close()
                    proc.terminate()

            def main():
                host = input(f"Phone Wi-Fi IP [{PHONE_IP}]: ").strip() or PHONE_IP
                port_str = input(f"TCP PCM Port [{PCM_PORT}]: ").strip()
                port = int(port_str) if port_str else PCM_PORT

                if IS_LINUX and shutil.which("pacat"):
                    while True:
                        try:
                            stream_via_pacat(host, port)
                        except KeyboardInterrupt:
                            raise
                        except Exception as exc:
                            print(f"Reconnecting ({exc})...")
                            time.sleep(1.5)

                import sounddevice as sd
                devices = sd.query_devices()
                out_dev = next((i for i, d in enumerate(devices) if d["max_output_channels"] > 0 and "cable input" in d["name"].lower()), sd.default.device[1])
                while True:
                    sock = None
                    try:
                        sock = socket.create_connection((host, port), timeout=5)
                        sock.settimeout(4.0)
                        sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                        with sd.RawOutputStream(samplerate=SAMPLE_RATE, channels=CHANNELS, dtype="int16", device=out_dev, blocksize=882, latency="low") as stream:
                            while True:
                                buf = bytearray()
                                while len(buf) < FRAME_BYTES:
                                    chunk = sock.recv(FRAME_BYTES - len(buf))
                                    if not chunk:
                                        raise ConnectionError("Closed")
                                    buf.extend(chunk)
                                stream.write(bytes(buf))
                    except KeyboardInterrupt:
                        raise
                    except Exception as exc:
                        print(f"Reconnecting ({exc})...")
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
                    print("\nDisconnected.")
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
