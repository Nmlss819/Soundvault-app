package com.example.data.storage

import android.content.Context
import com.example.data.model.OfflineStorageStats
import com.example.data.model.SoundEffectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class OfflineAudioCacheManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    private val offlineDir: File by lazy {
        File(context.filesDir, "offline_sounds").apply {
            if (!exists()) mkdirs()
        }
    }

    fun getOfflineDirectory(): File = offlineDir

    fun isFileValid(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.exists() && file.length() > 128L
    }

    suspend fun downloadAndCacheSound(sound: SoundEffectEntity): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (isFileValid(sound.localFilePath)) {
                    val existing = File(sound.localFilePath!!)
                    return@runCatching existing.absolutePath to existing.length()
                }
                require(sound.sourceUrl.isNotBlank()) { "No remote audio URL available" }

                val safeId = sound.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val ext = sound.format.lowercase().let {
                    when {
                        it.contains("mp3") -> "mp3"
                        it.contains("ogg") -> "ogg"
                        it.contains("wav") -> "wav"
                        it.contains("m4a") -> "m4a"
                        else -> "mp3"
                    }
                }
                val targetFile = File(offlineDir, "cached_${safeId}.$ext")
                val tempFile = File(offlineDir, "cached_${safeId}.$ext.tmp")

                val request = Request.Builder()
                    .url(sound.sourceUrl)
                    .header("User-Agent", "SoundVaultAndroid/1.0")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Download failed with HTTP ${response.code}")
                    }
                    val body = response.body ?: error("Empty response body")
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output, bufferSize = 8192)
                        }
                    }
                }

                if (!tempFile.exists() || tempFile.length() < 128L) {
                    tempFile.delete()
                    error("Downloaded file was empty or invalid")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                targetFile.absolutePath to targetFile.length()
            }
        }

    suspend fun saveUploadedBytesToCache(
        soundId: String,
        format: String,
        bytes: ByteArray,
    ): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            require(bytes.size > 128) { "Audio file is too small or empty" }
            val safeId = soundId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val ext = normalizeExtension(format)
            val targetFile = File(offlineDir, "uploaded_${safeId}.$ext")
            targetFile.writeBytes(bytes)
            targetFile.absolutePath to targetFile.length()
        }
    }

    suspend fun saveBase64AudioToCache(
        soundId: String,
        format: String,
        base64: String,
    ): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            require(base64.isNotBlank()) { "Empty cloud audio payload" }
            val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            require(bytes.size > 128) { "Decoded audio payload was invalid" }
            val safeId = soundId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val ext = normalizeExtension(format)
            val targetFile = File(offlineDir, "uploaded_${safeId}.$ext")
            if (!targetFile.exists() || targetFile.length() != bytes.size.toLong()) {
                targetFile.writeBytes(bytes)
            }
            targetFile.absolutePath to targetFile.length()
        }
    }

    private fun normalizeExtension(format: String): String {
        val lower = format.lowercase()
        return when {
            lower.contains("mp3") -> "mp3"
            lower.contains("ogg") -> "ogg"
            lower.contains("wav") -> "wav"
            lower.contains("m4a") -> "m4a"
            else -> "mp3"
        }
    }

    suspend fun removeCachedFile(sound: SoundEffectEntity): Boolean = withContext(Dispatchers.IO) {
        val path = sound.localFilePath ?: return@withContext false
        val file = File(path)
        if (file.exists()) {
            file.delete()
        } else {
            true
        }
    }

    fun calculateStats(sounds: List<SoundEffectEntity>): OfflineStorageStats {
        var totalBytes = 0L
        var cachedCount = 0
        var favCount = 0
        var favOfflineCount = 0
        var nonFavCachedCount = 0
        var nonFavCachedBytes = 0L

        for (sound in sounds) {
            if (sound.isFavorite) favCount++
            val valid = isFileValid(sound.localFilePath)
            if (valid) {
                val bytes = File(sound.localFilePath!!).length().coerceAtLeast(sound.fileSizeBytes)
                totalBytes += bytes
                cachedCount++
                if (sound.isFavorite) {
                    favOfflineCount++
                } else if (sound.sourceType != "BUILT_IN") {
                    nonFavCachedCount++
                    nonFavCachedBytes += bytes
                }
            }
        }

        return OfflineStorageStats(
            totalCachedBytes = totalBytes,
            totalCachedCount = cachedCount,
            favoriteCount = favCount,
            favoriteOfflineCount = favOfflineCount,
            nonFavoriteCachedCount = nonFavCachedCount,
            nonFavoriteCachedBytes = nonFavCachedBytes,
        )
    }
}
