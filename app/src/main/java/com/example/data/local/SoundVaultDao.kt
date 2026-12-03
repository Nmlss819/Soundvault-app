package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SoundVaultDao {

    // Deterministic virality + insertion order: boxes NEVER jump or move when tapped/played
    @Query("SELECT * FROM sound_effects ORDER BY viralRank ASC, rowid ASC")
    fun observeAllSounds(): Flow<List<SoundEffectEntity>>

    // Stable favorite order: boxes stay fixed in place when tapped/played
    @Query("SELECT * FROM sound_effects WHERE isFavorite = 1 ORDER BY addedAt ASC, rowid ASC")
    fun observeFavoriteSounds(): Flow<List<SoundEffectEntity>>

    @Query("SELECT * FROM sound_folders ORDER BY sortOrder ASC, name ASC")
    fun observeFolders(): Flow<List<SoundFolderEntity>>

    @Query("SELECT * FROM sound_effects WHERE id = :id LIMIT 1")
    suspend fun getSoundById(id: String): SoundEffectEntity?

    @Query("SELECT * FROM sound_effects ORDER BY viralRank ASC, rowid ASC")
    suspend fun getAllSoundsSnapshot(): List<SoundEffectEntity>

    @Query("SELECT * FROM sound_folders ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllFoldersSnapshot(): List<SoundFolderEntity>

    @Query("SELECT * FROM sound_folders WHERE id = :id LIMIT 1")
    suspend fun getFolderById(id: String): SoundFolderEntity?

    @Query("SELECT COUNT(*) FROM sound_folders")
    suspend fun getFolderCount(): Int

    @Query("SELECT COUNT(*) FROM sound_effects")
    suspend fun getSoundCount(): Int

    @Query("SELECT COUNT(*) FROM sound_effects WHERE sourceType = 'MYINSTANTS' AND viralRank >= 100000")
    suspend fun countUnrankedMyinstants(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSound(sound: SoundEffectEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSoundsIgnore(sounds: List<SoundEffectEntity>)

    @Query("UPDATE sound_effects SET viralRank = :viralRank WHERE id = :id")
    suspend fun updateViralRank(id: String, viralRank: Int)

    @Query("UPDATE sound_effects SET isFavorite = :isFavorite, folderId = :folderId WHERE id = :id")
    suspend fun updateFavoriteAndFolder(id: String, isFavorite: Boolean, folderId: String?)

    @Query("UPDATE sound_effects SET folderId = :folderId WHERE id = :id")
    suspend fun moveSoundToFolder(id: String, folderId: String?)

    @Query("UPDATE sound_effects SET localFilePath = :localPath, fileSizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateLocalCache(id: String, localPath: String?, sizeBytes: Long)

    @Query("UPDATE sound_effects SET playCount = playCount + 1, lastPlayedAt = :timestamp WHERE id = :id")
    suspend fun incrementPlayCount(id: String, timestamp: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: SoundFolderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFoldersIgnore(folders: List<SoundFolderEntity>)

    @Query("DELETE FROM sound_folders WHERE id = :folderId AND isSystemDefault = 0")
    suspend fun deleteCustomFolder(folderId: String)

    @Query("UPDATE sound_effects SET folderId = NULL WHERE folderId = :folderId")
    suspend fun unassignFolderFromSounds(folderId: String)
}
