use filmcraft_isobmff::{
    AvcConfig, Brand, FragmentedWriter, HevcConfig, HevcNalArray, SampleEntry, TrackConfig,
    WriteSample, WriterOptions,
};
use std::fs::File;

use crate::flv_muxer;
use crate::hevc_params;
use crate::VideoCodec;

/// Video track timescale (90 kHz, the usual video clock). Frame durations in
/// ms convert to ticks by * 90.
const VIDEO_TIMESCALE: u32 = 90_000;
/// Samples in one AAC-LC frame. The audio track timescale equals the sample
/// rate, so one AAC frame is exactly this many ticks.
const AAC_FRAME_SAMPLES: u32 = 1024;
/// Flush a fragment at most this long even if no keyframe arrives. The encoder
/// requests a keyframe every 2 s, so this is only a backstop.
const MAX_FRAGMENT_VIDEO_MS: u32 = 10_000;

#[derive(Clone, Debug, Default)]
pub struct RecorderStats {
    pub duration_ms: u64,
    pub bytes_written: u64,
    pub video_frames: u64,
    pub audio_frames: u64,
    pub error: String,
}

/// Fragmented-MP4 recorder. Receives the same encoded H.264/AAC packets as the
/// RTMP publishers and writes them to a file as fMP4 (an `ftyp` + `moov` init
/// segment, then `moof` + `mdat` fragments). Because every fragment is
/// self-contained, a crash or a killed app loses at most the current fragment,
/// never the whole file.
pub struct Mp4Recorder {
    writer: FragmentedWriter<File>,
    codec: VideoCodec,
    width: u16,
    height: u16,
    fps: u32,
    audio_sample_rate: u32,
    video_track: Option<usize>,
    audio_track: Option<usize>,
    pending_video: Option<(Vec<u8>, u32, i32, bool)>,
    video_started: bool,
    video_first_ts_ms: Option<u32>,
    video_last_ts_ms: Option<u32>,
    video_end_ms: Option<u32>,
    audio_first_ts_ms: Option<u32>,
    audio_last_ts_ms: Option<u32>,
    video_frames: u64,
    audio_frames: u64,
    bytes_written: u64,
    fragment_samples: u64,
    fragment_video_start_ms: Option<u32>,
    error: Option<String>,
}

impl Mp4Recorder {
    pub fn new(
        file: File,
        codec: VideoCodec,
        width: u32,
        height: u32,
        fps: u32,
        audio_sample_rate: u32,
    ) -> Self {
        let writer = FragmentedWriter::new(file, WriterOptions::new(Brand::Mp4));
        Mp4Recorder {
            writer,
            codec,
            width: width as u16,
            height: height as u16,
            fps: fps.max(1),
            audio_sample_rate,
            video_track: None,
            audio_track: None,
            pending_video: None,
            video_started: false,
            video_first_ts_ms: None,
            video_last_ts_ms: None,
            video_end_ms: None,
            audio_first_ts_ms: None,
            audio_last_ts_ms: None,
            video_frames: 0,
            audio_frames: 0,
            bytes_written: 0,
            fragment_samples: 0,
            fragment_video_start_ms: None,
            error: None,
        }
    }

    fn fail(&mut self, message: String) {
        if self.error.is_none() {
            self.error = Some(message);
        }
    }

    /// Whether this recorder writes HEVC (`hvc1`) rather than H.264 (`avc1`).
    pub fn is_hevc(&self) -> bool {
        matches!(self.codec, VideoCodec::HEVC)
    }

    /// Adds the video track from the encoder's SPS/PPS (without start codes).
    /// A failure (for example headers arriving after the first fragment was
    /// flushed) just leaves the recording video-less instead of failing it.
    pub fn add_video_track(&mut self, sps: &[u8], pps: &[u8]) {
        if self.video_track.is_some() || self.error.is_some() {
            return;
        }
        let cfg = AvcConfig::new(vec![sps.to_vec()], vec![pps.to_vec()], 4);
        let entry = SampleEntry::avc(cfg, self.width, self.height);
        if let Ok(index) = self
            .writer
            .add_track(TrackConfig::new(entry, VIDEO_TIMESCALE))
        {
            self.video_track = Some(index);
        }
    }

