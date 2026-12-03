package com.example.data.local

import android.content.Context
import com.example.audio.WavSoundGenerator
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity

object BuiltInSoundPack {

    val libraryCategories = listOf(
        "All",
        "Trending & Viral",
        "Memes",
        "Sound Effects",
        "Games",
        "Reactions",
        "Anime & Manga",
        "Movies & TV",
        "Pranks",
        "Music",
        "TikTok Trends",
        "Sports",
    )

    val defaultFolders = listOf(
        SoundFolderEntity(
            id = "folder_quick",
            name = "Quick Hits",
            iconKey = "bolt",
            colorIndex = 0,
            isSystemDefault = false,
            sortOrder = 0,
        ),
        SoundFolderEntity(
            id = "folder_memes",
            name = "Memes & Viral",
            iconKey = "laugh",
            colorIndex = 2,
            isSystemDefault = false,
            sortOrder = 1,
        ),
        SoundFolderEntity(
            id = "folder_gaming",
            name = "Gaming FX",
            iconKey = "gamepad",
            colorIndex = 1,
            isSystemDefault = false,
            sortOrder = 2,
        ),
        SoundFolderEntity(
            id = "folder_scifi",
            name = "Sound FX",
            iconKey = "rocket",
            colorIndex = 4,
            isSystemDefault = false,
            sortOrder = 3,
        ),
    )

    private data class BuiltInSpec(
        val id: String,
        val title: String,
        val description: String,
        val category: String,
        val durationMs: Long,
        val defaultFavorite: Boolean,
        val defaultFolderId: String?,
        val colorIndex: Int,
        val generator: () -> ShortArray,
    )

    private val specs = listOf(
        BuiltInSpec("builtin_airhorn", "MLG Airhorn", "Classic viral stadium brass horn blast", "Memes", 1150L, true, "folder_memes", 0, WavSoundGenerator::generateAirhorn),
        BuiltInSpec("builtin_rimshot", "Ba-Dum-Tss", "Stand-up punchline snare & cymbal rimshot", "Reactions", 950L, true, "folder_memes", 2, WavSoundGenerator::generateRimshot),
        BuiltInSpec("builtin_trombone", "Sad Trombone", "Wah-wah-waaah comedic fail descending brass", "Memes", 1900L, true, "folder_memes", 2, WavSoundGenerator::generateSadTrombone),
        BuiltInSpec("builtin_boing", "Cartoon Boing", "Springy pitch-bent meme bounce", "TikTok Trends", 700L, false, null, 5, WavSoundGenerator::generateComicBoing),
        BuiltInSpec("builtin_applause", "Crowd Applause", "Instant studio audience ovation burst", "Reactions", 1600L, false, null, 3, WavSoundGenerator::generateApplause),
        BuiltInSpec("builtin_coin", "8-Bit Coin", "Retro arcade gold coin pickup ding", "Games", 550L, true, "folder_gaming", 2, WavSoundGenerator::generateCoin),
        BuiltInSpec("builtin_powerup", "Level Power-Up", "Ascending chiptune arcade power boost", "Games", 600L, true, "folder_gaming", 3, WavSoundGenerator::generatePowerUp),
        BuiltInSpec("builtin_jump", "Arcade Jump", "Classic 8-bit platformer jump chirp", "Games", 300L, false, null, 1, WavSoundGenerator::generateJump),
        BuiltInSpec("builtin_fanfare", "Victory Fanfare", "Triumphant championship brass sting", "Sports", 1250L, true, "folder_quick", 2, WavSoundGenerator::generateFanfare),
        BuiltInSpec("builtin_laser", "Plasma Laser", "High-energy sci-fi blaster zap", "Sound Effects", 450L, true, "folder_scifi", 1, WavSoundGenerator::generateLaser),
        BuiltInSpec("builtin_warp", "Anime Warp", "Hyperdrive teleport shimmer effect", "Anime & Manga", 1250L, false, null, 4, WavSoundGenerator::generateSciFiWarp),
        BuiltInSpec("builtin_sonar", "Sonar Ping", "Submarine tactical radar ping with echo", "Sound Effects", 1200L, false, null, 1, WavSoundGenerator::generateSonarPing),
        BuiltInSpec("builtin_ding", "Crystal Ding", "Crisp notification bell chime", "Trending & Viral", 1300L, true, "folder_quick", 6, WavSoundGenerator::generateBellDing),
        BuiltInSpec("builtin_buzzer", "Wrong Buzzer", "Game-show wrong answer fail buzz", "Reactions", 550L, false, null, 0, WavSoundGenerator::generateErrorBuzzer),
        BuiltInSpec("builtin_doorbell", "Prank Doorbell", "Classic two-tone ding-dong doorbell", "Pranks", 1250L, false, null, 3, WavSoundGenerator::generateDoorbell),
        BuiltInSpec("builtin_water", "Water Plink", "Resonant cavern droplet pop", "Sound Effects", 320L, false, null, 1, WavSoundGenerator::generateWaterDrop),
        BuiltInSpec("builtin_thunder", "Thunder Crack", "Lightning strike and rolling storm rumble", "Movies & TV", 1800L, false, null, 6, WavSoundGenerator::generateThunder),
        BuiltInSpec("builtin_heartbeat", "Tension Heartbeat", "Deep cinematic lub-dub suspense pulse", "Movies & TV", 950L, false, null, 5, WavSoundGenerator::generateHeartbeat),
        BuiltInSpec("builtin_explosion", "Vine Boom Sub", "Punchy bass drop shockwave boom", "Trending & Viral", 1350L, true, "folder_quick", 0, WavSoundGenerator::generateExplosion),
        BuiltInSpec("builtin_glass", "Glass Shatter", "Sharp crystalline crash burst", "Sound Effects", 800L, false, null, 1, WavSoundGenerator::generateGlassShatter),
        BuiltInSpec("builtin_drumroll", "Snare Drumroll", "Accelerating reveal tension snare roll", "Music", 1250L, false, null, 2, WavSoundGenerator::generateDrumRoll),
        BuiltInSpec("builtin_scratch", "Record Scratch", "DJ turntable freeze-frame scratch", "Music", 550L, false, null, 4, WavSoundGenerator::generateVinylScratch),
        BuiltInSpec("builtin_suspense", "Horror Sting", "Dissonant cinema thriller drone swell", "Movies & TV", 1450L, false, null, 4, WavSoundGenerator::generateSuspenseSting),
        BuiltInSpec("builtin_siren", "Prank Siren", "Two-tone emergency patrol wail", "Pranks", 1300L, false, null, 0, WavSoundGenerator::generateSiren),
    )

