package com.ggstream

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import retrofit2.HttpException

object ChatManager {
    data class ChatMessage(
        val id: String,
        val author: String,
        val text: String,
        val isOwner: Boolean,
        val isModerator: Boolean
    )

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _viewerCount = MutableStateFlow<Int?>(null)
    val viewerCount: StateFlow<Int?> = _viewerCount.asStateFlow()

    // Chat panel background opacity in percent. The overlay collects
    // this so slider changes apply live, even mid-stream.
    private val _chatOpacity = MutableStateFlow(52)
    val chatOpacity: StateFlow<Int> = _chatOpacity.asStateFlow()

    fun setChatOpacity(percent: Int) {
        _chatOpacity.value = percent.coerceIn(0, 100)
    }

    private var pollJob: Job? = null
    private var liveChatId: String? = null
    private var broadcastId: String? = null
    private var lastViewerFetchMs = 0L
    private var pageToken: String? = null
    @Volatile
    private var token: String? = null

    data class ChannelInfo(val title: String, val handle: String?, val avatarUrl: String?)

    private val _channel = MutableStateFlow<ChannelInfo?>(null)
    val channel: StateFlow<ChannelInfo?> = _channel.asStateFlow()

    fun clearChannel() {
        _channel.value = null
    }

    private suspend fun refreshChannel(token: String) {
        try {
            val resp = YouTubeChatApi.service.listMyChannel(auth = "Bearer $token")
            val sn = resp.items.firstOrNull()?.snippet
            val title = sn?.title
            if (title != null) {
                _channel.value = ChannelInfo(
                    title = title,
                    handle = sn.customUrl,
                    avatarUrl = sn.thumbnails?.medium?.url
                        ?: sn.thumbnails?.default?.url
                        ?: sn.thumbnails?.high?.url
                )
                // S11: log only that the channel was fetched, never its title/handle.
                Log.d("ChatManager", "Channel fetched")
            } else {
                Log.w("ChatManager", "channels.list returned no channel")
            }
        } catch (e: Exception) {
            Log.e("ChatManager", "Channel fetch failed", e)
        }
    }

    suspend fun verifyAccess(context: Context): String? {
        return try {
            val t = when (val r = YouTubeAuth.accessToken(context)) {
                is YouTubeAuth.TokenResult.Ok -> r.token
                is YouTubeAuth.TokenResult.Error ->
                    return "Could not get a YouTube token: ${r.message}"
            }
            YouTubeChatApi.service.listLiveBroadcasts(auth = "Bearer $t")
            refreshChannel(t)
            null
        } catch (e: HttpException) {
            youtubeErrorMessage(e)
        } catch (e: java.io.IOException) {
            "No internet connection. Check your Wi-Fi and try again."
        } catch (e: Exception) {
            e.message ?: "Could not reach YouTube"
        }
    }

    fun youtubeErrorMessage(e: HttpException): String {
        val (reason, msg) = try {
            val body = e.response()?.errorBody()?.string()
            val err = body?.let { JSONObject(it) }?.optJSONObject("error")
            val m = err?.optString("message")
            val r = err?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")
            r to m
        } catch (_: Exception) {
            null to null
        }
        return when (reason) {
            "insufficientPermissions" ->
                "YouTube access wasn't granted. Disconnect, reconnect, and allow access when asked."
            "accessNotConfigured" ->
                "YouTube Data API isn't enabled on this Google Cloud project. Enable it in Google Cloud Console, then reconnect."
            "quotaExceeded" -> "YouTube API quota is used up for today."
            "authError" ->
                "YouTube rejected the sign-in token. Disconnect and reconnect YouTube."
            else -> if (msg != null) "YouTube error (${e.code()}): $msg"
                else "YouTube error: HTTP ${e.code()}"
        }
    }

