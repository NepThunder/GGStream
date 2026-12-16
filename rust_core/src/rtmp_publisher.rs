use std::collections::VecDeque;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::Duration;

use bytes::Bytes;
use rml_rtmp::handshake::{Handshake, HandshakeProcessResult, PeerType};
use rml_rtmp::sessions::{
    ClientSession, ClientSessionConfig, ClientSessionEvent, ClientSessionResult,
    PublishRequestType, StreamMetadata,
};
use rml_rtmp::time::RtmpTimestamp;
use rustls::pki_types::ServerName;
use rustls::{ClientConfig, RootCertStore};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::{mpsc, oneshot, Notify};
use tokio::time::{sleep, timeout};
use tokio_rustls::TlsConnector;
use url::Url;

use crate::{ConnectionState, StreamError, StreamTarget, TargetStats};

/// ~15 seconds of buffered packets at 60 fps video + ~47 fps audio (~107 pkt/s * 15s = 1,605).
pub const DISCONNECT_BUFFER_CAPACITY: usize = 1600;
const INITIAL_HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(8);
const IO_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone, Debug)]
pub struct EndpointConfig {
    pub target: StreamTarget,
    pub rtmp_url: String,
    pub stream_key: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub video_bitrate_kbps: u32,
    pub audio_bitrate_kbps: u32,
    pub audio_sample_rate: u32,
}

#[derive(Clone, Debug)]
pub struct ParsedRtmpEndpoint {
    pub host: String,
    pub port: u16,
    pub use_tls: bool,
    pub app_name: String,
    pub stream_key: String,
}

impl ParsedRtmpEndpoint {
    pub fn parse(rtmp_url: &str, stream_key: &str) -> Result<Self, StreamError> {
        let trimmed_url = rtmp_url.trim();
        let trimmed_key = stream_key.trim();

        if trimmed_url.is_empty() || trimmed_key.is_empty() {
            return Err(StreamError::InvalidUrl);
        }

        let parsed = Url::parse(trimmed_url).map_err(|_| StreamError::InvalidUrl)?;
        let use_tls = match parsed.scheme() {
            "rtmps" => true,
            "rtmp" => false,
            _ => return Err(StreamError::InvalidUrl),
        };

        let host = parsed
            .host_str()
            .filter(|h| !h.is_empty())
            .ok_or(StreamError::InvalidUrl)?
            .to_string();

        let port = parsed.port().unwrap_or(if use_tls { 443 } else { 1935 });

        let app_name = parsed.path().trim_matches('/').to_string();
        if app_name.is_empty() {
            return Err(StreamError::InvalidUrl);
        }

        Ok(Self {
            host,
            port,
            use_tls,
            app_name,
            stream_key: trimmed_key.to_string(),
        })
    }
}

#[derive(Clone, Debug)]
pub enum OutboundFlvPacket {
    Video {
        flv_tag_payload: Bytes,
        timestamp_ms: u32,
        is_keyframe: bool,
    },
    Audio {
        flv_tag_payload: Bytes,
        timestamp_ms: u32,
    },
}

/// Thread-safe 1,600-packet (~15s) bounded disconnect-protection ring buffer.
/// When full during a prolonged outage, drops stale non-keyframe packets first so
/// audio and sync frames survive as long as possible.
pub struct DisconnectRingBuffer {
    queue: Mutex<VecDeque<OutboundFlvPacket>>,
    notify: Notify,
    closed: AtomicBool,
    dropped_counter: Arc<AtomicU64>,
    queue_packets: Arc<AtomicU64>,
}

impl DisconnectRingBuffer {
    pub fn new(dropped_counter: Arc<AtomicU64>, queue_packets: Arc<AtomicU64>) -> Self {
        Self {
            queue: Mutex::new(VecDeque::with_capacity(DISCONNECT_BUFFER_CAPACITY)),
            notify: Notify::new(),
            closed: AtomicBool::new(false),
            dropped_counter,
            queue_packets,
        }
    }

    pub fn push(&self, packet: OutboundFlvPacket) {
        if self.closed.load(Ordering::Acquire) {
            return;
        }

        let mut q = self.queue.lock().unwrap();
        if q.len() >= DISCONNECT_BUFFER_CAPACITY {
            // Prefer evicting the oldest non-keyframe video packet before dropping audio/keyframes
            if let Some(pos) = q.iter().position(|p| {
                matches!(
                    p,
                    OutboundFlvPacket::Video {
                        is_keyframe: false,
                        ..
                    }
                )
            }) {
                q.remove(pos);
            } else {
                q.pop_front();
            }
            self.dropped_counter.fetch_add(1, Ordering::Relaxed);
        }
        q.push_back(packet);
        self.queue_packets.store(q.len() as u64, Ordering::Relaxed);
        drop(q);
        self.notify.notify_one();
    }

