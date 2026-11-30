use bytes::{BufMut, Bytes, BytesMut};

/// Strips leading H.264 Annex-B start codes (0x000001 or 0x00000001) if present.
pub fn strip_annex_b_start_code(nalu: &[u8]) -> &[u8] {
    if nalu.starts_with(&[0x00, 0x00, 0x00, 0x01]) {
        &nalu[4..]
    } else if nalu.starts_with(&[0x00, 0x00, 0x01]) {
        &nalu[3..]
    } else {
        nalu
    }
}

/// Splits an Annex-B byte stream into individual NAL units (without start codes).
pub fn split_annex_b_nalus(data: &[u8]) -> Vec<&[u8]> {
    let mut nalus = Vec::new();
    let len = data.len();
    let mut i = 0;
    let mut current_start: Option<usize> = None;

    while i < len {
        let start_code_len = if i + 4 <= len && data[i..i + 4] == [0x00, 0x00, 0x00, 0x01] {
            Some(4)
        } else if i + 3 <= len && data[i..i + 3] == [0x00, 0x00, 0x01] {
            Some(3)
        } else {
            None
        };

        if let Some(sc_len) = start_code_len {
            if let Some(prev_start) = current_start {
                if prev_start < i {
                    nalus.push(&data[prev_start..i]);
                }
            }
            i += sc_len;
            current_start = Some(i);
        } else {
            i += 1;
        }
    }

    if let Some(prev_start) = current_start {
        if prev_start < len {
            nalus.push(&data[prev_start..len]);
        }
    } else if !data.is_empty() {
        // Fallback if caller passed a single raw NALU without start code.
        nalus.push(data);
    }

    nalus
}

/// Converts Annex-B H.264 output from MediaCodec into AVCC length-prefixed NAL
/// units (4-byte big-endian lengths, SPS/PPS filtered out). This is the sample
/// payload for both FLV AVC NALU tags and MP4 `avc1` samples.
pub fn avcc_nalus(annex_b_data: &[u8]) -> Option<Bytes> {
    let nalus = split_annex_b_nalus(annex_b_data);
    if nalus.is_empty() {
        return None;
    }

    // Filter out inline SPS (7) and PPS (8) if MediaCodec prepended them, since they are sent via SeqHeader.
    let slice_nalus: Vec<&[u8]> = nalus
        .into_iter()
        .filter(|n| !n.is_empty() && !matches!(n[0] & 0x1F, 7 | 8))
        .collect();

    if slice_nalus.is_empty() {
        return None;
    }

    let payload_bytes: usize = slice_nalus.iter().map(|n| 4 + n.len()).sum();
    let mut buf = BytesMut::with_capacity(payload_bytes);

    for nalu in slice_nalus {
        buf.put_u32(nalu.len() as u32);
        buf.put_slice(nalu);
    }

    Some(buf.freeze())
}

/// Converts Annex-B HEVC output from MediaCodec into HVCC length-prefixed NAL
/// units (4-byte big-endian lengths, VPS/SPS/PPS filtered out). This is the
/// sample payload for MP4 `hvc1` samples. HEVC NAL headers are two bytes and
/// the type lives in bits 1..6 of the first byte: VPS 32, SPS 33, PPS 34.
pub fn hvcc_nalus(annex_b_data: &[u8]) -> Option<Bytes> {
    let nalus = split_annex_b_nalus(annex_b_data);
    if nalus.is_empty() {
        return None;
    }

    let slice_nalus: Vec<&[u8]> = nalus
        .into_iter()
        .filter(|n| !n.is_empty() && !matches!((n[0] >> 1) & 0x3F, 32 | 33 | 34))
        .collect();

    if slice_nalus.is_empty() {
        return None;
    }

    let payload_bytes: usize = slice_nalus.iter().map(|n| 4 + n.len()).sum();
    let mut buf = BytesMut::with_capacity(payload_bytes);

    for nalu in slice_nalus {
        buf.put_u32(nalu.len() as u32);
        buf.put_slice(nalu);
    }

    Some(buf.freeze())
}

/// Strips a 7-byte (no CRC) or 9-byte (CRC) ADTS header from a raw AAC frame if
/// present; returns the raw AAC payload. The payload is the sample data for both
/// FLV AAC tags and MP4 `mp4a` samples.
pub fn strip_adts_header(raw_aac: &[u8]) -> &[u8] {
    if raw_aac.len() > 7 && raw_aac[0] == 0xFF && (raw_aac[1] & 0xF0) == 0xF0 {
        let has_crc = (raw_aac[1] & 0x01) == 0;
        let header_len = if has_crc { 9 } else { 7 };
        if raw_aac.len() <= header_len {
            return &[];
        }
        &raw_aac[header_len..]
    } else {
        raw_aac
    }
}

