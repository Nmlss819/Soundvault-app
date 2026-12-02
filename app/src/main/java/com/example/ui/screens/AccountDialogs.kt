package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.cloud.AuthAccountInfo
import com.example.data.model.SoundEffectEntity
import com.example.ui.theme.MonoTelemetryStyle
import com.example.ui.theme.StudioOfflineGreen

@Composable
fun FirstFavoriteLoginDialog(
    sound: SoundEffectEntity,
    isSigningIn: Boolean,
    onLoginWithGoogle: () -> Unit,
    onContinueLocally: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Devices,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(34.dp),
            )
        },
        title = {
            Text(
                text = "Save Sounds Across Any Device",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "You're currently browsing without an account. Log in to save \"${sound.title}\" and your soundboards to the cloud so you can play them across any device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "You can also keep using local device storage without signing in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onLoginWithGoogle,
                enabled = !isSigningIn,
                modifier = Modifier.testTag("favorite_prompt_login_button"),
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Log in with Google")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onContinueLocally,
                modifier = Modifier.testTag("favorite_prompt_guest_button"),
            ) {
                Text("Keep Locally")
            }
        },
        modifier = Modifier.testTag("first_favorite_login_dialog"),
    )
}

@Composable
fun AccountRequiredForUploadDialog(
    isSigningIn: Boolean,
    onLoginWithGoogle: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.CloudUpload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            )
        },
        title = {
            Text(
                text = "Account Required to Upload",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = "Uploading custom sounds requires an account so your audio clips are backed up and ready to play on any device. Sign in with Google to upload sounds.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onLoginWithGoogle,
                enabled = !isSigningIn,
                modifier = Modifier.testTag("upload_login_button"),
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Log in with Google")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("upload_login_cancel_button"),
            ) {
                Text("Cancel")
            }
        },
        modifier = Modifier.testTag("upload_requires_account_dialog"),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountStatusSheet(
    user: AuthAccountInfo?,
    isCloudSyncing: Boolean,
    cloudSyncedCount: Int,
    onSyncNow: () -> Unit,
    onOpenUpload: () -> Unit,
    onSignInFromGuest: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = if (user != null) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = user?.displayName ?: "Guest Session (Local Only)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = user?.email?.ifBlank { "Signed in with Google" }
                            ?: "Soundboards stay on this device only",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (user != null) StudioOfflineGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = if (user != null) "CLOUD SYNC" else "GUEST",
                        style = MonoTelemetryStyle,
                        color = if (user != null) StudioOfflineGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (user != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (isCloudSyncing) Icons.Rounded.CloudSync else Icons.Rounded.CloudDone,
                                contentDescription = null,
                                tint = StudioOfflineGreen,
                            )
                            Column {
                                Text(
                                    text = if (isCloudSyncing) "Syncing soundboard..." else "Synced across devices",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = "$cloudSyncedCount sounds saved in your cloud vault",
                                    style = MonoTelemetryStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(
                            onClick = onSyncNow,
                            enabled = !isCloudSyncing,
                            modifier = Modifier.testTag("account_sync_now_button"),
                        ) {
                            Text("Sync")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onOpenUpload()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_sheet_upload_button"),
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Upload Sound")
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("account_sign_out_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sign Out")
                    }
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = "Sign in with Google to save favorite soundboards across all your devices and unlock custom sound uploads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }

                Button(
                    onClick = onSignInFromGuest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_sheet_login_button"),
                ) {
                    Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign In / Switch Account")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
