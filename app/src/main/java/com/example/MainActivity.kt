package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.SoundVaultViewModel
import com.example.ui.components.FloatingPlaybackBar
import com.example.ui.screens.AccountRequiredForUploadDialog
import com.example.ui.screens.AccountStatusSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ExploreLibraryScreen
import com.example.ui.screens.FirstFavoriteLoginDialog
import com.example.ui.screens.GameConnectScreen
import com.example.ui.screens.OfflineStorageSheet
import com.example.ui.screens.PcConnectScreen
import com.example.ui.screens.SoundboardScreen
import com.example.ui.screens.UploadSoundDialog
import com.example.ui.theme.SoundVaultTheme

private enum class SoundVaultTab(val label: String) {
    SOUNDBOARD("Soundboard"),
    EXPLORE("Library"),
    GAME_CONNECT("Games"),
    PC_LINK("PC Link"),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: SoundVaultViewModel = viewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val activityContext = LocalContext.current

            SoundVaultTheme(darkTheme = state.isDarkTheme) {
                val showAuthGate = state.currentUser == null && !state.hasChosenGuestMode
                if (showAuthGate) {
                    AuthScreen(
                        isSigningIn = state.isSigningIn,
                        authErrorMessage = state.authErrorMessage,
                        onGoogleSignIn = { viewModel.signInWithGoogle(activityContext) },
                        onUseWithoutAccount = viewModel::continueWithoutAccount,
                    )
                } else {
                    key(state.currentUser?.uid ?: "guest") {
                        SoundVaultRoot(
                            viewModel = viewModel,
                            activityContext = activityContext,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SoundVaultRoot(
    viewModel: SoundVaultViewModel,
    activityContext: android.content.Context,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeTab by rememberSaveable { mutableStateOf(SoundVaultTab.SOUNDBOARD) }
    var showStorageSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    if (activeTab != SoundVaultTab.SOUNDBOARD) {
        BackHandler {
            activeTab = SoundVaultTab.SOUNDBOARD
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        SoundVaultTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = when (tab) {
                                            SoundVaultTab.SOUNDBOARD -> if (selected) Icons.Rounded.GridView else Icons.Outlined.GridView
                                            SoundVaultTab.EXPLORE -> if (selected) Icons.Rounded.Explore else Icons.Outlined.Explore
                                            SoundVaultTab.GAME_CONNECT -> if (selected) Icons.Rounded.SportsEsports else Icons.Outlined.SportsEsports
                                            SoundVaultTab.PC_LINK -> if (selected) Icons.Rounded.Computer else Icons.Outlined.Computer
                                        },
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        SoundVaultTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = when (tab) {
                                            SoundVaultTab.SOUNDBOARD -> if (selected) Icons.Rounded.GridView else Icons.Outlined.GridView
                                            SoundVaultTab.EXPLORE -> if (selected) Icons.Rounded.Explore else Icons.Outlined.Explore
                                            SoundVaultTab.GAME_CONNECT -> if (selected) Icons.Rounded.SportsEsports else Icons.Outlined.SportsEsports
                                            SoundVaultTab.PC_LINK -> if (selected) Icons.Rounded.Computer else Icons.Outlined.Computer
                                        },
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (activeTab) {
                        SoundVaultTab.SOUNDBOARD -> {
                            SoundboardScreen(
                                state = state,
                                onPlayOrStopSound = viewModel::playOrStopSound,
                                onStopAll = viewModel::stopAllSounds,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onMoveSoundToFolder = viewModel::moveSoundToFolder,
                                onSelectFolderFilter = viewModel::selectFolderFilter,
                                onCreateFolder = viewModel::createCustomFolder,
                                onDeleteFolder = viewModel::deleteCustomFolder,
                                onDownloadOffline = viewModel::downloadSoundOffline,
                                onSetPitchRate = viewModel::setPitchRate,
                                onToggleLoopMode = viewModel::toggleLoopMode,
                                onToggleOverlapMode = viewModel::toggleOverlapMode,
                                onToggleDarkTheme = viewModel::toggleDarkTheme,
                                onOpenStorageSheet = { showStorageSheet = true },
                                onOpenAccountSheet = { viewModel.setAccountSheetVisible(true) },
                                onRequestUploadSound = viewModel::requestUploadSound,
                                onNavigateToExplore = { activeTab = SoundVaultTab.EXPLORE },
                                onRefreshFeed = { viewModel.refreshViralFeed(manualPull = true) },
                            )
                        }

                        SoundVaultTab.EXPLORE -> {
                            ExploreLibraryScreen(
                                state = state,
                                onSearchQueryChange = viewModel::onSearchQueryChange,
                                onTriggerInternetSearch = viewModel::triggerInternetSearch,
                                onRefreshFeed = { viewModel.refreshViralFeed(manualPull = true) },
                                onLoadMore = viewModel::loadMoreLibrarySounds,
                                onSelectCategory = viewModel::selectLibraryCategory,
                                onToggleOfflineOnly = viewModel::toggleOfflineOnlyFilter,
                                onPlayOrStopSound = viewModel::playOrStopSound,
                                onStopSound = viewModel::stopSound,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onDownloadOffline = viewModel::downloadSoundOffline,
                                onRemoveOfflineCache = viewModel::removeOfflineCacheForSound,
                                onOpenStorageSheet = { showStorageSheet = true },
                                onRequestUploadSound = viewModel::requestUploadSound,
                            )
                        }

                        SoundVaultTab.GAME_CONNECT -> {
                            GameConnectScreen(
                                state = state,
                                onRefreshInfo = viewModel::refreshGameConnectInfo,
                                onToggleGameMixMode = viewModel::toggleGameMixMode,
                                onToggleGameBridge = viewModel::toggleGameBridge,
                                onSelectGame = viewModel::selectGameForQuickConnect,
                                onSelectGameFolder = viewModel::selectGameSoundFolder,
                                onSetGameBarActive = viewModel::setGameBarActive,
                                onLaunchGame = viewModel::launchConnectedGame,
                                onPlayOrStopSound = viewModel::playOrStopSound,
                                onStopAll = viewModel::stopAllSounds,
                                onShowMessage = viewModel::showInfoMessage,
                            )
                        }

                        SoundVaultTab.PC_LINK -> {
                            PcConnectScreen(
                                state = state,
                                micLevelFlow = viewModel.pcMicLevel,
                                onRefreshInfo = viewModel::refreshPcLinkInfo,
                                onStartPcLink = viewModel::startPcLink,
                                onStopPcLink = viewModel::stopPcLink,
                                onToggleMicMute = viewModel::togglePcMicMute,
                                onToggleMixSfxToPc = viewModel::toggleMixMainMenuSfxToPc,
                                onToggleMonitorLocally = viewModel::toggleMonitorSfxLocally,
                                onMicGainChange = viewModel::setPcMicGain,
                                onSfxGainChange = viewModel::setPcSfxGain,
                                onPlayOrStopSound = viewModel::playOrStopSound,
                                onStopAll = viewModel::stopAllSounds,
                                onGetPythonScript = viewModel::getPcPythonScript,
                                onShowMessage = viewModel::showInfoMessage,
                            )
                        }
                    }

                    // Sleek Floating Playback Control Bar (Volume, Repeat, Pause/Resume, Stop)
                    FloatingPlaybackBar(
                        isPlayingAny = state.activePlayingIds.isNotEmpty(),
                        isPaused = state.isPlaybackPaused,
                        loopMode = state.loopMode,
                        volume = state.masterVolume,
                        activeTitle = state.activeSoundTitle,
                        onTogglePauseResume = viewModel::togglePauseResume,
                        onToggleRepeat = viewModel::toggleLoopMode,
                        onVolumeChange = viewModel::setMasterVolume,
                        onStopAll = viewModel::stopAllSounds,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

    if (showStorageSheet) {
        OfflineStorageSheet(
            stats = state.storageStats,
            onDownloadAllFavorites = viewModel::downloadAllFavoritesOffline,
            onPruneNonFavoriteCache = viewModel::pruneNonFavoriteCache,
            onDismiss = { showStorageSheet = false },
        )
    }

    if (state.showAccountSheet) {
        AccountStatusSheet(
            user = state.currentUser,
            isCloudSyncing = state.isCloudSyncing,
            cloudSyncedCount = state.cloudSyncedCount,
            onSyncNow = viewModel::syncCloudNow,
            onOpenUpload = viewModel::requestUploadSound,
            onSignInFromGuest = viewModel::openAccountLoginScreenFromGuest,
            onSignOut = viewModel::signOut,
            onDismiss = { viewModel.setAccountSheetVisible(false) },
        )
    }

    state.pendingFirstFavoriteSound?.let { pendingSound ->
        FirstFavoriteLoginDialog(
            sound = pendingSound,
            isSigningIn = state.isSigningIn,
            onLoginWithGoogle = { viewModel.loginFromFirstFavoritePrompt(activityContext) },
            onContinueLocally = viewModel::continueFirstFavoriteLocally,
            onDismiss = viewModel::dismissFirstFavoritePrompt,
        )
    }

    if (state.showUploadRequiresAccountDialog) {
        AccountRequiredForUploadDialog(
            isSigningIn = state.isSigningIn,
            onLoginWithGoogle = { viewModel.loginForUpload(activityContext) },
            onDismiss = viewModel::dismissUploadRequiresAccountDialog,
        )
    }

    if (state.showUploadSoundDialog) {
        UploadSoundDialog(
            folders = state.folders,
            isUploading = state.isUploadingSound,
            onDismiss = viewModel::dismissUploadSoundDialog,
            onUpload = viewModel::uploadCustomSound,
        )
    }
}
