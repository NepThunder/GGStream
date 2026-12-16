package com.ggstream

import android.content.Context
import android.util.Log
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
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

    private fun networkErrorMessage(e: Exception): String =
        if (e is java.io.IOException) {
            "No internet connection. Check your Wi-Fi and try again."
        } else {
            e.message ?: "Could not reach YouTube"
        }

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

    /**
     * S1: YouTube ingest must use RTMPS. The API returns a cleartext
     * `rtmp://a.rtmp.youtube.com/...` address; rewrite it to
     * `rtmps://a.rtmps.youtube.com/...` before it is saved or used.
     * Non-YouTube hosts are left untouched.
     */
    fun toRtmps(url: String): String {
        val trimmed = url.trim()
        if (!trimmed.startsWith("rtmp://")) return trimmed
        val rest = trimmed.removePrefix("rtmp://")
        val hostEnd = rest.indexOfFirst { it == '/' || it == ':' }
        val host = if (hostEnd == -1) rest else rest.substring(0, hostEnd)
        val tail = if (hostEnd == -1) "" else rest.substring(hostEnd)
        if (!host.endsWith(".rtmp.youtube.com")) return trimmed
        val secureHost = host.replace(".rtmp.youtube.com", ".rtmps.youtube.com")
        val secureTail = if (tail.startsWith(":1935")) tail.removePrefix(":1935") else tail
        return "rtmps://$secureHost$secureTail"
    }

    fun getSavedBroadcast(context: Context): SavedBroadcast? {
        val prefs = SecurePrefs.prefs(context)
        val id = prefs.getString(KEY_BROADCAST_ID, null) ?: return null
        val rawRtmpUrl = prefs.getString(KEY_BROADCAST_RTMP, null) ?: return null
        val rtmpUrl = toRtmps(rawRtmpUrl)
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
        SecurePrefs.prefs(context).edit()
            .remove(KEY_BROADCAST_ID)
            .remove(KEY_BROADCAST_TITLE)
            .remove(KEY_BROADCAST_DESC)
            .remove(KEY_BROADCAST_PRIVACY)
            .remove(KEY_BROADCAST_RTMP)
            .remove(KEY_BROADCAST_KEY)
            .remove(KEY_BROADCAST_CHAT_ID)
            .apply()
    }

    /**
     * Checks whether a saved livestream is finished on YouTube
     * (lifeCycleStatus "complete" or "revoked", or the broadcast no
     * longer exists). Returns null when the check could not be done
     * (no token, network error) — the caller keeps the saved copy.
     */
    suspend fun isBroadcastFinished(context: Context, broadcastId: String): Boolean? =
        withContext(Dispatchers.IO) {
            val token = when (val r = YouTubeAuth.accessToken(context)) {
                is YouTubeAuth.TokenResult.Ok -> r.token
                is YouTubeAuth.TokenResult.Error -> return@withContext null
            }
            try {
                val item = YouTubeChatApi.service.listLiveBroadcasts(
                    id = broadcastId,
                    mine = null,
                    broadcastStatus = null,
                    auth = "Bearer $token"
                ).items.firstOrNull()
                if (item == null) return@withContext true
                when (item.status?.lifeCycleStatus) {
                    "complete", "revoked" -> true
                    else -> false
                }
            } catch (e: HttpException) {
                if (e.code() == 404) true else null
            } catch (_: Exception) {
                null
            }
        }

    private fun saveBroadcast(context: Context, broadcast: SavedBroadcast) {
        SecurePrefs.prefs(context).edit()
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
                Result.failure(Exception(networkErrorMessage(e)))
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
            val rtmpUrl = ingestion?.ingestionAddress?.let { toRtmps(it) }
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
            Result.failure(Exception(networkErrorMessage(e)))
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
            val safeTitle = title.ifBlank { DEFAULT_TITLE }.take(100)
            val safeDescription = description.take(5000)
            val broadcast = YouTubeChatApi.service.insertLiveBroadcast(
                auth = auth,
                body = LiveBroadcastCreateRequest(
                    snippet = BroadcastSnippetCreate(
                        title = safeTitle,
                        description = safeDescription.ifBlank { null },
                        scheduledStartTime = Instant.now()
                            .plus(5, java.time.temporal.ChronoUnit.MINUTES).toString()
                    ),
                    status = BroadcastStatusCreate(privacyStatus = privacyStatus)
                )
            )
            val broadcastId = broadcast.id
                ?: return@withContext Result.failure(Exception("YouTube did not return a livestream id"))
            val stream = YouTubeChatApi.service.insertLiveStream(
                auth = auth,
                body = LiveStreamCreateRequest(
                    snippet = StreamSnippetCreate(title = safeTitle)
                )
            )
            val streamId = stream.id
                ?: return@withContext Result.failure(Exception("YouTube did not return a stream id"))
            val ingestion = stream.cdn?.ingestionInfo
            val rtmpUrl = ingestion?.ingestionAddress?.let { toRtmps(it) }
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
                YouTubeUploadApi.service.setThumbnail(
                    videoId = broadcastId,
                    image = thumbnailBytes.toRequestBody(thumbnailMime.toMediaTypeOrNull()),
                    auth = auth
                )
            }
            val saved = SavedBroadcast(
                id = broadcastId,
                title = safeTitle,
                description = safeDescription,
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
            Result.failure(Exception(networkErrorMessage(e)))
        }
    }

    /**
     * Updates the already-saved livestream instead of creating a new one.
     * Title, description and privacy go through `liveBroadcasts.update`
     * (part "snippet,status"); the thumbnail goes through `thumbnails.set`
     * with the existing broadcast id. The stream key, RTMP URL and stream
     * binding are untouched — updating never creates a new broadcast.
     *
     * Docs (liveBroadcasts.update): the update replaces the whole snippet
     * part, so the full title + description + scheduledStartTime are sent,
     * and scheduledStartTime is required and must be in the future — the
     * current value is carried over, or now + 5 min if it already passed.
     * contentDetails is not in `part`, so monitor/auto-start settings stay.
     */
    suspend fun updateLivestream(
        context: Context,
        broadcast: SavedBroadcast,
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
        val safeTitle = title.ifBlank { DEFAULT_TITLE }.take(100)
        val safeDescription = description.take(5000)
        try {
            var updated = broadcast
            val metadataChanged = safeTitle != broadcast.title ||
                safeDescription != broadcast.description ||
                privacyStatus != broadcast.privacyStatus
            if (metadataChanged) {
                val current = try {
                    YouTubeChatApi.service.listLiveBroadcasts(
                        id = broadcast.id,
                        mine = null,
                        broadcastStatus = null,
                        auth = auth
                    ).items.firstOrNull()
                } catch (_: Exception) {
                    null
                }
                val scheduledStart = current?.snippet?.scheduledStartTime
                    ?.let { runCatching { Instant.parse(it) }.getOrNull() }
                    ?.takeIf { it.isAfter(Instant.now()) }
                    ?.toString()
                    ?: Instant.now().plus(5, java.time.temporal.ChronoUnit.MINUTES).toString()
                val response = YouTubeChatApi.service.updateLiveBroadcast(
                    auth = auth,
                    body = LiveBroadcastUpdateRequest(
                        id = broadcast.id,
                        snippet = BroadcastSnippetCreate(
                            title = safeTitle,
                            description = safeDescription.ifBlank { null },
                            scheduledStartTime = scheduledStart
                        ),
                        status = BroadcastStatusCreate(privacyStatus = privacyStatus)
                    )
                )
                updated = broadcast.copy(
                    title = response.snippet?.title ?: safeTitle,
                    description = response.snippet?.description ?: safeDescription,
                    privacyStatus = response.status?.privacyStatus ?: privacyStatus,
                    liveChatId = response.snippet?.liveChatId ?: broadcast.liveChatId
                )
                // Only the saved (current) livestream is kept locally;
                // editing another scheduled stream must not replace it.
                if (getSavedBroadcast(context)?.id == broadcast.id) {
                    saveBroadcast(context, updated)
                }
                Log.i("YouTubeLiveManager", "Livestream updated: ${broadcast.id} (${updated.title})")
            }
            if (thumbnailBytes != null && thumbnailMime != null) {
                try {
                    YouTubeUploadApi.service.setThumbnail(
                        videoId = broadcast.id,
                        image = thumbnailBytes.toRequestBody(thumbnailMime.toMediaTypeOrNull()),
                        auth = auth
                    )
                } catch (e: Exception) {
                    // Details are already saved; only the thumbnail failed.
                    Log.e("YouTubeLiveManager", "Thumbnail update failed", e)
                    return@withContext Result.failure(
                        Exception("Details saved, but the thumbnail could not be uploaded. Try again.")
                    )
                }
                Log.i("YouTubeLiveManager", "Thumbnail updated for livestream: ${broadcast.id}")
            }
            Result.success(updated)
        } catch (e: HttpException) {
            Log.e("YouTubeLiveManager", "Livestream update failed: HTTP ${e.code()}", e)
            Result.failure(Exception(ChatManager.youtubeErrorMessage(e)))
        } catch (e: Exception) {
            Log.e("YouTubeLiveManager", "Livestream update failed", e)
            Result.failure(Exception(networkErrorMessage(e)))
        }
    }

    /**
     * Deletes a scheduled livestream from YouTube (liveBroadcasts.delete).
     * YouTube refuses to delete a broadcast that is live or already
     * finished (403 liveBroadcastDeletionNotAllowed) — that surfaces as
     * the error. The bound stream is deleted too, best-effort, so it
     * doesn't linger in the account. If the deleted broadcast was the
     * saved one, the local saved copy is cleared as well.
     */
    suspend fun deleteLivestream(
        context: Context,
        broadcast: BroadcastItem
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val token = when (val r = YouTubeAuth.accessToken(context)) {
            is YouTubeAuth.TokenResult.Ok -> r.token
            is YouTubeAuth.TokenResult.Error ->
                return@withContext Result.failure(Exception(r.message))
        }
        val auth = "Bearer $token"
        val broadcastId = broadcast.id
            ?: return@withContext Result.failure(Exception("This livestream has no id"))
        try {
            val response = YouTubeChatApi.service.deleteLiveBroadcast(
                broadcastId = broadcastId,
                auth = auth
            )
            if (!response.isSuccessful) throw HttpException(response)
            broadcast.contentDetails?.boundStreamId?.takeIf { it.isNotBlank() }?.let { streamId ->
                try {
                    val streamResponse = YouTubeChatApi.service.deleteLiveStream(
                        id = streamId,
                        auth = auth
                    )
                    if (!streamResponse.isSuccessful) throw HttpException(streamResponse)
                } catch (e: Exception) {
                    Log.w("YouTubeLiveManager", "Bound stream delete failed for $streamId", e)
                }
            }
            if (getSavedBroadcast(context)?.id == broadcastId) {
                clearBroadcast(context)
            }
            Log.i("YouTubeLiveManager", "Livestream deleted: $broadcastId")
            Result.success(Unit)
        } catch (e: HttpException) {
            Log.e("YouTubeLiveManager", "Livestream delete failed: HTTP ${e.code()}", e)
            Result.failure(Exception(ChatManager.youtubeErrorMessage(e)))
        } catch (e: Exception) {
            Log.e("YouTubeLiveManager", "Livestream delete failed", e)
            Result.failure(Exception(networkErrorMessage(e)))
        }
    }
}
