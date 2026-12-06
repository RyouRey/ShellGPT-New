package com.suirei.shellgpt.auth

/**
 * Storage contract required by the SIWC repositories.
 * Implement this interface with your preferred secure storage provider.
 */
interface SiwcTokenStore {
    fun getOrCreateSiwcHostId(): String
    fun saveSiwcSession(
        clientId: String,
        accessToken: String,
        refreshToken: String,
        idToken: String,
        scopes: String,
        email: String,
        name: String,
        accessExpiresAt: Long
    )
    fun siwcAccessToken(): String
    fun siwcRefreshToken(): String
    fun siwcClientId(): String
    fun saveRefreshedAccessToken(accessToken: String, refreshToken: String, scopes: String, accessExpiresAt: Long)
    /** Epoch ms saat access token kedaluwarsa, 0 bila tidak diketahui. */
    fun siwcAccessExpiresAt(): Long
    fun siwcScopes(): Set<String>
    fun clearSiwcSession()
}
