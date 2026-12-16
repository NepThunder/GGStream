pub mod flv_muxer;
pub mod hevc_params;
pub mod layout_math;
pub mod mp4_recorder;
pub mod rtmp_publisher;

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use bytes::Bytes;

use mp4_recorder::{Mp4Recorder, RecorderStats};
use rtmp_publisher::{
    run_publisher_worker, DisconnectRingBuffer, EndpointConfig, OutboundFlvPacket,
    ParsedRtmpEndpoint, PublisherMetrics,
};
use thiserror::Error;
use tokio::runtime::{Builder, Runtime};
use tokio::sync::{mpsc, oneshot};

uniffi::include_scaffolding!("stream_core");

#[derive(Debug, Error)]
pub enum StreamError {
    #[error("Invalid RTMP/RTMPS URL or empty stream key")]
    InvalidUrl,
    #[error("Invalid stream configuration (resolution, FPS, or bitrate must be > 0)")]
    InvalidConfig,
    #[error("Failed to connect to RTMP ingest server: {0}")]
    ConnectionFailed(String),
    #[error("Dual stream is already running")]
    AlreadyStreaming,
    #[error("A recording is already running")]
    AlreadyRecording,
    #[error("No recording is running")]
    NotRecording,
    #[error("Recording failed: {0}")]
    RecordingFailed(String),
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum StreamTarget {
    YouTube,
    TikTok,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ConnectionState {
    Idle,
    Connecting,
    Live,
    Reconnecting,
    Failed,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum VideoCodec {
    H264,
    HEVC,
}

#[derive(Clone, Debug)]
pub struct StreamConfig {
    pub youtube_rtmp_url: String,
    pub youtube_stream_key: String,
    pub youtube_width: u32,
    pub youtube_height: u32,
    pub youtube_fps: u32,
    pub youtube_video_bitrate_kbps: u32,

    pub tiktok_rtmp_url: String,
    pub tiktok_stream_key: String,
    pub tiktok_width: u32,
    pub tiktok_height: u32,
    pub tiktok_fps: u32,
    pub tiktok_video_bitrate_kbps: u32,

    pub audio_bitrate_kbps:
u32,
pub audio_sample_rate: u32,
}
#[derive(Clone, Debug)]
pub struct TargetStats {
pub state: ConnectionState,
pub bytes_sent: u64,
pub video_frames_sent: u64,
pub dropped_packets: u64,
pub reconnect_attempts: u32,
pub target_bitrate_kbps: u32,
pub queue_packets: u32,
pub last_error: String,
}
#[derive(Clone, Debug)]
pub struct DualStreamStats {
pub is_streaming: bool,
pub audio_frames_sent: u64,
pub youtube: TargetStats,
pub tiktok: TargetStats,
}
#[derive(Clone, Debug)]
pub struct RecordingStats {
pub is_recording: bool,
pub duration_ms: u64,
pub bytes_written: u64,
pub video_frames: u64,
pub audio_frames: u64,
pub error: String,
}
#[derive(Clone, Copy, Debug)]
pub struct NormalizedRect {
pub x: f32,
pub y: f32,
pub width: f32,
pub height: f32,
}
#[derive(Clone, Debug)]
pub struct LayerQuad {
pub viewport: NormalizedRect,
pub uv_crop: NormalizedRect,
pub blur: bool,
}
#[derive(Clone, Debug)]
pub struct CanvasPlan {
pub output_width: u32,
pub output_height: u32,
pub layers: Vec<LayerQuad>,
}
#[derive(Clone, Debug)]
pub struct DualCanvasLayout {
pub youtube_landscape: CanvasPlan,
pub tiktok_vertical: CanvasPlan,
}
struct TargetHandle {
ring_buffer: Arc<DisconnectRingBuffer>,
metrics: Arc<PublisherMetrics>,
stop_tx: mpsc::Sender<()>,
}
struct ActiveDualStream {
youtube: Option<TargetHandle>,
tiktok: Option<TargetHandle>,
audio_frames_sent: AtomicU64,
is_streaming: AtomicBool,
}
static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static ACTIVE_STREAM: Mutex<Option<Arc<ActiveDualStream>>> = Mutex::new(None);
static PENDING_AVC_SEQ: Mutex<Option<Bytes>> = Mutex::new(None);
static PENDING_AAC_SEQ: Mutex<Option<Bytes>> = Mutex::new(None);
static ACTIVE_RECORDER: Mutex<Option<Mp4Recorder>> = Mutex::new(None);
static PENDING_SPS: Mutex<Option<Vec<u8>>> = Mutex::new(None);
static PENDING_PPS: Mutex<Option<Vec<u8>>> = Mutex::new(None);
static PENDING_VPS: Mutex<Option<Vec<u8>>> = Mutex::new(None);
static PENDING_ASC: Mutex<Option<Vec<u8>>> = Mutex::new(None);
fn runtime() -> &'static Runtime {
RUNTIME.get_or_init(|| {
Builder::new_multi_thread()
.worker_threads(2)
.thread_name("stream-core-rt")
.enable_all()
.build()
.expect("Failed to initialize Tokio runtime")
})
}
fn target_enabled(rtmp_url: &str, stream_key: &str) -> bool {
!rtmp_url.trim().is_empty() && !stream_key.trim().is_empty()
}

fn validate_config(cfg: &StreamConfig) -> Result<(), StreamError> {
let yt_enabled = target_enabled(&cfg.youtube_rtmp_url, &cfg.youtube_stream_key);
let tt_enabled = target_enabled(&cfg.tiktok_rtmp_url, &cfg.tiktok_stream_key);
if !yt_enabled && !tt_enabled {
return Err(StreamError::InvalidUrl);
}
if yt_enabled
&& (cfg.youtube_width == 0
|| cfg.youtube_height == 0
|| cfg.youtube_fps == 0
|| cfg.youtube_video_bitrate_kbps == 0)
{
return Err(StreamError::InvalidConfig);
}
if tt_enabled
&& (cfg.tiktok_width == 0
|| cfg.tiktok_height == 0
|| cfg.tiktok_fps == 0
|| cfg.tiktok_video_bitrate_kbps == 0)
{
return Err(StreamError::InvalidConfig);
}
if cfg.audio_bitrate_kbps == 0 || cfg.audio_sample_rate == 0 {
return Err(StreamError::InvalidConfig);
}
Ok(())
}
pub fn start_dual_stream(config: StreamConfig) -> Result<(), StreamError> {
validate_config(&config)?;
let yt_endpoint = if target_enabled(&config.youtube_rtmp_url, &config.youtube_stream_key) {
Some(ParsedRtmpEndpoint::parse(
&config.youtube_rtmp_url,
&config.youtube_stream_key,
)?)
} else {
None
};
let tt_endpoint = if target_enabled(&config.tiktok_rtmp_url, &config.tiktok_stream_key) {
Some(ParsedRtmpEndpoint::parse(
&config.tiktok_rtmp_url,
&config.tiktok_stream_key,
)?)
} else {
None
};
{
let guard = ACTIVE_STREAM.lock().unwrap();
if guard.is_some() {
return Err(StreamError::AlreadyStreaming);
}
}
let rt = runtime();
let mut yt_handle: Option<TargetHandle> = None;
let mut yt_init_rx: Option<oneshot::Receiver<Result<(), String>>> = None;
if let Some(endpoint) = yt_endpoint {
let metrics = Arc::new(PublisherMetrics::new(config.youtube_video_bitrate_kbps));
if let Some(avc) = PENDING_AVC_SEQ.lock().unwrap().clone() {
*metrics.video_seq_header.write().unwrap() = Some(avc);
}
if let Some(aac) = PENDING_AAC_SEQ.lock().unwrap().clone() {
*metrics.audio_seq_header.write().unwrap() = Some(aac);
}
let ring = Arc::new(DisconnectRingBuffer::new(
Arc::clone(&metrics.dropped_packets),
Arc::clone(&metrics.queue_packets),
));
let (stop_tx, stop_rx) = mpsc::channel(1);
let (init_tx, init_rx) = oneshot::channel();
let cfg = EndpointConfig {
target: StreamTarget::YouTube,
rtmp_url: config.youtube_rtmp_url.clone(),
stream_key: config.youtube_stream_key.clone(),
width: config.youtube_width,
height: config.youtube_height,
fps: config.youtube_fps,
video_bitrate_kbps: config.youtube_video_bitrate_kbps,
audio_bitrate_kbps: config.audio_bitrate_kbps,
audio_sample_rate: config.audio_sample_rate,
};
rt.spawn(run_publisher_worker(
endpoint,
cfg,
Arc::clone(&ring),
Arc::clone(&metrics),
stop_rx,
init_tx,
));
yt_handle = Some(TargetHandle {
ring_buffer: ring,
metrics,
stop_tx,
});
yt_init_rx = Some(init_rx);
}
let mut tt_handle: Option<TargetHandle> = None;
let mut tt_init_rx: Option<oneshot::Receiver<Result<(), String>>> = None;
if let Some(endpoint) = tt_endpoint {
let metrics = Arc::new(PublisherMetrics::new(config.tiktok_video_bitrate_kbps));
if let Some(avc) = PENDING_AVC_SEQ.lock().unwrap().clone() {
*metrics.video_seq_header.write().unwrap() = Some(avc);
}
if let Some(aac) = PENDING_AAC_SEQ.lock().unwrap().clone() {
*metrics.audio_seq_header.write().unwrap() = Some(aac);
}
let ring = Arc::new(DisconnectRingBuffer::new(
Arc::clone(&metrics.dropped_packets),
Arc::clone(&metrics.queue_packets),
));
let (stop_tx, stop_rx) = mpsc::channel(1);
let (init_tx, init_rx) = oneshot::channel();
let cfg = EndpointConfig {
target: StreamTarget::TikTok,
rtmp_url: config.tiktok_rtmp_url.clone(),
stream_key: config.tiktok_stream_key.clone(),
width: config.tiktok_width,
height: config.tiktok_height,
fps: config.tiktok_fps,
video_bitrate_kbps: config.tiktok_video_bitrate_kbps,
audio_bitrate_kbps: config.audio_bitrate_kbps,
audio_sample_rate: config.audio_sample_rate,
};
rt.spawn(run_publisher_worker(
endpoint,
cfg,
Arc::clone(&ring),
Arc::clone(&metrics),
stop_rx,
init_tx,
));
tt_handle = Some(TargetHandle {
ring_buffer: ring,
metrics,
stop_tx,
});
tt_init_rx = Some(init_rx);
}
// Synchronously verify the enabled targets' initial RTMP connections + handshakes succeed before returning Ok
let mut errs: Vec<String> = Vec::new();
if let Some(rx) = yt_init_rx {
match rt.block_on(rx) {
Ok(Ok(())) => {}
Ok(Err(e)) => errs.push(format!("YouTube: {e}")),
Err(_) => errs.push("YouTube: worker terminated early".to_string()),
}
}
if let Some(rx) = tt_init_rx {
match rt.block_on(rx) {
Ok(Ok(())) => {}
Ok(Err(e)) => errs.push(format!("TikTok: {e}")),
Err(_) => errs.push("TikTok: worker terminated early".to_string()),
}
}
if !errs.is_empty() {
if let Some(h) = &yt_handle {
h.ring_buffer.close();
let _ = h.stop_tx.try_send(());
}
if let Some(h) = &tt_handle {
h.ring_buffer.close();
let _ = h.stop_tx.try_send(());
}
return Err(StreamError::ConnectionFailed(errs.join(" | ")));
}
let handle = Arc::new(ActiveDualStream {
youtube: yt_handle,
tiktok: tt_handle,
audio_frames_sent: AtomicU64::new(0),
is_streaming: AtomicBool::new(true),
});
*ACTIVE_STREAM.lock().unwrap() = Some(handle);
Ok(())
}
pub fn stop_dual_stream() {
let maybe_active = ACTIVE_STREAM.lock().unwrap().take();
if let Some(active) = maybe_active {
active.is_streaming.store(false, Ordering::Release);
if let Some(h) = &active.youtube {
h.ring_buffer.close();
let _ = h.stop_tx.try_send(());
}
if let Some(h) = &active.tiktok {
h.ring_buffer.close();
let _ = h.stop_tx.try_send(());
}
}
}

/// Opens the recording file from a borrowed Android file descriptor. The
/// caller keeps owning its descriptor; Rust duplicates it, so closing either
/// side never closes the other's copy.
#[cfg(unix)]
fn open_recording_file(fd: i32) -> Result<std::fs::File, StreamError> {
    use std::os::fd::BorrowedFd;
    let borrowed = unsafe { BorrowedFd::borrow_raw(fd) };
    let owned = borrowed
        .try_clone_to_owned()
        .map_err(|e| StreamError::RecordingFailed(format!("could not use recording file: {e}")))?;
    Ok(std::fs::File::from(owned))
}

#[cfg(not(unix))]
fn open_recording_file(_fd: i32) -> Result<std::fs::File, StreamError> {
    Err(StreamError::RecordingFailed(
        "file-descriptor recording is only supported on Android".into(),
    ))
}

fn to_recording_stats(stats: RecorderStats, is_recording: bool) -> RecordingStats {
    RecordingStats {
        is_recording,
        duration_ms: stats.duration_ms,
        bytes_written: stats.bytes_written,
        video_frames: stats.video_frames,
        audio_frames: stats.audio_frames,
        error: stats.error,
    }
}

/// Starts a standalone recording to the file behind `fd` (a MediaStore
/// descriptor opened by the app). The encoded packets keep flowing through the
/// existing push functions; the recorder picks them up alongside, or instead
/// of, the RTMP publishers, so recording while live needs no extra work later.
pub fn start_recording(
    fd: i32,
    width: u32,
    height: u32,
    fps: u32,
    audio_sample_rate: u32,
    codec: VideoCodec,
) -> Result<(), StreamError> {
    if width == 0 || width > u16::MAX as u32 || height == 0 || height > u16::MAX as u32 {
        return Err(StreamError::InvalidConfig);
    }
    if fps == 0 || audio_sample_rate == 0 {
        return Err(StreamError::InvalidConfig);
    }
    {
        let guard = ACTIVE_RECORDER.lock().unwrap();
        if guard.is_some() {
            return Err(StreamError::AlreadyRecording);
        }
    }
    let file = open_recording_file(fd)?;
    let mut recorder = Mp4Recorder::new(file, codec, width, height, fps, audio_sample_rate);
    match codec {
        VideoCodec::HEVC => {
            if let (Some(vps), Some(sps), Some(pps)) = (
                PENDING_VPS.lock().unwrap().clone(),
                PENDING_SPS.lock().unwrap().clone(),
                PENDING_PPS.lock().unwrap().clone(),
            ) {
                recorder.add_video_track_hevc(&vps, &sps, &pps);
            }
        }
        VideoCodec::H264 => {
            if let (Some(sps), Some(pps)) = (
                PENDING_SPS.lock().unwrap().clone(),
                PENDING_PPS.lock().unwrap().clone(),
            ) {
                recorder.add_video_track(&sps, &pps);
            }
        }
    }
    if let Some(asc) = PENDING_ASC.lock().unwrap().clone() {
        recorder.add_audio_track(&asc);
    }
    *ACTIVE_RECORDER.lock().unwrap() = Some(recorder);
    Ok(())
}

/// Stops the recording, finalizes the file and returns its stats. The `error`
/// field carries a write failure if the recording degraded partway.
/// `video_end_ms` is the recording endpoint on the video timeline; the final
/// video sample is extended to it (see `Mp4Recorder::finish`).
pub fn stop_recording(video_end_ms: u32) -> Result<RecordingStats, StreamError> {
    let recorder = ACTIVE_RECORDER.lock().unwrap().take();
    let Some(recorder) = recorder else {
        return Err(StreamError::NotRecording);
    };
    Ok(to_recording_stats(recorder.finish(video_end_ms), false))
}

pub fn is_recording() -> bool {
    ACTIVE_RECORDER.lock().unwrap().is_some()
}

pub fn get_recording_stats() -> RecordingStats {
    let guard = ACTIVE_RECORDER.lock().unwrap();
    match guard.as_ref() {
        Some(recorder) => to_recording_stats(recorder.stats(), true),
        None => RecordingStats {
            is_recording: false,
            duration_ms: 0,
            bytes_written: 0,
            video_frames: 0,
            audio_frames: 0,
            error: String::new(),
        },
    }
}

/// Adds the recorder's tracks once the encoder sequence headers are known.
/// Called from the set_*_sequence_header functions and from start_recording
/// when the headers arrived earlier (recording started while live).
fn maybe_add_recorder_tracks() {
    let (vps, sps, pps) = (
        PENDING_VPS.lock().unwrap().clone(),
        PENDING_SPS.lock().unwrap().clone(),
        PENDING_PPS.lock().unwrap().clone(),
    );
    let asc = PENDING_ASC.lock().unwrap().clone();
    let mut guard = ACTIVE_RECORDER.lock().unwrap();
    if let Some(recorder) = guard.as_mut() {
        if recorder.is_hevc() {
            if let (Some(vps), Some(sps), Some(pps)) = (vps, sps, pps) {
                recorder.add_video_track_hevc(&vps, &sps, &pps);
            }
        } else if let (Some(sps), Some(pps)) = (sps, pps) {
            recorder.add_video_track(&sps, &pps);
        }
        if let Some(asc) = asc {
            recorder.add_audio_track(&asc);
        }
    }
}

fn feed_video_to_recorder(
    annex_b_data: &[u8],
    timestamp_ms: u32,
    composition_time_ms: i32,
    is_keyframe: bool,
) {
    let mut guard = ACTIVE_RECORDER.lock().unwrap();
    if let Some(recorder) = guard.as_mut() {
        recorder.push_video(annex_b_data, timestamp_ms, composition_time_ms, is_keyframe);
    }
}

fn feed_audio_to_recorder(raw_aac_data: &[u8], timestamp_ms: u32) {
    let mut guard = ACTIVE_RECORDER.lock().unwrap();
    if let Some(recorder) = guard.as_mut() {
        recorder.push_audio(raw_aac_data, timestamp_ms);
    }
}
pub fn set_video_sequence_header(target: StreamTarget, sps: Vec<u8>, pps: Vec<u8>) {
let Some(avc_seq) = flv_muxer::build_avc_sequence_header(&sps, &pps) else {
return;
};
*PENDING_AVC_SEQ.lock().unwrap() = Some(avc_seq.clone());
*PENDING_SPS.lock().unwrap() = Some(flv_muxer::strip_annex_b_start_code(&sps).to_vec());
*PENDING_PPS.lock().unwrap() = Some(flv_muxer::strip_annex_b_start_code(&pps).to_vec());
maybe_add_recorder_tracks();
let guard = ACTIVE_STREAM.lock().unwrap();
if let Some(active) = guard.as_ref() {
let metrics = match target {
StreamTarget::YouTube => active.youtube.as_ref().map(|h| &h.metrics),
StreamTarget::TikTok => active.tiktok.as_ref().map(|h| &h.metrics),
};
if let Some(metrics) = metrics {
*metrics.video_seq_header.write().unwrap() = Some(avc_seq);
}
}
}

/// Stores the HEVC encoder's VPS/SPS/PPS for the recorder (HEVC is
/// recording-only; the RTMP publishers still receive H.264). No AVC sequence
/// header is built — RTMP does not carry HEVC here.
pub fn set_hevc_sequence_header(vps: Vec<u8>, sps: Vec<u8>, pps: Vec<u8>) {
    *PENDING_VPS.lock().unwrap() = Some(flv_muxer::strip_annex_b_start_code(&vps).to_vec());
    *PENDING_SPS.lock().unwrap() = Some(flv_muxer::strip_annex_b_start_code(&sps).to_vec());
    *PENDING_PPS.lock().unwrap() = Some(flv_muxer::strip_annex_b_start_code(&pps).to_vec());
    maybe_add_recorder_tracks();
}

pub fn set_audio_sequence_header(audio_specific_config: Vec<u8>) {
let Some(aac_seq) = flv_muxer::build_aac_sequence_header(&audio_specific_config) else {
return;
};
*PENDING_AAC_SEQ.lock().unwrap() = Some(aac_seq.clone());
*PENDING_ASC.lock().unwrap() = Some(audio_specific_config);
maybe_add_recorder_tracks();
let guard = ACTIVE_STREAM.lock().unwrap();
if let Some(active) = guard.as_ref() {
if let Some(h) = &active.youtube {
*h.metrics.audio_seq_header.write().unwrap() = Some(aac_seq.clone());
}
if let Some(h) = &active.tiktok {
*h.metrics.audio_seq_header.write().unwrap() = Some(aac_seq);
}
}
}
pub fn push_encoded_video_packet(
target: StreamTarget,
annex_b_data: Vec<u8>,
timestamp_ms: u32,
composition_time_ms: i32,
is_keyframe: bool,
) {
// The recorder is fed first and unconditionally: in recording-only mode
// there is no RTMP stream, and the FLV mux below is H.264-only, so an HEVC
// keyframe (IDR_N_LP shares its low bits with the H.264 PPS type) could be
// filtered out there and the recorder would silently lose the frame.
feed_video_to_recorder(&annex_b_data, timestamp_ms, composition_time_ms, is_keyframe);
let active = {
let guard = ACTIVE_STREAM.lock().unwrap();
guard.clone()
};
let Some(stream) = active else {
return;
};
let Some(flv_payload) =
flv_muxer::mux_avc_video_frame(&annex_b_data, is_keyframe, composition_time_ms)
else {
return;
};
let packet = OutboundFlvPacket::Video {
flv_tag_payload: flv_payload,
timestamp_ms,
is_keyframe,
};
let handle = match target {
StreamTarget::YouTube => stream.youtube.as_ref(),
StreamTarget::TikTok => stream.tiktok.as_ref(),
};
if let Some(h) = handle {
h.ring_buffer.push(packet);
}
}
pub fn push_encoded_audio_packet(raw_aac_data: Vec<u8>, timestamp_ms: u32) {
// Recorder first, same as video: it must never depend on the RTMP mux.
feed_audio_to_recorder(&raw_aac_data, timestamp_ms);
let Some(flv_payload) = flv_muxer::mux_aac_audio_frame(&raw_aac_data) else {
return;
};
let active = {
let guard = ACTIVE_STREAM.lock().unwrap();
guard.clone()
};
if let Some(stream) = active {
stream.audio_frames_sent.fetch_add(1, Ordering::Relaxed);
if let Some(h) = &stream.youtube {
h.ring_buffer.push(OutboundFlvPacket::Audio {
flv_tag_payload: flv_payload.clone(),
timestamp_ms,
});
}
if let Some(h) = &stream.tiktok {
h.ring_buffer.push(OutboundFlvPacket::Audio {
flv_tag_payload: flv_payload,
timestamp_ms,
});
}
}
}
pub fn consume_keyframe_request(target: StreamTarget) -> bool {
let guard = ACTIVE_STREAM.lock().unwrap();
if let Some(active) = guard.as_ref() {
let metrics = match target {
StreamTarget::YouTube => active.youtube.as_ref().map(|h| &h.metrics),
StreamTarget::TikTok => active.tiktok.as_ref().map(|h| &h.metrics),
};
if let Some(metrics) = metrics {
return metrics.needs_keyframe.swap(false, Ordering::AcqRel);
}
}
false
}

fn idle_target_stats() -> TargetStats {
TargetStats {
state: ConnectionState::Idle,
bytes_sent: 0,
video_frames_sent: 0,
dropped_packets: 0,
reconnect_attempts: 0,
target_bitrate_kbps: 0,
queue_packets: 0,
last_error: String::new(),
}
}
pub fn get_stream_stats() -> DualStreamStats {
let guard = ACTIVE_STREAM.lock().unwrap();
if let Some(active) = guard.as_ref() {
return DualStreamStats {
is_streaming: active.is_streaming.load(Ordering::Acquire),
audio_frames_sent: active.audio_frames_sent.load(Ordering::Relaxed),
youtube: active
.youtube
.as_ref()
.map(|h| h.metrics.snapshot())
.unwrap_or_else(idle_target_stats),
tiktok: active
.tiktok
.as_ref()
.map(|h| h.metrics.snapshot())
.unwrap_or_else(idle_target_stats),
};
}
DualStreamStats {
is_streaming: false,
audio_frames_sent: 0,
youtube: idle_target_stats(),
tiktok: idle_target_stats(),
}
}
pub fn compute_dual_canvas_layout(
game_width: u32,
game_height: u32,
camera_width: u32,
camera_height: u32,
include_facecam: bool,
) -> DualCanvasLayout {
layout_math::compute_layout(
game_width,
game_height,
camera_width,
camera_height,
include_facecam,
)
}
