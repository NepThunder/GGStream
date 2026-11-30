package com.livestream.dual

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom

object YouTubeAuth {
    const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"
    const val WEB_CLIENT_ID = "893961633556-9m1i45v6r47q0lp7vdk0id8cmsc9js67.apps.googleusercontent.com"
    private const val WEB_CLIENT_SECRET = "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"
    const val REDIRECT_URI = "https://postschedulerapp.netlify.app/oauth2callback"
    private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"

    private const val KEY_ACCESS_TOKEN = "yt_access_token"
    private const val KEY_REFRESH_TOKEN = "yt_refresh_token"
    private const val KEY_TOKEN_EXPIRY = "yt_token_expiry"
    private const val KEY_CODE_VERIFIER = "yt_code_verifier"
    private const val KEY_OAUTH_STATE = "yt_oauth_state"

    sealed class TokenResult {
        data class Ok(val token: String) : TokenResult()
        data class Error(val message: String) : TokenResult()
    }

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(
            bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
    }

    fun codeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(
            digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
    }

    fun generateState(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(
            bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
    }

    fun buildAuthUri(codeChallenge: String, state: String): Uri =
        Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", WEB_CLIENT_ID)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", YOUTUBE_SCOPE)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("state", state)
            .build()

    fun saveAuthRequest(context: Context, verifier: String, state: String) {
        SecurePrefs.prefs(context).edit()
            .putString(KEY_CODE_VERIFIER, verifier)
            .putString(KEY_OAUTH_STATE, state)
            .apply()
    }

    fun peekAuthRequest(context: Context): Pair<String?, String?> {
        val prefs = SecurePrefs.prefs(context)
        return prefs.getString(KEY_CODE_VERIFIER, null) to
            prefs.getString(KEY_OAUTH_STATE, null)
    }

    fun clearAuthRequest(context: Context) {
        SecurePrefs.prefs(context).edit()
            .remove(KEY_CODE_VERIFIER).remove(KEY_OAUTH_STATE).apply()
    }

    private const val KEY_LAST_CODE = "yt_last_code"

    fun lastHandledCode(context: Context): String? =
        SecurePrefs.prefs(context)
            .getString(KEY_LAST_CODE, null)

    fun markCodeHandled(context: Context, code: String) {
        SecurePrefs.prefs(context).edit()
            .putString(KEY_LAST_CODE, code).apply()
    }

    // S12: a failed exchange must not burn the code — clear the mark so the
    // redirect can be retried instead of forcing a full re-login.
    fun clearLastHandledCode(context: Context) {
        SecurePrefs.prefs(context).edit().remove(KEY_LAST_CODE).apply()
    }

    suspend fun exchangeCode(context: Context, code: String, verifier: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val resp = YouTubeOAuthApi.service.exchangeCode(
                    code = code,
                    clientId = WEB_CLIENT_ID,
                    clientSecret = WEB_CLIENT_SECRET,
                    redirectUri = REDIRECT_URI,
                    codeVerifier = verifier
                )
                val access = resp.accessToken
                if (access == null) {
                    Log.e("YouTubeAuth", "Token exchange failed: ${resp.error} ${resp.errorDescription}")
                    return@withContext false
                }
                saveTokens(
                    context,
                    accessToken = access,
                    refreshToken = resp.refreshToken,
                    expiresInSec = resp.expiresIn ?: 3600
                )
                Log.d("YouTubeAuth", "Token exchange succeeded (refresh token present: ${resp.refreshToken != null})")
                true
            } catch (e: retrofit2.HttpException) {
                // S11: log only the status code, never the response body.
                Log.e("YouTubeAuth", "Token exchange failed HTTP ${e.code()}")
                false
            } catch (e: Exception) {
                Log.e("YouTubeAuth", "Token exchange failed", e)
                false
            }
        }

    private fun saveTokens(
        context: Context,
        accessToken: String,
        refreshToken: String?,
        expiresInSec: Long
    ) {
        val prefs = SecurePrefs.prefs(context)
        val edit = prefs.edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putLong(KEY_TOKEN_EXPIRY, System.currentTimeMillis() + expiresInSec * 1000)
        if (refreshToken != null) edit.putString(KEY_REFRESH_TOKEN, refreshToken)
        edit.apply()
    }

    suspend fun accessToken(context: Context): TokenResult = withContext(Dispatchers.IO) {
        val prefs = SecurePrefs.prefs(context)
        val access = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiry = prefs.getLong(KEY_TOKEN_EXPIRY, 0)
        if (access != null && System.currentTimeMillis() < expiry - 60_000) {
            return@withContext TokenResult.Ok(access)
        }
        refreshAccessToken(context)
    }

    private suspend fun refreshAccessToken(context: Context): TokenResult {
        val prefs = SecurePrefs.prefs(context)
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
            ?: return TokenResult.Error("Not signed in to YouTube")
        return try {
            val resp = YouTubeOAuthApi.service.refreshToken(
                refreshToken = refresh,
                clientId = WEB_CLIENT_ID,
                clientSecret = WEB_CLIENT_SECRET
            )
            val access = resp.accessToken
            if (access == null) {
                Log.e("YouTubeAuth", "Token refresh failed: ${resp.error} ${resp.errorDescription}")
                if (resp.error == "invalid_grant") signOut(context)
                return TokenResult.Error("YouTube sign-in expired — reconnect YouTube.")
            }
            saveTokens(
                context,
                accessToken = access,
                refreshToken = resp.refreshToken,
                expiresInSec = resp.expiresIn ?: 3600
            )
            TokenResult.Ok(access)
        } catch (e: Exception) {
            Log.e("YouTubeAuth", "Token refresh failed", e)
            TokenResult.Error(e.message ?: "Could not refresh the YouTube token")
        }
    }

    fun isSignedIn(context: Context): Boolean =
        SecurePrefs.prefs(context)
            .getString(KEY_REFRESH_TOKEN, null) != null

    fun signOut(context: Context) {
        SecurePrefs.prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_TOKEN_EXPIRY)
            .remove(KEY_CODE_VERIFIER)
            .remove(KEY_OAUTH_STATE)
            .apply()
    }

    /**
     * S5: sign-out must revoke server-side. A local delete alone leaves the
     * refresh token valid indefinitely. Best-effort: a revoke failure
     * (offline, already revoked) still clears local state below.
     */
    suspend fun revokeAndSignOut(context: Context) = withContext(Dispatchers.IO) {
        val prefs = SecurePrefs.prefs(context)
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
        val access = prefs.getString(KEY_ACCESS_TOKEN, null)
        for (token in listOfNotNull(refresh, access)) {
            try {
                YouTubeOAuthApi.service.revokeToken(token)
            } catch (_: Exception) {
                // Best-effort; local state is cleared below regardless.
            }
        }
        signOut(context)
    }

    fun clearToken(context: Context, token: String) {
        val prefs = SecurePrefs.prefs(context)
        if (prefs.getString(KEY_ACCESS_TOKEN, null) == token) {
            prefs.edit().remove(KEY_ACCESS_TOKEN).remove(KEY_TOKEN_EXPIRY).apply()
        }
    }
}
