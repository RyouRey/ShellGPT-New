package com.suirei.shellgpt.auth

import android.app.Activity
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import com.nimbusds.jwt.SignedJWT
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.JWKSet
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Login Sign in with ChatGPT (OAuth + PKCE). */
class SiwcAuthRepository(private val secure: SiwcTokenStore, private val appName: String = "My Android App") {
    companion object {
        const val AUTHORIZATION_ENDPOINT = "https://auth.openai.com/api/accounts/authorize"
        const val TOKEN_ENDPOINT = "https://auth.openai.com/api/accounts/oauth/token"
        const val JWKS_ENDPOINT = "https://auth.openai.com/.well-known/jwks.json"
        const val ISSUER = "https://auth.openai.com"
        const val RESOURCE = "https://api.openai.com/v1"
        const val CALLBACK = "http://127.0.0.1:1455/auth/callback"
        const val REQUIRED_USAGE_SCOPE = "chatgpt.tokens.use.direct"
        private const val SCOPES = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    }

    data class Result(val email: String, val name: String, val scopes: Set<String>, val planUsageAllowed: Boolean)

    suspend fun signIn(activity: Activity): Result = withContext(Dispatchers.IO) {
        val hostId = secure.getOrCreateSiwcHostId()
        val state = randomUrlSafe(32)
        val nonce = randomUrlSafe(32)
        val verifier = randomUrlSafe(48)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        )
        val server = ServerSocket(1455, 1, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 240_000
        // Menutup server saat dibatalkan agar accept() langsung berhenti.
        val watcher = launch { try { awaitCancellation() } finally { server.close() } }
        try {
            val params = linkedMapOf(
                "client_id" to "dynamic_agent_client",
                "agent_name_hint" to appName,
                "ext_agent_host_id" to hostId,
                "response_type" to "code",
                "redirect_uri" to CALLBACK,
                "scope" to SCOPES,
                "resource" to RESOURCE,
                "state" to state,
                "nonce" to nonce,
                "code_challenge_method" to "S256",
                "code_challenge" to challenge
            )
            val authUrl = AUTHORIZATION_ENDPOINT + "?" + params.entries.joinToString("&") {
                enc(it.key) + "=" + enc(it.value)
            }
            withContext(Dispatchers.Main) {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
            }
            val socket = server.accept()
            socket.soTimeout = 15_000
            val reader = socket.getInputStream().bufferedReader()
            val requestLine = reader.readLine().orEmpty()
            // Consume headers before replying.
            while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
            val target = requestLine.split(" ").getOrNull(1) ?: throw IllegalStateException("Callback tidak valid")
            val query = Uri.parse("http://127.0.0.1$target").queryParameterNames.associateWith { key -> Uri.parse("http://127.0.0.1$target").getQueryParameter(key).orEmpty() }
            val html = "<html><body><h3>$appName</h3><p>Authentication completed. You can return to the app.</p></body></html>"
            val body = html.toByteArray()
            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
            socket.getOutputStream().write(body); socket.close()
            if (query["state"] != state) throw IllegalStateException("State OAuth tidak cocok; login dibatalkan")
            if (query["error"] != null) throw IllegalStateException("OpenAI menolak/membatalkan izin: ${query["error"]}")
            val code = query["code"] ?: throw IllegalStateException("Authorization code tidak ditemukan")
            val issuedClientId = query["client_id"] ?: throw IllegalStateException("Client ID hasil registrasi tidak ditemukan")
            if (issuedClientId == "dynamic_agent_client") throw IllegalStateException("OpenAI tidak mengembalikan client ID registrasi")

            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", issuedClientId)
                .add("code", code)
                .add("code_verifier", verifier)
                .add("redirect_uri", CALLBACK)
                .add("resource", RESOURCE)
                .build()
            val request = Request.Builder().url(TOKEN_ENDPOINT).post(form).build()
            val client = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()
            val response = client.newCall(request).execute()
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("Pertukaran token gagal (${response.code}). ${safeOAuthError(responseText)}")
            val json = JSONObject(responseText)
            val idToken = json.optString("id_token")
            if (idToken.isBlank()) throw IllegalStateException("OpenAI tidak mengembalikan ID token")
            val identity = verifyIdToken(idToken, issuedClientId, nonce)
            val scopes = json.optString("scope").split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()
            val accessToken = json.optString("access_token")
            if (accessToken.isBlank()) throw IllegalStateException("Access token tidak tersedia")
            secure.saveSiwcSession(
                issuedClientId, accessToken, json.optString("refresh_token"), idToken,
                scopes.joinToString(" "), identity.first, identity.second, accessTokenExpiry(json, accessToken)
            )
            Result(identity.first, identity.second, scopes, REQUIRED_USAGE_SCOPE in scopes)
        } finally {
            watcher.cancel()
            try { server.close() } catch (_: Exception) {}
        }
    }