    suspend fun generateAndBuildEntities(context: Context): List<SoundEffectEntity> {
        val baseAddedAt = 1_700_000_000_000L
        return specs.mapIndexed { index, spec ->
            val (path, size) = WavSoundGenerator.ensureBuiltInFile(
                context = context,
                id = spec.id,
                generator = spec.generator,
            )
            SoundEffectEntity(
                id = spec.id,
                title = spec.title,
                description = spec.description,
                category = spec.category,
                sourceType = "BUILT_IN",
                sourceUrl = "",
                localFilePath = path,
                fileSizeBytes = size,
                durationMs = spec.durationMs,
                format = "WAV",
                isFavorite = spec.defaultFavorite,
                folderId = spec.defaultFolderId,
                colorIndex = spec.colorIndex,
                addedAt = baseAddedAt + index * 100L,
                viralRank = 2000 + index,
            )
        }
    }

    fun loadBundledMyinstantsCatalog(context: Context): List<SoundEffectEntity> {
        return runCatching {
            val jsonStr = context.assets.open("myinstants_catalog.json")
                .bufferedReader()
                .use { it.readText() }
            val array = org.json.JSONArray(jsonStr)
            val list = ArrayList<SoundEffectEntity>(array.length())
            val baseAddedAt = 1_700_100_000_000L
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optString("url", "")
                val title = obj.optString("title", "").trim()
                if (url.isBlank() || title.isBlank()) continue
                val category = obj.optString("category", "Memes").ifBlank { "Memes" }
                val format = obj.optString("format", "MP3").ifBlank { "MP3" }
                val colorIndex = obj.optInt("colorIndex", kotlin.math.abs(title.hashCode()) % 8)
                list += SoundEffectEntity(
                    id = "mi_${kotlin.math.abs(url.hashCode())}",
                    title = title,
                    description = "Myinstants viral button • $category",
                    category = category,
                    sourceType = "MYINSTANTS",
                    sourceUrl = url,
                    localFilePath = null,
                    fileSizeBytes = 0L,
                    durationMs = 0L,
                    format = format,
                    isFavorite = false,
                    folderId = null,
                    colorIndex = colorIndex,
                    addedAt = baseAddedAt + i.toLong(),
                    viralRank = 100 + i,
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}
