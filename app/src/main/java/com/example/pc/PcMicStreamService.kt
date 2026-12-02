package com.example.pc

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.SoundVaultAppContainer

/**
 * Foreground service keeping the Wi-Fi Phone Mic & Main-Menu Soundboard VC stream active
 * even while switching tabs or minimizing to play games.
 */
class PcMicStreamService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = SoundVaultAppContainer.getInstance(applicationContext)
        val manager = container.pcVoiceBridgeManager

        when (intent?.action) {
            ACTION_TOGGLE_MUTE -> {
                val currentlyMuted = manager.state.value.isMicMuted
                manager.setMicMuted(!currentlyMuted)
                postUpdatedNotification(manager)
            }

            ACTION_STOP_ALL_SFX -> {
                container.playbackEngine.stopAll()
                manager.stopAllSfxForPc()
            }

            ACTION_DISCONNECT -> {
                manager.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                ensureChannel()
                if (!manager.state.value.isRunning) {
                    manager.start()
                }
                val notification = buildNotification(manager)
                val hasMicPermission = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val fgsType = if (hasMicPermission) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    }
                    startForeground(NOTIFICATION_ID, notification, fgsType)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
        return START_STICKY
    }

    private fun postUpdatedNotification(manager: PcVoiceBridgeManager) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(manager))
    }

    private fun buildNotification(manager: PcVoiceBridgeManager): Notification {
        val st = manager.state.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val muteIntent = PendingIntent.getService(
            this,
            301,
            Intent(this, PcMicStreamService::class.java).apply { action = ACTION_TOGGLE_MUTE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopSfxIntent = PendingIntent.getService(
            this,
            302,
            Intent(this, PcMicStreamService::class.java).apply { action = ACTION_STOP_ALL_SFX },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            303,
            Intent(this, PcMicStreamService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val statusSummary = when {
            !st.hasMicPermission -> "SFX-only Wi-Fi VC • ${st.pcWebUrl}"
            st.isMicMuted -> "Phone Mic Muted • ${st.pcWebUrl}"
            else -> "Phone Mic + SFX Live • ${st.pcWebUrl}"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("PC Mic & VC Bridge")
            .setContentText(statusSummary)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, if (st.isMicMuted) "Unmute Mic" else "Mute Mic", muteIntent)
            .addAction(0, "Stop SFX", stopSfxIntent)
            .addAction(0, "Disconnect", disconnectIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "PC Wi-Fi Mic Bridge",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Streams phone microphone and soundboard effects to PC over Wi-Fi"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "pc_mic_bridge"
        private const val NOTIFICATION_ID = 9043

        const val ACTION_TOGGLE_MUTE = "com.example.pc.ACTION_TOGGLE_MUTE"
        const val ACTION_STOP_ALL_SFX = "com.example.pc.ACTION_STOP_ALL_SFX"
        const val ACTION_DISCONNECT = "com.example.pc.ACTION_DISCONNECT"

        fun startService(context: Context) {
            val intent = Intent(context, PcMicStreamService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopService(context: Context) {
            val intent = Intent(context, PcMicStreamService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }
}
