package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BuiltInSoundPack
import com.example.data.model.SoundEffectEntity
import com.example.ui.SoundVaultUiState
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.categoryIcon
import com.example.ui.components.folderAccentColor
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.SoundVaultTheme
import com.example.ui.theme.StudioOfflineGreen

@Composable
fun ExploreLibraryScreen(
    state: SoundVaultUiState,
    onSearchQueryChange: (String) -> Unit,
    onTriggerInternetSearch: () -> Unit,
    onSelectCategory: (String) -> Unit,
    onToggleOfflineOnly: () -> Unit,
    onPlayOrStopSound: (SoundEffectEntity) -> Unit,
    onStopSound: (String) -> Unit,
    onToggleFavorite: (SoundEffectEntity) -> Unit,
    onDownloadOffline: (SoundEffectEntity) -> Unit,
    onRemoveOfflineCache: (SoundEffectEntity) -> Unit,
    onOpenStorageSheet: () -> Unit,
    onRequestUploadSound: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current

    val filteredSounds = remember(
        state.allLibrarySounds,
        state.searchQuery,
        state.selectedLibraryCategory,
        state.offlineOnlyFilter,
    ) {
        val q = state.searchQuery.trim().lowercase()
        state.allLibrarySounds.filter { sound ->
            val matchesCategory = state.selectedLibraryCategory == "All" ||
                sound.category.equals(state.selectedLibraryCategory, ignoreCase = true)
            val matchesOffline = !state.offlineOnlyFilter || sound.isOfflineAvailable
            val matchesQuery = q.isBlank() ||
                sound.title.lowercase().contains(q) ||
                sound.description.lowercase().contains(q) ||
                sound.category.lowercase().contains(q)
            matchesCategory && matchesOffline && matchesQuery
        }
    }

    val categoryCounts = remember(state.allLibrarySounds) {
        state.allLibrarySounds.groupingBy { it.category }.eachCount()
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter)
                .testTag("explore_library_grid"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Hero Studio Banner
            item(span = { GridItemSpan(maxLineSpan) }) {
                ExploreHeroBanner(
                    totalCount = state.allLibrarySounds.size,
                    offlineCount = state.storageStats.totalCachedCount,
                    onOpenStorageSheet = onOpenStorageSheet,
                    onRequestUploadSound = onRequestUploadSound,
                )
            }

            // Search Bar + Internet Search Trigger
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                "Search Myinstants & offline sounds...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search sounds",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSearchQueryChange("") },
                                        modifier = Modifier.testTag("clear_search_button"),
                                    ) {
                                        Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onTriggerInternetSearch()
                                    },
                                    modifier = Modifier.testTag("search_web_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Public,
                                        contentDescription = "Search Myinstants",
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                onTriggerInternetSearch()
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_search_input"),
                    )

                    if (state.isSearchingInternet) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp)),
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }

                    state.internetStatusMessage?.let { status ->
                        Text(
                            text = status,
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            // Categorized Library Folders Strip
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "CATEGORIZED FOLDERS",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilterChip(
                            selected = state.offlineOnlyFilter,
                            onClick = onToggleOfflineOnly,
                            label = { Text("Offline Only") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.OfflinePin,
                                    contentDescription = null,
                                    tint = if (state.offlineOnlyFilter) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("offline_only_filter_chip"),
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(BuiltInSoundPack.libraryCategories) { category ->
                            val isSelected = state.selectedLibraryCategory == category
                            val count = if (category == "All") {
                                state.allLibrarySounds.size
                            } else {
                                categoryCounts[category] ?: 0
                            }
                            CategoryFolderCard(
                                category = category,
                                count = count,
                                isSelected = isSelected,
                                onClick = { onSelectCategory(category) },
                            )
                        }
                    }
                }
            }

            // Section Title
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.selectedLibraryCategory == "All") {
                            "All Instant Buttons (${filteredSounds.size})"
                        } else {
                            "${state.selectedLibraryCategory} (${filteredSounds.size})"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.searchQuery.isNotBlank()) {
                        Text(
                            text = "Tap globe to search web",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            if (filteredSounds.isEmpty() && !state.isSearchingInternet) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "No matching sounds cached locally",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Search Myinstants & global audio archives to stream or save new instant buttons offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onTriggerInternetSearch,
                                modifier = Modifier.testTag("empty_search_web_button"),
                            ) {
                                Text("Search Myinstants")
                            }
                        }
                    }
                }
            }

            items(
                items = filteredSounds,
                key = { it.id },
            ) { sound ->
                val isPlaying = state.activePlayingIds.contains(sound.id)
                val isDownloading = state.downloadingIds.contains(sound.id)

                LibrarySquarePad(
                    sound = sound,
                    isPlaying = isPlaying,
                    isDownloading = isDownloading,
                    onPlayOrStop = {
                        if (isPlaying) onStopSound(sound.id) else onPlayOrStopSound(sound)
                    },
                    onToggleFavorite = { onToggleFavorite(sound) },
                    onDownloadOffline = { onDownloadOffline(sound) },
                    onRemoveOfflineCache = { onRemoveOfflineCache(sound) },
                )
            }
        }
    }
}

