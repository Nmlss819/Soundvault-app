package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.data.local.BuiltInSoundPack
import com.example.data.model.SoundEffectEntity
import com.example.ui.SoundVaultUiState
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.categoryIcon
import com.example.ui.components.folderAccentColor
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.SoundVaultTheme
import com.example.ui.theme.StudioOfflineGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreLibraryScreen(
    state: SoundVaultUiState,
    onSearchQueryChange: (String) -> Unit,
    onTriggerInternetSearch: () -> Unit,
    onRefreshFeed: () -> Unit,
    onLoadMore: () -> Unit,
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
    val filteredSounds = state.filteredLibrarySounds
    val categoryCounts = state.libraryCategoryCounts

    PullToRefreshBox(
        isRefreshing = state.isRefreshingFeed,
        onRefresh = onRefreshFeed,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter)
                .testTag("explore_library_grid"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Compact Header Row
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Viral Library",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${state.allLibrarySounds.size} Myinstants by virality • Pull down to refresh",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onRequestUploadSound)
                                .testTag("library_upload_sound_button"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = "Upload custom sound",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text("Upload", style = MonoTelemetryStyle, color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onOpenStorageSheet),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Storage,
                                    contentDescription = "Open storage manager",
                                    tint = StudioOfflineGreen,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "${state.storageStats.totalCachedCount}",
                                    style = MonoTelemetryStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // Search Bar
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                "Search ${state.allLibrarySounds.size} sounds...",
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

            // Sleek Single-Row Category Pills
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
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
                    items(BuiltInSoundPack.libraryCategories, key = { it }) { category ->
                        val isSelected = state.selectedLibraryCategory == category
                        val count = if (category == "All") {
                            state.allLibrarySounds.size
                        } else {
                            categoryCounts[category] ?: 0
                        }
                        CategoryPillChip(
                            category = category,
                            count = count,
                            isSelected = isSelected,
                            onClick = { onSelectCategory(category) },
                        )
                    }
                }
            }

            // Results Count Line
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = if (state.selectedLibraryCategory == "All") {
                        "Showing ${filteredSounds.size} of ${state.filteredLibraryTotalCount} sounds"
                    } else {
                        "${state.selectedLibraryCategory}: ${filteredSounds.size} of ${state.filteredLibraryTotalCount}"
                    },
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                                modifier = Modifier.size(36.dp),
                            )
                            Text("No local matches", style = MaterialTheme.typography.titleMedium)
                            Button(
                                onClick = onTriggerInternetSearch,
                                modifier = Modifier.testTag("empty_search_web_button"),
                            ) {
                                Text("Search Myinstants Online")
                            }
                        }
                    }
                }
            }

            items(
                items = filteredSounds,
                key = { it.id },
                contentType = { "library_pad" },
            ) { sound ->
                val isPlaying = state.activePlayingIds.contains(sound.id)
                val isDownloading = state.downloadingIds.contains(sound.id)

                LibrarySquarePad(
                    sound = sound,
                    isPlaying = isPlaying,
                    isPaused = isPlaying && state.isPlaybackPaused,
                    isDownloading = isDownloading,
                    onPlayOrStop = {
                        if (isPlaying && !state.isPlaybackPaused) onStopSound(sound.id) else onPlayOrStopSound(sound)
                    },
                    onToggleFavorite = { onToggleFavorite(sound) },
                    onDownloadOffline = { onDownloadOffline(sound) },
                    onRemoveOfflineCache = { onRemoveOfflineCache(sound) },
                )
            }

            if (state.canLoadMoreLibrary) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FilledTonalButton(
                        onClick = onLoadMore,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("load_more_library_button"),
                    ) {
                        Text("Load More Sounds (${state.filteredLibraryTotalCount - filteredSounds.size} remaining)")
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPillChip(
    category: String,
    count: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val colorIndex = remember(category) { kotlin.math.abs(category.hashCode()) % 8 }
    val accent = if (category == "All") MaterialTheme.colorScheme.primary else folderAccentColor(colorIndex)

    FilterChip(
        selected = isSelected,
        onClick = onClick,
        leadingIcon = {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
        },
        label = { Text("$category ($count)") },
        modifier = Modifier.testTag("library_category_${category.lowercase().replace(" ", "_")}"),
    )
}

@Composable
private fun LibrarySquarePad(
    sound: SoundEffectEntity,
    isPlaying: Boolean,
    isPaused: Boolean,
    isDownloading: Boolean,
    onPlayOrStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownloadOffline: () -> Unit,
    onRemoveOfflineCache: () -> Unit,
) {
    val accent = folderAccentColor(sound.colorIndex)
    val cardColor = if (isPlaying) {
        accent.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onPlayOrStop)
            .testTag("library_sound_${sound.id}"),
        shape = MaterialTheme.shapes.medium,
        color = cardColor,
        border = BorderStroke(
            width = if (isPlaying) 2.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.34f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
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

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .testTag("library_play_${sound.id}"),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isPaused -> Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Paused ${sound.title}",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                    isPlaying -> AnimatedEqualizerBars(color = Color.White, maxHeight = 16.dp)
                    else -> Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${sound.title}",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Text(
                text = sound.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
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
    )
    SoundVaultTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ExploreLibraryScreen(
                state = SoundVaultUiState(
                    isInitializing = false,
                    allLibrarySounds = sampleSounds,
                    filteredLibrarySounds = sampleSounds,
                    filteredLibraryTotalCount = sampleSounds.size,
                ),
                onSearchQueryChange = {},
                onTriggerInternetSearch = {},
                onRefreshFeed = {},
                onLoadMore = {},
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
