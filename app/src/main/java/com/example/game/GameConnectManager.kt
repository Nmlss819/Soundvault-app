package com.example.game

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

data class InstalledGameInfo(
    val packageName: String,
    val appName: String,
)

class GameConnectManager(private val context: Context) {

    fun loadInstalledGames(): List<InstalledGameInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val myPackage = context.packageName
        return activities
            .mapNotNull { resolveInfo ->
                val appInfo = resolveInfo.activityInfo?.applicationInfo ?: return@mapNotNull null
                if (appInfo.packageName == myPackage) return@mapNotNull null
                val isGame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appInfo.category == ApplicationInfo.CATEGORY_GAME
                } else {
                    @Suppress("DEPRECATION")
                    (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                }
                if (!isGame) return@mapNotNull null
                val label = resolveInfo.loadLabel(pm).toString().trim()
                if (label.isBlank()) return@mapNotNull null
                InstalledGameInfo(
                    packageName = appInfo.packageName,
                    appName = label,
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.appName.lowercase() }
    }

    fun launchGame(packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return true
    }

    fun detectActiveAudioOutput(): String {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return "Device Speaker"
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val priorityTypes = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "Bluetooth Audio",
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO to "Bluetooth Headset",
            AudioDeviceInfo.TYPE_WIRED_HEADSET to "Wired Headset",
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES to "Wired Headphones",
            AudioDeviceInfo.TYPE_USB_HEADSET to "USB Gaming Headset",
            AudioDeviceInfo.TYPE_USB_DEVICE to "USB Audio",
        )
        for ((type, label) in priorityTypes) {
            if (outputs.any { it.type == type }) return label
        }
        return "Device Speaker"
    }
}