    pub async fn pop(&self) -> Option<OutboundFlvPacket> {
        loop {
            {
                let mut q = self.queue.lock().unwrap();
                if let Some(pkt) = q.pop_front() {
                    self.queue_packets.store(q.len() as u64, Ordering::Relaxed);
                    return Some(pkt);
                }
                if self.closed.load(Ordering::Acquire) {
                    return None;
                }
            }
            self.notify.notified().await;
        }
    }

    pub fn close(&self) {
        self.closed.store(true, Ordering::Release);
        self.notify.notify_waiters();
    }
}

pub struct PublisherMetrics {
    pub state: RwLock<ConnectionState>,
    pub bytes_sent: AtomicU64,
    pub video_frames_sent: AtomicU64,
    pub dropped_packets: Arc<AtomicU64>,
    pub queue_packets: Arc<AtomicU64>,
    pub reconnect_attempts: AtomicU32,
    pub target_bitrate_kbps: u32,
    pub last_error: RwLock<String>,
    pub needs_keyframe: AtomicBool,
    pub video_seq_header: RwLock<Option<Bytes>>,
    pub audio_seq_header: RwLock<Option<Bytes>>,
}

impl PublisherMetrics {
    pub fn new(target_bitrate_kbps: u32) -> Self {
        Self {
            state: RwLock::new(ConnectionState::Connecting),
            bytes_sent: AtomicU64::new(0),
            video_frames_sent: AtomicU64::new(0),
            dropped_packets: Arc::new(AtomicU64::new(0)),
            queue_packets: Arc::new(AtomicU64::new(0)),
            reconnect_attempts: AtomicU32::new(0),
            target_bitrate_kbps,
            last_error: RwLock::new(String::new()),
            needs_keyframe: AtomicBool::new(true),
            video_seq_header: RwLock::new(None),
            audio_seq_header: RwLock::new(None),
        }
    }

    pub fn snapshot(&self) -> TargetStats {
        TargetStats {
            state: *self.state.read().unwrap(),
            bytes_sent: self.bytes_sent.load(Ordering::Relaxed),
            video_frames_sent: self.video_frames_sent.load(Ordering::Relaxed),
            dropped_packets: self.dropped_packets.load(Ordering::Relaxed),
            reconnect_attempts: self.reconnect_attempts.load(Ordering::Relaxed),
            target_bitrate_kbps: self.target_bitrate_kbps,
            queue_packets: self.queue_packets.load(Ordering::Relaxed) as u32,
            last_error: self.last_error.read().unwrap().clone(),
        }
    }

    fn set_state(&self, new_state: ConnectionState) {
        *self.state.write().unwrap() = new_state;
    }

    fn set_error(&self, msg: String) {
        *self.last_error.write().unwrap() = msg;
    }
}

trait AsyncByteStream: AsyncRead + AsyncWrite + Unpin + Send {}
impl<T: AsyncRead + AsyncWrite + Unpin + Send> AsyncByteStream for T {}

async fn open_socket(endpoint: &ParsedRtmpEndpoint) -> Result<Box<dyn AsyncByteStream>, String> {
    let addr = format!("{}:{}", endpoint.host, endpoint.port);
    let tcp = timeout(IO_TIMEOUT, TcpStream::connect(&addr))
        .await
        .map_err(|_| format!("TCP connect timeout to {addr}"))?
        .map_err(|e| format!("TCP connect failed to {addr}: {e}"))?;

    let _ = tcp.set_nodelay(true);

    if endpoint.use_tls {
        let mut root_store = RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());

        let config = ClientConfig::builder()
            .with_root_certificates(root_store)
            .with_no_client_auth();

        let connector = TlsConnector::from(Arc::new(config));
        let server_name = ServerName::try_from(endpoint.host.clone())
            .map_err(|_| format!("Invalid TLS SNI host: {}", endpoint.host))?;

        let tls_stream = timeout(IO_TIMEOUT, connector.connect(server_name, tcp))
            .await
            .map_err(|_| format!("TLS handshake timeout with {}", endpoint.host))?
            .map_err(|e| format!("TLS handshake failed with {}: {e}", endpoint.host))?;

        Ok(Box::new(tls_stream))
    } else {
        Ok(Box::new(tcp))
    }
}