    /**
     * Memperbarui access token dengan refresh token.
     * Melempar [SessionExpiredException] bila server menolak refresh token (perlu login ulang);
     * gangguan jaringan atau server dilempar sebagai error biasa agar sesi tidak dibuang.
     */
    suspend fun refreshSession(): Boolean = withContext(Dispatchers.IO) {
        val clientId = secure.siwcClientId()
        val refreshToken = secure.siwcRefreshToken()
        if (clientId.isBlank() || refreshToken.isBlank()) throw SessionExpiredException()
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("resource", RESOURCE)
            .build()
        val request = Request.Builder().url(TOKEN_ENDPOINT).post(form).build()
        val response = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()
            .newCall(request).execute()
        val text = response.body?.string().orEmpty()
        if (response.code in 400..499 && response.code != 429) throw SessionExpiredException(
            "Sesi login berakhir (${safeOAuthError(text)}). Ketuk Connect untuk login lagi."
        )
        if (!response.isSuccessful) throw IllegalStateException("Refresh sesi gagal (${response.code}): ${safeOAuthError(text)}")
        val json = JSONObject(text)
        val access = json.optString("access_token")
        if (access.isBlank()) throw IllegalStateException("Refresh tidak mengembalikan access token")
        secure.saveRefreshedAccessToken(access, json.optString("refresh_token"), json.optString("scope"), accessTokenExpiry(json, access))
        true
    }

    private fun verifyIdToken(token: String, clientId: String, nonce: String): Pair<String, String> {
        val jwt = SignedJWT.parse(token)
        val jwks = JWKSet.load(URL(JWKS_ENDPOINT))
        val jwk = jwks.getKeyByKeyId(jwt.header.keyID) as? RSAKey ?: throw IllegalStateException("Kunci tanda tangan ID token tidak dikenali")
        if (!jwt.verify(RSASSAVerifier(jwk.toRSAPublicKey()))) throw IllegalStateException("Tanda tangan ID token tidak valid")
        val claims = jwt.jwtClaimsSet
        if (claims.issuer != ISSUER) throw IllegalStateException("Issuer ID token tidak valid")
        if (!claims.audience.contains(clientId)) throw IllegalStateException("Audience ID token tidak cocok")
        if (claims.expirationTime == null || claims.expirationTime.before(java.util.Date())) throw IllegalStateException("ID token kedaluwarsa")
        if (claims.getStringClaim("nonce") != nonce) throw IllegalStateException("Nonce ID token tidak cocok")
        return (claims.getStringClaim("email") ?: "Email tidak tersedia") to (claims.getStringClaim("name") ?: "Akun ChatGPT")
    }

    private fun randomUrlSafe(bytes: Int): String { val data = ByteArray(bytes); SecureRandom().nextBytes(data); return Base64.getUrlEncoder().withoutPadding().encodeToString(data) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun safeOAuthError(body: String): String = try { JSONObject(body).optString("error_description", JSONObject(body).optString("error", "Tidak ada detail")) } catch (_: Exception) { "Tidak ada detail" }
}
