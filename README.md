# GGStream

GGStream is an Android app I built for streaming my gameplay to YouTube and
recording it locally. The Android side is Kotlin with Jetpack Compose, and
the streaming and recording engine underneath is Rust.

Website: https://ggstream.netlify.app

## What it does

Sign in with your Google account and go live. The app creates the
livestream, handles the stream key, and can schedule, edit and delete
broadcasts, upload thumbnails, and switch between channels on the same
account. If you would rather not sign in, you can paste your own RTMP URL
and stream key instead.

Streaming runs at 720p60 (2 to 10 Mbps) or 1080p30 (6 to 14 Mbps) with
H.264 video and AAC audio at 160 kbps. It goes out over RTMPS.

While you are live, your YouTube chat floats over the game in a small
window you can drag around. You can read and reply without leaving the
game. The overlay is native Android UI. I avoided a WebView here because
it would have added tens of megabytes of RAM for a chat box.

Audio can be game audio and mic together, game audio only, or mic only.

Recording works on its own, without going live. Screen or camera, 720p up
to native resolution, 30 or 60 fps, 4 to 16 Mbps, H.264 or H.265, saved as
a fragmented MP4. You can pause and resume from the notification, and the
paused time is cut out of the finished video instead of showing as a
frozen frame. When the screen sits still, the encoder suspends itself and
wakes up with a keyframe when something moves, so a static screen does not
burn battery encoding the same frame. Duration and audio sync stay intact.

The APK is about 7 MB and covers both 64-bit and 32-bit phones. It needs
Android 11 or newer. There are five themes; tap the GGStream badge in the
app to cycle through them.

## Performance

All numbers below are measured on my OnePlus 11R with release builds,
using `adb top` for per-thread CPU and `dumpsys meminfo` for PSS. CPU
percentages add up across cores, so 100% means one full core. PSS is the
fair RAM number here; RSS overstates it.

Recording, measured against ADV Screen Recorder, same game, same
settings (native 2772x1240, 15 Mbps, H.264):

| | GGStream | ADV Screen Recorder |
|---|---|---|
| App CPU average | 48.3% | 57.8% |
| RAM (total PSS) | 33.8 MB | 72.3 MB |
| Worst CPU sample | 74.0% | 118.4% |

That is about 16% less CPU and about 53% less RAM under identical
settings. Recording at native resolution with H.265 instead, about 18
minutes, averaged 43.5% CPU and 39.4 MB PSS.

A 13 minute gameplay livestream to YouTube at 1080p30 averaged 39.5% CPU
and 33.9 MB PSS. YouTube reported the stream as healthy throughout.

I also ran a series of livestreams while using the phone normally,
scrolling reels and social apps at 1080p30 with diagnostics on. Across
five counted runs of roughly 10 minutes each, CPU averaged about 37%
(range 33.0 to 40.1%) and RAM about 41 MB PSS (range 38.8 to 44.7 MB).
The bitrate ceiling I set for each run, 8 or 12 Mbps, did not move
those numbers much. The encoder is hardware, so the app mostly moves
packets around.

Most of the difference came from a few unglamorous fixes. The first
version of the audio encoder polled for output buffers in a loop and ate
about 19% CPU doing nothing. Moving both encoders to MediaCodec's async
callbacks took static-screen recording from about 45% CPU down to about
17%. The rest was keeping everything in one process, turning on R8, and
keeping the Rust core small.

## How it is put together

Kotlin handles capture and encoding. MediaProjection feeds a
VirtualDisplay that connects straight to the hardware encoder's input
surface, so frames go from the screen into the encoder without passing
through app code. Video and audio both use hardware MediaCodec with async
callbacks. The UI is Compose with ViewModels, and a foreground service
owns each streaming or recording session.

Rust handles what happens to the encoded packets. The core in `rust_core/`
talks to Kotlin through UniFFI. I wrote the FLV muxer myself. For RTMP I
use the `rml_rtmp` crate for the protocol itself and wrote the session,
publish and reconnect logic around it, with rustls for RTMPS and Tokio as
the runtime. Recording writes a fragmented MP4 using `filmcraft-isobmff`
for the box serialisation, with my own code for fragment timing, sample
durations, and HEVC parameter sets. That last part mattered because this
phone's HEVC encoder only hands over its VPS/SPS/PPS inside a config
buffer, and dropping that buffer is how I got audio-only recordings early
on.

Packets go to the recorder first and then to the FLV muxer, so one encode
can feed both.

## Layout

- `app/` is the Android app. `MainActivity` is a thin host, screens live
  in `ui/screen`, state in `ui/viewmodel`, and `StreamService` drives
  capture, the encoders, and the Rust core.
- `rust_core/` is the Rust engine. It builds to `libuniffi_stream_core.so`.
  The UniFFI interface is `rust_core/src/stream_core.udl`, and the
  generated Kotlin bindings are committed under
  `app/src/main/java/uniffi/stream_core/`.
- `.github/workflows/build-release.yml` builds the Rust core and the APK
  in CI and publishes `test-build-N` releases.

## Building

Build the Rust libraries first, for both ABIs:

```sh
cd rust_core
cargo ndk --target aarch64-linux-android --platform 30 build --release
cargo ndk --target armv7-linux-androideabi --platform 30 build --release
mkdir -p ../app/src/main/jniLibs/arm64-v8a ../app/src/main/jniLibs/armeabi-v7a
cp target/aarch64-linux-android/release/libuniffi_stream_core.so \
  ../app/src/main/jniLibs/arm64-v8a/
cp target/armv7-linux-androideabi/release/libuniffi_stream_core.so \
  ../app/src/main/jniLibs/armeabi-v7a/
cd ..
./gradlew assembleRelease
```

If you change the UDL interface, regenerate the Kotlin bindings with the
`uniffi-bindgen` binary in `rust_core` and commit the result.

The `debug.keystore` in the repo root is only there so development builds
install over each other on my phone. It is not a production signing key.

## Status

Recording works for anyone who installs the app, and so does streaming
with your own RTMP URL and key. The one-tap YouTube sign-in only works
for approved test users right now, because Google's OAuth verification
for the app is still pending.

Privacy policy: https://ggstream.netlify.app/privacy
Terms: https://ggstream.netlify.app/terms
