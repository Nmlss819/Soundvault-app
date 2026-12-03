package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sound_folders")
data class SoundFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val iconKey: String,
    val colorIndex: Int,
    val isSystemDefault: Boolean = false,
    val sortOrder: Int = 0,
)

@Entity(tableName = "sound_effects")
data class SoundEffectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val category: String,
    val sourceType: String, // BUILT_IN, MYINSTANTS, USER_UPLOAD
    val sourceUrl: String,
    val localFilePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val format: String = "WAV",
    val isFavorite: Boolean = false,
    val folderId: String? = null,
    val colorIndex: Int = 0,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val viralRank: Int = 100_000,
) {
    val isOfflineAvailable: Boolean
        get() = !localFilePath.isNullOrBlank()
}

data class OfflineStorageStats(
    val totalCachedBytes: Long = 0L,
    val totalCachedCount: Int = 0,
    val favoriteCount: Int = 0,
    val favoriteOfflineCount: Int = 0,
    val nonFavoriteCachedCount: Int = 0,
    val nonFavoriteCachedBytes: Long = 0L,
)
