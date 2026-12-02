package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.OfflineStorageStats
import com.example.ui.components.formatBytes
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.StudioOfflineGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineStorageSheet(
    stats: OfflineStorageStats,
    onDownloadAllFavorites: () -> Unit,
    onPruneNonFavoriteCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val offlineRatio = if (stats.favoriteCount > 0) {
        stats.favoriteOfflineCount.toFloat() / stats.favoriteCount.toFloat()
    } else 1f

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(26.dp),
                )
                Column {
                    Text(
                        text = "Offline Storage & Cache",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "${stats.totalCachedCount} audio files cached • ${formatBytes(stats.totalCachedBytes)}",
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                                imageVector = Icons.Rounded.OfflinePin,
                                contentDescription = null,
                                tint = StudioOfflineGreen,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Favorites Offline Readiness",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        Text(
                            text = "${stats.favoriteOfflineCount}/${stats.favoriteCount}",
                            style = MonoTelemetryStyle,
                            color = StudioOfflineGreen,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { offlineRatio.coerceIn(0f, 1f) },
                        color = StudioOfflineGreen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                    Text(
                        text = "Favorites are stored in app-private internal storage (filesDir/offline_sounds) with Room metadata tracking so they play anytime without internet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onDownloadAllFavorites,
                    enabled = stats.favoriteOfflineCount < stats.favoriteCount,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cache_all_favorites_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cache Favorites")
                }

                OutlinedButton(
                    onClick = onPruneNonFavoriteCache,
                    enabled = stats.nonFavoriteCachedCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("prune_cache_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Prune (${formatBytes(stats.nonFavoriteCachedBytes)})")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
