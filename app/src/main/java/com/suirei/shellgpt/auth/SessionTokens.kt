package com.suirei.shellgpt.auth

import org.json.JSONObject
import java.util.Base64

/** Sesi login sudah tidak bisa diperbarui; pengguna perlu login lagi. */
class SessionExpiredException(message: String = "Sesi login berakhir. Ketuk Connect untuk login lagi.") :
    IllegalStateException(message)

/**
 * Waktu kedaluwarsa access token (epoch ms), 0 bila tidak diketahui.
 * Memakai expires_in dari respons token, atau klaim exp bila token berupa JWT.
 */
internal fun accessTokenExpiry(response: JSONObject, accessToken: String, now: Long = System.currentTimeMillis()): Long {
    val seconds = response.optLong("expires_in", 0)
    return if (seconds > 0) now + seconds * 1000 else jwtExpiry(accessToken)
}

internal fun jwtExpiry(token: String): Long = runCatching {
    val payload = String(Base64.getUrlDecoder().decode(token.split('.')[1]))
    JSONObject(payload).optLong("exp", 0) * 1000
}.getOrDefault(0L)
