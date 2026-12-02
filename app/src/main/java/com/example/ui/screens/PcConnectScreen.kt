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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.pc.PcLinkState
import com.example.ui.SoundVaultUiState
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.folderAccentColor
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.SoundVaultTheme
import com.example.ui.theme.StudioOfflineGreen
import kotlin.math.roundToInt

@Composable
fun PcConnectScreen(
    state: SoundVaultUiState,
    onRefreshInfo: () -> Unit,
    onStartPcLink: () -> Unit,
    onStopPcLink: () -> Unit,
    onToggleMicMute: () -> Unit,
    onToggleMixSfxToPc: () -> Unit,
    onToggleMonitorLocally: () -> Unit,
    onMicGainChange: (Float) -> Unit,
    onSfxGainChange: (Float) -> Unit,
    onPlayOrStopSound: (SoundEffectEntity) -> Unit,
    onStopAll: () -> Unit,
    onGetPythonScript: () -> String,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pc = state.pcLinkState
    var showPcScriptDialog by remember { mutableStateOf(false) }

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        onRefreshInfo()
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        onStartPcLink()
        if (!micGranted) {
            onShowMessage("Mic permission declined — streaming Main-Menu Soundboard SFX to PC over Wi-Fi (SFX-only mode).")
        }
    }

    fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (!hasMicPermission()) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) {
            onStartPcLink()
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    fun copyToClipboard(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, value))
        onShowMessage("Copied $label")
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 108.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 880.dp)
                .align(Alignment.TopCenter)
                .testTag("pc_connect_grid"),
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
                            text = "PC Mic & Game VC",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Wi-Fi virtual mic + main-menu soundboard into PC voice chat",
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRefreshInfo,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_pc_link_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Wi-Fi PC connection info",
                        )
                    }
                }
            }

            // 1. Wi-Fi PC Connection & Receiver Card
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = if (pc.isRunning) 1.5.dp else 1.dp,
                        color = if (pc.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                    ),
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
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = if (pc.isRunning) StudioOfflineGreen else MaterialTheme.colorScheme.secondary,
                                )
                                Column {
                                    Text(
                                        text = "Wi-Fi Audio Bridge",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = if (pc.wifiIp.isNotBlank()) "Phone Wi-Fi IP: ${pc.wifiIp}" else "Connect phone & PC to same Wi-Fi",
                                        style = MonoTelemetryStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (pc.isRunning) {
                                    StudioOfflineGreen.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = if (pc.isRunning) {
                                        "${pc.connectedClients} PC LINKED"
                                    } else {
                                        "STANDBY"
                                    },
                                    style = MonoTelemetryStyle,
                                    color = if (pc.isRunning) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Button(
                            onClick = {
                                if (pc.isRunning) onStopPcLink() else requestPermissionsAndStart()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (pc.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_pc_link_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Computer,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (pc.isRunning) "Disconnect PC Wi-Fi Mic & VC"
                                else "Start PC Wi-Fi Mic & VC Link",
                            )
                        }

                        if (pc.isRunning && pc.pcWebUrl.isNotBlank()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "PC BROWSER / WEB RECEIVER URL",
                                                style = MonoTelemetryStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = pc.pcWebUrl,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.testTag("pc_web_url"),
                                            )
                                            Text(
                                                text = "Low-Latency TCP PCM: ${pc.tcpStreamAddress}",
                                                style = MonoTelemetryStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(
                                            onClick = { copyToClipboard("PC Link URL", pc.pcWebUrl) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("copy_pc_url_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = "Copy PC receiver URL",
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Linux: curl -fsSL ${pc.pcWebUrl}/install-linux.sh | bash  •  Windows/macOS: open ${pc.pcWebUrl}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        FilledTonalButton(
                            onClick = { showPcScriptDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("open_pc_script_dialog_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("PC & Linux Installer (soundvault_pc.py)")
                        }
                    }
                }
            }

            // 2. Phone Mic + Main Menu VC Mixer Card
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
                                    imageVector = if (pc.isMicMuted || !pc.isMicActive) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = if (pc.isMicActive && !pc.isMicMuted) StudioOfflineGreen else MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "Phone Microphone -> PC Mic",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = when {
                                            !pc.isRunning -> "Start link above to broadcast mic"
                                            !pc.hasMicPermission -> "Mic permission not granted (SFX-only mode)"
                                            pc.isMicMuted -> "Microphone muted"
                                            else -> "Live 44.1kHz PCM voice + SFX mix"
                                        },
                                        style = MonoTelemetryStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    if (!hasMicPermission()) {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                    } else {
                                        onToggleMicMute()
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("toggle_pc_mic_mute_button"),
                            ) {
                                Text(
                                    when {
                                        !pc.hasMicPermission -> "Allow Mic"
                                        pc.isMicMuted -> "Unmute"
                                        else -> "Mute Mic"
                                    },
                                )
                            }
                        }

                        // Live Microphone VU Level Meter
                        LinearProgressIndicator(
                            progress = { if (pc.isRunning && pc.isMicActive && !pc.isMicMuted) pc.micLevel else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = StudioOfflineGreen,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )

                        // Main Menu Sound Effects -> PC Game VC Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Play Main-Menu Sounds in PC Game VC",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Any sound tapped on the Soundboard tab injects directly into your PC voice chat stream.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = pc.mixMainMenuSfxToPc,
                                onCheckedChange = { onToggleMixSfxToPc() },
                                modifier = Modifier.testTag("toggle_pc_sfx_mix_switch"),
                            )
                        }

                        // Local Phone Speaker Monitoring Switch
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Monitor SFX on Phone Speaker",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                                Text(
                                    text = "Turn OFF to prevent your phone mic from echoing speaker audio.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = pc.monitorSfxLocallyOnPhone,
                                onCheckedChange = { onToggleMonitorLocally() },
                                modifier = Modifier.testTag("toggle_local_monitor_switch"),
                            )
                        }

                        // Mic & SFX Gain Sliders
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Mic Gain", style = MaterialTheme.typography.labelMedium)
                                Text("${(pc.micGain * 100).roundToInt()}%", style = MonoTelemetryStyle)
                            }
                            Slider(
                                value = pc.micGain,
                                onValueChange = onMicGainChange,
                                valueRange = 0f..2f,
                                modifier = Modifier.testTag("pc_mic_gain_slider"),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Soundboard VC Level", style = MaterialTheme.typography.labelMedium)
                                Text("${(pc.sfxGain * 100).roundToInt()}%", style = MonoTelemetryStyle)
                            }
                            Slider(
                                value = pc.sfxGain,
                                onValueChange = onSfxGainChange,
                                valueRange = 0f..2f,
                                modifier = Modifier.testTag("pc_sfx_gain_slider"),
                            )
                        }
                    }
                }
            }

            // 3. Quick VC Trigger Section Header
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PC VC Sound Test Pads",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (pc.lastPlayedToPcTitle != null) {
                                "Last sent to PC VC: ${pc.lastPlayedToPcTitle}"
                            } else {
                                "Main-menu Soundboard & these pads share the same PC VC stream"
                            },
                            style = MonoTelemetryStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalButton(
                        onClick = onStopAll,
                        enabled = state.activePlayingIds.isNotEmpty() || pc.activePcSfxCount > 0,
                        modifier = Modifier.testTag("pc_stop_all_button"),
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

            items(
                items = state.favoriteSounds,
                key = { it.id },
            ) { sound ->
                val isPlaying = state.activePlayingIds.contains(sound.id)
                PcQuickSquarePad(
                    sound = sound,
                    isPlaying = isPlaying,
                    isPcLive = pc.isRunning && pc.mixMainMenuSfxToPc,
                    onTap = { onPlayOrStopSound(sound) },
                )
            }
        }
    }

    if (showPcScriptDialog) {
        val scriptPreview = remember(pc.wifiIp, pc.tcpPcmPort, pc.webPort) {
            onGetPythonScript()
        }
        val basePortal = pc.pcWebUrl.ifBlank { "http://<phone-ip>:8767" }
        AlertDialog(
            onDismissRequest = { showPcScriptDialog = false },
            title = { Text("SoundVault PC & Linux Edition") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Linux (PipeWire / PulseAudio):\n" +
                            "curl -fsSL $basePortal/install-linux.sh | bash\n" +
                            "Auto-creates virtual mic 'SoundVault_Phone_Mic'.\n\n" +
                            "Windows / macOS:\n" +
                            "1. Install VB-Audio Virtual Cable (or BlackHole on Mac).\n" +
                            "2. Open $basePortal in Chrome/Edge or run soundvault_pc.py.\n" +
                            "3. Set Game/Discord Mic = SoundVault_Phone_Mic (Linux) or CABLE Output (Windows).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = scriptPreview.take(900) + "\n...",
                            style = MonoTelemetryStyle,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        copyToClipboard("soundvault_pc.py", scriptPreview)
                        showPcScriptDialog = false
                    },
                    modifier = Modifier.testTag("copy_pc_script_button"),
                ) {
                    Text("Copy Python Script")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPcScriptDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun PcQuickSquarePad(
    sound: SoundEffectEntity,
    isPlaying: Boolean,
    isPcLive: Boolean,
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
            .testTag("pc_pad_${sound.id}"),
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
                text = if (isPcLive) "TO PC VC" else "LOCAL",
                style = MonoTelemetryStyle,
                color = if (isPcLive) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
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
                        contentDescription = "Play ${sound.title} to PC VC",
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
private fun PcConnectScreenPreview() {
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
            title = "Vine Boom",
            description = "Boom",
            category = "Memes",
            sourceType = "BUILT_IN",
            sourceUrl = "",
            localFilePath = "/tmp/boom.wav",
            format = "WAV",
            isFavorite = true,
            colorIndex = 3,
        ),
    )
    SoundVaultTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            PcConnectScreen(
                state = SoundVaultUiState(
                    isInitializing = false,
                    favoriteSounds = sampleSounds,
                    pcLinkState = PcLinkState(
                        isRunning = true,
                        isMicActive = true,
                        hasMicPermission = true,
                        micLevel = 0.65f,
                        wifiIp = "192.168.1.42",
                        connectedClients = 1,
                        lastPlayedToPcTitle = "MLG Airhorn",
                    ),
                ),
                onRefreshInfo = {},
                onStartPcLink = {},
                onStopPcLink = {},
                onToggleMicMute = {},
                onToggleMixSfxToPc = {},
                onToggleMonitorLocally = {},
                onMicGainChange = {},
                onSfxGainChange = {},
                onPlayOrStopSound = {},
                onStopAll = {},
                onGetPythonScript = { "# soundvault_pc.py" },
                onShowMessage = {},
            )
        }
    }
}
