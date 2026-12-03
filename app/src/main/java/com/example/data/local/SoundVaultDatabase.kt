package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity

@Database(
    entities = [SoundEffectEntity::class, SoundFolderEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class SoundVaultDatabase : RoomDatabase() {
    abstract fun soundVaultDao(): SoundVaultDao

    companion object {
        @Volatile
        private var instance: SoundVaultDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sound_effects ADD COLUMN viralRank INTEGER NOT NULL DEFAULT 100000")
            }
        }

        fun getInstance(context: Context): SoundVaultDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SoundVaultDatabase::class.java,
                    "soundvault_db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build().also { instance = it }
            }
        }
    }
}
