package com.example.data

import android.content.Context
import com.example.data.local.BuiltInSoundPack
import com.example.data.local.SoundVaultDao
import com.example.data.model.OfflineStorageStats
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import com.example.data.remote.InternetSoundService
import com.example.data.storage.OfflineAudioCacheManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

class SoundRepository(
    private val context: Context,
    private val dao: SoundVaultDao,
    private val cacheManager: OfflineAudioCacheManager,
    private val internetSoundService: InternetSoundService,
) {
    val allSounds: Flow<List<SoundEffectEntity>> = dao.observeAllSounds()
    val favoriteSounds: Flow<List<SoundEffectEntity>> = dao.observeFavoriteSounds()
    val folders: Flow<List<SoundFolderEntity>> = dao.observeFolders()

    private val _downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingIds: StateFlow<Set<String>> = _downloadingIds.asStateFlow()

    suspend fun initializeLibraryIfNeeded() {
        if (dao.getFolderCount() == 0) {
            dao.insertFoldersIgnore(BuiltInSoundPack.defaultFolders)
        }
        val builtIns = BuiltInSoundPack.generateAndBuildEntities(context)
        dao.insertSoundsIgnore(builtIns)

        // Ensure existing built-in entries still point to valid WAV paths
        val current = dao.getAllSoundsSnapshot().associateBy { it.id }
        for (builtIn in builtIns) {
            val existing = current[builtIn.id]
            if (existing != null && !cacheManager.isFileValid(existing.localFilePath)) {
                dao.updateLocalCache(builtIn.id, builtIn.localFilePath, builtIn.fileSizeBytes)
            }
        }

        // Load full Myinstants catalog on fresh install or backfill virality rank on v2.2 upgrade
        val catalog = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            BuiltInSoundPack.loadBundledMyinstantsCatalog(context)
        }
        if (dao.getSoundCount() < 500) {
            catalog.chunked(500).forEach { chunk ->
                dao.insertSoundsIgnore(chunk)
            }
        } else if (dao.countUnrankedMyinstants() > 0) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                catalog.forEach { entry ->
                    dao.updateViralRank(entry.id, entry.viralRank)
                }
            }
        }
    }

    suspend fun searchInternet(
        query: String,
        category: String,
    ): Result<List<SoundEffectEntity>> {
        val result = internetSoundService.searchInternetSounds(query, category)
        result.onSuccess { remoteSounds ->
            if (remoteSounds.isNotEmpty()) {
                dao.insertSoundsIgnore(remoteSounds)
                // Update viral rankings smoothly for trending feed updates (only during feed refresh, never on pad tap)
                if (query.isBlank()) {
                    remoteSounds.forEach { sound ->
                        dao.updateViralRank(sound.id, sound.viralRank)
                    }
                }
            }
        }
        return result
    }

    suspend fun toggleFavorite(sound: SoundEffectEntity, targetFolderId: String? = null): Result<Boolean> {
        val existing = dao.getSoundById(sound.id) ?: sound.also { dao.upsertSound(it) }
        val newFav = !existing.isFavorite
        val assignedFolder = if (newFav) targetFolderId ?: existing.folderId else existing.folderId
        dao.updateFavoriteAndFolder(existing.id, newFav, assignedFolder)

        // Auto-download to offline storage when favorited so favorites work anytime offline
        if (newFav && !cacheManager.isFileValid(existing.localFilePath) && existing.sourceUrl.isNotBlank()) {
            downloadForOffline(existing)
        }
        return Result.success(newFav)
    }

    suspend fun downloadForOffline(sound: SoundEffectEntity): Result<Unit> {
        val existing = dao.getSoundById(sound.id) ?: sound.also { dao.upsertSound(it) }
        if (cacheManager.isFileValid(existing.localFilePath)) {
            return Result.success(Unit)
        }
        if (existing.sourceUrl.isBlank()) {
            return Result.success(Unit)
        }

        _downloadingIds.update { it + existing.id }
        return try {
            val downloadResult = cacheManager.downloadAndCacheSound(existing)
            downloadResult.map { (path, size) ->
                dao.updateLocalCache(existing.id, path, size)
            }
        } finally {
            _downloadingIds.update { it - existing.id }
        }
    }

    suspend fun downloadAllMissingFavorites() {
        val snapshot = dao.getAllSoundsSnapshot()
        snapshot
            .filter { it.isFavorite && !cacheManager.isFileValid(it.localFilePath) && it.sourceUrl.isNotBlank() }
            .forEach { downloadForOffline(it) }
    }

    suspend fun moveSoundToFolder(soundId: String, folderId: String?) {
        dao.moveSoundToFolder(soundId, folderId)
    }

    suspend fun createFolder(name: String, iconKey: String, colorIndex: Int): SoundFolderEntity {
        val folder = SoundFolderEntity(
            id = "folder_${UUID.randomUUID().toString().take(8)}",
            name = name.trim(),
            iconKey = iconKey,
            colorIndex = colorIndex,
            isSystemDefault = false,
            sortOrder = 100,
        )
        dao.upsertFolder(folder)
        return folder
    }

    suspend fun deleteCustomFolder(folderId: String) {
        dao.unassignFolderFromSounds(folderId)
        dao.deleteCustomFolder(folderId)
    }

    suspend fun recordPlayback(soundId: String) {
        dao.incrementPlayCount(soundId, System.currentTimeMillis())
    }

    suspend fun removeOfflineCacheForSound(sound: SoundEffectEntity) {
        if (sound.sourceType == "BUILT_IN") return
        cacheManager.removeCachedFile(sound)
        dao.updateLocalCache(sound.id, null, 0L)
    }

    suspend fun pruneNonFavoriteCache(): Int {
        val snapshot = dao.getAllSoundsSnapshot()
        var cleared = 0
        for (sound in snapshot) {
            if (!sound.isFavorite && sound.sourceType != "BUILT_IN" && cacheManager.isFileValid(sound.localFilePath)) {
                cacheManager.removeCachedFile(sound)
                dao.updateLocalCache(sound.id, null, 0L)
                cleared++
            }
        }
        return cleared
    }

    suspend fun getAllFoldersSnapshot(): List<SoundFolderEntity> = dao.getAllFoldersSnapshot()

    suspend fun getAllSoundsSnapshot(): List<SoundEffectEntity> = dao.getAllSoundsSnapshot()

    suspend fun getSoundById(id: String): SoundEffectEntity? = dao.getSoundById(id)

    suspend fun saveUploadedSoundLocally(
        soundId: String,
        title: String,
        description: String,
        category: String,
        sourceType: String,
        sourceUrl: String,
        format: String,
        durationMs: Long,
        folderId: String?,
        colorIndex: Int,
        bytes: ByteArray?,
    ): Result<SoundEffectEntity> {
        var localPath: String? = null
        var fileSizeBytes = 0L

        if (bytes != null) {
            val cached = cacheManager.saveUploadedBytesToCache(soundId, format, bytes)
            cached.onFailure { return Result.failure(it) }
            val (path, size) = cached.getOrThrow()
            localPath = path
            fileSizeBytes = size
        }

        val entity = SoundEffectEntity(
            id = soundId,
            title = title.trim(),
            description = description.trim().ifBlank { "Uploaded custom sound" },
            category = category.ifBlank { "Uploaded" },
            sourceType = sourceType,
            sourceUrl = sourceUrl.trim(),
            localFilePath = localPath,
            fileSizeBytes = fileSizeBytes,
            durationMs = durationMs.coerceAtLeast(500L),
            format = format.uppercase().ifBlank { "MP3" },
            isFavorite = true,
            folderId = folderId,
            colorIndex = colorIndex,
            addedAt = System.currentTimeMillis(),
        )
        dao.upsertSound(entity)

        if (bytes == null && sourceUrl.isNotBlank()) {
            downloadForOffline(entity)
        }
        return Result.success(dao.getSoundById(soundId) ?: entity)
    }

    suspend fun applyCloudFolders(cloudFolders: List<com.example.data.cloud.CloudFolder>) {
        for (folder in cloudFolders) {
            if (folder.id.isBlank()) continue
            val existing = dao.getFolderById(folder.id)
            if (existing == null || existing.name != folder.name || existing.colorIndex != folder.colorIndex) {
                dao.upsertFolder(
                    SoundFolderEntity(
                        id = folder.id,
                        name = folder.name,
                        iconKey = folder.iconKey,
                        colorIndex = folder.colorIndex,
                        isSystemDefault = folder.isSystemDefault,
                        sortOrder = folder.sortOrder,
                    ),
                )
            }
        }
    }

    suspend fun applyCloudSounds(cloudSounds: List<com.example.data.cloud.CloudSound>) {
        for (cloud in cloudSounds) {
            if (cloud.id.isBlank()) continue
            val existing = dao.getSoundById(cloud.id)
            var localPath = existing?.localFilePath
            var sizeBytes = existing?.fileSizeBytes ?: cloud.fileSizeBytes

            if (cloud.audioBase64.isNotBlank() && !cacheManager.isFileValid(localPath)) {
                cacheManager.saveBase64AudioToCache(cloud.id, cloud.format, cloud.audioBase64)
                    .onSuccess { (path, size) ->
                        localPath = path
                        sizeBytes = size
                    }
            }

            val resolvedFolder = cloud.folderId.ifBlank { null }
            val merged = if (existing != null) {
                existing.copy(
                    title = cloud.title.ifBlank { existing.title },
                    description = cloud.description.ifBlank { existing.description },
                    category = cloud.category.ifBlank { existing.category },
                    sourceType = cloud.sourceType.ifBlank { existing.sourceType },
                    sourceUrl = cloud.sourceUrl.ifBlank { existing.sourceUrl },
                    localFilePath = localPath,
                    fileSizeBytes = sizeBytes,
                    durationMs = if (cloud.durationMs > 0) cloud.durationMs else existing.durationMs,
                    format = cloud.format.ifBlank { existing.format },
                    isFavorite = cloud.isFavorite,
                    folderId = resolvedFolder,
                    colorIndex = cloud.colorIndex,
                    playCount = maxOf(existing.playCount, cloud.playCount),
                )
            } else {
                SoundEffectEntity(
                    id = cloud.id,
                    title = cloud.title.ifBlank { "Cloud Sound" },
                    description = cloud.description,
                    category = cloud.category.ifBlank { "Uploaded" },
                    sourceType = cloud.sourceType.ifBlank { "MYINSTANTS" },
                    sourceUrl = cloud.sourceUrl,
                    localFilePath = localPath,
                    fileSizeBytes = sizeBytes,
                    durationMs = cloud.durationMs,
                    format = cloud.format.ifBlank { "MP3" },
                    isFavorite = cloud.isFavorite,
                    folderId = resolvedFolder,
                    colorIndex = cloud.colorIndex,
                    playCount = cloud.playCount,
                )
            }

            dao.upsertSound(merged)

            if (merged.isFavorite && merged.sourceUrl.isNotBlank() && !cacheManager.isFileValid(merged.localFilePath)) {
                downloadForOffline(merged)
            }
        }
    }

    fun computeStorageStats(sounds: List<SoundEffectEntity>): OfflineStorageStats {
        return cacheManager.calculateStats(sounds)
    }
}
