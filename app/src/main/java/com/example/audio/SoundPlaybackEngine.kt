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
 * Polyphonic soundboard playback engine:
 * - Uses SoundPool for instant zero-latency playback of cached short clips.
 * - Uses MediaPlayer for longer local files and online HTTPS audio streams.
 * - Always prefers the local offline file if available, enabling seamless offline playback.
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

    private val soundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(gameMixAudioAttributes)
        .build()

    private val loadedPoolIds = ConcurrentHashMap<String, Int>()
    private val activeStreamIds = ConcurrentHashMap<String, Int>()
    private val activeMediaPlayers = ConcurrentHashMap<String, MediaPlayer>()
    private val completionJobs = ConcurrentHashMap<String, Job>()

    private val _activePlayingIds = MutableStateFlow<Set<String>>(emptySet())
    val activePlayingIds: StateFlow<Set<String>> = _activePlayingIds.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun clearError() {
        _playbackError.value = null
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
        } else {
            // Stop previous instance of same pad if re-triggered while looping
            if (activeMediaPlayers.containsKey(sound.id) || activeStreamIds.containsKey(sound.id)) {
                stopSound(sound.id)
                if (loop) return
            }
        }

        val localFile = sound.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 128L }

        if (localFile != null && localFile.length() < 900_000L && localFile.extension.equals("wav", ignoreCase = true)) {
            playViaSoundPool(sound, localFile, pitchRate.coerceIn(0.5f, 2.0f), loop)
        } else if (localFile != null) {
            playViaMediaPlayer(sound.id, localFile.absolutePath, isLocal = true, pitchRate, loop, gameMixMode)
        } else if (sound.sourceUrl.isNotBlank()) {
            playViaMediaPlayer(sound.id, sound.sourceUrl, isLocal = false, pitchRate, loop, gameMixMode)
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
            val streamId = soundPool.play(
                cachedSampleId,
                1.0f,
                1.0f,
                1,
                if (loop) -1 else 0,
                pitchRate,
            )
            if (streamId != 0) {
                activeStreamIds[sound.id] = streamId
                markPlaying(sound.id, if (loop) null else (sound.durationMs / pitchRate).toLong().coerceAtLeast(350L))
                return
            }
        }

        soundPool.setOnLoadCompleteListener { pool, sampleId, status ->
            if (status == 0) {
                val streamId = pool.play(
                    sampleId,
                    1.0f,
                    1.0f,
                    1,
                    if (loop) -1 else 0,
                    pitchRate,
                )
                if (streamId != 0) {
                    activeStreamIds[sound.id] = streamId
                    markPlaying(sound.id, if (loop) null else (sound.durationMs / pitchRate).toLong().coerceAtLeast(350L))
                }
            }
        }
        val sampleId = soundPool.load(file.absolutePath, 1)
        loadedPoolIds[file.absolutePath] = sampleId
    }

    private fun playViaMediaPlayer(
        soundId: String,
        source: String,
        isLocal: Boolean,
        pitchRate: Float,
        loop: Boolean,
        gameMixMode: Boolean,
    ) {
        try {
            markPlaying(soundId, autoClearMs = null)
            val player = MediaPlayer().apply {
                setAudioAttributes(if (gameMixMode) gameMixAudioAttributes else mediaAudioAttributes)
                isLooping = loop
                setDataSource(source)
                setOnPreparedListener { mp ->
                    runCatching {
                        if (pitchRate != 1.0f) {
                            mp.playbackParams = mp.playbackParams.setPitch(pitchRate.coerceIn(0.5f, 2.0f))
                        }
                    }
                    mp.start()
                    if (!loop) {
                        val dur = mp.duration.takeIf { it > 0 }?.toLong() ?: 4000L
                        markPlaying(soundId, dur + 150L)
                    }
                }
                setOnCompletionListener {
                    if (!loop) {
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
            completionJobs[soundId] = scope.launch {
                delay(autoClearMs)
                activeStreamIds.remove(soundId)
                _activePlayingIds.update { it - soundId }
            }
        }
    }

    fun stopSound(soundId: String) {
        completionJobs.remove(soundId)?.cancel()
        activeStreamIds.remove(soundId)?.let { streamId ->
            soundPool.stop(streamId)
        }
        activeMediaPlayers.remove(soundId)?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        _activePlayingIds.update { it - soundId }
    }

    fun stopAll() {
        completionJobs.values.forEach { it.cancel() }
        completionJobs.clear()
        activeStreamIds.values.forEach { streamId ->
            runCatching { soundPool.stop(streamId) }
        }
        activeStreamIds.clear()
        activeMediaPlayers.values.forEach { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        activeMediaPlayers.clear()
        _activePlayingIds.value = emptySet()
    }

    fun release() {
        stopAll()
        runCatching { soundPool.release() }
    }
}
