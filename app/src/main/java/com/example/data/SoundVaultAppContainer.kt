package com.example.data

import android.content.Context
import com.example.audio.SoundPlaybackEngine
import com.example.data.cloud.AuthCredentialHelper
import com.example.data.cloud.CloudSoundRepository
import com.example.data.local.SoundVaultDatabase
import com.example.data.remote.InternetSoundService
import com.example.data.storage.OfflineAudioCacheManager
import com.example.game.GameConnectManager
import com.example.pc.PcVoiceBridgeManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class SoundVaultAppContainer private constructor(appContext: Context) {

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val database: SoundVaultDatabase = SoundVaultDatabase.getInstance(appContext)
    val cacheManager: OfflineAudioCacheManager = OfflineAudioCacheManager(appContext, okHttpClient)
    val internetService: InternetSoundService = InternetSoundService(okHttpClient)
    val cloudRepository: CloudSoundRepository = CloudSoundRepository(appContext)
    val authCredentialHelper: AuthCredentialHelper = AuthCredentialHelper(appContext)
    val repository: SoundRepository = SoundRepository(
        context = appContext,
        dao = database.soundVaultDao(),
        cacheManager = cacheManager,
        internetSoundService = internetService,
    )
    val playbackEngine: SoundPlaybackEngine = SoundPlaybackEngine(appContext)
    val gameConnectManager: GameConnectManager = GameConnectManager(appContext)
    val pcVoiceBridgeManager: PcVoiceBridgeManager = PcVoiceBridgeManager(appContext, cacheManager)

    companion object {
        @Volatile
        private var instance: SoundVaultAppContainer? = null

        fun getInstance(context: Context): SoundVaultAppContainer {
            return instance ?: synchronized(this) {
                instance ?: SoundVaultAppContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}
