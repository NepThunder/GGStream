pub mod flv_muxer;
pub mod layout_math;
pub mod rtmp_publisher;

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use bytes::Bytes;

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
pub last_error: String,
}
#[derive(Clone, Debug)]
pub struct DualStreamStats {
pub is_streaming: bool,
pub audio_frames_sent: u64,
pub youtube: TargetStats,
pub tiktok: TargetStats,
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
let ring = Arc::new(DisconnectRingBuffer::new(Arc::clone(
&metrics.dropped_packets,
)));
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
let ring = Arc::new(DisconnectRingBuffer::new(Arc::clone(
&metrics.dropped_packets,
)));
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
pub fn set_video_sequence_header(target: StreamTarget, sps: Vec<u8>, pps: Vec<u8>) {
let Some(avc_seq) = flv_muxer::build_avc_sequence_header(&sps, &pps) else {
return;
};
*PENDING_AVC_SEQ.lock().unwrap() = Some(avc_seq.clone());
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
pub fn set_audio_sequence_header(audio_specific_config: Vec<u8>) {
let Some(aac_seq) = flv_muxer::build_aac_sequence_header(&audio_specific_config) else {
return;
};
*PENDING_AAC_SEQ.lock().unwrap() = Some(aac_seq.clone());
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
let Some(flv_payload) =
flv_muxer::mux_avc_video_frame(&annex_b_data, is_keyframe, composition_time_ms)
else {
return;
};
let active = {
let guard = ACTIVE_STREAM.lock().unwrap();
guard.clone()
};
if let Some(stream) = active {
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
}
pub fn push_encoded_audio_packet(raw_aac_data: Vec<u8>, timestamp_ms: u32) {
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
