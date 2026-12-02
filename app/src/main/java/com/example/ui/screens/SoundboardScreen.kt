package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.local.BuiltInSoundPack
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import com.example.ui.SoundVaultUiState
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.folderAccentColor
import com.example.ui.components.folderIconForKey
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.FolderPaletteColors
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.SoundVaultTheme
import com.example.ui.theme.StudioOfflineGreen
import kotlin.math.roundToInt

private data class ActiveDragState(
    val sound: SoundEffectEntity,
    val pointerRootPosition: Offset,
    val cardTopLeftInRoot: Offset,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundboardScreen(
    state: SoundVaultUiState,
    onPlayOrStopSound: (SoundEffectEntity) -> Unit,
    onStopAll: () -> Unit,
    onToggleFavorite: (SoundEffectEntity) -> Unit,
    onMoveSoundToFolder: (SoundEffectEntity, String?, String) -> Unit,
    onSelectFolderFilter: (String) -> Unit,
    onCreateFolder: (String, String, Int) -> Unit,
    onDeleteFolder: (SoundFolderEntity) -> Unit,
    onDownloadOffline: (SoundEffectEntity) -> Unit,
    onSetPitchRate: (Float) -> Unit,
    onToggleLoopMode: () -> Unit,
    onToggleOverlapMode: () -> Unit,
    onToggleDarkTheme: () -> Unit,
    onOpenStorageSheet: () -> Unit,
    onOpenAccountSheet: () -> Unit,
    onRequestUploadSound: () -> Unit,
    onNavigateToExplore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    // Drag-and-Drop tracking state
    var rootTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }
    val folderBoundsInRoot = remember { mutableStateMapOf<String, Rect>() }
    var activeDrag by remember { mutableStateOf<ActiveDragState?>(null) }
    var lastHoveredFolderId by remember { mutableStateOf<String?>(null) }

    val hoveredFolderId = remember(activeDrag, folderBoundsInRoot.toMap()) {
        val pointer = activeDrag?.pointerRootPosition ?: return@remember null
        folderBoundsInRoot.entries.firstOrNull { (_, rect) -> rect.contains(pointer) }?.key
    }

    if (hoveredFolderId != lastHoveredFolderId) {
        if (hoveredFolderId != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastHoveredFolderId = hoveredFolderId
    }

    val filteredFavorites = remember(state.favoriteSounds, state.selectedFolderFilter) {
        when (state.selectedFolderFilter) {
            SoundVaultUiState.FOLDER_ALL -> state.favoriteSounds
            SoundVaultUiState.FOLDER_UNSORTED -> state.favoriteSounds.filter { it.folderId == null }
            else -> state.favoriteSounds.filter { it.folderId == state.selectedFolderFilter }
        }
    }

    val folderCounts = remember(state.favoriteSounds) {
        state.favoriteSounds.groupBy { it.folderId }.mapValues { it.value.size }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootTopLeftInRoot = coords.positionInRoot()
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter),
        ) {
            // Top Studio Console Header
            SoundboardHeader(
                state = state,
                onStopAll = onStopAll,
                onToggleDarkTheme = onToggleDarkTheme,
                onOpenStorageSheet = onOpenStorageSheet,
                onOpenAccountSheet = onOpenAccountSheet,
            )

            // Drag & Drop Custom Folders Dock
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (activeDrag != null) 1.5.dp else 1.dp,
                    color = if (activeDrag != null) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (activeDrag != null) "DROP ON A FOLDER TO ORGANIZE" else "CUSTOM FOLDERS • LONG-PRESS PAD TO DRAG",
                                style = MonoTelemetryStyle,
                                color = if (activeDrag != null) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = { showCreateFolderDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("new_folder_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "Create custom folder",
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val unsortedCount = folderCounts[null] ?: 0

                    if (activeDrag != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.folders.forEach { folder ->
                                val count = folderCounts[folder.id] ?: 0
                                val isSelected = state.selectedFolderFilter == folder.id
                                val isDropHovered = hoveredFolderId == folder.id
                                val accent = folderAccentColor(folder.colorIndex)

                                FolderDropTargetChip(
                                    folder = folder,
                                    count = count,
                                    accentColor = accent,
                                    isSelected = isSelected,
                                    isDraggingActive = true,
                                    isHoveredForDrop = isDropHovered,
                                    onClick = { onSelectFolderFilter(folder.id) },
                                    onDelete = null,
                                    onBoundsChanged = { rect ->
                                        folderBoundsInRoot[folder.id] = rect
                                    },
                                )
                            }

                            val isUnsortedHovered = hoveredFolderId == SoundVaultUiState.FOLDER_UNSORTED
                            val unsortedScale by animateFloatAsState(
                                targetValue = if (isUnsortedHovered) 1.08f else 1.0f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "unsortedScale",
                            )
                            FilterChip(
                                selected = state.selectedFolderFilter == SoundVaultUiState.FOLDER_UNSORTED,
                                onClick = { onSelectFolderFilter(SoundVaultUiState.FOLDER_UNSORTED) },
                                label = { Text("Unsorted ($unsortedCount)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = if (isUnsortedHovered) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                ),
                                modifier = Modifier
                                    .scale(unsortedScale)
                                    .onGloballyPositioned { coords ->
                                        folderBoundsInRoot[SoundVaultUiState.FOLDER_UNSORTED] = coords.boundsInRoot()
                                    }
                                    .testTag("folder_chip_unsorted"),
                            )
                        }
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item {
                                val isAllSelected = state.selectedFolderFilter == SoundVaultUiState.FOLDER_ALL
                                FilterChip(
                                    selected = isAllSelected,
                                    onClick = { onSelectFolderFilter(SoundVaultUiState.FOLDER_ALL) },
                                    label = { Text("All (${state.favoriteSounds.size})") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.AllInclusive,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    modifier = Modifier.testTag("folder_chip_all"),
                                )
                            }

                            items(state.folders, key = { it.id }) { folder ->
                                val count = folderCounts[folder.id] ?: 0
                                val isSelected = state.selectedFolderFilter == folder.id
                                val accent = folderAccentColor(folder.colorIndex)

                                FolderDropTargetChip(
                                    folder = folder,
                                    count = count,
                                    accentColor = accent,
                                    isSelected = isSelected,
                                    isDraggingActive = false,
                                    isHoveredForDrop = false,
                                    onClick = { onSelectFolderFilter(folder.id) },
                                    onDelete = if (!folder.isSystemDefault) {
                                        { onDeleteFolder(folder) }
                                    } else null,
                                    onBoundsChanged = { rect ->
                                        folderBoundsInRoot[folder.id] = rect
                                    },
                                )
                            }

                            if (unsortedCount > 0) {
                                item {
                                    FilterChip(
                                        selected = state.selectedFolderFilter == SoundVaultUiState.FOLDER_UNSORTED,
                                        onClick = { onSelectFolderFilter(SoundVaultUiState.FOLDER_UNSORTED) },
                                        label = { Text("Unsorted ($unsortedCount)") },
                                        modifier = Modifier
                                            .onGloballyPositioned { coords ->
                                                folderBoundsInRoot[SoundVaultUiState.FOLDER_UNSORTED] = coords.boundsInRoot()
                                            }
                                            .testTag("folder_chip_unsorted"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Hardware Playback Controls Row (Pitch, Loop, Polyphony, Upload)
            HardwareControlsStrip(
                pitchRate = state.pitchRate,
                loopMode = state.loopMode,
                overlapMode = state.overlapMode,
                onCyclePitch = {
                    val next = when {
                        state.pitchRate < 0.85f -> 1.0f
                        state.pitchRate < 1.15f -> 1.25f
                        else -> 0.75f
                    }
                    onSetPitchRate(next)
                },
                onToggleLoop = onToggleLoopMode,
                onToggleOverlap = onToggleOverlapMode,
                onRequestUploadSound = onRequestUploadSound,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Soundboard Pads Grid
            if (filteredFavorites.isEmpty()) {
                EmptySoundboardPlaceholder(
                    hasAnyFavorites = state.favoriteSounds.isNotEmpty(),
                    onShowAll = { onSelectFolderFilter(SoundVaultUiState.FOLDER_ALL) },
                    onExploreLibrary = onNavigateToExplore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    items(
                        items = filteredFavorites,
                        key = { it.id },
                    ) { sound ->
                        val isPlaying = state.activePlayingIds.contains(sound.id)
                        val isDownloading = state.downloadingIds.contains(sound.id)
                        val isBeingDragged = activeDrag?.sound?.id == sound.id
                        val folderName = state.folders.find { it.id == sound.folderId }?.name

                        SoundPadCard(
                            sound = sound,
                            folderName = folderName,
                            folders = state.folders,
                            isPlaying = isPlaying,
                            isDownloading = isDownloading,
                            isGhostHidden = isBeingDragged,
                            onTap = { onPlayOrStopSound(sound) },
                            onToggleFavorite = { onToggleFavorite(sound) },
                            onDownloadOffline = { onDownloadOffline(sound) },
                            onAssignFolder = { folderId, name ->
                                onMoveSoundToFolder(sound, folderId, name)
                            },
                            onDragStart = { cardTopLeft, pointerRoot ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                activeDrag = ActiveDragState(
                                    sound = sound,
                                    pointerRootPosition = pointerRoot,
                                    cardTopLeftInRoot = cardTopLeft,
                                )
                            },
                            onDragMove = { pointerRoot ->
                                activeDrag = activeDrag?.copy(pointerRootPosition = pointerRoot)
                            },
                            onDragEnd = {
                                val dragged = activeDrag
                                val dropId = hoveredFolderId
                                activeDrag = null
                                if (dragged != null && dropId != null) {
                                    val targetName = if (dropId == SoundVaultUiState.FOLDER_UNSORTED) {
                                        "Unsorted"
                                    } else {
                                        state.folders.find { it.id == dropId }?.name ?: "Folder"
                                    }
                                    onMoveSoundToFolder(dragged.sound, dropId, targetName)
                                }
                            },
                        )
                    }

                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }

        // Floating Dragged Pad Ghost Overlay
        activeDrag?.let { drag ->
            val relativeOffset = drag.pointerRootPosition - rootTopLeftInRoot
            val accent = folderAccentColor(drag.sound.colorIndex)
            Surface(
                modifier = Modifier
                    .zIndex(50f)
                    .offset {
                        IntOffset(
                            x = (relativeOffset.x - 160).roundToInt(),
                            y = (relativeOffset.y - 110).roundToInt(),
                        )
                    }
                    .width(164.dp)
                    .scale(1.06f),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 12.dp,
                shadowElevation = 18.dp,
                border = BorderStroke(2.dp, accent),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = drag.sound.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    val targetLabel = when (hoveredFolderId) {
                        null -> "Drag over a folder..."
                        SoundVaultUiState.FOLDER_UNSORTED -> "Drop -> Unsorted"
                        else -> "Drop -> ${state.folders.find { it.id == hoveredFolderId }?.name ?: "Folder"}"
                    }
                    Text(
                        text = targetLabel,
                        style = MonoTelemetryStyle,
                        color = if (hoveredFolderId != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onCreate = { name, iconKey, colorIdx ->
                onCreateFolder(name, iconKey, colorIdx)
                showCreateFolderDialog = false
            },
        )
    }
}

@Composable
private fun SoundboardHeader(
    state: SoundVaultUiState,
    onStopAll: () -> Unit,
    onToggleDarkTheme: () -> Unit,
    onOpenStorageSheet: () -> Unit,
    onOpenAccountSheet: () -> Unit,
) {
    val activeCount = state.activePlayingIds.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "SoundVault",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (state.pcLinkState.isRunning && state.pcLinkState.mixMainMenuSfxToPc) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = StudioOfflineGreen.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("soundboard_pc_vc_badge"),
                    ) {
                        Text(
                            text = "PC VC LIVE",
                            style = MonoTelemetryStyle,
                            color = StudioOfflineGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            val accountTag = if (state.currentUser != null) "Cloud Synced" else "Guest Local"
            Text(
                text = "${state.storageStats.favoriteOfflineCount}/${state.storageStats.favoriteCount} offline • $accountTag",
                style = MonoTelemetryStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onOpenAccountSheet,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("account_status_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = if (state.currentUser != null) "Manage signed in account" else "Sign in or manage account",
                    tint = if (state.currentUser != null) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FilledTonalIconButton(
                onClick = onOpenStorageSheet,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("open_storage_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = "Manage offline storage",
                )
            }

            IconButton(
                onClick = onToggleDarkTheme,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("toggle_theme_button"),
            ) {
                Icon(
                    imageVector = if (state.isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "Switch studio theme",
                )
            }

            FilledTonalButton(
                onClick = onStopAll,
                enabled = activeCount > 0,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (activeCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (activeCount > 0) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("stop_all_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "Stop all playing sounds",
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop")
            }
        }
    }
}

@Composable
private fun FolderDropTargetChip(
    folder: SoundFolderEntity,
    count: Int,
    accentColor: Color,
    isSelected: Boolean,
    isDraggingActive: Boolean,
    isHoveredForDrop: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
    onBoundsChanged: (Rect) -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isHoveredForDrop) 1.09f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dropScale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            isHoveredForDrop -> accentColor.copy(alpha = 0.28f)
            isSelected -> accentColor.copy(alpha = 0.18f)
            isDraggingActive -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainer
        },
        label = "dropBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isHoveredForDrop -> accentColor
            isSelected -> accentColor.copy(alpha = 0.85f)
            isDraggingActive -> accentColor.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "dropBorder",
    )

    Surface(
        modifier = Modifier
            .scale(scale)
            .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("folder_drop_${folder.id}"),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (isHoveredForDrop || isSelected) 1.5.dp else 1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = folderIconForKey(folder.iconKey),
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "${folder.name} ($count)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (isSelected && onDelete != null && !isDraggingActive) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Delete folder ${folder.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onDelete),
                )
            }
        }
    }
}

@Composable
private fun HardwareControlsStrip(
    pitchRate: Float,
    loopMode: Boolean,
    overlapMode: Boolean,
    onCyclePitch: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleOverlap: () -> Unit,
    onRequestUploadSound: () -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            AssistChip(
                onClick = onRequestUploadSound,
                label = { Text("Upload", style = MonoTelemetryStyle) },
                leadingIcon = {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("upload_sound_button"),
            )
        }
        item {
            AssistChip(
                onClick = onCyclePitch,
                label = { Text("Pitch ${pitchRate}x", style = MonoTelemetryStyle) },
                leadingIcon = {
                    Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("pitch_toggle_chip"),
            )
        }
        item {
            FilterChip(
                selected = loopMode,
                onClick = onToggleLoop,
                label = { Text("Loop", style = MonoTelemetryStyle) },
                leadingIcon = {
                    Icon(Icons.Rounded.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("loop_toggle_chip"),
            )
        }
        item {
            FilterChip(
                selected = overlapMode,
                onClick = onToggleOverlap,
                label = { Text(if (overlapMode) "Poly" else "Solo", style = MonoTelemetryStyle) },
                leadingIcon = {
                    Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("poly_toggle_chip"),
            )
        }
    }
}

@Composable
private fun SoundPadCard(
    sound: SoundEffectEntity,
    folderName: String?,
    folders: List<SoundFolderEntity>,
    isPlaying: Boolean,
    isDownloading: Boolean,
    isGhostHidden: Boolean,
    onTap: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownloadOffline: () -> Unit,
    onAssignFolder: (String?, String) -> Unit,
    onDragStart: (Offset, Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    val accent = folderAccentColor(sound.colorIndex)
    var cardPositionInRoot by remember { mutableStateOf(Offset.Zero) }
    var showMoveMenu by remember { mutableStateOf(false) }

    val padScale by animateFloatAsState(
        targetValue = if (isPlaying) 0.96f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "padScale",
    )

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
            .scale(padScale)
            .alpha(if (isGhostHidden) 0.3f else 1f)
            .onGloballyPositioned { coords ->
                cardPositionInRoot = coords.positionInRoot()
            }
            .pointerInput(sound.id) {
                var currentPointerRoot = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { localOffset ->
                        currentPointerRoot = cardPositionInRoot + localOffset
                        onDragStart(cardPositionInRoot, currentPointerRoot)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentPointerRoot += dragAmount
                        onDragMove(currentPointerRoot)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                )
            }
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onTap)
            .testTag("sound_pad_${sound.id}"),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        border = BorderStroke(
            width = if (isPlaying) 2.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.42f),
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
                // Top Row: Offline Status + Move Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isPlaying) accent else accent.copy(alpha = 0.6f)),
                        )
                        if (isDownloading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = accent,
                            )
                        } else if (sound.isOfflineAvailable) {
                            Icon(
                                imageVector = Icons.Rounded.OfflinePin,
                                contentDescription = "Offline ready",
                                tint = StudioOfflineGreen,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = "Tap to cache offline",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable(onClick = onDownloadOffline),
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showMoveMenu = true },
                            modifier = Modifier
                                .size(28.dp)
                                .testTag("pad_menu_${sound.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                                contentDescription = "Assign ${sound.title} to folder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = showMoveMenu,
                            onDismissRequest = { showMoveMenu = false },
                        ) {
                            folders.forEach { folder ->
                                DropdownMenuItem(
                                    text = { Text("Move to ${folder.name}") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = folderIconForKey(folder.iconKey),
                                            contentDescription = null,
                                            tint = folderAccentColor(folder.colorIndex),
                                        )
                                    },
                                    onClick = {
                                        showMoveMenu = false
                                        onAssignFolder(folder.id, folder.name)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Move to Unsorted") },
                                onClick = {
                                    showMoveMenu = false
                                    onAssignFolder(null, "Unsorted")
                                },
                            )
                            if (!sound.isOfflineAvailable && sound.sourceUrl.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Download Offline") },
                                    leadingIcon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null) },
                                    onClick = {
                                        showMoveMenu = false
                                        onDownloadOffline()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Remove from Soundboard") },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    showMoveMenu = false
                                    onToggleFavorite()
                                },
                            )
                        }
                    }
                }

                // Center Tactile Play Button Dome
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent,
                                    accent.copy(alpha = 0.72f),
                                ),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isPlaying) {
                        AnimatedEqualizerBars(color = Color.White, maxHeight = 16.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play ${sound.title}",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                // Bottom Pad Title & Format Tag
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = sound.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = folderName ?: sound.format,
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptySoundboardPlaceholder(
    hasAnyFavorites: Boolean,
    onShowAll: () -> Unit,
    onExploreLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = if (hasAnyFavorites) "This Folder Is Empty" else "Your Soundboard Is Empty",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (hasAnyFavorites) {
                "Long-press and drag favorite pads from 'All' onto this folder chip to organize them here."
            } else {
                "Explore the Global Library to favorite internet and built-in sounds for instant offline playback."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = if (hasAnyFavorites) onShowAll else onExploreLibrary,
            modifier = Modifier.testTag("empty_soundboard_action"),
        ) {
            Text(if (hasAnyFavorites) "Show All Pads" else "Browse Global Library")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, Int) -> Unit,
) {
    var folderName by remember { mutableStateOf("") }
    var selectedIconKey by remember { mutableStateOf("bolt") }
    var selectedColorIdx by remember { mutableIntStateOf(0) }

    val iconOptions = listOf("bolt", "laugh", "gamepad", "rocket", "music", "star", "fire", "nature", "alert")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Custom Folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it.take(24) },
                    label = { Text("Folder Name") },
                    placeholder = { Text("e.g. Stream Alerts, Boss Fight") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("folder_name_input"),
                )

                Text("Accent Color", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FolderPaletteColors.forEachIndexed { index, color ->
                        val selected = selectedColorIdx == index
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 3.dp else 0.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { selectedColorIdx = index },
                        )
                    }
                }

                Text("Folder Icon", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    iconOptions.forEach { key ->
                        val selected = selectedIconKey == key
                        Surface(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedIconKey = key },
                            color = if (selected) {
                                FolderPaletteColors[selectedColorIdx].copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) FolderPaletteColors[selectedColorIdx] else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = folderIconForKey(key),
                                    contentDescription = key,
                                    tint = if (selected) FolderPaletteColors[selectedColorIdx] else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(folderName, selectedIconKey, selectedColorIdx) },
                enabled = folderName.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_folder_button"),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun SoundboardScreenPreview() {
    val sampleFolders = BuiltInSoundPack.defaultFolders
    val sampleSounds = listOf(
        SoundEffectEntity(
            id = "preview_1",
            title = "MLG Airhorn",
            description = "Viral stadium brass horn",
            category = "Memes",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/airhorn.wav",
            fileSizeBytes = 48_000,
            durationMs = 1150,
            format = "WAV",
            isFavorite = true,
            folderId = "folder_memes",
            colorIndex = 0,
        ),
        SoundEffectEntity(
            id = "preview_2",
            title = "Vine Boom Sub",
            description = "Deep bass shockwave",
            category = "Trending & Viral",
            sourceType = "MYINSTANTS",
            sourceUrl = "https://www.myinstants.com/media/sounds/vine-boom.mp3",
            localFilePath = "/tmp/vine.mp3",
            fileSizeBytes = 34_000,
            durationMs = 1350,
            format = "MP3",
            isFavorite = true,
            folderId = "folder_quick",
            colorIndex = 1,
        ),
    )
    SoundVaultTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            SoundboardScreen(
                state = SoundVaultUiState(
                    isInitializing = false,
                    folders = sampleFolders,
                    favoriteSounds = sampleSounds,
                    allLibrarySounds = sampleSounds,
                ),
                onPlayOrStopSound = {},
                onStopAll = {},
                onToggleFavorite = {},
                onMoveSoundToFolder = { _, _, _ -> },
                onSelectFolderFilter = {},
                onCreateFolder = { _, _, _ -> },
                onDeleteFolder = {},
                onDownloadOffline = {},
                onSetPitchRate = {},
                onToggleLoopMode = {},
                onToggleOverlapMode = {},
                onToggleDarkTheme = {},
                onOpenStorageSheet = {},
                onOpenAccountSheet = {},
                onRequestUploadSound = {},
                onNavigateToExplore = {},
            )
        }
    }
}

