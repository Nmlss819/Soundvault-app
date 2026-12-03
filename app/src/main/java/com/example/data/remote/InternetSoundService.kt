package com.example.data.remote

import android.text.Html
import com.example.data.model.SoundEffectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Primary sound source modeled on Myinstants (https://www.myinstants.com),
 * supporting trending feeds, live keyword search, and Myinstants categories,
 * with Wikimedia Commons & Internet Archive as automatic fallback sources.
 */
class InternetSoundService(private val okHttpClient: OkHttpClient) {

    suspend fun searchInternetSounds(
        query: String,
        categoryHint: String = "All",
    ): Result<List<SoundEffectEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedQuery = query.trim()

            // 1. Primary: Myinstants (Search, Category, or Trending feed)
            val myinstantsResults = runCatching {
                fetchFromMyinstants(trimmedQuery, categoryHint)
            }.getOrDefault(emptyList())

            if (myinstantsResults.size >= 8) {
                return@runCatching myinstantsResults.distinctBy { it.sourceUrl }.take(150)
            }

            // 2. Fallback / Supplement: Wikimedia Commons & Internet Archive if Myinstants returned few hits
            val effectiveQuery = buildFallbackQuery(trimmedQuery, categoryHint)
            coroutineScope {
                val wikimediaDeferred = async { searchWikimediaCommons(effectiveQuery, categoryHint) }
                val archiveDeferred = async { searchInternetArchive(effectiveQuery, categoryHint) }

                val wmResults = runCatching { wikimediaDeferred.await() }.getOrDefault(emptyList())
                val iaResults = runCatching { archiveDeferred.await() }.getOrDefault(emptyList())

                (myinstantsResults + wmResults + iaResults)
                    .distinctBy { it.sourceUrl }
                    .take(150)
            }
        }
    }

    private suspend fun fetchFromMyinstants(
        query: String,
        categoryHint: String,
    ): List<SoundEffectEntity> = coroutineScope {
        val urlsToTry = buildMyinstantsUrls(query, categoryHint)
        val primaryBase = urlsToTry.firstOrNull() ?: return@coroutineScope emptyList()
        val pagedUrls = (1..3).map { page ->
            if (primaryBase.contains("?")) "$primaryBase&page=$page" else "$primaryBase?page=$page"
        }
        val combined = pagedUrls.map { url ->
            async { fetchSingleMyinstantsPage(url, categoryHint) }
        }.awaitAll().flatten().distinctBy { it.sourceUrl }

        if (combined.isNotEmpty()) return@coroutineScope combined.take(150)

        for (fallbackUrl in urlsToTry.drop(1)) {
            val parsed = fetchSingleMyinstantsPage(fallbackUrl, categoryHint)
            if (parsed.isNotEmpty()) return@coroutineScope parsed.take(150)
        }
        emptyList()
    }

    private fun fetchSingleMyinstantsPage(
        targetUrl: String,
        categoryHint: String,
    ): List<SoundEffectEntity> {
        val request = Request.Builder()
            .url(targetUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val html = response.body?.string() ?: return@use emptyList()
                parseMyinstantsHtml(html, categoryHint)
            }
        }.getOrDefault(emptyList())
    }

    private fun buildMyinstantsUrls(query: String, categoryHint: String): List<String> {
        if (query.isNotBlank()) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            return listOf(
                "https://www.myinstants.com/en/search/?name=$encoded",
                "https://www.myinstants.com/search/?name=$encoded",
            )
        }
        return when (categoryHint) {
            "Trending & Viral" -> listOf(
                "https://www.myinstants.com/en/index/us/",
                "https://www.myinstants.com/en/categories/viral/",
            )
            "Memes" -> listOf(
                "https://www.myinstants.com/en/categories/memes/",
                "https://www.myinstants.com/categories/memes/",
            )
            "Sound Effects" -> listOf(
                "https://www.myinstants.com/en/categories/sound%20effects/",
                "https://www.myinstants.com/en/categories/sound-effects/",
                "https://www.myinstants.com/categories/sound-effects/",
            )
            "Games" -> listOf(
                "https://www.myinstants.com/en/categories/games/",
                "https://www.myinstants.com/categories/games/",
            )
            "Anime & Manga" -> listOf(
                "https://www.myinstants.com/en/categories/anime%20%26%20manga/",
                "https://www.myinstants.com/categories/anime/",
            )
            "Reactions" -> listOf(
                "https://www.myinstants.com/en/categories/reactions/",
                "https://www.myinstants.com/categories/reactions/",
            )
            "Movies & TV" -> listOf(
                "https://www.myinstants.com/en/categories/movies/",
                "https://www.myinstants.com/en/categories/television/",
            )
            "Pranks" -> listOf(
                "https://www.myinstants.com/en/categories/pranks/",
                "https://www.myinstants.com/categories/pranks/",
            )
            "Music" -> listOf(
                "https://www.myinstants.com/en/categories/music/",
                "https://www.myinstants.com/categories/music/",
            )
            "TikTok Trends" -> listOf(
                "https://www.myinstants.com/en/categories/tiktok%20trends/",
                "https://www.myinstants.com/en/categories/viral/",
            )
            "Sports" -> listOf(
                "https://www.myinstants.com/en/categories/sports/",
                "https://www.myinstants.com/categories/sports/",
            )
            else -> listOf(
                "https://www.myinstants.com/en/index/us/",
                "https://www.myinstants.com/",
            )
        }
    }

    private fun parseMyinstantsHtml(
        html: String,
        categoryHint: String,
    ): List<SoundEffectEntity> {
        val results = mutableListOf<SoundEffectEntity>()

        // Match each <div class="instant"> ... block
        val blocks = html.split("<div class=\"instant\">")
        val playRegex = Regex("""play\(\s*['"]([^'"]+\.(?:mp3|ogg|wav))['"]""", RegexOption.IGNORE_CASE)
        val linkTitleRegex = Regex("""class="[^"]*instant-link[^"]*"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
        val btnTitleRegex = Regex("""title="Play ([^"]+?) sound"""", RegexOption.IGNORE_CASE)
        val colorRegex = Regex("""background-color:\s*#([0-9a-fA-F]{6})""", RegexOption.IGNORE_CASE)

        for (i in 1 until blocks.size) {
            val chunk = blocks[i].take(1600)
            val playMatch = playRegex.find(chunk) ?: continue
            val rawPath = playMatch.groupValues[1].trim()
            val fullUrl = when {
                rawPath.startsWith("http://") || rawPath.startsWith("https://") -> rawPath
                rawPath.startsWith("/") -> "https://www.myinstants.com$rawPath"
                else -> "https://www.myinstants.com/$rawPath"
            }

            val rawTitle = linkTitleRegex.find(chunk)?.groupValues?.getOrNull(1)
                ?: btnTitleRegex.find(chunk)?.groupValues?.getOrNull(1)
                ?: continue

            val cleanTitle = Html.fromHtml(rawTitle, Html.FROM_HTML_MODE_LEGACY)
                .toString()
                .trim()
                .take(46)
            if (cleanTitle.isBlank()) continue

            val hexColor = colorRegex.find(chunk)?.groupValues?.getOrNull(1)
            val colorIdx = mapHexToPaletteIndex(hexColor, cleanTitle)
            val format = when {
                fullUrl.endsWith(".wav", true) -> "WAV"
                fullUrl.endsWith(".ogg", true) -> "OGG"
                else -> "MP3"
            }

            val inferredCategory = inferCategory(cleanTitle, categoryHint)
            results += SoundEffectEntity(
                id = "mi_${abs(fullUrl.hashCode())}",
                title = cleanTitle,
                description = "Myinstants instant button • $inferredCategory",
                category = inferredCategory,
                sourceType = "MYINSTANTS",
                sourceUrl = fullUrl,
                localFilePath = null,
                fileSizeBytes = 0L,
                durationMs = 0L,
                format = format,
                isFavorite = false,
                folderId = null,
                colorIndex = colorIdx,
            )
            if (results.size >= 60) break
        }
        return results
    }

    private fun mapHexToPaletteIndex(hex: String?, title: String): Int {
        if (hex == null) return abs(title.hashCode()) % 8
        val rgb = hex.toIntOrNull(16) ?: return abs(title.hashCode()) % 8
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return when {
            r > 200 && g < 110 && b < 110 -> 0 // Coral / Red
            g > 180 && b > 180 && r < 120 -> 1 // Cyan
            r > 200 && g > 150 && b < 90 -> 2  // Amber / Yellow
            g > 170 && r < 120 && b < 140 -> 3 // Mint Green
            r > 140 && b > 180 && g < 120 -> 4 // Violet
            r > 200 && b > 140 && g < 120 -> 5 // Magenta / Pink
            b > 180 && r < 120 -> 6            // Cobalt Blue
            else -> 7                          // Acid Lime
        }
    }

    private fun buildFallbackQuery(query: String, categoryHint: String): String {
        if (query.isNotEmpty()) return query
        return when (categoryHint) {
            "Trending & Viral" -> "meme viral horn applause"
            "Memes" -> "airhorn trombone laugh meme sound"
            "Sound Effects" -> "explosion laser bell thunder sound effect"
            "Games" -> "retro game coin laser jump arcade sound"
            "Anime & Manga" -> "anime slash powerup chime"
            "Reactions" -> "applause gasp clap laugh boing"
            "Movies & TV" -> "dramatic horn suspense boom"
            "Pranks" -> "fart airhorn doorbell siren buzzer"
            "Music" -> "drum snare trumpet guitar vinyl scratch"
            "TikTok Trends" -> "bell pop chime notification beat"
            "Sports" -> "whistle horn crowd cheer buzzer"
            else -> "sound effect"
        }
    }

    private fun searchWikimediaCommons(
        query: String,
        categoryHint: String,
    ): List<SoundEffectEntity> {
        val searchExpr = "filetype:audio $query"
        val url = "https://commons.wikimedia.org/w/api.php".toHttpUrl().newBuilder()
            .addQueryParameter("action", "query")
            .addQueryParameter("generator", "search")
            .addQueryParameter("gsrnamespace", "6")
            .addQueryParameter("gsrsearch", searchExpr)
            .addQueryParameter("gsrlimit", "16")
            .addQueryParameter("prop", "imageinfo")
            .addQueryParameter("iiprop", "url|size|mime|extmetadata")
            .addQueryParameter("format", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SoundVaultAndroid/1.0 (https://soundvault.app)")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val bodyStr = response.body?.string() ?: return emptyList()
            val root = JSONObject(bodyStr)
            val queryObj = root.optJSONObject("query") ?: return emptyList()
            val pages = queryObj.optJSONObject("pages") ?: return emptyList()

            val results = mutableListOf<SoundEffectEntity>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val page = pages.optJSONObject(key) ?: continue
                val rawTitle = page.optString("title", "")
                val infoArray = page.optJSONArray("imageinfo") ?: continue
                if (infoArray.length() == 0) continue
                val info = infoArray.getJSONObject(0)
                val audioUrl = info.optString("url", "")
                val mime = info.optString("mime", "").lowercase()
                val sizeBytes = info.optLong("size", 0L)

                if (audioUrl.isBlank() || sizeBytes > 18_000_000L) continue
                val format = when {
                    audioUrl.endsWith(".mp3", true) || mime.contains("mpeg") -> "MP3"
                    audioUrl.endsWith(".wav", true) || mime.contains("wav") -> "WAV"
                    audioUrl.endsWith(".ogg", true) || audioUrl.endsWith(".oga", true) || mime.contains("ogg") -> "OGG"
                    else -> continue
                }

                val cleanTitle = rawTitle
                    .removePrefix("File:")
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .trim()
                    .take(44)
                if (cleanTitle.isBlank()) continue

                val extMeta = info.optJSONObject("extmetadata")
                val rawDesc = extMeta
                    ?.optJSONObject("ImageDescription")
                    ?.optString("value", "")
                    ?.replace(Regex("<[^>]*>"), "")
                    ?.trim()
                    ?.take(100)
                    ?: "Wikimedia Commons audio effect"

                val inferredCategory = inferCategory(cleanTitle, categoryHint)
                results += SoundEffectEntity(
                    id = "wm_${page.optLong("pageid", abs(audioUrl.hashCode()).toLong())}",
                    title = cleanTitle,
                    description = rawDesc.ifBlank { "Global audio clip from Wikimedia Commons" },
                    category = inferredCategory,
                    sourceType = "WIKIMEDIA",
                    sourceUrl = audioUrl,
                    localFilePath = null,
                    fileSizeBytes = sizeBytes,
                    durationMs = 0L,
                    format = format,
                    isFavorite = false,
                    folderId = null,
                    colorIndex = abs(cleanTitle.hashCode()) % 8,
                )
            }
            return results
        }
    }

    private suspend fun searchInternetArchive(
        query: String,
        categoryHint: String,
    ): List<SoundEffectEntity> = coroutineScope {
        val encodedQuery = URLEncoder.encode(
            "($query) AND mediatype:(audio)",
            "UTF-8",
        )
        val searchUrl =
            "https://archive.org/advancedsearch.php?q=$encodedQuery&fl[]=identifier,title,description&sort[]=downloads+desc&rows=10&output=json"

        val request = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "SoundVaultAndroid/1.0")
            .build()

        val identifiers = okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@coroutineScope emptyList()
            val bodyStr = response.body?.string() ?: return@coroutineScope emptyList()
            val root = JSONObject(bodyStr)
            val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: return@coroutineScope emptyList()
            val list = mutableListOf<Triple<String, String, String>>()
            for (i in 0 until docs.length()) {
                val doc = docs.optJSONObject(i) ?: continue
                val id = doc.optString("identifier", "")
                val title = doc.optString("title", id).take(44)
                val desc = doc.optString("description", "").replace(Regex("<[^>]*>"), "").take(100)
                if (id.isNotBlank()) list += Triple(id, title, desc)
            }
            list
        }

        identifiers.take(6).map { (identifier, itemTitle, itemDesc) ->
            async {
                fetchArchiveAudioFiles(identifier, itemTitle, itemDesc, categoryHint)
            }
        }.awaitAll().flatten()
    }

    private fun fetchArchiveAudioFiles(
        identifier: String,
        itemTitle: String,
        itemDesc: String,
        categoryHint: String,
    ): List<SoundEffectEntity> {
        val metaUrl = "https://archive.org/metadata/$identifier/files"
        val request = Request.Builder()
            .url(metaUrl)
            .header("User-Agent", "SoundVaultAndroid/1.0")
            .build()

        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val bodyStr = response.body?.string() ?: return emptyList()
                val root = JSONObject(bodyStr)
                val files = root.optJSONArray("result") ?: return emptyList()

                val picked = mutableListOf<SoundEffectEntity>()
                for (i in 0 until files.length()) {
                    if (picked.size >= 2) break
                    val fileObj = files.optJSONObject(i) ?: continue
                    val name = fileObj.optString("name", "")
                    val formatRaw = fileObj.optString("format", "").lowercase()
                    val sizeBytes = fileObj.optString("size", "0").toLongOrNull() ?: 0L
                    val lengthSec = fileObj.optString("length", "0").toDoubleOrNull() ?: 0.0

                    val isPlayable = name.endsWith(".mp3", true) ||
                        name.endsWith(".ogg", true) ||
                        name.endsWith(".wav", true) ||
                        formatRaw.contains("mp3")
                    if (!isPlayable || sizeBytes > 16_000_000L || lengthSec > 45.0) continue

                    val encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    val downloadUrl = "https://archive.org/download/$identifier/$encodedName"
                    val ext = when {
                        name.endsWith(".wav", true) -> "WAV"
                        name.endsWith(".ogg", true) -> "OGG"
                        else -> "MP3"
                    }
                    val displayTitle = name
                        .substringAfterLast('/')
                        .substringBeforeLast('.')
                        .replace('_', ' ')
                        .replace('-', ' ')
                        .trim()
                        .ifBlank { itemTitle }
                        .take(42)

                    picked += SoundEffectEntity(
                        id = "ia_${identifier}_${abs(name.hashCode())}",
                        title = displayTitle,
                        description = itemDesc.ifBlank { "Internet Archive: $itemTitle" },
                        category = inferCategory("$displayTitle $itemTitle", categoryHint),
                        sourceType = "INTERNET_ARCHIVE",
                        sourceUrl = downloadUrl,
                        localFilePath = null,
                        fileSizeBytes = sizeBytes,
                        durationMs = (lengthSec * 1000).toLong(),
                        format = ext,
                        isFavorite = false,
                        folderId = null,
                        colorIndex = abs(displayTitle.hashCode()) % 8,
                    )
                }
                picked
            }
        }.getOrDefault(emptyList())
    }

    private fun inferCategory(text: String, hint: String): String {
        if (hint != "All") return hint
        val lower = text.lowercase()
        return when {
            lower.contains("anime") || lower.contains("nani") || lower.contains("baka") || lower.contains("senpai") -> "Anime & Manga"
            lower.contains("coin") || lower.contains("8bit") || lower.contains("game") || lower.contains("mario") || lower.contains("victory") -> "Games"
            lower.contains("tiktok") || lower.contains("vine") || lower.contains("rizz") || lower.contains("skibidi") -> "TikTok Trends"
            lower.contains("applause") || lower.contains("bruh") || lower.contains("sad") || lower.contains("laugh") || lower.contains("oof") -> "Reactions"
            lower.contains("drum") || lower.contains("piano") || lower.contains("guitar") || lower.contains("scratch") -> "Music"
            lower.contains("fart") || lower.contains("prank") || lower.contains("siren") || lower.contains("doorbell") -> "Pranks"
            lower.contains("movie") || lower.contains("horror") || lower.contains("suspense") || lower.contains("dramatic") -> "Movies & TV"
            lower.contains("whistle") || lower.contains("goal") || lower.contains("stadium") -> "Sports"
            lower.contains("laser") || lower.contains("boom") || lower.contains("thunder") || lower.contains("glass") || lower.contains("bell") -> "Sound Effects"
            else -> "Memes"
        }
    }
}
