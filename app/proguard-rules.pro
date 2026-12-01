# Keep UniFFI / JNA runtime classes.
# The Rust core is reached through JNA (Native.load) from the generated
# uniffi.stream_core bindings; stripping or renaming any of these breaks
# the native bridge at runtime.
-keep class com.sun.jna.** { *; }
-keep class uniffi.stream_core.** { *; }

# Gson: keep the reflection metadata and the YouTube API model classes.
# Gson instantiates these data classes by reflection, so R8 must not
# remove, rename, or strip their fields/constructors.
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class com.ggstream.AuthorDetails { *; }
-keep class com.ggstream.BroadcastContentDetails { *; }
-keep class com.ggstream.BroadcastContentDetailsCreate { *; }
-keep class com.ggstream.BroadcastItem { *; }
-keep class com.ggstream.BroadcastSnippet { *; }
-keep class com.ggstream.BroadcastSnippetCreate { *; }
-keep class com.ggstream.BroadcastStatus { *; }
-keep class com.ggstream.BroadcastStatusCreate { *; }
-keep class com.ggstream.BroadcastThumbnail { *; }
-keep class com.ggstream.BroadcastThumbnails { *; }
-keep class com.ggstream.ChannelItem { *; }
-keep class com.ggstream.ChannelSnippet { *; }
-keep class com.ggstream.ChannelThumbnail { *; }
-keep class com.ggstream.ChannelThumbnails { *; }
-keep class com.ggstream.ChannelsResponse { *; }
-keep class com.ggstream.ChatMessageItem { *; }
-keep class com.ggstream.ChatMessageSnippet { *; }
-keep class com.ggstream.ChatMessagesResponse { *; }
-keep class com.ggstream.IngestionInfo { *; }
-keep class com.ggstream.LiveBroadcastCreateRequest { *; }
-keep class com.ggstream.LiveBroadcastUpdateRequest { *; }
-keep class com.ggstream.LiveBroadcastsResponse { *; }
-keep class com.ggstream.LiveStreamCreateRequest { *; }
-keep class com.ggstream.LiveStreamItem { *; }
-keep class com.ggstream.LiveStreamsResponse { *; }
-keep class com.ggstream.SavedBroadcast { *; }
-keep class com.ggstream.SendMessageRequest { *; }
-keep class com.ggstream.SendSnippet { *; }
-keep class com.ggstream.StreamCdn { *; }
-keep class com.ggstream.StreamCdnCreate { *; }
-keep class com.ggstream.StreamContentDetailsCreate { *; }
-keep class com.ggstream.StreamSnippetCreate { *; }
-keep class com.ggstream.TextMessageDetails { *; }
-keep class com.ggstream.ThumbnailSetItem { *; }
-keep class com.ggstream.ThumbnailSetResponse { *; }
-keep class com.ggstream.TokenResponse { *; }

# Retrofit: keep the API interfaces and their annotated methods.
# Retrofit builds the implementation at runtime from the annotations.
-keep interface com.ggstream.YouTubeOAuthService { *; }
-keep interface com.ggstream.YouTubeChatService { *; }
-keep interface com.ggstream.YouTubeUploadService { *; }
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# R8 missing-class warnings (safe to suppress — none of these exist or
# are used on Android):
# - com.google.errorprone.annotations.Immutable is a compile-time-only
#   annotation referenced by Tink (security-crypto); it is not needed
#   at runtime.
# - java.awt.* is referenced by JNA's desktop AWT bridge
#   (com.sun.jna.Native$AWT), which is never used on Android.
-dontwarn com.google.errorprone.annotations.**
-dontwarn java.awt.**

# App entry points (also declared in the manifest; kept explicitly so
# R8 cannot strip the service/activity lifecycle methods).
-keep class com.ggstream.MainActivity { *; }
-keep class com.ggstream.StreamService { *; }
