# Live Stream — stream to YouTube (TikTok + dual later)

Android app that streams to YouTube over RTMP. The streaming core is
Rust (`rust_core/`), exposed to Kotlin through UniFFI. The video
source is either the phone screen (MediaProjection, for game
streaming) or the front camera, encoded once (landscape for YouTube),
with mic audio, and the encoded packets are pushed to the Rust core.

A target is enabled by giving it an RTMP URL and stream key; a target
with an empty URL/key is simply not started. So single-platform
streaming costs one encoder, and TikTok + dual-streaming (both at
once) can be added later by passing the TikTok URL/key and a second
encoder — the core already supports it.

## Layout

- `rust_core/` — Rust streaming core (RTMP via `rml_rtmp`, UniFFI interface
  in `src/stream_core.udl`). Builds to `libuniffi_stream_core.so`.
- `app/` — Android app (Kotlin + Compose). `MainActivity` is the UI,
  `StreamService` is the foreground service that drives the video
  source (screen capture via MediaProjection, or the camera), the
  H.264/AAC encoders, and the Rust core.
- `.github/workflows/build-release.yml` — CI: builds the Rust core for
  arm64-v8a, builds the debug APK, uploads it as an artifact, and
  creates a `test-build-N` GitHub Release with the APK attached.

## Stream settings (v1 — YouTube only)

- YouTube: 1280x720 @ 30fps, 4500 kbps (landscape)
- Audio: AAC 128 kbps, 44.1 kHz, mono

Pick a source — Game (screen) or Camera — enter the YouTube RTMP
URL and stream key, then tap Go live. For the screen source Android
asks once for screen-capture consent ("Start now"); the stream then
captures whatever is on the screen, so start the game after going
live. If the user stops sharing from the system notification, the
stream stops. The app needs Camera and Microphone permission.
TikTok (720x1280 @ 30fps, 3500 kbps) and dual-streaming to both at
once are planned later — the Rust core already handles them when a
second target is enabled.

## Building

Pushing to `main` (or running the workflow manually) builds the debug
APK and attaches it to a `test-build-N` release. The APK is also
available as the `live-stream-debug-apk` artifact on the workflow run.

Local Android builds need the Rust `.so` first:

```sh
cd rust_core
cargo ndk --target aarch64-linux-android --platform 30 build --release
mkdir -p ../app/src/main/jniLibs/arm64-v8a
cp target/aarch64-linux-android/release/libuniffi_stream_core.so \
  ../app/src/main/jniLibs/arm64-v8a/
./gradlew assembleDebug
```

The UniFFI Kotlin bindings (`app/src/main/java/uniffi/stream_core/`)
are generated from `rust_core/src/stream_core.udl` and committed. If the
UDL changes, regenerate them with the `uniffi-bindgen` binary and commit
the result.
