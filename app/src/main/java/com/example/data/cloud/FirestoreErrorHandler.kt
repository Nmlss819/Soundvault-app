package com.example.data.cloud

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE,
}

fun handleFirestoreError(
    error: Exception,
    operationType: OperationType,
    path: String,
    auth: FirebaseAuth,
): Nothing {
    val user = auth.currentUser
    val providerList = user?.providerData?.map { info ->
        JSONObject().apply {
            put("providerId", info.providerId)
            put("displayName", info.displayName ?: "")
            put("email", info.email ?: "")
        }
    } ?: emptyList()

    val errObj = JSONObject().apply {
        put("error", error.localizedMessage ?: error.toString())
        put("operationType", operationType.name.lowercase())
        put("path", path)
        put(
            "authInfo",
            JSONObject().apply {
                put("userId", user?.uid ?: "unauthenticated")
                put("email", user?.email ?: "")
                put("emailVerified", user?.isEmailVerified ?: false)
                put("providerInfo", JSONArray(providerList))
            },
        )
    }
    Log.e("FirestoreError", errObj.toString())
    throw error
}
