package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import com.example.game.GameBridgeState
import com.example.game.InstalledGameInfo
import com.example.ui.SoundVaultUiState
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.folderAccentColor
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.SoundVaultTheme
import com.example.ui.theme.StudioOfflineGreen

@Composable
fun GameConnectScreen(
    state: SoundVaultUiState,
    onRefreshInfo: () -> Unit,
    onToggleGameMixMode: () -> Unit,
    onToggleGameBridge: () -> Unit,
    onSelectGame: (String?) -> Unit,
    onSelectGameFolder: (String?) -> Unit,
    onSetGameBarActive: (Boolean) -> Unit,
    onLaunchGame: (String, Boolean) -> Unit,
    onPlayOrStopSound: (SoundEffectEntity) -> Unit,
    onStopAll: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    fun hasNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onSetGameBarActive(true)
        } else {
            onShowMessage("Notification permission declined. Game Audio Mix and LAN Bridge still work directly.")
        }
    }

    val gameDeckSounds = remember(state.favoriteSounds, state.selectedGameFolderId) {
        val filtered = if (state.selectedGameFolderId == null) {
            state.favoriteSounds
        } else {
            state.favoriteSounds.filter { it.folderId == state.selectedGameFolderId }
        }
        filtered.ifEmpty { state.favoriteSounds }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter)
                .testTag("game_connect_grid"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Game Connect",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Route live soundboard audio into mobile & PC games",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRefreshInfo,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_game_connect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh games and audio output",
                        )
                    }
                }
            }

            // 1. Audio Mix & In-Game Soundbar Card
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                                Column {
                                    Text(
                                        text = "Active Audio Output",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = state.activeAudioOutput,
                                        style = MonoTelemetryStyle,
                                        color = StudioOfflineGreen,
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (state.gameMixMode) {
                                    StudioOfflineGreen.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = if (state.gameMixMode) "USAGE_GAME" else "MEDIA",
                                    style = MonoTelemetryStyle,
                                    color = if (state.gameMixMode) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Game Audio Mix Layer",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Mixes pads over active games without interrupting game audio focus.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.gameMixMode,
                                onCheckedChange = { onToggleGameMixMode() },
                                modifier = Modifier.testTag("game_mix_switch"),
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                if (state.isGameBarRunning) {
                                    onSetGameBarActive(false)
                                } else if (hasNotificationPermission()) {
                                    onSetGameBarActive(true)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_game_bar_button"),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (state.isGameBarRunning) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (state.isGameBarRunning) {
                                    "In-Game Shade Soundbar Active (Tap to Stop)"
                                } else {
                                    "Pin In-Game Quick-Trigger Soundbar"
                                },
                            )
                        }
                    }
                }
            }

            // 2. Wi-Fi / PC & Steam Game Bridge Card
            item(span = { GridItemSpan(maxLineSpan) }) {
                val bridge = state.gameBridgeState
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = if (bridge.isRunning) 1.5.dp else 1.dp,
                        color = if (bridge.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiTethering,
                                    contentDescription = null,
                                    tint = if (bridge.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "PC & Steam Wi-Fi Bridge",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = "Trigger pads from Steam Overlay, OBS Dock, or PC hotkeys",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(
                                checked = bridge.isRunning,
                                onCheckedChange = { onToggleGameBridge() },
                                modifier = Modifier.testTag("toggle_game_bridge_switch"),
                            )
                        }

                        if (bridge.isRunning && bridge.serverUrl.isNotBlank()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = bridge.serverUrl,
                                            style = MonoTelemetryStyle,
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.testTag("game_bridge_url"),
                                        )
                                        Text(
                                            text = if (bridge.lastTriggeredTitle != null) {
                                                "${bridge.triggerCount} triggers • Last: ${bridge.lastTriggeredTitle}"
                                            } else {
                                                "Ready • Open URL on PC browser or GET /play?id=<soundId>"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("SoundVault Bridge URL", bridge.serverUrl))
                                            onShowMessage("Copied ${bridge.serverUrl}")
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("copy_bridge_url_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy Game Bridge URL",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Installed Android Games Quick-Connect Card
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SportsEsports,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Connected Mobile Games",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }

                        Text(
                            text = "Choose which folder loads into your In-Game Soundbar, then launch a game:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = state.selectedGameFolderId == null,
                                    onClick = { onSelectGameFolder(null) },
                                    label = { Text("All Favorites") },
                                    modifier = Modifier.testTag("game_folder_all"),
                                )
                            }
                            items(state.folders, key = { it.id }) { folder ->
                                FilterChip(
                                    selected = state.selectedGameFolderId == folder.id,
                                    onClick = { onSelectGameFolder(folder.id) },
                                    label = { Text(folder.name) },
                                    modifier = Modifier.testTag("game_folder_${folder.id}"),
                                )
                            }
                        }

                        if (state.installedGames.isEmpty()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CastConnected,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "No Play Store games detected on this device yet. Pin the In-Game Soundbar above or switch to any game and audio will mix automatically.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(state.installedGames, key = { it.packageName }) { game ->
                                    val selected = state.selectedGamePackage == game.packageName
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectGame(game.packageName) },
                                        label = { Text(game.appName) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.SportsEsports,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        modifier = Modifier.testTag("game_chip_${game.packageName}"),
                                    )
                                }
                            }

                            val selectedPkg = state.selectedGamePackage
                            if (selectedPkg != null) {
                                val selectedGameName = state.installedGames
                                    .firstOrNull { it.packageName == selectedPkg }
                                    ?.appName ?: "Game"
                                Button(
                                    onClick = {
                                        onLaunchGame(selectedPkg, hasNotificationPermission())
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("launch_connected_game_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RocketLaunch,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Launch $selectedGameName with Soundbar")
                                }
                            }
                        }
                    }
                }
            }

            // 4. Quick-Trigger Game Deck Section Header
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Direct Game Trigger Pads",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Tap any square button to test live game-mix output",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    FilledTonalButton(
                        onClick = onStopAll,
                        enabled = state.activePlayingIds.isNotEmpty(),
                        modifier = Modifier.testTag("game_stop_all_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Stop all sounds",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop")
                    }
                }
            }

            if (gameDeckSounds.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "Favorite sounds in the Global Library to load your Game Deck.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = gameDeckSounds,
                    key = { it.id },
                ) { sound ->
                    val isPlaying = state.activePlayingIds.contains(sound.id)
                    GameQuickSquarePad(
                        sound = sound,
                        isPlaying = isPlaying,
                        onTap = { onPlayOrStopSound(sound) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GameQuickSquarePad(
    sound: SoundEffectEntity,
    isPlaying: Boolean,
    onTap: () -> Unit,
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
            .clickable(onClick = onTap)
            .testTag("game_pad_${sound.id}"),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        border = BorderStroke(
            width = if (isPlaying) 2.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.42f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(gradientBg)
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (isPlaying) "LIVE" else "GAME MIX",
                style = MonoTelemetryStyle,
                color = if (isPlaying) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(accent, accent.copy(alpha = 0.72f)),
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
                        contentDescription = "Play ${sound.title} in game",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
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
private fun GameConnectScreenPreview() {
    val sampleFolders = listOf(
        SoundFolderEntity(id = "f_memes", name = "Memes", iconKey = "laugh", colorIndex = 0, isSystemDefault = true),
        SoundFolderEntity(id = "f_gaming", name = "Gaming", iconKey = "gamepad", colorIndex = 1, isSystemDefault = true),
    )
    val sampleSounds = listOf(
        SoundEffectEntity(
            id = "s_1",
            title = "MLG Airhorn",
            description = "Horn",
            category = "Memes",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/airhorn.wav",
            format = "WAV",
            isFavorite = true,
            colorIndex = 0,
        ),
        SoundEffectEntity(
            id = "s_2",
            title = "Victory Fanfare",
            description = "Fanfare",
            category = "Games",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/victory.wav",
            format = "WAV",
            isFavorite = true,
            colorIndex = 1,
        ),
        SoundEffectEntity(
            id = "s_3",
            title = "Headshot Ding",
            description = "Ding",
            category = "Games",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/ding.wav",
            format = "WAV",
            isFavorite = true,
            colorIndex = 2,
        ),
    )
    SoundVaultTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            GameConnectScreen(
                state = SoundVaultUiState(
                    isInitializing = false,
                    folders = sampleFolders,
                    favoriteSounds = sampleSounds,
                    installedGames = listOf(
                        InstalledGameInfo("com.example.arena", "Arena FPS"),
                        InstalledGameInfo("com.example.rally", "Turbo Drift"),
                    ),
                    selectedGamePackage = "com.example.arena",
                    activeAudioOutput = "Bluetooth Audio",
                    gameBridgeState = GameBridgeState(
                        isRunning = true,
                        serverUrl = "http://192.168.1.42:8765",
                        triggerCount = 4,
                        lastTriggeredTitle = "MLG Airhorn",
                    ),
                ),
                onRefreshInfo = {},
                onToggleGameMixMode = {},
                onToggleGameBridge = {},
                onSelectGame = {},
                onSelectGameFolder = {},
                onSetGameBarActive = {},
                onLaunchGame = { _, _ -> },
                onPlayOrStopSound = {},
                onStopAll = {},
                onShowMessage = {},
            )
        }
    }
}
