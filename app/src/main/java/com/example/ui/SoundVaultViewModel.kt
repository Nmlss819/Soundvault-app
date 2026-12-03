package com.example.ui

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SoundVaultAppContainer
import com.example.data.cloud.AuthAccountInfo
import com.example.data.cloud.CloudSoundRepository
import com.example.data.cloud.GoogleSignInResult
import com.example.data.model.OfflineStorageStats
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import com.example.game.GameBridgeServer
import com.example.game.GameBridgeState
import com.example.game.GamePlaybackService
import com.example.game.InstalledGameInfo
import com.example.pc.PcLinkState
import com.example.pc.PcMicStreamService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class PendingAuthAction {
    NONE,
    FAVORITE_SOUND,
    OPEN_UPLOAD,
}

data class SoundVaultUiState(
    val isInitializing: Boolean = true,
    val folders: List<SoundFolderEntity> = emptyList(),
    val favoriteSounds: List<SoundEffectEntity> = emptyList(),
    val allLibrarySounds: List<SoundEffectEntity> = emptyList(),
    val filteredLibrarySounds: List<SoundEffectEntity> = emptyList(),
    val filteredLibraryTotalCount: Int = 0,
    val canLoadMoreLibrary: Boolean = false,
    val libraryCategoryCounts: Map<String, Int> = emptyMap(),
    val selectedFolderFilter: String = FOLDER_ALL,
    val selectedLibraryCategory: String = "All",
    val searchQuery: String = "",
    val internetSearchIds: Set<String> = emptySet(),
    val isSearchingInternet: Boolean = false,
    val isRefreshingFeed: Boolean = false,
    val lastFeedRefreshMs: Long = 0L,
    val internetStatusMessage: String? = null,
    val activePlayingIds: Set<String> = emptySet(),
    val isPlaybackPaused: Boolean = false,
    val masterVolume: Float = 1.0f,
    val activeSoundTitle: String? = null,
    val downloadingIds: Set<String> = emptySet(),
    val pitchRate: Float = 1.0f,
    val loopMode: Boolean = false,
    val overlapMode: Boolean = true,
    val isDarkTheme: Boolean = true,
    val offlineOnlyFilter: Boolean = false,
    val storageStats: OfflineStorageStats = OfflineStorageStats(),
    val snackbarMessage: String? = null,
    // Game Connect state
    val gameMixMode: Boolean = true,
    val installedGames: List<InstalledGameInfo> = emptyList(),
    val selectedGamePackage: String? = null,
    val selectedGameFolderId: String? = null,
    val activeAudioOutput: String = "Device Speaker",
    val isGameBarRunning: Boolean = false,
    val gameBridgeState: GameBridgeState = GameBridgeState(),
    // PC Wi-Fi Mic & VC Bridge state
    val pcLinkState: PcLinkState = PcLinkState(),
    // Accounts, Cloud Sync & Upload state
    val currentUser: AuthAccountInfo? = null,
    val hasChosenGuestMode: Boolean = false,
    val isSigningIn: Boolean = false,
    val authErrorMessage: String? = null,
    val isCloudSyncing: Boolean = false,
    val cloudSyncedCount: Int = 0,
    val pendingFirstFavoriteSound: SoundEffectEntity? = null,
    val showUploadRequiresAccountDialog: Boolean = false,
    val showUploadSoundDialog: Boolean = false,
    val isUploadingSound: Boolean = false,
    val showAccountSheet: Boolean = false,
) {
    companion object {
        const val FOLDER_ALL = "__ALL__"
        const val FOLDER_UNSORTED = "__UNSORTED__"
    }
}

private data class ControlsState(
    val isInitializing: Boolean = true,
    val selectedFolderFilter: String = SoundVaultUiState.FOLDER_ALL,
    val selectedLibraryCategory: String = "All",
    val searchQuery: String = "",
    val exploreDisplayLimit: Int = 120,
    val internetSearchIds: Set<String> = emptySet(),
    val isSearchingInternet: Boolean = false,
    val isRefreshingFeed: Boolean = false,
    val lastFeedRefreshMs: Long = 0L,
    val internetStatusMessage: String? = null,
    val pitchRate: Float = 1.0f,
    val loopMode: Boolean = false,
    val overlapMode: Boolean = true,
    val isDarkTheme: Boolean = true,
    val offlineOnlyFilter: Boolean = false,
    val snackbarMessage: String? = null,
    val gameMixMode: Boolean = true,
    val installedGames: List<InstalledGameInfo> = emptyList(),
    val selectedGamePackage: String? = null,
    val selectedGameFolderId: String? = null,
    val activeAudioOutput: String = "Device Speaker",
    val isGameBarRunning: Boolean = false,
)

private data class AccountMetaState(
    val currentUser: AuthAccountInfo? = null,
    val hasChosenGuestMode: Boolean = false,
    val isSigningIn: Boolean = false,
    val authErrorMessage: String? = null,
    val isCloudSyncing: Boolean = false,
    val cloudSyncedCount: Int = 0,
    val pendingFirstFavoriteSound: SoundEffectEntity? = null,
    val showUploadRequiresAccountDialog: Boolean = false,
    val showUploadSoundDialog: Boolean = false,
    val isUploadingSound: Boolean = false,
    val showAccountSheet: Boolean = false,
)

private data class PlaybackMeta(
    val activeIds: Set<String>,
    val isPaused: Boolean,
    val volume: Float,
    val activeTitle: String?,
    val playError: String?,
)

private data class ProcessedLibraryBundle(
    val allSounds: List<SoundEffectEntity>,
    val filteredSounds: List<SoundEffectEntity>,
    val totalFilteredCount: Int,
    val canLoadMore: Boolean,
    val categoryCounts: Map<String, Int>,
    val stats: OfflineStorageStats,
)

class SoundVaultViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val container = SoundVaultAppContainer.getInstance(application)
    private val repository = container.repository
    private val cloudRepository = container.cloudRepository
    private val authCredentialHelper = container.authCredentialHelper
    private val playbackEngine = container.playbackEngine
    private val gameConnectManager = container.gameConnectManager
    private val pcVoiceBridgeManager = container.pcVoiceBridgeManager

    private val controls = MutableStateFlow(ControlsState())
    private val accountMeta = MutableStateFlow(
        AccountMetaState(
            hasChosenGuestMode = prefs.getBoolean(KEY_GUEST_MODE, false),
        ),
    )

    val pcMicLevel: StateFlow<Float> = pcVoiceBridgeManager.micLevelFlow

    private var searchDebounceJob: Job? = null
    private var cloudFoldersJob: Job? = null
    private var cloudSoundsJob: Job? = null
    private var activeSyncedUid: String? = null
    private var pendingActionAfterLogin: PendingAuthAction = PendingAuthAction.NONE

    private val gameBridgeServer = GameBridgeServer(
        getFavoritesSnapshot = { uiState.value.favoriteSounds },
        onRemotePlaySound = { soundId -> triggerRemoteSoundById(soundId) },
        onRemoteStopAll = { stopAllSounds() },
    )

    private val libraryQueryFlow = controls.map {
        Triple(it.searchQuery, it.selectedLibraryCategory, it.offlineOnlyFilter) to it.exploreDisplayLimit
    }.distinctUntilChanged()

    // Heavy filtering, category counts, and storage stats run off the Main thread on Dispatchers.Default
    private val processedLibraryFlow = combine(
        repository.allSounds,
        libraryQueryFlow,
    ) { allSounds, (filters, limit) ->
        val (rawQuery, category, offlineOnly) = filters
        val q = rawQuery.trim().lowercase()
        val categoryCounts = HashMap<String, Int>(16)
        val filteredAll = ArrayList<SoundEffectEntity>(if (q.isBlank()) minOf(allSounds.size, limit + 1) else 128)
        var totalMatching = 0

        for (sound in allSounds) {
            categoryCounts[sound.category] = (categoryCounts[sound.category] ?: 0) + 1

            val matchesCategory = category == "All" || sound.category.equals(category, ignoreCase = true)
            if (!matchesCategory) continue

            if (offlineOnly && !sound.isOfflineAvailable) continue

            val matchesQuery = q.isEmpty() ||
                sound.title.contains(q, ignoreCase = true) ||
                sound.category.contains(q, ignoreCase = true)
            if (!matchesQuery) continue

            totalMatching++
            if (filteredAll.size < limit) {
                filteredAll.add(sound)
            }
        }

        val stats = repository.computeStorageStats(allSounds)
        ProcessedLibraryBundle(
            allSounds = allSounds,
            filteredSounds = filteredAll,
            totalFilteredCount = totalMatching,
            canLoadMore = totalMatching > filteredAll.size,
            categoryCounts = categoryCounts,
            stats = stats,
        )
    }.flowOn(Dispatchers.Default)

    private val playbackMetaFlow = combine(
        playbackEngine.activePlayingIds,
        playbackEngine.isPaused,
        playbackEngine.volume,
        playbackEngine.activeTitle,
        playbackEngine.playbackError,
    ) { activeIds, isPaused, vol, activeTitle, playError ->
        PlaybackMeta(activeIds, isPaused, vol, activeTitle, playError)
    }

    private val dataFlow = combine(
        repository.folders,
        repository.favoriteSounds,
        processedLibraryFlow,
        playbackMetaFlow,
        repository.downloadingIds,
    ) { folders, favorites, libraryBundle, playbackMeta, downloadingIds ->
        DataBundle(folders, favorites, libraryBundle, playbackMeta, downloadingIds)
    }

    private val runtimeMetaFlow = combine(
        gameBridgeServer.state,
        pcVoiceBridgeManager.state,
        accountMeta,
    ) { bridgeState, pcState, acctState ->
        RuntimeMetaBundle(bridgeState, pcState, acctState)
    }

    val uiState: StateFlow<SoundVaultUiState> = combine(
        dataFlow,
        controls,
        runtimeMetaFlow,
    ) { data, ctrl, meta ->
        val acct = meta.acctState
        val lib = data.libraryBundle
        val pm = data.playbackMeta
        SoundVaultUiState(
            isInitializing = ctrl.isInitializing,
            folders = data.folders,
            favoriteSounds = data.favorites,
            allLibrarySounds = lib.allSounds,
            filteredLibrarySounds = lib.filteredSounds,
            filteredLibraryTotalCount = lib.totalFilteredCount,
            canLoadMoreLibrary = lib.canLoadMore,
            libraryCategoryCounts = lib.categoryCounts,
            selectedFolderFilter = ctrl.selectedFolderFilter,
            selectedLibraryCategory = ctrl.selectedLibraryCategory,
            searchQuery = ctrl.searchQuery,
            internetSearchIds = ctrl.internetSearchIds,
            isSearchingInternet = ctrl.isSearchingInternet,
            isRefreshingFeed = ctrl.isRefreshingFeed,
            lastFeedRefreshMs = ctrl.lastFeedRefreshMs,
            internetStatusMessage = ctrl.internetStatusMessage,
            activePlayingIds = pm.activeIds,
            isPlaybackPaused = pm.isPaused,
            masterVolume = pm.volume,
            activeSoundTitle = pm.activeTitle,
            downloadingIds = data.downloadingIds,
            pitchRate = ctrl.pitchRate,
            loopMode = ctrl.loopMode,
            overlapMode = ctrl.overlapMode,
            isDarkTheme = ctrl.isDarkTheme,
            offlineOnlyFilter = ctrl.offlineOnlyFilter,
            storageStats = lib.stats,
            snackbarMessage = ctrl.snackbarMessage ?: pm.playError ?: meta.pcState.errorMessage,
            gameMixMode = ctrl.gameMixMode,
            installedGames = ctrl.installedGames,
            selectedGamePackage = ctrl.selectedGamePackage,
            selectedGameFolderId = ctrl.selectedGameFolderId,
            activeAudioOutput = ctrl.activeAudioOutput,
            isGameBarRunning = ctrl.isGameBarRunning,
            gameBridgeState = meta.bridgeState,
            pcLinkState = meta.pcState,
            currentUser = acct.currentUser,
            hasChosenGuestMode = acct.hasChosenGuestMode,
            isSigningIn = acct.isSigningIn,
            authErrorMessage = acct.authErrorMessage,
            isCloudSyncing = acct.isCloudSyncing,
            cloudSyncedCount = acct.cloudSyncedCount,
            pendingFirstFavoriteSound = acct.pendingFirstFavoriteSound,
            showUploadRequiresAccountDialog = acct.showUploadRequiresAccountDialog,
            showUploadSoundDialog = acct.showUploadSoundDialog,
            isUploadingSound = acct.isUploadingSound,
            showAccountSheet = acct.showAccountSheet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SoundVaultUiState(),
    )

    init {
        pcVoiceBridgeManager.getFavoritesSnapshot = { uiState.value.favoriteSounds }
        pcVoiceBridgeManager.getFoldersSnapshot = { uiState.value.folders }
        pcVoiceBridgeManager.getLibraryCatalogSnapshot = { uiState.value.allLibrarySounds }
        pcVoiceBridgeManager.getPlaybackStateSnapshot = {
            val st = uiState.value
            mapOf(
                "activePlayingIds" to st.activePlayingIds,
                "isPaused" to st.isPlaybackPaused,
                "masterVolume" to st.masterVolume,
                "loopMode" to st.loopMode,
                "pitchRate" to st.pitchRate,
                "overlapMode" to st.overlapMode,
                "activeSoundTitle" to (st.activeSoundTitle ?: ""),
                "favoritesCount" to st.favoriteSounds.size,
                "totalLibraryCount" to st.allLibrarySounds.size,
                "lastFeedRefreshMs" to st.lastFeedRefreshMs,
            )
        }
        pcVoiceBridgeManager.onRemoteTriggerSound = { soundId -> triggerRemoteSoundById(soundId) }
        pcVoiceBridgeManager.onRemoteStopAll = { stopAllSounds() }
        pcVoiceBridgeManager.onRemoteToggleFavorite = { soundId -> toggleFavoriteById(soundId) }
        pcVoiceBridgeManager.onRemoteRefreshViral = { refreshViralFeed(manualPull = false) }
        pcVoiceBridgeManager.onRemoteControl = { key, value -> handleRemotePcControl(key, value) }

        viewModelScope.launch {
            repository.initializeLibraryIfNeeded()
            controls.update { it.copy(isInitializing = false) }
            refreshGameConnectInfo()
            pcVoiceBridgeManager.refreshNetworkAndPermission()
            refreshViralFeed(manualPull = false)
        }

        // Continuous YouTube-style Myinstants viral feed refresher
        viewModelScope.launch {
            while (true) {
                delay(65_000L)
                if (!controls.value.isRefreshingFeed && controls.value.searchQuery.isBlank()) {
                    refreshViralFeedSilent(category = controls.value.selectedLibraryCategory)
                }
            }
        }

        viewModelScope.launch {
            cloudRepository.observeAuthState().collect { user ->
                handleAuthUserChanged(user)
            }
        }
    }

    private suspend fun handleAuthUserChanged(user: AuthAccountInfo?) {
        if (user == null) {
            stopCloudListeners()
            accountMeta.update {
                it.copy(
                    currentUser = null,
                    isCloudSyncing = false,
                    cloudSyncedCount = 0,
                )
            }
            return
        }

        if (activeSyncedUid == user.uid && cloudSoundsJob?.isActive == true) {
            accountMeta.update { it.copy(currentUser = user, authErrorMessage = null) }
            return
        }

        stopCloudListeners()
        activeSyncedUid = user.uid
        prefs.edit().putBoolean(KEY_GUEST_MODE, false).apply()

        accountMeta.update {
            it.copy(
                currentUser = user,
                hasChosenGuestMode = false,
                authErrorMessage = null,
                isCloudSyncing = true,
            )
        }

        cloudRepository.upsertUserProfile(user)

        val pendingFav = accountMeta.value.pendingFirstFavoriteSound
        when (pendingActionAfterLogin) {
            PendingAuthAction.FAVORITE_SOUND -> {
                pendingActionAfterLogin = PendingAuthAction.NONE
                accountMeta.update { it.copy(pendingFirstFavoriteSound = null) }
                if (pendingFav != null) {
                    performFavoriteToggle(pendingFav)
                }
            }
            PendingAuthAction.OPEN_UPLOAD -> {
                pendingActionAfterLogin = PendingAuthAction.NONE
                accountMeta.update {
                    it.copy(
                        showUploadRequiresAccountDialog = false,
                        showUploadSoundDialog = true,
                    )
                }
            }
            PendingAuthAction.NONE -> Unit
        }

        viewModelScope.launch {
            syncLocalBoardUpToCloud(user.uid)
        }

        cloudFoldersJob = viewModelScope.launch {
            cloudRepository.observeUserFolders(user.uid).collect { cloudFolders ->
                repository.applyCloudFolders(cloudFolders)
            }
        }

        cloudSoundsJob = viewModelScope.launch {
            cloudRepository.observeUserSounds(user.uid).collect { cloudSounds ->
                repository.applyCloudSounds(cloudSounds)
                accountMeta.update {
                    it.copy(
                        isCloudSyncing = false,
                        cloudSyncedCount = cloudSounds.size,
                    )
                }
            }
        }
    }

    private fun stopCloudListeners() {
        cloudFoldersJob?.cancel()
        cloudSoundsJob?.cancel()
        cloudFoldersJob = null
        cloudSoundsJob = null
        activeSyncedUid = null
    }

    private suspend fun syncLocalBoardUpToCloud(uid: String) {
        val localFolders = repository.getAllFoldersSnapshot().filter { !it.isSystemDefault }
        for (folder in localFolders) {
            cloudRepository.saveFolderToCloud(uid, folder)
        }
        val localFavorites = repository.getAllSoundsSnapshot().filter { it.isFavorite }
        for (sound in localFavorites) {
            cloudRepository.saveSoundToCloud(uid, sound)
        }
        accountMeta.update { it.copy(isCloudSyncing = false) }
    }

    // --- Accounts & Auth Actions ---

    fun signInWithGoogle(activityContext: Context) {
        if (accountMeta.value.isSigningIn) return
        viewModelScope.launch {
            accountMeta.update { it.copy(isSigningIn = true, authErrorMessage = null) }
            when (val result = authCredentialHelper.signInWithGoogle(activityContext, cloudRepository.firebaseAuth)) {
                is GoogleSignInResult.Success -> {
                    accountMeta.update {
                        it.copy(
                            isSigningIn = false,
                            authErrorMessage = null,
                        )
                    }
                    showSnackbar("Signed in as ${result.account.displayName} — Cloud sync active")
                }
                GoogleSignInResult.Cancelled -> {
                    pendingActionAfterLogin = PendingAuthAction.NONE
                    accountMeta.update { it.copy(isSigningIn = false) }
                }
                is GoogleSignInResult.Failure -> {
                    pendingActionAfterLogin = PendingAuthAction.NONE
                    accountMeta.update {
                        it.copy(
                            isSigningIn = false,
                            authErrorMessage = result.message,
                        )
                    }
                    showSnackbar(result.message)
                }
            }
        }
    }

    fun continueWithoutAccount() {
        prefs.edit().putBoolean(KEY_GUEST_MODE, true).apply()
        accountMeta.update {
            it.copy(
                hasChosenGuestMode = true,
                authErrorMessage = null,
                showAccountSheet = false,
            )
        }
    }

    fun openAccountLoginScreenFromGuest() {
        prefs.edit().putBoolean(KEY_GUEST_MODE, false).apply()
        accountMeta.update {
            it.copy(
                hasChosenGuestMode = false,
                showAccountSheet = false,
                authErrorMessage = null,
            )
        }
    }

    fun setAccountSheetVisible(visible: Boolean) {
        accountMeta.update { it.copy(showAccountSheet = visible) }
    }

    fun syncCloudNow() {
        val uid = accountMeta.value.currentUser?.uid ?: return
        viewModelScope.launch {
            accountMeta.update { it.copy(isCloudSyncing = true) }
            syncLocalBoardUpToCloud(uid)
            showSnackbar("Soundboard & uploads synced to cloud")
        }
    }

    fun signOut() {
        viewModelScope.launch {
            prefs.edit().putBoolean(KEY_GUEST_MODE, false).apply()
            authCredentialHelper.signOut(cloudRepository.firebaseAuth) {
                stopCloudListeners()
            }
            accountMeta.update {
                it.copy(
                    currentUser = null,
                    hasChosenGuestMode = false,
                    isCloudSyncing = false,
                    cloudSyncedCount = 0,
                    showAccountSheet = false,
                    showUploadSoundDialog = false,
                )
            }
            showSnackbar("Signed out. Tap 'Use without an account' anytime for local mode.")
        }
    }

    // --- Upload Custom Sound (Account-Required) ---

    fun requestUploadSound() {
        if (accountMeta.value.currentUser == null) {
            accountMeta.update { it.copy(showUploadRequiresAccountDialog = true) }
        } else {
            accountMeta.update { it.copy(showUploadSoundDialog = true) }
        }
    }

    fun dismissUploadRequiresAccountDialog() {
        accountMeta.update { it.copy(showUploadRequiresAccountDialog = false) }
    }

    fun loginForUpload(activityContext: Context) {
        pendingActionAfterLogin = PendingAuthAction.OPEN_UPLOAD
        accountMeta.update { it.copy(showUploadRequiresAccountDialog = false) }
        signInWithGoogle(activityContext)
    }

    fun dismissUploadSoundDialog() {
        accountMeta.update { it.copy(showUploadSoundDialog = false) }
    }

    fun uploadCustomSound(
        title: String,
        category: String,
        folderId: String?,
        colorIndex: Int,
        sourceUrl: String,
        fileBytes: ByteArray?,
        format: String,
        durationMs: Long,
    ) {
        val user = accountMeta.value.currentUser
        if (user == null) {
            accountMeta.update {
                it.copy(
                    showUploadSoundDialog = false,
                    showUploadRequiresAccountDialog = true,
                )
            }
            return
        }
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            showSnackbar("Please enter a sound title")
            return
        }
        if (fileBytes == null && sourceUrl.isBlank()) {
            showSnackbar("Choose an audio file or paste an audio URL")
            return
        }
        if (fileBytes != null && fileBytes.size > CloudSoundRepository.MAX_UPLOAD_BINARY_BYTES) {
            showSnackbar("Audio file must be 450 KB or smaller for cross-device cloud sync")
            return
        }

        viewModelScope.launch {
            accountMeta.update { it.copy(isUploadingSound = true) }
            val soundId = "upload_${UUID.randomUUID().toString().take(10)}"
            val isFileUpload = fileBytes != null
            val sourceType = if (isFileUpload) "USER_UPLOAD" else "USER_UPLOAD_URL"
            val base64Payload = if (fileBytes != null) {
                withContext(Dispatchers.Default) {
                    Base64.encodeToString(fileBytes, Base64.NO_WRAP)
                }
            } else {
                ""
            }

            if (base64Payload.length > CloudSoundRepository.MAX_AUDIO_BASE64_CHARS) {
                accountMeta.update { it.copy(isUploadingSound = false) }
                showSnackbar("Encoded audio exceeds cloud limit (max 450 KB clip)")
                return@launch
            }

            val localRes = repository.saveUploadedSoundLocally(
                soundId = soundId,
                title = cleanTitle,
                description = "Uploaded by ${user.displayName}",
                category = category.ifBlank { "Uploaded" },
                sourceType = sourceType,
                sourceUrl = sourceUrl.trim(),
                format = format,
                durationMs = durationMs,
                folderId = folderId,
                colorIndex = colorIndex,
                bytes = fileBytes,
            )

            localRes.fold(
                onSuccess = { savedSound ->
                    val cloudRes = cloudRepository.saveSoundToCloud(
                        uid = user.uid,
                        sound = savedSound,
                        audioBase64 = base64Payload,
                        isUploaded = true,
                    )
                    accountMeta.update {
                        it.copy(
                            isUploadingSound = false,
                            showUploadSoundDialog = false,
                        )
                    }
                    cloudRes.fold(
                        onSuccess = {
                            showSnackbar("Uploaded \"$cleanTitle\" to your cloud Soundboard")
                        },
                        onFailure = { err ->
                            showSnackbar("Saved locally, cloud sync pending: ${err.localizedMessage ?: "Check network"}")
                        },
                    )
                },
                onFailure = { err ->
                    accountMeta.update { it.copy(isUploadingSound = false) }
                    showSnackbar("Upload failed: ${err.localizedMessage ?: "Invalid audio"}")
                },
            )
        }
    }

    // --- Favorite & First-Time Guest Prompt ---

    fun toggleFavorite(sound: SoundEffectEntity) {
        val isAddingFavorite = !sound.isFavorite
        val isGuest = accountMeta.value.currentUser == null
        val alreadyPrompted = prefs.getBoolean(KEY_SHOWN_FIRST_FAVORITE_PROMPT, false)

        if (isAddingFavorite && isGuest && !alreadyPrompted) {
            prefs.edit().putBoolean(KEY_SHOWN_FIRST_FAVORITE_PROMPT, true).apply()
            accountMeta.update { it.copy(pendingFirstFavoriteSound = sound) }
            return
        }

        viewModelScope.launch {
            performFavoriteToggle(sound)
        }
    }

    fun loginFromFirstFavoritePrompt(activityContext: Context) {
        pendingActionAfterLogin = PendingAuthAction.FAVORITE_SOUND
        signInWithGoogle(activityContext)
    }

    fun continueFirstFavoriteLocally() {
        val sound = accountMeta.value.pendingFirstFavoriteSound
        accountMeta.update { it.copy(pendingFirstFavoriteSound = null) }
        pendingActionAfterLogin = PendingAuthAction.NONE
        if (sound != null) {
            viewModelScope.launch {
                performFavoriteToggle(sound, localOnlyNote = true)
            }
        }
    }

    fun dismissFirstFavoritePrompt() {
        accountMeta.update { it.copy(pendingFirstFavoriteSound = null) }
        pendingActionAfterLogin = PendingAuthAction.NONE
    }

    private suspend fun performFavoriteToggle(sound: SoundEffectEntity, localOnlyNote: Boolean = false) {
        val activeFolder = controls.value.selectedFolderFilter.let {
            if (it == SoundVaultUiState.FOLDER_ALL || it == SoundVaultUiState.FOLDER_UNSORTED) null else it
        }
        val result = repository.toggleFavorite(sound, activeFolder)
        result.onSuccess { nowFav ->
            val updated = repository.getSoundById(sound.id) ?: sound.copy(isFavorite = nowFav)
            val uid = accountMeta.value.currentUser?.uid
            if (uid != null) {
                if (nowFav) {
                    cloudRepository.saveSoundToCloud(uid, updated)
                } else {
                    cloudRepository.deleteSoundFromCloud(uid, updated.id)
                }
            }

            val msg = if (nowFav) {
                when {
                    localOnlyNote -> "Saved \"${sound.title}\" on this device (Log in anytime to sync)"
                    uid != null -> "Saved \"${sound.title}\" to your cloud Soundboard"
                    sound.sourceUrl.isNotBlank() && !sound.isOfflineAvailable ->
                        "Added \"${sound.title}\" & caching offline"
                    else -> "Added \"${sound.title}\" to Soundboard"
                }
            } else {
                "Removed \"${sound.title}\" from Soundboard"
            }
            showSnackbar(msg)
        }
    }

    // --- Playback, Volume, Pause, Repeat & Soundboard Management ---

    private fun triggerRemoteSoundById(soundId: String): String? {
        val current = uiState.value
        val sound = current.favoriteSounds.firstOrNull { it.id == soundId }
            ?: current.allLibrarySounds.firstOrNull { it.id == soundId }
            ?: return null
        playOrStopSound(sound)
        return sound.title
    }

    fun playOrStopSound(sound: SoundEffectEntity) {
        val currentPlaying = playbackEngine.activePlayingIds.value
        if (currentPlaying.contains(sound.id) && controls.value.loopMode) {
            playbackEngine.stopSound(sound.id)
            pcVoiceBridgeManager.stopSoundForPc(sound.id)
            return
        }
        val state = controls.value
        val pcState = pcVoiceBridgeManager.state.value

        if (pcState.isRunning && pcState.mixMainMenuSfxToPc) {
            pcVoiceBridgeManager.enqueueSoundForPc(
                sound = sound,
                pitchRate = state.pitchRate,
                loop = state.loopMode,
                overlapMode = state.overlapMode,
            )
        }

        val shouldPlayLocally = !pcState.isRunning || !pcState.mixMainMenuSfxToPc || pcState.monitorSfxLocallyOnPhone
        if (shouldPlayLocally) {
            playbackEngine.play(
                sound = sound,
                pitchRate = state.pitchRate,
                loop = state.loopMode,
                overlapMode = state.overlapMode,
                gameMixMode = state.gameMixMode,
            )
        }

        viewModelScope.launch {
            repository.recordPlayback(sound.id)
        }
    }

    fun setMasterVolume(volume: Float) {
        playbackEngine.setVolume(volume)
        pcVoiceBridgeManager.setMasterVolume(volume)
    }

    fun togglePauseResume() {
        val pausedNow = playbackEngine.togglePauseResume()
        pcVoiceBridgeManager.setSfxPaused(pausedNow)
    }

    fun stopSound(soundId: String) {
        playbackEngine.stopSound(soundId)
        pcVoiceBridgeManager.stopSoundForPc(soundId)
    }

    fun stopAllSounds() {
        playbackEngine.stopAll()
        pcVoiceBridgeManager.stopAllSfxForPc()
    }

    fun moveSoundToFolder(sound: SoundEffectEntity, targetFolderId: String?, targetFolderName: String) {
        viewModelScope.launch {
            val resolvedId = if (targetFolderId == SoundVaultUiState.FOLDER_UNSORTED || targetFolderId == SoundVaultUiState.FOLDER_ALL) {
                null
            } else {
                targetFolderId
            }
            repository.moveSoundToFolder(sound.id, resolvedId)
            val uid = accountMeta.value.currentUser?.uid
            if (uid != null) {
                val updated = repository.getSoundById(sound.id)
                if (updated != null && updated.isFavorite) {
                    cloudRepository.saveSoundToCloud(uid, updated)
                }
            }
            showSnackbar("Moved \"${sound.title}\" to $targetFolderName")
        }
    }

    fun selectFolderFilter(folderId: String) {
        controls.update { it.copy(selectedFolderFilter = folderId) }
    }

    fun createCustomFolder(name: String, iconKey: String, colorIndex: Int) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val folder = repository.createFolder(name, iconKey, colorIndex)
            controls.update { it.copy(selectedFolderFilter = folder.id) }
            val uid = accountMeta.value.currentUser?.uid
            if (uid != null) {
                cloudRepository.saveFolderToCloud(uid, folder)
            }
            showSnackbar("Created folder \"${folder.name}\"")
        }
    }

    fun deleteCustomFolder(folder: SoundFolderEntity) {
        viewModelScope.launch {
            repository.deleteCustomFolder(folder.id)
            if (controls.value.selectedFolderFilter == folder.id) {
                controls.update { it.copy(selectedFolderFilter = SoundVaultUiState.FOLDER_ALL) }
            }
            if (controls.value.selectedGameFolderId == folder.id) {
                controls.update { it.copy(selectedGameFolderId = null) }
            }
            val uid = accountMeta.value.currentUser?.uid
            if (uid != null) {
                cloudRepository.deleteFolderFromCloud(uid, folder.id)
                syncLocalBoardUpToCloud(uid)
            }
            showSnackbar("Deleted folder \"${folder.name}\" (pads kept in All)")
        }
    }

    fun onSearchQueryChange(query: String) {
        controls.update { it.copy(searchQuery = query, exploreDisplayLimit = 120) }
        searchDebounceJob?.cancel()
        if (query.trim().length >= 3) {
            searchDebounceJob = viewModelScope.launch {
                delay(650)
                fetchInternetSounds(query = query, category = controls.value.selectedLibraryCategory, silent = true)
            }
        }
    }

    fun loadMoreLibrarySounds() {
        controls.update { it.copy(exploreDisplayLimit = it.exploreDisplayLimit + 150) }
    }

    fun triggerInternetSearch() {
        searchDebounceJob?.cancel()
        viewModelScope.launch {
            fetchInternetSounds(
                query = controls.value.searchQuery,
                category = controls.value.selectedLibraryCategory,
                silent = false,
            )
        }
    }

    fun selectLibraryCategory(category: String) {
        controls.update { it.copy(selectedLibraryCategory = category, exploreDisplayLimit = 120) }
    }

    fun refreshViralFeed(manualPull: Boolean = true) {
        if (controls.value.isRefreshingFeed) return
        viewModelScope.launch {
            controls.update { it.copy(isRefreshingFeed = true) }
            val query = controls.value.searchQuery
            val category = controls.value.selectedLibraryCategory
            val result = repository.searchInternet(query, category)
            val now = System.currentTimeMillis()
            controls.update { it.copy(isRefreshingFeed = false, lastFeedRefreshMs = now) }
            result.fold(
                onSuccess = { sounds ->
                    if (manualPull) {
                        showSnackbar(
                            if (sounds.isNotEmpty()) {
                                "Refreshed ${sounds.size} viral Myinstants sounds"
                            } else {
                                "Viral Myinstants feed up to date"
                            },
                        )
                    }
                },
                onFailure = {
                    if (manualPull) {
                        showSnackbar("Offline — showing bundled Myinstants viral catalog")
                    }
                },
            )
        }
    }

    private suspend fun refreshViralFeedSilent(category: String) {
        controls.update { it.copy(isRefreshingFeed = true) }
        repository.searchInternet("", category)
        controls.update {
            it.copy(
                isRefreshingFeed = false,
                lastFeedRefreshMs = System.currentTimeMillis(),
            )
        }
    }

    private fun toggleFavoriteById(soundId: String): Boolean {
        val target = uiState.value.allLibrarySounds.firstOrNull { it.id == soundId }
            ?: uiState.value.favoriteSounds.firstOrNull { it.id == soundId }
            ?: return false
        viewModelScope.launch {
            performFavoriteToggle(target)
        }
        return !target.isFavorite
    }

    private fun handleRemotePcControl(key: String, value: String) {
        when (key) {
            "volume" -> value.toFloatOrNull()?.let { setMasterVolume(it) }
            "pause" -> togglePauseResume()
            "repeat" -> toggleLoopMode()
            "overlap" -> toggleOverlapMode()
            "pitch" -> value.toFloatOrNull()?.let { setPitchRate(it) }
            "micMute" -> togglePcMicMute()
            "mixSfx" -> toggleMixMainMenuSfxToPc()
            "monitorPhone" -> toggleMonitorSfxLocally()
            "micGain" -> value.toFloatOrNull()?.let { setPcMicGain(it) }
            "sfxGain" -> value.toFloatOrNull()?.let { setPcSfxGain(it) }
        }
    }

    private suspend fun fetchInternetSounds(query: String, category: String, silent: Boolean) {
        controls.update { it.copy(isSearchingInternet = true, internetStatusMessage = null) }
        val result = repository.searchInternet(query, category)
        result.fold(
            onSuccess = { sounds ->
                controls.update { state ->
                    state.copy(
                        isSearchingInternet = false,
                        lastFeedRefreshMs = System.currentTimeMillis(),
                        internetSearchIds = if (query.isNotBlank()) sounds.map { it.id }.toSet() else state.internetSearchIds,
                        internetStatusMessage = if (!silent && sounds.isEmpty()) {
                            "No extra web matches for \"$query\". Showing local 4,100+ Myinstants library."
                        } else if (!silent && sounds.isNotEmpty()) {
                            "Loaded ${sounds.size} viral sounds from Myinstants"
                        } else null,
                    )
                }
            },
            onFailure = {
                controls.update { state ->
                    state.copy(
                        isSearchingInternet = false,
                        internetStatusMessage = if (!silent) {
                            "Offline — showing bundled 4,100+ Myinstants viral library"
                        } else null,
                    )
                }
            },
        )
    }

    fun downloadSoundOffline(sound: SoundEffectEntity) {
        viewModelScope.launch {
            val res = repository.downloadForOffline(sound)
            res.fold(
                onSuccess = { showSnackbar("\"${sound.title}\" saved offline") },
                onFailure = { e -> showSnackbar("Download failed: ${e.localizedMessage ?: "Check network"}") },
            )
        }
    }

    fun downloadAllFavoritesOffline() {
        viewModelScope.launch {
            showSnackbar("Caching all missing favorites offline...")
            repository.downloadAllMissingFavorites()
            showSnackbar("All favorites are offline-ready")
        }
    }

    fun pruneNonFavoriteCache() {
        viewModelScope.launch {
            val cleared = repository.pruneNonFavoriteCache()
            showSnackbar(
                if (cleared > 0) "Cleared $cleared temporary cached sounds"
                else "No temporary cache files to clear",
            )
        }
    }

    fun removeOfflineCacheForSound(sound: SoundEffectEntity) {
        viewModelScope.launch {
            repository.removeOfflineCacheForSound(sound)
            showSnackbar("Removed offline download for \"${sound.title}\"")
        }
    }

    fun setPitchRate(rate: Float) {
        controls.update { it.copy(pitchRate = rate) }
    }

    fun toggleLoopMode() {
        val nextLoop = !controls.value.loopMode
        controls.update { it.copy(loopMode = nextLoop) }
        playbackEngine.setLoopingForActive(nextLoop)
        pcVoiceBridgeManager.setLoopingForActive(nextLoop)
    }

    fun toggleOverlapMode() {
        controls.update { it.copy(overlapMode = !it.overlapMode) }
    }

    fun toggleOfflineOnlyFilter() {
        controls.update { it.copy(offlineOnlyFilter = !it.offlineOnlyFilter, exploreDisplayLimit = 120) }
    }

    fun toggleDarkTheme() {
        controls.update { it.copy(isDarkTheme = !it.isDarkTheme) }
    }

    // --- Game Connect Actions ---

    fun refreshGameConnectInfo() {
        viewModelScope.launch {
            val (games, output) = withContext(Dispatchers.IO) {
                gameConnectManager.loadInstalledGames() to gameConnectManager.detectActiveAudioOutput()
            }
            controls.update { state ->
                val keptSelection = state.selectedGamePackage?.takeIf { pkg ->
                    games.any { it.packageName == pkg }
                } ?: games.firstOrNull()?.packageName
                state.copy(
                    installedGames = games,
                    selectedGamePackage = keptSelection,
                    activeAudioOutput = output,
                )
            }
        }
    }

    fun toggleGameMixMode() {
        val next = !controls.value.gameMixMode
        controls.update { it.copy(gameMixMode = next) }
        showSnackbar(
            if (next) "Game Audio Mix enabled"
            else "Standard Media Mode enabled",
        )
    }

    fun toggleGameBridge() {
        if (gameBridgeServer.state.value.isRunning) {
            gameBridgeServer.stop()
            showSnackbar("LAN Game Bridge stopped")
        } else {
            gameBridgeServer.start(8765)
            showSnackbar("LAN Game Bridge active on Wi-Fi")
        }
    }

    fun selectGameForQuickConnect(packageName: String?) {
        controls.update { it.copy(selectedGamePackage = packageName) }
    }

    fun selectGameSoundFolder(folderId: String?) {
        controls.update { it.copy(selectedGameFolderId = folderId) }
        if (controls.value.isGameBarRunning) {
            val gameName = controls.value.installedGames
                .firstOrNull { it.packageName == controls.value.selectedGamePackage }
                ?.appName ?: "Active Game"
            runCatching {
                GamePlaybackService.startGameBar(getApplication(), gameName, folderId)
            }
        }
    }

    fun setGameBarActive(active: Boolean) {
        val app = getApplication<Application>()
        if (active) {
            val gameName = controls.value.installedGames
                .firstOrNull { it.packageName == controls.value.selectedGamePackage }
                ?.appName ?: "Active Game"
            val result = runCatching {
                GamePlaybackService.startGameBar(app, gameName, controls.value.selectedGameFolderId)
            }
            result.onSuccess {
                controls.update { it.copy(isGameBarRunning = true) }
                showSnackbar("In-Game Soundbar pinned in notification shade")
            }.onFailure { err ->
                showSnackbar("Unable to start In-Game Soundbar: ${err.localizedMessage ?: "Permission required"}")
            }
        } else {
            runCatching { GamePlaybackService.stopGameBar(app) }
            controls.update { it.copy(isGameBarRunning = false) }
            showSnackbar("In-Game Soundbar removed")
        }
    }

    fun launchConnectedGame(packageName: String, startBarIfPermitted: Boolean) {
        val app = getApplication<Application>()
        val game = controls.value.installedGames.firstOrNull { it.packageName == packageName }
        if (startBarIfPermitted) {
            runCatching {
                GamePlaybackService.startGameBar(
                    context = app,
                    gameName = game?.appName ?: "Active Game",
                    folderId = controls.value.selectedGameFolderId,
                )
                controls.update { it.copy(isGameBarRunning = true) }
            }
        }
        val launched = gameConnectManager.launchGame(packageName)
        if (!launched) {
            showSnackbar("Could not launch ${game?.appName ?: "game"}")
        }
    }

    // --- PC Wi-Fi Mic & VC Link Actions ---

    fun refreshPcLinkInfo() {
        val hadPerm = pcVoiceBridgeManager.state.value.hasMicPermission
        pcVoiceBridgeManager.refreshNetworkAndPermission()
        val nowPerm = pcVoiceBridgeManager.state.value.hasMicPermission
        if (pcVoiceBridgeManager.state.value.isRunning && !hadPerm && nowPerm) {
            runCatching { PcMicStreamService.startService(getApplication()) }
        }
    }

    fun startPcLink() {
        val app = getApplication<Application>()
        pcVoiceBridgeManager.refreshNetworkAndPermission()
        pcVoiceBridgeManager.start()
        runCatching { PcMicStreamService.startService(app) }
        val url = pcVoiceBridgeManager.state.value.pcWebUrl
        showSnackbar(
            if (url.isNotBlank()) "PC Wi-Fi Link active at $url"
            else "PC Wi-Fi Link started",
        )
    }

    fun stopPcLink() {
        val app = getApplication<Application>()
        pcVoiceBridgeManager.stop()
        runCatching { PcMicStreamService.stopService(app) }
        showSnackbar("PC Wi-Fi Link disconnected")
    }

    fun togglePcMicMute() {
        val next = !pcVoiceBridgeManager.state.value.isMicMuted
        pcVoiceBridgeManager.setMicMuted(next)
        showSnackbar(if (next) "Phone microphone muted for PC" else "Phone microphone live on PC")
    }

    fun toggleMixMainMenuSfxToPc() {
        val next = !pcVoiceBridgeManager.state.value.mixMainMenuSfxToPc
        pcVoiceBridgeManager.setMixMainMenuSfxToPc(next)
        showSnackbar(
            if (next) "Main-menu sounds stream into PC VC"
            else "Main-menu sounds play locally only",
        )
    }

    fun toggleMonitorSfxLocally() {
        val next = !pcVoiceBridgeManager.state.value.monitorSfxLocallyOnPhone
        pcVoiceBridgeManager.setMonitorSfxLocallyOnPhone(next)
        showSnackbar(
            if (next) "Phone speaker monitoring enabled"
            else "Phone speaker muted during PC VC (prevents mic echo)",
        )
    }

    fun setPcMicGain(gain: Float) {
        pcVoiceBridgeManager.setMicGain(gain)
    }

    fun setPcSfxGain(gain: Float) {
        pcVoiceBridgeManager.setSfxGain(gain)
    }

    fun getPcPythonScript(): String {
        val st = pcVoiceBridgeManager.state.value
        val host = st.wifiIp.ifBlank { "192.168.1.100" }
        return pcVoiceBridgeManager.buildPythonPcClientScript(
            host = host,
            tcpPort = st.tcpPcmPort,
            httpPort = st.webPort,
        )
    }

    fun showInfoMessage(message: String) {
        showSnackbar(message)
    }

    fun clearSnackbar() {
        playbackEngine.clearError()
        pcVoiceBridgeManager.clearError()
        controls.update { it.copy(snackbarMessage = null) }
    }

    private fun showSnackbar(message: String) {
        controls.update { it.copy(snackbarMessage = message) }
    }

    override fun onCleared() {
        super.onCleared()
        stopCloudListeners()
        gameBridgeServer.stop()
    }

    private data class DataBundle(
        val folders: List<SoundFolderEntity>,
        val favorites: List<SoundEffectEntity>,
        val libraryBundle: ProcessedLibraryBundle,
        val playbackMeta: PlaybackMeta,
        val downloadingIds: Set<String>,
    )

    private data class RuntimeMetaBundle(
        val bridgeState: GameBridgeState,
        val pcState: PcLinkState,
        val acctState: AccountMetaState,
    )

    companion object {
        private const val PREFS_NAME = "soundvault_account_prefs"
        private const val KEY_GUEST_MODE = "use_without_account"
        private const val KEY_SHOWN_FIRST_FAVORITE_PROMPT = "shown_first_favorite_prompt"
    }
}
