package com.example.data.cloud

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.model.SoundEffectEntity
import com.example.data.model.SoundFolderEntity
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.tasks.await

class CloudSoundRepository(private val context: Context) {

    val firebaseAuth: FirebaseAuth? by lazy {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            Firebase.auth
        }.onFailure { err ->
            Log.w("CloudSoundRepo", "FirebaseAuth unavailable in current environment", err)
        }.getOrNull()
    }

    private val firestore: FirebaseFirestore? by lazy {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val dbId = context.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
        }.onFailure { err ->
            Log.w("CloudSoundRepo", "Firestore unavailable in current environment", err)
        }.getOrNull()
    }

    fun observeAuthState(): Flow<AuthAccountInfo?> = callbackFlow {
        val auth = firebaseAuth
        if (auth == null) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }

        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser?.toAccountInfo())
        }
        trySend(auth.currentUser?.toAccountInfo())
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    private fun FirebaseUser.toAccountInfo(): AuthAccountInfo = AuthAccountInfo(
        uid = uid,
        displayName = displayName.orEmpty().ifBlank { "SoundVault User" },
        email = email.orEmpty(),
        photoUrl = photoUrl?.toString().orEmpty(),
    )

    fun observeUserFolders(uid: String): Flow<List<CloudFolder>> {
        val db = firestore ?: return emptyFlow()
        val auth = firebaseAuth ?: return emptyFlow()
        if (uid.isBlank() || auth.currentUser?.uid != uid) return emptyFlow()

        return callbackFlow {
            val collectionRef = db.collection("users").document(uid).collection("folders")
            val registration = collectionRef.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    Log.w("CloudSoundRepo", "Folders listener error: ${error.localizedMessage}", error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val list = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            CloudFolder::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )?.copy(id = doc.id)
                    }
                    trySend(list)
                }
            }
            awaitClose { registration.remove() }
        }
    }

    fun observeUserSounds(uid: String): Flow<List<CloudSound>> {
        val db = firestore ?: return emptyFlow()
        val auth = firebaseAuth ?: return emptyFlow()
        if (uid.isBlank() || auth.currentUser?.uid != uid) return emptyFlow()

        return callbackFlow {
            val collectionRef = db.collection("users").document(uid).collection("sounds")
            val registration = collectionRef.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    Log.w("CloudSoundRepo", "Sounds listener error: ${error.localizedMessage}", error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val list = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            CloudSound::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )?.copy(id = doc.id)
                    }
                    trySend(list)
                }
            }
            awaitClose { registration.remove() }
        }
    }

    suspend fun upsertUserProfile(account: AuthAccountInfo): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Auth unavailable"))
        if (auth.currentUser?.uid != account.uid) {
            return Result.failure(SecurityException("Not authenticated as ${account.uid}"))
        }
        val path = "users/${account.uid}"
        val docRef = db.collection("users").document(account.uid)

        return try {
            val snapshot = docRef.get().await()
            if (snapshot.exists()) {
                docRef.update(
                    mapOf(
                        "displayName" to account.displayName.take(100),
                        "email" to account.email.take(200),
                        "photoUrl" to account.photoUrl.take(500),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "uid" to account.uid,
                        "displayName" to account.displayName.take(100),
                        "email" to account.email.take(200),
                        "photoUrl" to account.photoUrl.take(500),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            runCatching { handleFirestoreError(e, OperationType.WRITE, path, auth) }
            Result.failure(e)
        }
    }

    suspend fun saveFolderToCloud(uid: String, folder: SoundFolderEntity): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Auth unavailable"))
        if (auth.currentUser?.uid != uid) {
            return Result.failure(SecurityException("Not authenticated"))
        }
        val safeId = folder.id.take(80)
        val path = "users/$uid/folders/$safeId"
        val docRef = db.collection("users").document(uid).collection("folders").document(safeId)

        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "name" to folder.name.take(50).ifBlank { "Folder" },
                        "iconKey" to folder.iconKey.take(40).ifBlank { "folder" },
                        "colorIndex" to folder.colorIndex.coerceIn(0, 16),
                        "isSystemDefault" to folder.isSystemDefault,
                        "sortOrder" to folder.sortOrder.coerceIn(0, 10000),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "id" to safeId,
                        "userId" to uid,
                        "name" to folder.name.take(50).ifBlank { "Folder" },
                        "iconKey" to folder.iconKey.take(40).ifBlank { "folder" },
                        "colorIndex" to folder.colorIndex.coerceIn(0, 16),
                        "isSystemDefault" to folder.isSystemDefault,
                        "sortOrder" to folder.sortOrder.coerceIn(0, 10000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            runCatching { handleFirestoreError(e, OperationType.WRITE, path, auth) }
            Result.failure(e)
        }
    }

    suspend fun deleteFolderFromCloud(uid: String, folderId: String): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Auth unavailable"))
        if (auth.currentUser?.uid != uid) {
            return Result.failure(SecurityException("Not authenticated"))
        }
        val path = "users/$uid/folders/$folderId"
        return try {
            db.collection("users").document(uid).collection("folders").document(folderId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            runCatching { handleFirestoreError(e, OperationType.DELETE, path, auth) }
            Result.failure(e)
        }
    }

    suspend fun saveSoundToCloud(
        uid: String,
        sound: SoundEffectEntity,
        audioBase64: String = "",
        isUploaded: Boolean = sound.sourceType == "USER_UPLOAD" || sound.sourceType == "USER_UPLOAD_URL",
    ): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Auth unavailable"))
        if (auth.currentUser?.uid != uid) {
            return Result.failure(SecurityException("Not authenticated"))
        }

        val safeId = sound.id.take(120)
        val safeSourceType = normalizeSourceType(sound.sourceType)
        val safeBase64 = audioBase64.take(MAX_AUDIO_BASE64_CHARS)
        val safeUrl = sound.sourceUrl.take(1000)
        val path = "users/$uid/sounds/$safeId"
        val docRef = db.collection("users").document(uid).collection("sounds").document(safeId)

        return try {
            val existing = docRef.get().await()
            if (existing.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "title" to sound.title.take(80).ifBlank { "Untitled Sound" },
                    "description" to sound.description.take(240),
                    "category" to sound.category.take(50).ifBlank { "Uploaded" },
                    "sourceType" to safeSourceType,
                    "sourceUrl" to safeUrl,
                    "fileSizeBytes" to sound.fileSizeBytes.coerceIn(0L, 50_000_000L),
                    "durationMs" to sound.durationMs.coerceIn(0L, 3_600_000L),
                    "format" to sound.format.take(16).ifBlank { "MP3" },
                    "isFavorite" to sound.isFavorite,
                    "folderId" to (sound.folderId ?: "").take(80),
                    "colorIndex" to sound.colorIndex.coerceIn(0, 16),
                    "playCount" to sound.playCount.coerceIn(0, 1_000_000),
                    "isUploaded" to isUploaded,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (safeBase64.isNotEmpty()) {
                    updates["audioBase64"] = safeBase64
                }
                docRef.update(updates).await()
            } else {
                docRef.set(
                    mapOf(
                        "id" to safeId,
                        "userId" to uid,
                        "title" to sound.title.take(80).ifBlank { "Untitled Sound" },
                        "description" to sound.description.take(240),
                        "category" to sound.category.take(50).ifBlank { "Uploaded" },
                        "sourceType" to safeSourceType,
                        "sourceUrl" to safeUrl,
                        "audioBase64" to safeBase64,
                        "fileSizeBytes" to sound.fileSizeBytes.coerceIn(0L, 50_000_000L),
                        "durationMs" to sound.durationMs.coerceIn(0L, 3_600_000L),
                        "format" to sound.format.take(16).ifBlank { "MP3" },
                        "isFavorite" to sound.isFavorite,
                        "folderId" to (sound.folderId ?: "").take(80),
                        "colorIndex" to sound.colorIndex.coerceIn(0, 16),
                        "playCount" to sound.playCount.coerceIn(0, 1_000_000),
                        "isUploaded" to isUploaded,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            runCatching { handleFirestoreError(e, OperationType.WRITE, path, auth) }
            Result.failure(e)
        }
    }

    suspend fun deleteSoundFromCloud(uid: String, soundId: String): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val auth = firebaseAuth ?: return Result.failure(IllegalStateException("Auth unavailable"))
        if (auth.currentUser?.uid != uid) {
            return Result.failure(SecurityException("Not authenticated"))
        }
        val path = "users/$uid/sounds/$soundId"
        return try {
            db.collection("users").document(uid).collection("sounds").document(soundId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            runCatching { handleFirestoreError(e, OperationType.DELETE, path, auth) }
            Result.failure(e)
        }
    }

    private fun normalizeSourceType(raw: String): String {
        return when (raw) {
            "BUILT_IN", "MYINSTANTS", "INTERNET_ARCHIVE", "WIKIMEDIA", "USER_UPLOAD", "USER_UPLOAD_URL" -> raw
            else -> "MYINSTANTS"
        }
    }

    companion object {
        const val MAX_UPLOAD_BINARY_BYTES = 450_000
        const val MAX_AUDIO_BASE64_CHARS = 650_000
    }
}
