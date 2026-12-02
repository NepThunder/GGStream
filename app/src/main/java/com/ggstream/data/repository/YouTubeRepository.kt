package com.ggstream.data.repository

import android.content.Context
import android.net.Uri
import com.ggstream.BroadcastItem
import com.ggstream.ChatManager
import com.ggstream.SavedBroadcast
import com.ggstream.YouTubeAuth
import com.ggstream.YouTubeLiveManager
import kotlinx.coroutines.flow.StateFlow

class YouTubeRepository(context: Context) {
    private val appContext = context.applicationContext

    val channel: StateFlow<ChatManager.ChannelInfo?> = ChatManager.channel

    fun isSignedIn(): Boolean = YouTubeAuth.isSignedIn(appContext)

    fun getSavedBroadcast(): SavedBroadcast? = YouTubeLiveManager.getSavedBroadcast(appContext)

    fun clearBroadcast() = YouTubeLiveManager.clearBroadcast(appContext)

    suspend fun isBroadcastFinished(broadcastId: String): Boolean? =
        YouTubeLiveManager.isBroadcastFinished(appContext, broadcastId)

    fun toRtmps(url: String): String = YouTubeLiveManager.toRtmps(url)

    fun generateCodeVerifier(): String = YouTubeAuth.generateCodeVerifier()

    fun generateState(): String = YouTubeAuth.generateState()

    fun codeChallenge(verifier: String): String = YouTubeAuth.codeChallenge(verifier)

    fun buildAuthUri(codeChallenge: String, state: String): Uri =
        YouTubeAuth.buildAuthUri(codeChallenge, state)

    fun saveAuthRequest(verifier: String, state: String) =
        YouTubeAuth.saveAuthRequest(appContext, verifier, state)

    fun peekAuthRequest(): Pair<String?, String?> = YouTubeAuth.peekAuthRequest(appContext)

    fun clearAuthRequest() = YouTubeAuth.clearAuthRequest(appContext)

    fun lastHandledCode(): String? = YouTubeAuth.lastHandledCode(appContext)

    fun markCodeHandled(code: String) = YouTubeAuth.markCodeHandled(appContext, code)

    fun clearLastHandledCode() = YouTubeAuth.clearLastHandledCode(appContext)

    suspend fun exchangeCode(code: String, verifier: String): Boolean =
        YouTubeAuth.exchangeCode(appContext, code, verifier)

    suspend fun revokeAndSignOut() = YouTubeAuth.revokeAndSignOut(appContext)

    suspend fun verifyAccess(): String? = ChatManager.verifyAccess(appContext)

    fun clearChannel() = ChatManager.clearChannel()

    fun stopChat() = ChatManager.stop()

    suspend fun listScheduledBroadcasts(): Result<List<BroadcastItem>> =
        YouTubeLiveManager.listScheduledBroadcasts(appContext)

    suspend fun useExistingBroadcast(broadcast: BroadcastItem): Result<SavedBroadcast> =
        YouTubeLiveManager.useExistingBroadcast(appContext, broadcast)

    suspend fun createLivestream(
        title: String,
        description: String,
        privacyStatus: String,
        thumbnailBytes: ByteArray? = null,
        thumbnailMime: String? = null
    ): Result<SavedBroadcast> = YouTubeLiveManager.createLivestream(
        appContext, title, description, privacyStatus, thumbnailBytes, thumbnailMime
    )

    suspend fun updateLivestream(
        broadcast: SavedBroadcast,
        title: String,
        description: String,
        privacyStatus: String,
        thumbnailBytes: ByteArray? = null,
        thumbnailMime: String? = null
    ): Result<SavedBroadcast> = YouTubeLiveManager.updateLivestream(
        appContext, broadcast, title, description, privacyStatus, thumbnailBytes, thumbnailMime
    )

    suspend fun deleteLivestream(broadcast: BroadcastItem): Result<Unit> =
        YouTubeLiveManager.deleteLivestream(appContext, broadcast)
}
