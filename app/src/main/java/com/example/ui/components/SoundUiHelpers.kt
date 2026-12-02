package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.FolderPaletteColors
import java.util.Locale

fun folderAccentColor(colorIndex: Int): Color {
    return FolderPaletteColors[colorIndex.mod(FolderPaletteColors.size)]
}

fun folderIconForKey(key: String): ImageVector = when (key) {
    "bolt" -> Icons.Rounded.Bolt
    "laugh" -> Icons.Rounded.SentimentVerySatisfied
    "gamepad" -> Icons.Rounded.SportsEsports
    "rocket" -> Icons.Rounded.RocketLaunch
    "music" -> Icons.Rounded.MusicNote
    "star" -> Icons.Rounded.Star
    "fire" -> Icons.Rounded.LocalFireDepartment
    "nature" -> Icons.Rounded.Thunderstorm
    "alert" -> Icons.Rounded.NotificationsActive
    else -> Icons.Rounded.Folder
}

fun categoryIcon(category: String): ImageVector = when (category) {
    "Trending & Viral" -> Icons.Rounded.Whatshot
    "Memes" -> Icons.Rounded.SentimentVerySatisfied
    "Sound Effects" -> Icons.Rounded.GraphicEq
    "Games" -> Icons.Rounded.SportsEsports
    "Reactions" -> Icons.Rounded.TheaterComedy
    "Anime & Manga" -> Icons.Rounded.RocketLaunch
    "Movies & TV" -> Icons.Rounded.Movie
    "Pranks" -> Icons.Rounded.NotificationsActive
    "Music" -> Icons.Rounded.MusicNote
    "TikTok Trends" -> Icons.Rounded.LocalFireDepartment
    "Sports" -> Icons.Rounded.SportsSoccer
    else -> Icons.Rounded.AutoAwesome
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    } else {
        String.format(Locale.US, "%.2f MB", kb / 1024.0)
    }
}

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "STREAM"
    val secs = ms / 1000.0
    return String.format(Locale.US, "%.1fs", secs)
}

@Composable
fun AnimatedEqualizerBars(
    color: Color,
    barCount: Int = 4,
    maxHeight: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val p1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Reverse),
        label = "b1",
    )
    val p2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(340, easing = LinearEasing), RepeatMode.Reverse),
        label = "b2",
    )
    val p3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(210, easing = LinearEasing), RepeatMode.Reverse),
        label = "b3",
    )
    val p4 by transition.animateFloat(
        initialValue = 0.8f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(290, easing = LinearEasing), RepeatMode.Reverse),
        label = "b4",
    )
    val heights = listOf(p1, p2, p3, p4)

    Row(
        modifier = modifier.height(maxHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (i in 0 until barCount) {
            val fraction = heights[i % heights.size]
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(maxHeight * fraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
        }
    }
}