@Composable
private fun ExploreHeroBanner(
    totalCount: Int,
    offlineCount: Int,
    onOpenStorageSheet: () -> Unit,
    onRequestUploadSound: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(126.dp)
            .clip(MaterialTheme.shapes.large),
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_soundboard_hero_1796241498133),
            contentDescription = "SoundVault global studio hardware sampler banner",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xE60E1017),
                            Color(0x990E1017),
                            Color(0x4D0E1017),
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = "MYINSTANTS + VAULT",
                        style = MonoTelemetryStyle,
                        color = Color(0xFF00E5FF),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onRequestUploadSound)
                            .testTag("library_upload_sound_button"),
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Upload custom sound",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Upload",
                                style = MonoTelemetryStyle,
                                color = Color.White,
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenStorageSheet),
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Storage,
                                contentDescription = "Open storage manager",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "$offlineCount Offline",
                                style = MonoTelemetryStyle,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            Column {
                Text(
                    text = "Explore Sound Effects",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                Text(
                    text = "$totalCount instant buttons • Tap heart to save offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun CategoryFolderCard(
    category: String,
    count: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val colorIndex = remember(category) { kotlin.math.abs(category.hashCode()) % 8 }
    val accent = if (category == "All") MaterialTheme.colorScheme.primary else folderAccentColor(colorIndex)

    Surface(
        modifier = Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("library_category_${category.lowercase().replace(" ", "_")}"),
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = categoryIcon(category),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column {
                Text(
                    text = category,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$count",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LibrarySquarePad(
    sound: SoundEffectEntity,
    isPlaying: Boolean,
    isDownloading: Boolean,
    onPlayOrStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownloadOffline: () -> Unit,
    onRemoveOfflineCache: () -> Unit,
) {
    val accent = folderAccentColor(sound.colorIndex)
    val gradientBg = Brush.verticalGradient(
        colors = if (isPlaying) {
            listOf(accent.copy(alpha = 0.34f), MaterialTheme.colorScheme.surfaceContainerHigh)
        } else {
            listOf(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.surfaceContainerLow)
        },
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onPlayOrStop)
            .testTag("library_sound_${sound.id}"),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        border = BorderStroke(
            width = if (isPlaying) 2.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.38f),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(gradientBg)
                .padding(10.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top Row: Offline Cache Icon & Favorite Heart
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else if (sound.isOfflineAvailable) {
                        Icon(
                            imageVector = if (sound.sourceType == "BUILT_IN") {
                                Icons.Rounded.OfflinePin
                            } else {
                                Icons.Rounded.DeleteSweep
                            },
                            contentDescription = "Offline ready",
                            tint = StudioOfflineGreen,
                            modifier = Modifier
                                .size(18.dp)
                                .let { mod ->
                                    if (sound.sourceType != "BUILT_IN") {
                                        mod.clickable(onClick = onRemoveOfflineCache)
                                    } else mod
                                }
                                .testTag("offline_ready_${sound.id}"),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Download ${sound.title} offline",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable(onClick = onDownloadOffline)
                                .testTag("download_offline_${sound.id}"),
                        )
                    }

                    Icon(
                        imageVector = if (sound.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (sound.isFavorite) {
                            "Remove ${sound.title} from Soundboard"
                        } else {
                            "Favorite ${sound.title} to Soundboard"
                        },
                        tint = if (sound.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable(onClick = onToggleFavorite)
                            .testTag("favorite_toggle_${sound.id}"),
                    )
                }

                // Center 3D Tactile Myinstants-Style Play Dome
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent,
                                    accent.copy(alpha = 0.72f),
                                ),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .testTag("library_play_${sound.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isPlaying) {
                        AnimatedEqualizerBars(color = Color.White, maxHeight = 16.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${sound.title}",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                // Bottom Title & Source Tag
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = sound.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sourceLabel = when (sound.sourceType) {
                        "BUILT_IN" -> "Offline"
                        "MYINSTANTS" -> "Myinstants"
                        "INTERNET_ARCHIVE" -> "Archive"
                        "USER_UPLOAD", "USER_UPLOAD_URL" -> "Uploaded"
                        else -> "Web"
                    }
                    Text(
                        text = sourceLabel,
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ExploreLibraryScreenPreview() {
    val sampleSounds = listOf(
        SoundEffectEntity(
            id = "mi_1",
            title = "Vine Boom",
            description = "Myinstants instant button • Memes",
            category = "Memes",
            sourceType = "MYINSTANTS",
            sourceUrl = "https://www.myinstants.com/media/sounds/vine-boom.mp3",
            format = "MP3",
            colorIndex = 0,
        ),
        SoundEffectEntity(
            id = "mi_2",
            title = "MLG Airhorn",
            description = "Classic viral stadium brass horn blast",
            category = "Trending & Viral",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/airhorn.wav",
            fileSizeBytes = 48_000,
            durationMs = 1150,
            format = "WAV",
            isFavorite = true,
            colorIndex = 2,
        ),
        SoundEffectEntity(
            id = "mi_3",
            title = "8-Bit Coin",
            description = "Retro coin chime",
            category = "Games",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/coin.wav",
            fileSizeBytes = 24_000,
            durationMs = 550,
            format = "WAV",
            isFavorite = true,
            colorIndex = 1,
        ),
    )
    SoundVaultTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ExploreLibraryScreen(
                state = SoundVaultUiState(
                    isInitializing = false,
                    allLibrarySounds = sampleSounds,
                ),
                onSearchQueryChange = {},
                onTriggerInternetSearch = {},
                onSelectCategory = {},
                onToggleOfflineOnly = {},
                onPlayOrStopSound = {},
                onStopSound = {},
                onToggleFavorite = {},
                onDownloadOffline = {},
                onRemoveOfflineCache = {},
                onOpenStorageSheet = {},
                onRequestUploadSound = {},
            )
        }
    }
}
