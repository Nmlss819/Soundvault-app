package com.example.ui.screens

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.cloud.CloudSoundRepository
import com.example.data.model.SoundFolderEntity
import com.example.ui.components.formatBytes
import com.example.ui.theme.FolderPaletteColors
import com.example.ui.theme.MonoTelemetryStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PickedAudioMeta(
    val displayName: String,
    val bytes: ByteArray,
    val format: String,
    val durationMs: Long,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UploadSoundDialog(
    folders: List<SoundFolderEntity>,
    isUploading: Boolean,
    onDismiss: () -> Unit,
    onUpload: (
        title: String,
        category: String,
        folderId: String?,
        colorIndex: Int,
        sourceUrl: String,
        fileBytes: ByteArray?,
        format: String,
        durationMs: Long,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var useUrlMode by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Uploaded") }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var selectedColorIndex by remember { mutableIntStateOf(0) }
    var sourceUrl by remember { mutableStateOf("") }
    var pickedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pickedFileName by remember { mutableStateOf<String?>(null) }
    var pickedFormat by remember { mutableStateOf("MP3") }
    var pickedDurationMs by remember { mutableLongStateOf(1500L) }
    var fileValidationError by remember { mutableStateOf<String?>(null) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            fileValidationError = null
            val loaded = withContext(Dispatchers.IO) { readPickedAudio(context, uri) }
            loaded.fold(
                onSuccess = { meta ->
                    if (meta.bytes.size > CloudSoundRepository.MAX_UPLOAD_BINARY_BYTES) {
                        pickedBytes = null
                        pickedFileName = meta.displayName
                        fileValidationError =
                            "File is ${formatBytes(meta.bytes.size.toLong())}. Max cloud audio file size is 450 KB (use a short clip or Audio URL mode)."
                    } else {
                        pickedBytes = meta.bytes
                        pickedFileName = meta.displayName
                        pickedFormat = meta.format
                        pickedDurationMs = meta.durationMs
                        if (title.isBlank()) {
                            title = meta.displayName.substringBeforeLast('.').take(50)
                        }
                    }
                },
                onFailure = { err ->
                    fileValidationError = err.localizedMessage ?: "Could not read selected audio file"
                },
            )
        }
    }

    val categories = listOf("Uploaded", "Memes", "Games", "Anime", "Music", "Sci-Fi")

    AlertDialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Rounded.CloudUpload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Upload Sound to Cloud") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !useUrlMode,
                        onClick = { useUrlMode = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = { Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    ) {
                        Text("Audio File")
                    }
                    SegmentedButton(
                        selected = useUrlMode,
                        onClick = { useUrlMode = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    ) {
                        Text("Audio URL")
                    }
                }

                if (!useUrlMode) {
                    OutlinedButton(
                        onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pick_audio_file_button"),
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (pickedFileName != null && pickedBytes != null) {
                                "${pickedFileName} (${formatBytes(pickedBytes!!.size.toLong())})"
                            } else {
                                "Choose Audio Clip (MP3/WAV <= 450 KB)"
                            },
                            maxLines = 1,
                        )
                    }
                    if (!fileValidationError.isNullOrBlank()) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                text = fileValidationError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = sourceUrl,
                        onValueChange = { sourceUrl = it },
                        label = { Text("Direct Audio URL (.mp3 / .wav)") },
                        placeholder = { Text("https://example.com/sound.mp3") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("upload_url_input"),
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Sound Title") },
                    placeholder = { Text("e.g. Custom Victory Horn") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("upload_title_input"),
                )

                Text(
                    text = "CATEGORY",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) },
                        )
                    }
                }

                if (folders.isNotEmpty()) {
                    Text(
                        text = "SOUNDBOARD FOLDER",
                        style = MonoTelemetryStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = selectedFolderId == null,
                            onClick = { selectedFolderId = null },
                            label = { Text("Unsorted") },
                        )
                        folders.forEach { folder ->
                            FilterChip(
                                selected = selectedFolderId == folder.id,
                                onClick = { selectedFolderId = folder.id },
                                label = { Text(folder.name) },
                            )
                        }
                    }
                }

                Text(
                    text = "PAD COLOR",
                    style = MonoTelemetryStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FolderPaletteColors.forEachIndexed { index, color ->
                        val isChosen = selectedColorIndex == index
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(
                                    if (isChosen) Modifier.border(2.5.dp, Color.White, CircleShape)
                                    else Modifier,
                                )
                                .clickable { selectedColorIndex = index },
                        )
                    }
                }
            }
        },
        confirmButton = {
            val canSubmit = !isUploading && title.isNotBlank() &&
                ((!useUrlMode && pickedBytes != null) || (useUrlMode && sourceUrl.trim().startsWith("http")))
            Button(
                onClick = {
                    val url = if (useUrlMode) sourceUrl.trim() else ""
                    val bytes = if (useUrlMode) null else pickedBytes
                    val format = if (useUrlMode) {
                        when {
                            url.lowercase().contains(".wav") -> "WAV"
                            url.lowercase().contains(".ogg") -> "OGG"
                            else -> "MP3"
                        }
                    } else pickedFormat
                    onUpload(
                        title.trim(),
                        category,
                        selectedFolderId,
                        selectedColorIndex,
                        url,
                        bytes,
                        format,
                        pickedDurationMs,
                    )
                },
                enabled = canSubmit,
                modifier = Modifier.testTag("confirm_upload_sound_button"),
            ) {
                if (isUploading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Uploading...")
                } else {
                    Text("Upload Sound")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isUploading,
            ) {
                Text("Cancel")
            }
        },
        modifier = Modifier.testTag("upload_sound_dialog"),
    )
}

private fun readPickedAudio(context: Context, uri: Uri): Result<PickedAudioMeta> = runCatching {
    val resolver = context.contentResolver
    var fileName = "custom_sound.mp3"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) {
            fileName = cursor.getString(idx) ?: fileName
        }
    }

    val bytes = resolver.openInputStream(uri)?.use { stream ->
        stream.readBytes()
    } ?: error("Unable to open selected audio file")

    require(bytes.size > 128) { "Selected audio file is empty" }

    val mime = resolver.getType(uri).orEmpty().lowercase()
    val lowerName = fileName.lowercase()
    val format = when {
        mime.contains("wav") || lowerName.endsWith(".wav") -> "WAV"
        mime.contains("ogg") || lowerName.endsWith(".ogg") -> "OGG"
        mime.contains("mp4") || mime.contains("m4a") || lowerName.endsWith(".m4a") -> "M4A"
        else -> "MP3"
    }

    val durationMs = runCatching {
        val mmr = MediaMetadataRetriever()
        mmr.setDataSource(context, uri)
        val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1500L
        mmr.release()
        dur
    }.getOrDefault(1500L)

    PickedAudioMeta(
        displayName = fileName,
        bytes = bytes,
        format = format,
        durationMs = durationMs,
    )
}