async fn perform_rtmp_handshake(
    stream: &mut Box<dyn AsyncByteStream>,
) -> Result<(ClientSession, Vec<u8>), String> {
    let mut handshake = Handshake::new(PeerType::Client);
    let p0_p1 = handshake
        .generate_outbound_p0_and_p1()
        .map_err(|e| format!("Failed generating RTMP P0/P1: {e:?}"))?;

    timeout(IO_TIMEOUT, stream.write_all(&p0_p1))
        .await
        .map_err(|_| "RTMP handshake write timeout".to_string())?
        .map_err(|e| format!("RTMP handshake write error: {e}"))?;
    stream
        .flush()
        .await
        .map_err(|e| format!("RTMP handshake flush error: {e}"))?;

    let mut read_buf = [0u8; 4096];
    let leftover = loop {
        let n = timeout(IO_TIMEOUT, stream.read(&mut read_buf))
            .await
            .map_err(|_| "RTMP handshake read timeout".to_string())?
            .map_err(|e| format!("RTMP handshake read error: {e}"))?;

        if n == 0 {
            return Err("Peer closed connection during RTMP handshake".to_string());
        }

        match handshake
            .process_bytes(&read_buf[..n])
            .map_err(|e| format!("RTMP handshake protocol error: {e:?}"))?
        {
            HandshakeProcessResult::InProgress { response_bytes } => {
                if !response_bytes.is_empty() {
                    stream
                        .write_all(&response_bytes)
                        .await
                        .map_err(|e| format!("RTMP C2 write error: {e}"))?;
                    stream
                        .flush()
                        .await
                        .map_err(|e| format!("RTMP C2 flush error: {e}"))?;
                }
            }
HandshakeProcessResult::Completed {
response_bytes,
remaining_bytes,
} => {
if !response_bytes.is_empty() {
stream
.write_all(&response_bytes)
.await
.map_err(|e| format!("RTMP final C2 write error: {e}"))?;
stream
.flush()
.await
.map_err(|e| format!("RTMP final C2 flush error: {e}"))?;
}
break remaining_bytes;
}
}
};
let (session, initial_results) = ClientSession::new(ClientSessionConfig::new())
.map_err(|e| format!("Failed creating RTMP ClientSession: {e:?}"))?;
for res in initial_results {
if let ClientSessionResult::OutboundResponse(pkt) = res {
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("Failed sending initial RTMP chunk size: {e}"))?;
}
}
Ok((session, leftover))
}
async fn establish_publishing_session(
endpoint: &ParsedRtmpEndpoint,
cfg: &EndpointConfig,
metrics: &PublisherMetrics,
) -> Result<(Box<dyn AsyncByteStream>, ClientSession), String> {
let mut stream = open_socket(endpoint).await?;
let (mut session, leftover) = perform_rtmp_handshake(&mut stream).await?;
let conn_res = session
.request_connection(endpoint.app_name.clone())
.map_err(|e| format!("RTMP connect request failed: {e:?}"))?;
if let ClientSessionResult::OutboundResponse(pkt) = conn_res {
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("Failed writing RTMP connect packet: {e}"))?;
stream
.flush()
.await
.map_err(|e| format!("Failed flushing RTMP connect packet: {e}"))?;
}
let mut is_publishing = false;
let mut pending_bytes = leftover;
let mut read_buf = [0u8; 4096];
while !is_publishing {
let input = if !pending_bytes.is_empty() {
std::mem::take(&mut pending_bytes)
} else {
let n = timeout(IO_TIMEOUT, stream.read(&mut read_buf))
.await
.map_err(|_| "Timeout waiting for RTMP publish acceptance".to_string())?
.map_err(|e| format!("Socket error during RTMP negotiation: {e}"))?;
if n == 0 {
return Err("Server rejected or closed RTMP connection before publish".to_string());
}
read_buf[..n].to_vec()
};
let results = session
.handle_input(&input)
.map_err(|e| format!("RTMP negotiation error: {e:?}"))?;
for res in results {
match res {
ClientSessionResult::OutboundResponse(pkt) => {
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("RTMP negotiation write error: {e}"))?;
}
ClientSessionResult::RaisedEvent(event) => match event {
ClientSessionEvent::ConnectionRequestAccepted => {
let pub_res = session
.request_publishing(
endpoint.stream_key.clone(),
PublishRequestType::Live,
)
.map_err(|e| format!("RTMP publish request error: {e:?}"))?;
if let ClientSessionResult::OutboundResponse(pkt) = pub_res {
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("RTMP publish write error: {e}"))?;
}
}
ClientSessionEvent::PublishRequestAccepted => {
is_publishing = true;
}
_ => {}
},
ClientSessionResult::UnhandleableMessageReceived(_) => {}
}
}
stream
.flush()
.await
.map_err(|e| format!("RTMP negotiation flush error: {e}"))?;
}
// Send onMetaData declaring exact configured resolution, FPS, and bitrates
let mut metadata = StreamMetadata::new();
metadata.video_width = Some(cfg.width);
metadata.video_height = Some(cfg.height);
metadata.video_frame_rate = Some(cfg.fps as f32);
metadata.video_bitrate_kbps = Some(cfg.video_bitrate_kbps);
metadata.audio_bitrate_kbps = Some(cfg.audio_bitrate_kbps);
metadata.audio_sample_rate = Some(cfg.audio_sample_rate);
metadata.audio_channels = Some(1);
metadata.audio_is_stereo = Some(false);
metadata.encoder = Some("DualStreamRustCore/0.1".to_string());
if let Ok(ClientSessionResult::OutboundResponse(pkt)) = session.publish_metadata(&metadata) {
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("Failed sending RTMP metadata: {e}"))?;
}
// Replay cached AVC & AAC sequence headers immediately upon connect/reconnect
let avc_seq_opt = metrics.video_seq_header.read().unwrap().clone();
if let Some(avc_seq) = avc_seq_opt {
if let Ok(ClientSessionResult::OutboundResponse(pkt)) =
session.publish_video_data(avc_seq, RtmpTimestamp::new(0), false)
{
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("Failed sending AVC sequence header: {e}"))?;
}
}
let aac_seq_opt = metrics.audio_seq_header.read().unwrap().clone();
if let Some(aac_seq) = aac_seq_opt {
if let Ok(ClientSessionResult::OutboundResponse(pkt)) =
session.publish_audio_data(aac_seq, RtmpTimestamp::new(0), false)
{
stream
.write_all(&pkt.bytes)
.await
.map_err(|e| format!("Failed sending AAC sequence header: {e}"))?;
}
}
stream
.flush()
.await
.map_err(|e| format!("Failed flushing initial headers: {e}"))?;
// Request an immediate IDR keyframe from MediaCodec so players lock onto the stream right away
metrics.needs_keyframe.store(true, Ordering::Release);
Ok((stream, session))
}
async fn stream_loop(
stream: &mut Box<dyn AsyncByteStream>,
session: &mut ClientSession,
ring_buffer: &DisconnectRingBuffer,
metrics: &PublisherMetrics,
stop_rx: &mut mpsc::Receiver<()>,
) -> Result<(), String> {
let mut read_buf = [0u8; 2048];
let mut sent_avc_seq = metrics.video_seq_header.read().unwrap().is_some();
let mut sent_aac_seq = metrics.audio_seq_header.read().unwrap().is_some();
loop {
tokio::select! {
_ = stop_rx.recv() => {
return Ok(());
}
read_res = stream.read(&mut read_buf) => {
let n = read_res.map_err(|e| format!("Server read error: {e}"))?;
if n == 0 {
return Err("Remote ingest server closed RTMP stream".to_string());
}
let results = session
.handle_input(&read_buf[..n])
.map_err(|e| format!("RTMP session input error: {e:?}"))?;
for res in results {
if let ClientSessionResult::OutboundResponse(pkt) = res {
stream.write_all(&pkt.bytes).await.map_err(|e| format!("RTMP ack write error: {e}"))?;
}
}
}
maybe_pkt = ring_buffer.pop() => {
let Some(pkt) = maybe_pkt else {
return Ok(());
};
// If sequence headers arrived after connection opened, transmit them before media frames
if !sent_avc_seq {
let avc_seq_opt = metrics.video_seq_header.read().unwrap().clone();
if let Some(avc_seq) = avc_seq_opt {
if let Ok(ClientSessionResult::OutboundResponse(out)) =
session.publish_video_data(avc_seq, RtmpTimestamp::new(0), false)
{
stream.write_all(&out.bytes).await.map_err(|e| format!("AVC seq write error: {e}"))?;
metrics.bytes_sent.fetch_add(out.bytes.len() as u64, Ordering::Relaxed);
sent_avc_seq = true;
}
}
}
if !sent_aac_seq {
let aac_seq_opt = metrics.audio_seq_header.read().unwrap().clone();
if let Some(aac_seq) = aac_seq_opt {
if let Ok(ClientSessionResult::OutboundResponse(out)) =
session.publish_audio_data(aac_seq, RtmpTimestamp::new(0), false)
{
stream.write_all(&out.bytes).await.map_err(|e| format!("AAC seq write error: {e}"))?;
metrics.bytes_sent.fetch_add(out.bytes.len() as u64, Ordering::Relaxed);
sent_aac_seq = true;
}
}
}
match pkt {
OutboundFlvPacket::Video { flv_tag_payload, timestamp_ms, is_keyframe } => {
let out = session
.publish_video_data(
flv_tag_payload,
RtmpTimestamp::new(timestamp_ms),
!is_keyframe,
)
.map_err(|e| format!("RTMP publish_video_data error: {e:?}"))?;
if let ClientSessionResult::OutboundResponse(resp) = out {
timeout(IO_TIMEOUT, stream.write_all(&resp.bytes))
.await
.map_err(|_| "Video packet write timeout".to_string())?
.map_err(|e| format!("Video packet write failed: {e}"))?;
metrics.bytes_sent.fetch_add(resp.bytes.len() as u64, Ordering::Relaxed);
metrics.video_frames_sent.fetch_add(1, Ordering::Relaxed);
}
}
OutboundFlvPacket::Audio { flv_tag_payload, timestamp_ms } => {
let out = session
.publish_audio_data(
flv_tag_payload,
RtmpTimestamp::new(timestamp_ms),
false,
)
.map_err(|e| format!("RTMP publish_audio_data error: {e:?}"))?;
if let ClientSessionResult::OutboundResponse(resp) = out {
timeout(IO_TIMEOUT, stream.write_all(&resp.bytes))
.await
.map_err(|_| "Audio packet write timeout".to_string())?
.map_err(|e| format!("Audio packet write failed: {e}"))?;
metrics.bytes_sent.fetch_add(resp.bytes.len() as u64, Ordering::Relaxed);
}
}
}
}
}
}
}
pub async fn run_publisher_worker(
endpoint: ParsedRtmpEndpoint,
cfg: EndpointConfig,
ring_buffer: Arc<DisconnectRingBuffer>,
metrics: Arc<PublisherMetrics>,
mut stop_rx: mpsc::Receiver<()>,
initial_connect_tx: oneshot::Sender<Result<(), String>>,
) {
let initial_res = timeout(
INITIAL_HANDSHAKE_TIMEOUT,
establish_publishing_session(&endpoint, &cfg, &metrics),
)
.await;
let (mut stream, mut session) = match initial_res {
Ok(Ok(pair)) => {
metrics.set_state(ConnectionState::Live);
metrics.set_error(String::new());
let _ = initial_connect_tx.send(Ok(()));
pair
}
Ok(Err(err)) => {
metrics.set_state(ConnectionState::Failed);
metrics.set_error(err.clone());
let _ = initial_connect_tx.send(Err(err));
return;
}
Err(_) => {
let err = format!(
"Timed out connecting to {}:{}",
endpoint.host, endpoint.port
);
metrics.set_state(ConnectionState::Failed);
metrics.set_error(err.clone());
let _ = initial_connect_tx.send(Err(err));
return;
}
};
// Main publish + exponential-backoff reconnect loop
loop {
match stream_loop(&mut stream, &mut session, &ring_buffer, &metrics, &mut stop_rx).await {
Ok(()) => {
// Graceful stop requested
metrics.set_state(ConnectionState::Idle);
return;
}
Err(err_msg) => {
metrics.set_state(ConnectionState::Reconnecting);
metrics.set_error(err_msg);
let mut backoff_ms = 500u64;
loop {
let attempt = metrics.reconnect_attempts.fetch_add(1, Ordering::Relaxed) + 1;
tokio::select! {
_ = stop_rx.recv() => {
metrics.set_state(ConnectionState::Idle);
return;
}
_ = sleep(Duration::from_millis(backoff_ms)) => {}
}
match establish_publishing_session(&endpoint, &cfg, &metrics).await {
Ok((new_stream, new_session)) => {
stream = new_stream;
session = new_session;
metrics.set_state(ConnectionState::Live);
metrics.set_error(String::new());
break;
}
Err(reconn_err) => {
metrics.set_error(format!(
"Reconnect attempt #{attempt} failed: {reconn_err}"
));
backoff_ms = (backoff_ms * 2).min(8_000);
}
}
}
}
}
}
}

