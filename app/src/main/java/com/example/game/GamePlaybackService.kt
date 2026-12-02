package com.example.game

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.SoundVaultAppContainer
import com.example.data.model.SoundEffectEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Persistent MediaPlayback foreground service providing 1-tap quick-fire sound buttons
 * directly inside the Android notification shade while playing any mobile game.
 */
class GamePlaybackService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = SoundVaultAppContainer.getInstance(applicationContext)
        when (intent?.action) {
            ACTION_PLAY_SOUND -> {
                val soundId = intent.getStringExtra(EXTRA_SOUND_ID)
                if (!soundId.isNullOrBlank()) {
                    serviceScope.launch {
                        val sound = container.database.soundVaultDao().getSoundById(soundId)
                        if (sound != null) {
                            container.playbackEngine.play(
                                sound = sound,
                                pitchRate = 1.0f,
                                loop = false,
                                overlapMode = true,
                                gameMixMode = true,
                            )
                            container.repository.recordPlayback(sound.id)
                        }
                    }
                }
            }

            ACTION_STOP_ALL -> {
                container.playbackEngine.stopAll()
            }

            ACTION_STOP_SERVICE -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                val gameName = intent?.getStringExtra(EXTRA_GAME_NAME) ?: "Active Game"
                val folderId = intent?.getStringExtra(EXTRA_FOLDER_ID)
                ensureChannel()
                serviceScope.launch {
                    val all = container.database.soundVaultDao().getAllSoundsSnapshot()
                    val quickSounds = all
                        .filter { it.isFavorite && (folderId == null || it.folderId == folderId) }
                        .ifEmpty { all.filter { it.isFavorite } }
                        .take(3)
                    val notification = buildNotification(gameName, quickSounds)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun buildNotification(
        gameName: String,
        quickSounds: List<SoundEffectEntity>,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Game Soundbar • $gameName")
            .setContentText(
                if (quickSounds.isNotEmpty()) {
                    "Tap a button below to play directly in-game"
                } else {
                    "Game Audio Mix active"
                },
            )
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        quickSounds.forEachIndexed { idx, sound ->
            val playIntent = Intent(this, GamePlaybackService::class.java).apply {
                action = ACTION_PLAY_SOUND
                putExtra(EXTRA_SOUND_ID, sound.id)
            }
            val pendingPlay = PendingIntent.getService(
                this,
                100 + idx,
                playIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, sound.title.take(14), pendingPlay)
        }

        if (quickSounds.size < 3) {
            val stopIntent = Intent(this, GamePlaybackService::class.java).apply {
                action = ACTION_STOP_ALL
            }
            val pendingStop = PendingIntent.getService(
                this,
                200,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Stop", pendingStop)
        }

        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "In-Game Soundbar",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Quick-trigger soundboard buttons while playing games"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val CHANNEL_ID = "game_soundbar"
        private const val NOTIFICATION_ID = 9042

        const val ACTION_PLAY_SOUND = "com.example.game.ACTION_PLAY_SOUND"
        const val ACTION_STOP_ALL = "com.example.game.ACTION_STOP_ALL"
        const val ACTION_STOP_SERVICE = "com.example.game.ACTION_STOP_SERVICE"
        const val EXTRA_SOUND_ID = "extra_sound_id"
        const val EXTRA_GAME_NAME = "extra_game_name"
        const val EXTRA_FOLDER_ID = "extra_folder_id"

        fun startGameBar(context: Context, gameName: String, folderId: String?) {
            val intent = Intent(context, GamePlaybackService::class.java).apply {
                putExtra(EXTRA_GAME_NAME, gameName)
                if (folderId != null) putExtra(EXTRA_FOLDER_ID, folderId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopGameBar(context: Context) {
            val intent = Intent(context, GamePlaybackService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }
    }
}
