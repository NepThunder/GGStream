package com.ggstream

import com.google.gson.annotations.SerializedName
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query
import okhttp3.RequestBody

data class BroadcastSnippet(
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("scheduledStartTime") val scheduledStartTime: String? = null,
    @SerializedName("liveChatId") val liveChatId: String? = null,
    @SerializedName("thumbnails") val thumbnails: BroadcastThumbnails? = null
)

data class BroadcastThumbnails(
    @SerializedName("default") val default: BroadcastThumbnail? = null,
    @SerializedName("medium") val medium: BroadcastThumbnail? = null,
    @SerializedName("high") val high: BroadcastThumbnail? = null
)

data class BroadcastThumbnail(
    @SerializedName("url") val url: String? = null,
    @SerializedName("width") val width: Int? = null,
    @SerializedName("height") val height: Int? = null
)

data class BroadcastStatus(
    @SerializedName("lifeCycleStatus") val lifeCycleStatus: String? = null,
    @SerializedName("privacyStatus") val privacyStatus: String? = null
)

data class BroadcastContentDetails(
    @SerializedName("boundStreamId") val boundStreamId: String? = null
)

data class BroadcastStatistics(
    @SerializedName("concurrentViewers") val concurrentViewers: String? = null
)

data class BroadcastItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: BroadcastSnippet? = null,
    @SerializedName("status") val status: BroadcastStatus? = null,
    @SerializedName("contentDetails") val contentDetails: BroadcastContentDetails? = null,
    @SerializedName("statistics") val statistics: BroadcastStatistics? = null
)

data class LiveBroadcastsResponse(
    @SerializedName("items") val items: List<BroadcastItem> = emptyList()
)

data class BroadcastSnippetCreate(
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String? = null,
    @SerializedName("scheduledStartTime") val scheduledStartTime: String? = null
)

data class BroadcastStatusCreate(
    @SerializedName("privacyStatus") val privacyStatus: String
)

data class BroadcastContentDetailsCreate(
    @SerializedName("enableAutoStart") val enableAutoStart: Boolean = true,
    @SerializedName("enableAutoStop") val enableAutoStop: Boolean = true
)

data class LiveBroadcastCreateRequest(
    @SerializedName("snippet") val snippet: BroadcastSnippetCreate,
    @SerializedName("status") val status: BroadcastStatusCreate,
    @SerializedName("contentDetails") val contentDetails: BroadcastContentDetailsCreate =
        BroadcastContentDetailsCreate()
)

// liveBroadcasts.update — part is "snippet,status" only, so contentDetails
// (monitor stream, auto-start/stop) is left untouched. The docs require
// snippet.scheduledStartTime in the body, and an update replaces the whole
// snippet part, so callers must send the full title + description + time.
data class LiveBroadcastUpdateRequest(
    @SerializedName("id") val id: String,
    @SerializedName("snippet") val snippet: BroadcastSnippetCreate,
    @SerializedName("status") val status: BroadcastStatusCreate
)

data class StreamSnippetCreate(
    @SerializedName("title") val title: String
)

data class StreamCdnCreate(
    @SerializedName("frameRate") val frameRate: String = "60fps",
    @SerializedName("resolution") val resolution: String = "720p",
    @SerializedName("ingestionType") val ingestionType: String = "rtmp"
)

data class StreamContentDetailsCreate(
    @SerializedName("isReusable") val isReusable: Boolean = true
)

data class LiveStreamCreateRequest(
    @SerializedName("snippet") val snippet: StreamSnippetCreate,
    @SerializedName("cdn") val cdn: StreamCdnCreate = StreamCdnCreate(),
    @SerializedName("contentDetails") val contentDetails: StreamContentDetailsCreate =
        StreamContentDetailsCreate()
)

data class IngestionInfo(
    @SerializedName("ingestionAddress") val ingestionAddress: String? = null,
    @SerializedName("streamName") val streamName: String? = null
)

data class StreamCdn(
    @SerializedName("ingestionInfo") val ingestionInfo: IngestionInfo? = null
)