/// Builds an FLV AVC Sequence Header packet (`AVCPacketType = 0`) containing
/// an ISO/IEC 14496-15 `AVCDecoderConfigurationRecord` from Android MediaCodec `csd-0` (SPS) and `csd-1` (PPS).
pub fn build_avc_sequence_header(sps_raw: &[u8], pps_raw: &[u8]) -> Option<Bytes> {
    let sps = strip_annex_b_start_code(sps_raw);
    let pps = strip_annex_b_start_code(pps_raw);

    if sps.len() < 4 || pps.is_empty() || sps.len() > u16::MAX as usize || pps.len() > u16::MAX as usize {
        return None;
    }

    let capacity = 5 + 6 + 2 + sps.len() + 1 + 2 + pps.len();
    let mut buf = BytesMut::with_capacity(capacity);

    // FLV Video Tag Header: FrameType=1 (keyframe), CodecID=7 (AVC), AVCPacketType=0 (SeqHeader), CompositionTime=0
    buf.put_u8(0x17);
    buf.put_u8(0x00);
    buf.put_u8(0x00);
    buf.put_u8(0x00);
    buf.put_u8(0x00);

    // AVCDecoderConfigurationRecord
    buf.put_u8(0x01); // configurationVersion
    buf.put_u8(sps[1]); // AVCProfileIndication
    buf.put_u8(sps[2]); // profile_compatibility
    buf.put_u8(sps[3]); // AVCLevelIndication
    buf.put_u8(0xFF); // 6 bits reserved (111111) + 2 bits lengthSizeMinusOne (11 -> 4 bytes)

    // SPS array (numOfSequenceParameterSets = 1 -> 0xE0 | 0x01 = 0xE1)
    buf.put_u8(0xE1);
    buf.put_u16(sps.len() as u16);
    buf.put_slice(sps);

    // PPS array (numOfPictureParameterSets = 1)
    buf.put_u8(0x01);
    buf.put_u16(pps.len() as u16);
    buf.put_slice(pps);

    Some(buf.freeze())
}

/// Converts Annex-B H.264 output from MediaCodec into an FLV AVC NALU Video Tag (`AVCPacketType = 1`)
/// with 4-byte big-endian AVCC length prefixes.
pub fn mux_avc_video_frame(annex_b_data: &[u8], is_keyframe: bool, composition_time_ms: i32) -> Option<Bytes> {
    let nalus = avcc_nalus(annex_b_data)?;

    let mut buf = BytesMut::with_capacity(5 + nalus.len());

    // FrameType: 1 = keyframe, 2 = inter-frame; CodecID: 7 = AVC
    let frame_and_codec = if is_keyframe { 0x17 } else { 0x27 };
    buf.put_u8(frame_and_codec);
    buf.put_u8(0x01); // AVCPacketType = 1 (AVC NALU)

    // 24-bit signed big-endian CompositionTime offset in ms
    let ct = composition_time_ms.clamp(-0x80_0000, 0x7F_FFFF);
    buf.put_u8(((ct >> 16) & 0xFF) as u8);
    buf.put_u8(((ct >> 8) & 0xFF) as u8);
    buf.put_u8((ct & 0xFF) as u8);

    buf.put_slice(&nalus);

    Some(buf.freeze())
}

/// Builds an FLV AAC Sequence Header (`AACPacketType = 0`) from MediaCodec AAC `csd-0` (`AudioSpecificConfig`).
pub fn build_aac_sequence_header(audio_specific_config: &[u8]) -> Option<Bytes> {
    if audio_specific_config.is_empty() {
        return None;
    }

    let mut buf = BytesMut::with_capacity(2 + audio_specific_config.len());
    // 0xAF = SoundFormat 10 (AAC) | SoundRate 3 (44/48kHz) | SoundSize 1 (16-bit) | SoundType 1 (Stereo)
    buf.put_u8(0xAF);
    buf.put_u8(0x00); // AACPacketType = 0 (AAC sequence header)
    buf.put_slice(audio_specific_config);

    Some(buf.freeze())
}

/// Wraps a raw AAC-LC frame into an FLV Audio Tag (`AACPacketType = 1`), stripping a 7-byte ADTS header if present.
pub fn mux_aac_audio_frame(raw_aac: &[u8]) -> Option<Bytes> {
    if raw_aac.is_empty() {
        return None;
    }

    let payload = strip_adts_header(raw_aac);
    if payload.is_empty() {
        return None;
    }

    let mut buf = BytesMut::with_capacity(2 + payload.len());
    buf.put_u8(0xAF);
    buf.put_u8(0x01); // AACPacketType = 1 (AAC raw)
    buf.put_slice(payload);

    Some(buf.freeze())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_avc_sequence_header_and_frame_muxing() {
        let sps = [0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x2A, 0xAC];
        let pps = [0x00, 0x00, 0x00, 0x01, 0x68, 0xEE, 0x3C, 0x80];
        let seq = build_avc_sequence_header(&sps, &pps).expect("valid sequence header");
        assert_eq!(&seq[0..5], &[0x17, 0x00, 0x00, 0x00, 0x00]);
        assert_eq!(seq[5], 0x01);
        assert_eq!(seq[6], 0x64);

        let idr = [0x00, 0x00, 0x00, 0x01, 0x65, 0x88, 0x84, 0x00];
        let flv = mux_avc_video_frame(&idr, true, 0).expect("valid video tag");
        assert_eq!(&flv[0..5], &[0x17, 0x01, 0x00, 0x00, 0x00]);
        assert_eq!(&flv[5..9], &[0x00, 0x00, 0x00, 0x04]);
        assert_eq!(&flv[9..13], &[0x65, 0x88, 0x84, 0x00]);
    }
}
