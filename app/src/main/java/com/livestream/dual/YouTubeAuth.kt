package com.livestream.dual

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object YouTubeAuth {
    const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"
    private const val PREFS = "stream_prefs"
    private const val KEY_ACCOUNT = "yt_account"

    fun signInClient(context: Context): GoogleSignInClient {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(YOUTUBE_SCOPE))
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    fun signedInAccount(context: Context): GoogleSignInAccount? =
        GoogleSignIn.getLastSignedInAccount(context)

    fun isSignedIn(context: Context): Boolean = signedInAccount(context) != null

    fun savedAccountEmail(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACCOUNT, null)

    fun saveAccountEmail(context: Context, email: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACCOUNT, email).apply()
    }

    fun signOut(context: Context) {
        signInClient(context).signOut()
        saveAccountEmail(context, null)
    }

    fun revokeAccess(context: Context) =
        signInClient(context).revokeAccess().addOnCompleteListener {
            saveAccountEmail(context, null)
        }

    sealed class TokenResult {
        data class Ok(val token: String) : TokenResult()
        data class NeedsConsent(val intent: Intent?) : TokenResult()
        data class Error(val message: String) : TokenResult()
    }

    suspend fun accessToken(context: Context): TokenResult = withContext(Dispatchers.IO) {
        val account = signedInAccount(context)
            ?: return@withContext TokenResult.Error("Not signed in to YouTube")
        val acct = account.account
            ?: return@withContext TokenResult.Error("No Google account")
        try {
            val token = GoogleAuthUtil.getToken(context, acct, "oauth2:$YOUTUBE_SCOPE")
            TokenResult.Ok(token)
        } catch (e: UserRecoverableAuthException) {
            TokenResult.NeedsConsent(e.intent)
        } catch (e: Exception) {
            TokenResult.Error(e.message ?: e.toString())
        }
    }

    fun clearToken(context: Context, token: String) {
        try {
            GoogleAuthUtil.clearToken(context, token)
        } catch (_: Exception) {
        }
    }

    suspend fun clearCachedToken(context: Context) {
        val result = accessToken(context)
        if (result is TokenResult.Ok) {
            clearToken(context, result.token)
            Log.d("YouTubeAuth", "Cleared cached OAuth token")
        } else {
            Log.d("YouTubeAuth", "No cached token to clear ($result)")
        }
    }
}