data class LiveStreamItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("cdn") val cdn: StreamCdn? = null
)

data class LiveStreamsResponse(
    @SerializedName("items") val items: List<LiveStreamItem> = emptyList()
)

data class ThumbnailSetResponse(
    @SerializedName("items") val items: List<ThumbnailSetItem> = emptyList()
)

data class ThumbnailSetItem(
    @SerializedName("default") val default: ChannelThumbnail? = null,
    @SerializedName("medium") val medium: ChannelThumbnail? = null,
    @SerializedName("high") val high: ChannelThumbnail? = null
)

data class TextMessageDetails(
    @SerializedName("messageText") val messageText: String? = null
)

data class ChatMessageSnippet(
    @SerializedName("type") val type: String? = null,
    @SerializedName("liveChatId") val liveChatId: String? = null,
    @SerializedName("publishedAt") val publishedAt: String? = null,
    @SerializedName("textMessageDetails") val textMessageDetails: TextMessageDetails? = null
)

data class AuthorDetails(
    @SerializedName("displayName") val displayName: String? = null,
    @SerializedName("profileImageUrl") val profileImageUrl: String? = null,
    @SerializedName("isChatOwner") val isChatOwner: Boolean = false,
    @SerializedName("isChatModerator") val isChatModerator: Boolean = false
)

data class ChatMessageItem(
    @SerializedName("id") val id: String,
    @SerializedName("snippet") val snippet: ChatMessageSnippet? = null,
    @SerializedName("authorDetails") val authorDetails: AuthorDetails? = null
)

data class ChatMessagesResponse(
    @SerializedName("nextPageToken") val nextPageToken: String? = null,
    @SerializedName("pollingIntervalMillis") val pollingIntervalMillis: Long? = null,
    @SerializedName("items") val items: List<ChatMessageItem> = emptyList()
)

data class SendSnippet(
    @SerializedName("liveChatId") val liveChatId: String,
    @SerializedName("type") val type: String = "textMessageEvent",
    @SerializedName("textMessageDetails") val textMessageDetails: TextMessageDetails
)

data class SendMessageRequest(
    @SerializedName("snippet") val snippet: SendSnippet
)

data class ChannelThumbnail(
    @SerializedName("url") val url: String? = null
)

data class ChannelThumbnails(
    @SerializedName("default") val default: ChannelThumbnail? = null,
    @SerializedName("medium") val medium: ChannelThumbnail? = null,
    @SerializedName("high") val high: ChannelThumbnail? = null
)

data class ChannelSnippet(
    @SerializedName("title") val title: String? = null,
    @SerializedName("customUrl") val customUrl: String? = null,
    @SerializedName("thumbnails") val thumbnails: ChannelThumbnails? = null
)

data class ChannelItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: ChannelSnippet? = null
)

data class ChannelsResponse(
    @SerializedName("items") val items: List<ChannelItem> = emptyList()
)

data class TokenResponse(
    @SerializedName("access_token") val accessToken: String? = null,
    @SerializedName("refresh_token") val refreshToken: String? = null,
    @SerializedName("expires_in") val expiresIn: Long? = null,
    @SerializedName("token_type") val tokenType: String? = null,
    @SerializedName("error") val error: String? = null,
    @SerializedName("error_description") val errorDescription: String? = null
)

interface YouTubeOAuthService {
    @FormUrlEncoded
    @POST("token")
    suspend fun exchangeCode(
        @Field("code") code: String,
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("redirect_uri") redirectUri: String,
        @Field("grant_type") grantType: String = "authorization_code",
        @Field("code_verifier") codeVerifier: String
    ): TokenResponse

    @FormUrlEncoded
    @POST("token")
    suspend fun refreshToken(
        @Field("refresh_token") refreshToken: String,
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("grant_type") grantType: String = "refresh_token"
    ): TokenResponse

    // S5: https://oauth2.googleapis.com/revoke — 200 with an empty body on
    // success. Raw ResponseBody so the empty body is never JSON-parsed.
    @FormUrlEncoded
    @POST("revoke")
    suspend fun revokeToken(
        @Field("token") token: String
    ): Response<ResponseBody>
}

