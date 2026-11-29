package com.livestream.dual

import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

data class BroadcastSnippet(
    @SerializedName("title") val title: String? = null,
    @SerializedName("liveChatId") val liveChatId: String? = null
)

data class BroadcastStatus(
    @SerializedName("lifeCycleStatus") val lifeCycleStatus: String? = null
)

data class BroadcastItem(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: BroadcastSnippet? = null,
    @SerializedName("status") val status: BroadcastStatus? = null
)

data class LiveBroadcastsResponse(
    @SerializedName("items") val items: List<BroadcastItem> = emptyList()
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
        @Query("part") part: String = "snippet,status",
        @Query("mine") mine: Boolean = true,
        @Query("maxResults") maxResults: Int = 50,
        @Header("Authorization") auth: String
    ): LiveBroadcastsResponse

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
}

object YouTubeChatApi {
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val service: YouTubeChatService = retrofit.create(YouTubeChatService::class.java)
}
