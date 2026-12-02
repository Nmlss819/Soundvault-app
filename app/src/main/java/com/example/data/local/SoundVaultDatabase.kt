package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity

@Database(
    entities = [SoundEffectEntity::class, SoundFolderEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SoundVaultDatabase : RoomDatabase() {
    abstract fun soundVaultDao(): SoundVaultDao

    companion object {
        @Volatile
        private var instance: SoundVaultDatabase? = null

        fun getInstance(context: Context): SoundVaultDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SoundVaultDatabase::class.java,
                    "soundvault_db",
                ).build().also { instance = it }
            }
        }
    }
}