object YouTubeOAuthApi {
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://oauth2.googleapis.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val service: YouTubeOAuthService = retrofit.create(YouTubeOAuthService::class.java)
}

interface YouTubeChatService {
    @GET("youtube/v3/channels")
    suspend fun listMyChannel(
        @Query("part") part: String = "snippet",
        @Query("mine") mine: Boolean = true,
        @Header("Authorization") auth: String
    ): ChannelsResponse

    @GET("youtube/v3/liveBroadcasts")
    suspend fun listLiveBroadcasts(
        @Query("part") part: String = "snippet,status,contentDetails",
        @Query("mine") mine: Boolean? = true,
        @Query("id") id: String? = null,
        @Query("broadcastStatus") broadcastStatus: String? = null,
        @Query("maxResults") maxResults: Int = 50,
        @Header("Authorization") auth: String
    ): LiveBroadcastsResponse

    @GET("youtube/v3/liveStreams")
    suspend fun listLiveStreams(
        @Query("part") part: String = "cdn",
        @Query("id") id: String,
        @Header("Authorization") auth: String
    ): LiveStreamsResponse

    @GET("youtube/v3/liveChat/messages")
    suspend fun listChatMessages(
        @Query("liveChatId") liveChatId: String,
        @Query("part") part: String = "snippet,authorDetails",
        @Query("pageToken") pageToken: String? = null,
        @Header("Authorization") auth: String
    ): ChatMessagesResponse

    @POST("youtube/v3/liveChat/messages")
    suspend fun sendChatMessage(
        @Query("part") part: String = "snippet",
        @Header("Authorization") auth: String,
        @Body body: SendMessageRequest
    ): ChatMessageItem

    @POST("youtube/v3/liveBroadcasts")
    suspend fun insertLiveBroadcast(
        @Query("part") part: String = "snippet,status,contentDetails",
        @Header("Authorization") auth: String,
        @Body body: LiveBroadcastCreateRequest
    ): BroadcastItem

    @PUT("youtube/v3/liveBroadcasts")
    suspend fun updateLiveBroadcast(
        @Query("part") part: String = "snippet,status",
        @Header("Authorization") auth: String,
        @Body body: LiveBroadcastUpdateRequest
    ): BroadcastItem

    // Both return an empty body (204), so the raw response is used and
    // never JSON-parsed — same pattern as the token revoke endpoint.
    @DELETE("youtube/v3/liveBroadcasts")
    suspend fun deleteLiveBroadcast(
        @Query("id") broadcastId: String,
        @Header("Authorization") auth: String
    ): Response<ResponseBody>

    @DELETE("youtube/v3/liveStreams")
    suspend fun deleteLiveStream(
        @Query("id") id: String,
        @Header("Authorization") auth: String
    ): Response<ResponseBody>

    @POST("youtube/v3/liveStreams")
    suspend fun insertLiveStream(
        @Query("part") part: String = "snippet,cdn,contentDetails",
        @Header("Authorization") auth: String,
        @Body body: LiveStreamCreateRequest
    ): LiveStreamItem

    @POST("youtube/v3/liveBroadcasts/bind")
    suspend fun bindLiveBroadcast(
        @Query("id") broadcastId: String,
        @Query("streamId") streamId: String,
        @Query("part") part: String = "id,contentDetails",
        @Header("Authorization") auth: String
    ): BroadcastItem
}

object YouTubeChatApi {
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val service: YouTubeChatService = retrofit.create(YouTubeChatService::class.java)
}

interface YouTubeUploadService {
    @POST("youtube/v3/thumbnails/set")
    suspend fun setThumbnail(
        @Query("videoId") videoId: String,
        @Body image: RequestBody,
        @Header("Authorization") auth: String
    ): ThumbnailSetResponse
}

object YouTubeUploadApi {
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/upload/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val service: YouTubeUploadService = retrofit.create(YouTubeUploadService::class.java)
}
