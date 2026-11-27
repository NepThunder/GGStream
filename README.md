# Live Stream — dual-stream to YouTube + TikTok

Android app that streams the camera (with mic audio) to YouTube and TikTok
at the same time, over RTMP. The streaming core is Rust (`rust_core/`),
exposed to Kotlin through UniFFI, and the Android app captures the camera,
encodes it twice (landscape for YouTube, vertical for TikTok), and pushes
the encoded packets to the Rust core.

## Layout

- `rust_core/` — Rust streaming core (RTMP via `rml_rtmp`, UniFFI interface
  in `src/stream_core.udl`). Builds to `libuniffi_stream_core.so`.
- `app/` — Android app (Kotlin + Compose). `MainActivity` is the UI,
  `StreamService` is the foreground service that drives the camera,
  the H.264/AAC encoders, and the Rust core.
- `.github/workflows/build-release.yml` — CI: builds the Rust core for
  arm64-v8a, builds the debug APK, uploads it as an artifact, and
  creates a `test-build-N` GitHub Release with the APK attached.

## Stream settings (v1)

- YouTube: 1280x720 @ 30fps, 4500 kbps (landscape)
- TikTok: 720x1280 @ 30fps, 3500 kbps (vertical)
- Audio: AAC 128 kbps, 44.1 kHz, mono

Enter the RTMP URL and stream key for each platform in the app, then
tap Start. The app needs Camera and Microphone permission.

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