    /// Adds the video track from the encoder's VPS/SPS/PPS (without start
    /// codes). The hvcC record is built from the SPS's profile/tier/level,
    /// chroma and bit-depth fields plus the three parameter sets. If the SPS
    /// cannot be parsed (an encoder variant the parser does not cover), the
    /// track is still added with the encoder's configured profile (Main,
    /// 4:2:0, 8-bit) so the recording is not lost; the real VPS/SPS/PPS
    /// bytes are stored in the hvcC arrays.
    pub fn add_video_track_hevc(&mut self, vps: &[u8], sps: &[u8], pps: &[u8]) {
        if self.video_track.is_some() || self.error.is_some() {
            return;
        }
        let info = match hevc_params::parse_sps(sps) {
            Some(info) => info,
            None => hevc_params::HevcSpsInfo {
                general_profile_space: 0,
                general_tier_flag: false,
                general_profile_idc: 1,
                general_profile_compatibility_flags: 0x6000_0000,
                general_constraint_indicator_flags: 0x9000_0000_0000,
                general_level_idc: 120,
                num_temporal_layers: 1,
                chroma_format_idc: 1,
                bit_depth_luma: 8,
                bit_depth_chroma: 8,
            },
        };
        let cfg = HevcConfig {
            general_profile_space: info.general_profile_space,
            general_tier_flag: info.general_tier_flag,
            general_profile_idc: info.general_profile_idc,
            general_profile_compatibility_flags: info.general_profile_compatibility_flags,
            general_constraint_indicator_flags: info.general_constraint_indicator_flags,
            general_level_idc: info.general_level_idc,
            min_spatial_segmentation_idc: 0,
            parallelism_type: 0,
            chroma_format_idc: info.chroma_format_idc,
            bit_depth_luma: info.bit_depth_luma,
            bit_depth_chroma: info.bit_depth_chroma,
            avg_frame_rate: 0,
            constant_frame_rate: 0,
            num_temporal_layers: info.num_temporal_layers,
            temporal_id_nested: false,
            length_size: 4,
            arrays: vec![
                HevcNalArray {
                    completeness: true,
                    nal_type: 32,
                    nalus: vec![vps.to_vec()],
                },
                HevcNalArray {
                    completeness: true,
                    nal_type: 33,
                    nalus: vec![sps.to_vec()],
                },
                HevcNalArray {
                    completeness: true,
                    nal_type: 34,
                    nalus: vec![pps.to_vec()],
                },
            ],
        };
        let entry = SampleEntry::hevc(cfg, self.width, self.height);
        if let Ok(index) = self
            .writer
            .add_track(TrackConfig::new(entry, VIDEO_TIMESCALE))
        {
            self.video_track = Some(index);
        }
    }

    /// Adds the audio track from the encoder's AudioSpecificConfig. The
    /// `media_start` of one AAC frame skips the encoder's priming samples so
    /// the audio stays in sync with the video.
    pub fn add_audio_track(&mut self, asc: &[u8]) {
        if self.audio_track.is_some() || self.error.is_some() {
            return;
        }
        let entry = SampleEntry::aac(asc.to_vec(), 1, self.audio_sample_rate);
        let mut cfg = TrackConfig::new(entry, self.audio_sample_rate);
        cfg.media_start = Some(AAC_FRAME_SAMPLES as i64);
        if let Ok(index) = self.writer.add_track(cfg) {
            self.audio_track = Some(index);
        }
    }

    fn frame_duration_ticks(&self, prev_ts_ms: u32, ts_ms: u32) -> u32 {
        let diff_ms = ts_ms.saturating_sub(prev_ts_ms);
        let diff_ms = if diff_ms == 0 {
            1000 / self.fps
        } else {
            diff_ms
        };
        diff_ms.saturating_mul(90)
    }

    /// Feeds one encoded video frame. The previous frame is written here, once
    /// its duration is known from this frame's timestamp; this frame is
    /// buffered until the next one. A fragment is flushed when a keyframe
    /// arrives, so every fragment starts with a keyframe.
    pub fn push_video(
        &mut self,
        annex_b: &[u8],
        timestamp_ms: u32,
        composition_time_ms: i32,
        is_keyframe: bool,
    ) {
        if self.error.is_some() {
            return;
        }
        let Some(video_track) = self.video_track else {
            return;
        };
        let payload = match self.codec {
            VideoCodec::HEVC => flv_muxer::hvcc_nalus(annex_b),
            VideoCodec::H264 => flv_muxer::avcc_nalus(annex_b),
        };
        let Some(payload) = payload else {
            return;
        };
        if !self.video_started {
            if !is_keyframe {
                return;
            }
            self.video_started = true;
        }
        if let Some((prev_data, prev_ts, prev_cto, prev_key)) = self.pending_video.take() {
            let duration = self.frame_duration_ticks(prev_ts, timestamp_ms);
            let cto = prev_cto.saturating_mul(90);
            if let Err(e) = self.writer.write_sample(
                video_track,
                WriteSample {
                    data: &prev_data,
                    duration,
                    composition_offset: cto,
                    is_sync: prev_key,
                },
            ) {
                self.fail(format!("video write failed: {e}"));
                return;
            }
            self.video_frames += 1;
            self.bytes_written += prev_data.len() as u64;
            self.fragment_samples += 1;
            if self.fragment_video_start_ms.is_none() {
                self.fragment_video_start_ms = Some(prev_ts);
            }
            let fragment_ms =
                timestamp_ms.saturating_sub(self.fragment_video_start_ms.unwrap_or(prev_ts));
            if (is_keyframe && self.fragment_samples > 0) || fragment_ms >= MAX_FRAGMENT_VIDEO_MS
            {
                if let Err(e) = self.writer.flush_fragment() {
                    self.fail(format!("fragment flush failed: {e}"));
                    return;
                }
                self.fragment_samples = 0;
                self.fragment_video_start_ms = None;
            }
        }
        if self.video_first_ts_ms.is_none() {
            self.video_first_ts_ms = Some(timestamp_ms);
        }
        self.video_last_ts_ms = Some(timestamp_ms);
        self.pending_video = Some((payload.to_vec(), timestamp_ms, composition_time_ms, is_keyframe));
    }

