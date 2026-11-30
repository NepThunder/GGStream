/// Minimal HEVC SPS parser: extracts just the fields an hvcC (HEVC decoder
/// configuration) record needs, so the MP4 writer can build a valid `hvc1`
/// sample entry from the encoder's VPS/SPS/PPS.
///
/// The SPS NAL arrives from MediaCodec with the Annex-B start code stripped.
/// The first two bytes are the HEVC NAL header, so the RBSP (after removing
/// emulation-prevention bytes) starts at byte 2.
///
/// Field layout (HEVC spec 7.3.2.2.1), all after the NAL header:
///   sps_video_parameter_set_id ue(v)
///   sps_max_sub_layers_minus1  u(3)
///   sps_temporal_nesting_flag  u(1)
///   profile_tier_level(1, max_sub_layers):
///     general_profile_space           u(2)
///     general_tier_flag               u(1)
///     general_profile_idc             u(5)
///     general_profile_compatibility   u(32)
///     general_constraint_indicator    u(48)
///     general_level_idc               u(8)
///     sub-layer present flags + sub-layer profile/level (skipped)
///   sps_seq_parameter_set_id ue(v)
///   chroma_format_idc        ue(v)
///   (if chroma == 3) separate_colour_plane_flag u(1)
///   pic_width_in_luma_samples  ue(v)
///   pic_height_in_luma_samples ue(v)
///   (if conformance_window_flag) 4x ue(v)
///   bit_depth_luma_minus8    ue(v)
///   bit_depth_chroma_minus8  ue(v)

/// Fields an hvcC record needs from the SPS.
#[derive(Debug, Clone, Copy)]
pub struct HevcSpsInfo {
    pub general_profile_space: u8,
    pub general_tier_flag: bool,
    pub general_profile_idc: u8,
    pub general_profile_compatibility_flags: u32,
    pub general_constraint_indicator_flags: u64,
    pub general_level_idc: u8,
    pub num_temporal_layers: u8,
    pub chroma_format_idc: u8,
    pub bit_depth_luma: u8,
    pub bit_depth_chroma: u8,
}

/// Remove emulation-prevention bytes (0x03 following 0x00 0x00) from an RBSP.
fn unescape_rbsp(data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len());
    let mut zeros = 0usize;
    for &b in data {
        if zeros >= 2 && b == 0x03 {
            zeros = 0;
            continue;
        }
        out.push(b);
        zeros = if b == 0x00 { zeros + 1 } else { 0 };
    }
    out
}

struct BitReader<'a> {
    data: &'a [u8],
    bit_pos: usize,
}

impl<'a> BitReader<'a> {
    fn new(data: &'a [u8]) -> Self {
        BitReader { data, bit_pos: 0 }
    }

    fn remaining(&self) -> usize {
        self.data.len() * 8 - self.bit_pos
    }

    /// Reads up to 32 bits, MSB first.
    fn read_bits(&mut self, n: usize) -> Option<u32> {
        if n > 32 || self.remaining() < n {
            return None;
        }
        let mut v: u32 = 0;
        for _ in 0..n {
            let byte = self.data[self.bit_pos / 8];
            let bit = (byte >> (7 - (self.bit_pos % 8))) & 1;
            v = (v << 1) | u32::from(bit);
            self.bit_pos += 1;
        }
        Some(v)
    }

    /// Reads up to 64 bits, MSB first.
    fn read_bits64(&mut self, n: usize) -> Option<u64> {
        if n > 64 || self.remaining() < n {
            return None;
        }
        let mut v: u64 = 0;
        for _ in 0..n {
            let byte = self.data[self.bit_pos / 8];
            let bit = (byte >> (7 - (self.bit_pos % 8))) & 1;
            v = (v << 1) | u64::from(bit);
            self.bit_pos += 1;
        }
        Some(v)
    }