    fun start(context: Context, scope: CoroutineScope) {
        stop()
        _chatOpacity.value =
            SecurePrefs.prefs(context).getInt("chat_opacity", 52).coerceIn(0, 100)
        _messages.value = emptyList()
        _viewerCount.value = null
        pageToken = null
        liveChatId = null
        broadcastId = null
        lastViewerFetchMs = 0L
        pollJob = scope.launch {
            var backoffMs = 5000L
            while (isActive) {
                try {
                    if (token == null) {
                        when (val r = YouTubeAuth.accessToken(context)) {
                            is YouTubeAuth.TokenResult.Ok -> {
                                token = r.token
                                refreshChannel(r.token)
                            }
                            is YouTubeAuth.TokenResult.Error -> {
                                _status.value = "Chat unavailable: ${r.message}"
                                delay(30000)
                                continue
                            }
                        }
                    }
                    if (liveChatId == null) {
                        val resp = YouTubeChatApi.service.listLiveBroadcasts(auth = "Bearer $token")
                        val live = resp.items.firstOrNull {
                            it.status?.lifeCycleStatus == "live" ||
                                it.status?.lifeCycleStatus == "liveStarting"
                        } ?: resp.items.firstOrNull { it.snippet?.liveChatId != null }
                        val id = live?.snippet?.liveChatId
                        if (id.isNullOrBlank()) {
                            Log.d("ChatManager", "no live broadcast found yet, retrying in 15s")
                            _status.value = "No live broadcast found yet. Chat appears when YouTube sees the stream."
                            delay(15000)
                            continue
                        }
                        liveChatId = id
                        broadcastId = live?.id
                        _status.value = "Connected to live chat"
                    }
                    val resp = YouTubeChatApi.service.listChatMessages(
                        liveChatId = liveChatId!!,
                        pageToken = pageToken,
                        auth = "Bearer $token"
                    )
                    pageToken = resp.nextPageToken
                    val fresh = resp.items
                        .filter { it.snippet?.type == "textMessageEvent" }
                        .mapNotNull { item ->
                            val text = item.snippet?.textMessageDetails?.messageText
                                ?: return@mapNotNull null
                            ChatMessage(
                                id = item.id,
                                author = item.authorDetails?.displayName ?: "Unknown",
                                text = text,
                                isOwner = item.authorDetails?.isChatOwner == true,
                                isModerator = item.authorDetails?.isChatModerator == true
                            )
                        }
                    if (fresh.isNotEmpty()) {
                        val seen = _messages.value.map { it.id }.toSet()
                        _messages.value =
                            (_messages.value + fresh.filter { it.id !in seen }).takeLast(100)
                    }
                    val bid = broadcastId
                    val tok = token
                    if (bid != null && tok != null &&
                        System.currentTimeMillis() - lastViewerFetchMs >= 30000
                    ) {
                        lastViewerFetchMs = System.currentTimeMillis()
                        try {
                            val stats = YouTubeChatApi.service.listLiveBroadcasts(
                                part = "statistics",
                                mine = null,
                                id = bid,
                                auth = "Bearer $tok"
                            )
                            _viewerCount.value = stats.items.firstOrNull()
                                ?.statistics?.concurrentViewers?.toIntOrNull()
                        } catch (e: Exception) {
                            Log.d("ChatManager", "viewer count fetch failed: ${e.message}")
                        }
                    }
                    backoffMs = 5000L
                    val interval = (resp.pollingIntervalMillis ?: 10000).coerceIn(5000, 30000)
                    delay(interval.toLong())
                } catch (e: HttpException) {
                    if (e.code() == 401 || e.code() == 403) {
                        token?.let { YouTubeAuth.clearToken(context, it) }
                        token = null
                    }
                    _status.value = youtubeErrorMessage(e)
                    delay(backoffMs)
                    backoffMs = minOf(backoffMs * 2, 60000)
                } catch (e: Exception) {
                    Log.e("ChatManager", "poll failed", e)
                    _status.value = "Chat error: ${e.message}"
                    delay(backoffMs)
                    backoffMs = minOf(backoffMs * 2, 60000)
                }
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        liveChatId = null
        broadcastId = null
        _viewerCount.value = null
        pageToken = null
        token = null
    }

    suspend fun send(context: Context, text: String): Boolean {
        val id = liveChatId ?: return false
        val t = token ?: when (val r = YouTubeAuth.accessToken(context)) {
            is YouTubeAuth.TokenResult.Ok -> r.token.also { token = it }
            else -> return false
        }
        return try {
            val resp = YouTubeChatApi.service.sendChatMessage(
                auth = "Bearer $t",
                body = SendMessageRequest(
                    SendSnippet(id, "textMessageEvent", TextMessageDetails(text))
                )
            )
            val mine = ChatMessage(
                id = resp.id,
                author = _channel.value?.title ?: "You",
                text = text,
                isOwner = true,
                isModerator = false
            )
            _messages.value = (_messages.value + mine).takeLast(100)
            true
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 403) {
                YouTubeAuth.clearToken(context, t)
                token = null
            }
            Log.e("ChatManager", "send failed HTTP ${e.code()}", e)
            false
        } catch (e: Exception) {
            Log.e("ChatManager", "send failed", e)
            false
        }
    }
}