    /// Feeds one encoded AAC frame. Each frame is exactly 1024 samples, so its
    /// duration is constant and it is written immediately.
    pub fn push_audio(&mut self, raw_aac: &[u8], timestamp_ms: u32) {
        if self.error.is_some() {
            return;
        }
        let Some(audio_track) = self.audio_track else {
            return;
        };
        let payload = flv_muxer::strip_adts_header(raw_aac);
        if payload.is_empty() {
            return;
        }
        if let Err(e) = self.writer.write_sample(
            audio_track,
            WriteSample {
                data: payload,
                duration: AAC_FRAME_SAMPLES,
                composition_offset: 0,
                is_sync: true,
            },
        ) {
            self.fail(format!("audio write failed: {e}"));
            return;
        }
        self.audio_frames += 1;
        self.bytes_written += payload.len() as u64;
        self.fragment_samples += 1;
        if self.audio_first_ts_ms.is_none() {
            self.audio_first_ts_ms = Some(timestamp_ms);
        }
        self.audio_last_ts_ms = Some(timestamp_ms);
    }

    pub fn stats(&self) -> RecorderStats {
        let video_ms = match (self.video_first_ts_ms, self.video_end_ms.or(self.video_last_ts_ms)) {
            (Some(first), Some(last)) => last.saturating_sub(first) as u64,
            _ => 0,
        };
        let audio_ms = match (self.audio_first_ts_ms, self.audio_last_ts_ms) {
            (Some(first), Some(last)) => last.saturating_sub(first) as u64,
            _ => 0,
        };
        RecorderStats {
            duration_ms: video_ms.max(audio_ms),
            bytes_written: self.bytes_written,
            video_frames: self.video_frames,
            audio_frames: self.audio_frames,
            error: self.error.clone().unwrap_or_default(),
        }
    }

    /// Writes the last buffered video frame, flushes the final fragment and
    /// closes the file. The final flush is attempted even if an earlier one
    /// failed, in case the disk recovered. `video_end_ms` is the recording
    /// endpoint on the video timeline (the video clock at stop time); the
    /// last frame is extended to it, so a recording stopped while the
    /// encoder was suspended does not end the video track early. When the
    /// endpoint is at or before the last frame, the normal frame duration
    /// is used instead. The endpoint is also recorded so `stats()` reports
    /// the finalized video track duration rather than the last received
    /// frame's timestamp.
    pub fn finish(mut self, video_end_ms: u32) -> RecorderStats {
        self.video_end_ms = Some(video_end_ms);
        if let Some((prev_data, prev_ts, prev_cto, prev_key)) = self.pending_video.take() {
            if let Some(video_track) = self.video_track {
                let duration = self.frame_duration_ticks(prev_ts, video_end_ms);
                let cto = prev_cto.saturating_mul(90);
                match self.writer.write_sample(
                    video_track,
                    WriteSample {
                        data: &prev_data,
                        duration,
                        composition_offset: cto,
                        is_sync: prev_key,
                    },
                ) {
                    Ok(()) => {
                        self.video_frames += 1;
                        self.bytes_written += prev_data.len() as u64;
                    }
                    Err(e) => self.fail(format!("video write failed: {e}")),
                }
            }
        }
        let mut stats = self.stats();
        match self.writer.finish() {
            Ok(_file) => {}
            Err(e) => {
                if self.error.is_none() {
                    self.error = Some(format!("finalize failed: {e}"));
                }
            }
        }
        stats.error = self.error.clone().unwrap_or_default();
        stats
    }
}
