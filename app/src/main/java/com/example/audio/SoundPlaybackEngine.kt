package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.example.data.model.SoundEffectEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Polyphonic soundboard playback engine (v2.1):
 * - Zero-latency SoundPool for cached WAV clips + MediaPlayer for MP3/OGG/remote streams.
 * - Real-time master volume control, pause/resume with timer preservation, and live repeat toggle.
 * - Thread-safe SoundPool load queue so rapid multi-taps never overwrite completion listeners.
 */
class SoundPlaybackEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val mediaAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val gameMixAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private data class PendingPoolPlay(
        val soundId: String,
        val title: String,
        val durationMs: Long,
        val pitchRate: Float,
        val loop: Boolean,
    )

    private data class PoolStreamInfo(
        val streamId: Int,
        val remainingMs: Long,
        val startedAtMs: Long,
        val isLooping: Boolean,
    )

    private val loadedPoolIds = ConcurrentHashMap<String, Int>()
    private val pendingPoolPlays = ConcurrentHashMap<Int, PendingPoolPlay>()
    private val activeStreamInfos = ConcurrentHashMap<String, PoolStreamInfo>()
    private val activeMediaPlayers = ConcurrentHashMap<String, MediaPlayer>()
    private val completionJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var currentVolume: Float = 1.0f

    private val soundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(gameMixAudioAttributes)
        .build().apply {
            setOnLoadCompleteListener { pool, sampleId, status ->
                val pending = pendingPoolPlays.remove(sampleId) ?: return@setOnLoadCompleteListener
                if (status == 0) {
                    val vol = currentVolume
                    val streamId = pool.play(
                        sampleId,
                        vol,
                        vol,
                        1,
                        if (pending.loop) -1 else 0,
                        pending.pitchRate,
                    )
                    if (streamId != 0) {
                        val estMs = if (pending.loop) 0L else (pending.durationMs / pending.pitchRate).toLong().coerceAtLeast(350L)
                        activeStreamInfos[pending.soundId] = PoolStreamInfo(
                            streamId = streamId,
                            remainingMs = estMs,
                            startedAtMs = System.currentTimeMillis(),
                            isLooping = pending.loop,
                        )
                        _activeTitle.value = pending.title
                        _isPaused.value = false
                        markPlaying(pending.soundId, if (pending.loop) null else estMs)
                    }
                }
            }
        }

    private val _activePlayingIds = MutableStateFlow<Set<String>>(emptySet())
    val activePlayingIds: StateFlow<Set<String>> = _activePlayingIds.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _volume = MutableStateFlow(1.0f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val _activeTitle = MutableStateFlow<String?>(null)
    val activeTitle: StateFlow<String?> = _activeTitle.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun clearError() {
        _playbackError.value = null
    }

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        currentVolume = clamped
        _volume.value = clamped
        activeStreamInfos.values.forEach { info ->
            runCatching { soundPool.setVolume(info.streamId, clamped, clamped) }
        }
        activeMediaPlayers.values.forEach { mp ->
            runCatching { mp.setVolume(clamped, clamped) }
        }
    }

    fun setLoopingForActive(loop: Boolean) {
        activeMediaPlayers.forEach { (_, mp) ->
            runCatching { mp.isLooping = loop }
        }
        activeStreamInfos.forEach { (soundId, info) ->
            runCatching { soundPool.setLoop(info.streamId, if (loop) -1 else 0) }
            if (loop) {
                completionJobs.remove(soundId)?.cancel()
                activeStreamInfos[soundId] = info.copy(isLooping = true)
            } else {
                val nextRemaining = info.remainingMs.takeIf { it > 0L } ?: 1200L
                activeStreamInfos[soundId] = info.copy(
                    isLooping = false,
                    remainingMs = nextRemaining,
                    startedAtMs = System.currentTimeMillis(),
                )
                if (!_isPaused.value) {
                    scheduleAutoClear(soundId, nextRemaining)
                }
            }
        }
    }

    fun pauseAll() {
        if (_activePlayingIds.value.isEmpty() || _isPaused.value) return
        _isPaused.value = true
        val now = System.currentTimeMillis()
        runCatching { soundPool.autoPause() }
        completionJobs.values.forEach { it.cancel() }
        completionJobs.clear()

        activeStreamInfos.forEach { (soundId, info) ->
            val elapsed = (now - info.startedAtMs).coerceAtLeast(0L)
            val left = (info.remainingMs - elapsed).coerceAtLeast(250L)
            activeStreamInfos[soundId] = info.copy(remainingMs = left)
        }
        activeMediaPlayers.values.forEach { mp ->
            runCatching {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    fun resumeAll() {
        if (_activePlayingIds.value.isEmpty() || !_isPaused.value) return
        _isPaused.value = false
        val now = System.currentTimeMillis()
        runCatching { soundPool.autoResume() }

        activeStreamInfos.forEach { (soundId, info) ->
            activeStreamInfos[soundId] = info.copy(startedAtMs = now)
            if (!info.isLooping) {
                scheduleAutoClear(soundId, info.remainingMs)
            }
        }
        activeMediaPlayers.values.forEach { mp ->
            runCatching { mp.start() }
        }
    }

    fun togglePauseResume(): Boolean {
        return if (_isPaused.value) {
            resumeAll()
            false
        } else {
            pauseAll()
            true
        }
    }

    fun play(
        sound: SoundEffectEntity,
        pitchRate: Float = 1.0f,
        loop: Boolean = false,
        overlapMode: Boolean = true,
        gameMixMode: Boolean = true,
    ) {
        if (!overlapMode) {
            stopAll()
        } else if (activeMediaPlayers.containsKey(sound.id) || activeStreamInfos.containsKey(sound.id)) {
            stopSound(sound.id)
            if (loop) return
        }

        _isPaused.value = false
        _activeTitle.value = sound.title

        val localFile = sound.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 128L }

        if (localFile != null && localFile.length() < 900_000L && localFile.extension.equals("wav", ignoreCase = true)) {
            playViaSoundPool(sound, localFile, pitchRate.coerceIn(0.5f, 2.0f), loop)
        } else if (localFile != null) {
            playViaMediaPlayer(sound.id, sound.title, localFile.absolutePath, isLocal = true, pitchRate, loop, gameMixMode)
        } else if (sound.sourceUrl.isNotBlank()) {
            playViaMediaPlayer(sound.id, sound.title, sound.sourceUrl, isLocal = false, pitchRate, loop, gameMixMode)
        } else {
            _playbackError.value = "Audio file not found offline and no stream URL available."
        }
    }

    private fun playViaSoundPool(
        sound: SoundEffectEntity,
        file: File,
        pitchRate: Float,
        loop: Boolean,
    ) {
        val cachedSampleId = loadedPoolIds[file.absolutePath]
        if (cachedSampleId != null) {
            val vol = currentVolume
            val streamId = soundPool.play(
                cachedSampleId,
                vol,
                vol,
                1,
                if (loop) -1 else 0,
                pitchRate,
            )
            if (streamId != 0) {
                val estMs = if (loop) 0L else (sound.durationMs / pitchRate).toLong().coerceAtLeast(350L)
                activeStreamInfos[sound.id] = PoolStreamInfo(
                    streamId = streamId,
                    remainingMs = estMs,
                    startedAtMs = System.currentTimeMillis(),
                    isLooping = loop,
                )
                markPlaying(sound.id, if (loop) null else estMs)
                return
            }
        }

        val sampleId = soundPool.load(file.absolutePath, 1)
        if (sampleId <= 0) {
            playViaMediaPlayer(sound.id, sound.title, file.absolutePath, isLocal = true, pitchRate, loop, gameMixMode = true)
            return
        }
        loadedPoolIds[file.absolutePath] = sampleId
        pendingPoolPlays[sampleId] = PendingPoolPlay(
            soundId = sound.id,
            title = sound.title,
            durationMs = sound.durationMs,
            pitchRate = pitchRate,
            loop = loop,
        )
    }

    private fun playViaMediaPlayer(
        soundId: String,
        title: String,
        source: String,
        isLocal: Boolean,
        pitchRate: Float,
        loop: Boolean,
        gameMixMode: Boolean,
    ) {
        try {
            _activeTitle.value = title
            markPlaying(soundId, autoClearMs = null)
            val player = MediaPlayer().apply {
                setAudioAttributes(if (gameMixMode) gameMixAudioAttributes else mediaAudioAttributes)
                isLooping = loop
                val vol = currentVolume
                setVolume(vol, vol)
                setDataSource(source)
                setOnPreparedListener { mp ->
                    runCatching {
                        val appliedVol = currentVolume
                        mp.setVolume(appliedVol, appliedVol)
                        if (pitchRate != 1.0f) {
                            mp.playbackParams = mp.playbackParams.setPitch(pitchRate.coerceIn(0.5f, 2.0f))
                        }
                    }
                    if (!_isPaused.value) {
                        mp.start()
                    }
                }
                setOnCompletionListener {
                    if (!it.isLooping) {
                        stopSound(soundId)
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stopSound(soundId)
                    _playbackError.value = if (isLocal) {
                        "Unable to decode offline audio file."
                    } else {
                        "Stream unavailable right now. Try downloading or check connection."
                    }
                    true
                }
                prepareAsync()
            }
            activeMediaPlayers[soundId] = player
        } catch (e: Exception) {
            stopSound(soundId)
            _playbackError.value = "Playback failed: ${e.localizedMessage ?: "Unknown error"}"
        }
    }

    private fun markPlaying(soundId: String, autoClearMs: Long?) {
        completionJobs.remove(soundId)?.cancel()
        _activePlayingIds.update { it + soundId }
        if (autoClearMs != null) {
            scheduleAutoClear(soundId, autoClearMs)
        }
    }

    private fun scheduleAutoClear(soundId: String, delayMs: Long) {
        completionJobs.remove(soundId)?.cancel()
        completionJobs[soundId] = scope.launch {
            delay(delayMs)
            activeStreamInfos.remove(soundId)
            _activePlayingIds.update { next ->
                val updated = next - soundId
                if (updated.isEmpty()) {
                    _isPaused.value = false
                }
                updated
            }
        }
    }

    fun stopSound(soundId: String) {
        completionJobs.remove(soundId)?.cancel()
        activeStreamInfos.remove(soundId)?.let { info ->
            runCatching { soundPool.stop(info.streamId) }
        }
        activeMediaPlayers.remove(soundId)?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        _activePlayingIds.update { prev ->
            val updated = prev - soundId
            if (updated.isEmpty()) {
                _isPaused.value = false
            }
            updated
        }
    }

    fun stopAll() {
        completionJobs.values.forEach { it.cancel() }
        completionJobs.clear()
        activeStreamInfos.values.forEach { info ->
            runCatching { soundPool.stop(info.streamId) }
        }
        activeStreamInfos.clear()
        activeMediaPlayers.values.forEach { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        activeMediaPlayers.clear()
        _activePlayingIds.value = emptySet()
        _isPaused.value = false
    }

    fun release() {
        stopAll()
        runCatching { soundPool.release() }
    }
}
