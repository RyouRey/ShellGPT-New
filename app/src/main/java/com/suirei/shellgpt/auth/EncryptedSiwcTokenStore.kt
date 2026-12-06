package com.suirei.shellgpt.auth

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

/**
 * Generic encrypted implementation of SiwcTokenStore.
 * No application-specific preferences or feature state are stored here.
 */
class EncryptedSiwcTokenStore(
    context: Context,
    fileName: String = "siwc_tokens"
) : SiwcTokenStore {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        fileName,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    override fun getOrCreateSiwcHostId(): String {
        val current = prefs.getString(KEY_HOST_ID, null)
        if (!current.isNullOrBlank()) return current
        val created = "urn:uuid:${UUID.randomUUID()}"
        prefs.edit().putString(KEY_HOST_ID, created).apply()
        return created
    }

    override fun saveSiwcSession(
        clientId: String, accessToken: String, refreshToken: String,
        idToken: String, scopes: String, email: String, name: String, accessExpiresAt: Long
    ) {
        // commit(): token harus sudah tersimpan sebelum dipakai. Dengan apply(), aplikasi yang
        // ditutup tepat setelah refresh bisa menyisakan refresh token lama yang sudah tidak berlaku.
        prefs.edit()
            .putString(KEY_CLIENT_ID, clientId)
            .putString(KEY_ACCESS, accessToken)
            .putString(KEY_REFRESH, refreshToken)
            .putString(KEY_ID, idToken)
            .putString(KEY_SCOPES, scopes)
            .putString(KEY_EMAIL, email)
            .putString(KEY_NAME, name)
            .putLong(KEY_EXPIRES, accessExpiresAt)
            .commit()
    }

    override fun siwcAccessToken() = prefs.getString(KEY_ACCESS, "").orEmpty()
    override fun siwcRefreshToken() = prefs.getString(KEY_REFRESH, "").orEmpty()
    override fun siwcClientId() = prefs.getString(KEY_CLIENT_ID, "").orEmpty()

    override fun siwcAccessExpiresAt(): Long = prefs.getLong(KEY_EXPIRES, 0L)

    override fun saveRefreshedAccessToken(accessToken: String, refreshToken: String, scopes: String, accessExpiresAt: Long) {
        prefs.edit()
            .putString(KEY_ACCESS, accessToken)
            .putString(KEY_REFRESH, refreshToken.ifBlank { siwcRefreshToken() })
            .putString(KEY_SCOPES, scopes.ifBlank { prefs.getString(KEY_SCOPES, "").orEmpty() })
            .putLong(KEY_EXPIRES, accessExpiresAt)
            .commit()
    }

    override fun siwcScopes(): Set<String> =
        prefs.getString(KEY_SCOPES, "").orEmpty()
            .split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

    override fun clearSiwcSession() {
        prefs.edit()
            .remove(KEY_CLIENT_ID).remove(KEY_ACCESS).remove(KEY_REFRESH)
            .remove(KEY_ID).remove(KEY_SCOPES).remove(KEY_EMAIL).remove(KEY_NAME).remove(KEY_EXPIRES)
            .commit()
    }

    fun accountEmail(): String = prefs.getString(KEY_EMAIL, "").orEmpty()
    fun accountName(): String = prefs.getString(KEY_NAME, "").orEmpty()

    private companion object {
        const val KEY_HOST_ID = "host_id"
        const val KEY_CLIENT_ID = "client_id"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_ID = "id_token"
        const val KEY_SCOPES = "scopes"
        const val KEY_EMAIL = "email"
        const val KEY_NAME = "name"
        const val KEY_EXPIRES = "access_expires_at"
    }
}
