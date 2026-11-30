package com.livestream.dual

import android.content.Context
import android.util.Log
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

data class SavedBroadcast(
    val id: String,
    val title: String,
    val description: String,
    val privacyStatus: String,
    val rtmpUrl: String,
    val streamKey: String,
    val liveChatId: String?
)

object YouTubeLiveManager {
    private const val PREFS = "stream_prefs"
    private const val KEY_BROADCAST_ID = "yt_broadcast_id"
    private const val KEY_BROADCAST_TITLE = "yt_broadcast_title"
    private const val KEY_BROADCAST_DESC = "yt_broadcast_desc"
    private const val KEY_BROADCAST_PRIVACY = "yt_broadcast_privacy"
    private const val KEY_BROADCAST_RTMP = "yt_broadcast_rtmp"
    private const val KEY_BROADCAST_KEY = "yt_broadcast_key"
    private const val KEY_BROADCAST_CHAT_ID = "yt_broadcast_chat_id"

    const val PRIVACY_PUBLIC = "public"
    const val PRIVACY_UNLISTED = "unlisted"
    const val PRIVACY_PRIVATE = "private"
    const val DEFAULT_TITLE = "Live stream"

    fun getSavedBroadcast(context: Context): SavedBroadcast? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString(KEY_BROADCAST_ID, null) ?: return null
        val rtmpUrl = prefs.getString(KEY_BROADCAST_RTMP, null) ?: return null
        val streamKey = prefs.getString(KEY_BROADCAST_KEY, null) ?: return null
        return SavedBroadcast(
            id = id,
            title = prefs.getString(KEY_BROADCAST_TITLE, DEFAULT_TITLE) ?: DEFAULT_TITLE,
            description = prefs.getString(KEY_BROADCAST_DESC, "") ?: "",
            privacyStatus = prefs.getString(KEY_BROADCAST_PRIVACY, PRIVACY_PUBLIC) ?: PRIVACY_PUBLIC,
            rtmpUrl = rtmpUrl,
            streamKey = streamKey,
            liveChatId = prefs.getString(KEY_BROADCAST_CHAT_ID, null)
        )
    }

    fun clearBroadcast(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_BROADCAST_ID)
            .remove(KEY_BROADCAST_TITLE)
            .remove(KEY_BROADCAST_DESC)
            .remove(KEY_BROADCAST_PRIVACY)
            .remove(KEY_BROADCAST_RTMP)
            .remove(KEY_BROADCAST_KEY)
            .remove(KEY_BROADCAST_CHAT_ID)
            .apply()
    }

    private fun saveBroadcast(context: Context, broadcast: SavedBroadcast) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_BROADCAST_ID, broadcast.id)
            .putString(KEY_BROADCAST_TITLE, broadcast.title)
            .putString(KEY_BROADCAST_DESC, broadcast.description)
            .putString(KEY_BROADCAST_PRIVACY, broadcast.privacyStatus)
            .putString(KEY_BROADCAST_RTMP, broadcast.rtmpUrl)
            .putString(KEY_BROADCAST_KEY, broadcast.streamKey)
            .putString(KEY_BROADCAST_CHAT_ID, broadcast.liveChatId)
            .apply()
    }

    suspend fun listScheduledBroadcasts(context: Context): Result<List<BroadcastItem>> =
        withContext(Dispatchers.IO) {
            val token = when (val r = YouTubeAuth.accessToken(context)) {
                is YouTubeAuth.TokenResult.Ok -> r.token
                is YouTubeAuth.TokenResult.Error ->
                    return@withContext Result.failure(Exception(r.message))
            }
            val auth = "Bearer $token"
            try {
                val upcoming = YouTubeChatApi.service.listLiveBroadcasts(
                    mine = null,
                    broadcastStatus = "upcoming",
                    auth = auth
                ).items
                val live = YouTubeChatApi.service.listLiveBroadcasts(
                    mine = null,
                    broadcastStatus = "active",
                    auth = auth
                ).items
                val seen = LinkedHashMap<String, BroadcastItem>()
                (upcoming + live).forEach { item ->
                    item.id?.let { seen[it] = item }
                }
                Result.success(seen.values.toList())
            } catch (e: HttpException) {
                Log.e("YouTubeLiveManager", "List broadcasts failed: HTTP ${e.code()}", e)
                Result.failure(Exception(ChatManager.youtubeErrorMessage(e)))
            } catch (e: Exception) {
                Log.e("YouTubeLiveManager", "List broadcasts failed", e)
                Result.failure(Exception(e.message ?: "Could not reach YouTube"))
            }
        }

    suspend fun useExistingBroadcast(
        context: Context,
        broadcast: BroadcastItem
    ): Result<SavedBroadcast> = withContext(Dispatchers.IO) {
        val token = when (val r = YouTubeAuth.accessToken(context)) {
            is YouTubeAuth.TokenResult.Ok -> r.token
            is YouTubeAuth.TokenResult.Error ->
                return@withContext Result.failure(Exception(r.message))
        }
        val auth = "Bearer $token"
        val broadcastId = broadcast.id
            ?: return@withContext Result.failure(Exception("This livestream has no id"))
        val title = broadcast.snippet?.title?.ifBlank { null } ?: DEFAULT_TITLE
        val description = broadcast.snippet?.description ?: ""
        val privacyStatus = broadcast.status?.privacyStatus ?: PRIVACY_PUBLIC
        try {
            var streamId = broadcast.contentDetails?.boundStreamId
            if (streamId.isNullOrBlank()) {
                val stream = YouTubeChatApi.service.insertLiveStream(
                    auth = auth,
                    body = LiveStreamCreateRequest(
                        snippet = StreamSnippetCreate(title = title)
                    )
                )
                streamId = stream.id
                    ?: return@withContext Result.failure(
                        Exception("YouTube did not return a stream id")
                    )
                YouTubeChatApi.service.bindLiveBroadcast(
                    broadcastId = broadcastId,
                    streamId = streamId,
                    auth = auth
                )
            }
            val streams = YouTubeChatApi.service.listLiveStreams(
                id = streamId,
                auth = auth
            ).items
            val ingestion = streams.firstOrNull()?.cdn?.ingestionInfo
            val rtmpUrl = ingestion?.ingestionAddress
            val streamKey = ingestion?.streamName
            if (rtmpUrl.isNullOrBlank() || streamKey.isNullOrBlank()) {
                return@withContext Result.failure(
                    Exception("YouTube did not return an RTMP address for this livestream")
                )
            }
            val saved = SavedBroadcast(
                id = broadcastId,
                title = title,
                description = description,
                privacyStatus = privacyStatus,
                rtmpUrl = rtmpUrl,
                streamKey = streamKey,
                liveChatId = broadcast.snippet?.liveChatId
            )
            saveBroadcast(context, saved)
            Log.i("YouTubeLiveManager", "Using existing livestream: $broadcastId ($title)")
            Result.success(saved)
        } catch (e: HttpException) {
            Log.e("YouTubeLiveManager", "Use existing livestream failed: HTTP ${e.code()}", e)
            Result.failure(Exception(ChatManager.youtubeErrorMessage(e)))
        } catch (e: Exception) {
            Log.e("YouTubeLiveManager", "Use existing livestream failed", e)
            Result.failure(Exception(e.message ?: "Could not reach YouTube"))
        }
    }

    suspend fun createLivestream(
        context: Context,
        title: String,
        description: String,
        privacyStatus: String,
        thumbnailBytes: ByteArray? = null,
        thumbnailMime: String? = null
    ): Result<SavedBroadcast> = withContext(Dispatchers.IO) {
        val token = when (val r = YouTubeAuth.accessToken(context)) {
            is YouTubeAuth.TokenResult.Ok -> r.token
            is YouTubeAuth.TokenResult.Error ->
                return@withContext Result.failure(Exception(r.message))
        }
        val auth = "Bearer $token"
        try {
            val broadcast = YouTubeChatApi.service.insertLiveBroadcast(
                auth = auth,
                body = LiveBroadcastCreateRequest(
                    snippet = BroadcastSnippetCreate(
                        title = title.ifBlank { DEFAULT_TITLE },
                        description = description.ifBlank { null },
                        scheduledStartTime = Instant.now().toString()
                    ),
                    status = BroadcastStatusCreate(privacyStatus = privacyStatus)
                )
            )
            val broadcastId = broadcast.id
                ?: return@withContext Result.failure(Exception("YouTube did not return a livestream id"))
            val stream = YouTubeChatApi.service.insertLiveStream(
                auth = auth,
                body = LiveStreamCreateRequest(
                    snippet = StreamSnippetCreate(title = title.ifBlank { DEFAULT_TITLE })
                )
            )
            val streamId = stream.id
                ?: return@withContext Result.failure(Exception("YouTube did not return a stream id"))
            val ingestion = stream.cdn?.ingestionInfo
            val rtmpUrl = ingestion?.ingestionAddress
            val streamKey = ingestion?.streamName
            if (rtmpUrl.isNullOrBlank() || streamKey.isNullOrBlank()) {
                return@withContext Result.failure(
                    Exception("YouTube did not return an RTMP address for the stream")
                )
            }
            YouTubeChatApi.service.bindLiveBroadcast(
                broadcastId = broadcastId,
                streamId = streamId,
                auth = auth
            )
            if (thumbnailBytes != null && thumbnailMime != null) {
                val part = MultipartBody.Part.createFormData(
                    "media",
                    "thumbnail",
                    thumbnailBytes.toRequestBody(thumbnailMime.toMediaTypeOrNull())
                )
                YouTubeChatApi.service.setThumbnail(
                    videoId = broadcastId,
                    media = part,
                    auth = auth
                )
            }
            val saved = SavedBroadcast(
                id = broadcastId,
                title = title.ifBlank { DEFAULT_TITLE },
                description = description,
                privacyStatus = privacyStatus,
                rtmpUrl = rtmpUrl,
                streamKey = streamKey,
                liveChatId = broadcast.snippet?.liveChatId
            )
            saveBroadcast(context, saved)
            Log.i("YouTubeLiveManager", "Livestream created: $broadcastId (${saved.title})")
            Result.success(saved)
        } catch (e: HttpException) {
            Log.e("YouTubeLiveManager", "Livestream create failed: HTTP ${e.code()}", e)
            Result.failure(Exception(ChatManager.youtubeErrorMessage(e)))
        } catch (e: Exception) {
            Log.e("YouTubeLiveManager", "Livestream create failed", e)
            Result.failure(Exception(e.message ?: "Could not reach YouTube"))
        }
    }
}
