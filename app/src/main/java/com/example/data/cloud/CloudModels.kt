package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

data class AuthAccountInfo(
    val uid: String,
    val displayName: String,
    val email: String,
    val photoUrl: String,
)

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CloudFolder(
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val iconKey: String = "folder",
    val colorIndex: Int = 0,
    val isSystemDefault: Boolean = false,
    val sortOrder: Int = 100,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CloudSound(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val description: String = "",
    val category: String = "Uploaded",
    val sourceType: String = "BUILT_IN",
    val sourceUrl: String = "",
    val audioBase64: String = "",
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val format: String = "WAV",
    val isFavorite: Boolean = true,
    val folderId: String = "",
    val colorIndex: Int = 0,
    val playCount: Int = 0,
    val isUploaded: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)