    /// Reads an unsigned Exp-Golomb code.
    fn read_ue(&mut self) -> Option<u32> {
        let mut leading_zeros = 0usize;
        while self.remaining() > 0 {
            let byte = self.data[self.bit_pos / 8];
            let bit = (byte >> (7 - (self.bit_pos % 8))) & 1;
            self.bit_pos += 1;
            if bit == 1 {
                break;
            }
            leading_zeros += 1;
            if leading_zeros >= 32 {
                return None;
            }
        }
        if leading_zeros == 0 {
            return Some(0);
        }
        let suffix = self.read_bits(leading_zeros)?;
        Some((1u32 << leading_zeros) - 1 + suffix)
    }
}

/// Parses the fields an hvcC record needs from an HEVC SPS NAL (start code
/// already stripped; the 2-byte NAL header is skipped here).
pub fn parse_sps(sps_nal: &[u8]) -> Option<HevcSpsInfo> {
    if sps_nal.len() < 3 {
        return None;
    }
    // Skip the 2-byte NAL header, then unescape the RBSP.
    let rbsp = unescape_rbsp(&sps_nal[2..]);
    let mut r = BitReader::new(&rbsp);

    let _sps_video_parameter_set_id = r.read_ue()?;
    let max_sub_layers_minus1 = r.read_bits(3)? as usize;
    let _temporal_nesting = r.read_bits(1)?;

    // profile_tier_level(1, max_sub_layers_minus1) — general part.
    let general_profile_space = r.read_bits(2)? as u8;
    let general_tier_flag = r.read_bits(1)? != 0;
    let general_profile_idc = r.read_bits(5)? as u8;
    let general_profile_compatibility_flags = r.read_bits(32)?;
    let general_constraint_indicator_flags = r.read_bits64(48)?;
    let general_level_idc = r.read_bits(8)? as u8;

    // Skip the sub-layer part of profile_tier_level. Per the spec the
    // present flags are two separate arrays: all sub_layer_profile_present
    // flags first, then all sub_layer_level_present flags — NOT interleaved.
    if max_sub_layers_minus1 > 0 {
        let mut profile_present = [false; 8];
        let mut level_present = [false; 8];
        for i in 0..max_sub_layers_minus1 {
            profile_present[i] = r.read_bits(1)? != 0;
        }
        for i in 0..max_sub_layers_minus1 {
            level_present[i] = r.read_bits(1)? != 0;
        }
        // reserved_zero_2bits for the remaining sub-layers.
        for _ in max_sub_layers_minus1..8 {
            r.read_bits(2)?;
        }
        for i in 0..max_sub_layers_minus1 {
            if profile_present[i] {
                // sub-layer profile_space(2) + tier(1) + idc(5) + compat(32)
                // + constraint(48) — read in pieces; read_bits caps at 32.
                r.read_bits(2)?;
                r.read_bits(1)?;
                r.read_bits(5)?;
                r.read_bits(32)?;
                r.read_bits64(48)?;
            }
            if level_present[i] {
                r.read_bits(8)?;
            }
        }
    }

    let _sps_seq_parameter_set_id = r.read_ue()?;
    let chroma_format_idc = r.read_ue()?;
    if chroma_format_idc == 3 {
        let _separate_colour_plane = r.read_bits(1)?;
    }
    let _pic_width = r.read_ue()?;
    let _pic_height = r.read_ue()?;
    let conformance_window_flag = r.read_bits(1)? != 0;
    if conformance_window_flag {
        for _ in 0..4 {
            r.read_ue()?;
        }
    }
    let bit_depth_luma_minus8 = r.read_ue()?;
    let bit_depth_chroma_minus8 = r.read_ue()?;

    Some(HevcSpsInfo {
        general_profile_space,
        general_tier_flag,
        general_profile_idc,
        general_profile_compatibility_flags,
        general_constraint_indicator_flags,
        general_level_idc,
        num_temporal_layers: (max_sub_layers_minus1 + 1) as u8,
        chroma_format_idc: chroma_format_idc as u8,
        bit_depth_luma: (bit_depth_luma_minus8 + 8) as u8,
        bit_depth_chroma: (bit_depth_chroma_minus8 + 8) as u8,
    })
}
