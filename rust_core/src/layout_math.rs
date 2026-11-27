use crate::{CanvasPlan, DualCanvasLayout, LayerQuad, NormalizedRect};

/// Computes an aspect-fill (center-crop) UV rectangle when fitting a source texture
/// of `src_aspect` into a destination viewport of `dst_aspect`.
fn aspect_fill_uv(src_aspect: f32, dst_aspect: f32) -> NormalizedRect {
    if src_aspect <= 0.0 || dst_aspect <= 0.0 {
        return NormalizedRect {
            x: 0.0,
            y: 0.0,
            width: 1.0,
            height: 1.0,
        };
    }

    if src_aspect > dst_aspect {
        // Source is wider than destination -> crop left/right UVs
        let uv_w = (dst_aspect / src_aspect).clamp(0.01, 1.0);
        NormalizedRect {
            x: (1.0 - uv_w) * 0.5,
            y: 0.0,
            width: uv_w,
            height: 1.0,
        }
    } else {
        // Source is taller than destination -> crop top/bottom UVs
        let uv_h = (src_aspect / dst_aspect).clamp(0.01, 1.0);
        NormalizedRect {
            x: 0.0,
            y: (1.0 - uv_h) * 0.5,
            width: 1.0,
            height: uv_h,
        }
    }
}

/// Computes normalized viewport and UV crop quads for both the 16:9 YouTube landscape canvas
/// and the 9:16 TikTok vertical canvas. Android's OpenGL ES 3.0 renderer consumes these exact
/// rects so layout geometry stays deterministic and unit-tested inside Rust.
pub fn compute_layout(
    game_width: u32,
    game_height: u32,
    camera_width: u32,
    camera_height: u32,
    include_facecam: bool,
) -> DualCanvasLayout {
    let gw = game_width.max(1) as f32;
    let gh = game_height.max(1) as f32;
    let game_aspect = gw / gh;

    let cw = camera_width.max(1) as f32;
    let ch = camera_height.max(1) as f32;
    let cam_aspect = cw / ch;

    // 1. YouTube Landscape Canvas (1920x1080, 16:9)
    // Layer 0: Fullscreen game capture (aspect-fill)
    // Layer 1 (optional): Bottom-right corner facecam PiP (22% width, 16:9 box with 2.5% margin)
    let yt_w = 1920u32;
    let yt_h = 1080u32;
    let yt_aspect = yt_w as f32 / yt_h as f32;

    let mut yt_layers = vec![LayerQuad {
        viewport: NormalizedRect {
            x: 0.0,
            y: 0.0,
            width: 1.0,
            height: 1.0,
        },
        uv_crop: aspect_fill_uv(game_aspect, yt_aspect),
        blur: false,
    }];

    if include_facecam {
        let pip_w = 0.22_f32;
        let pip_h = 0.22_f32; // 22% of 1920x1080 maintains 16:9 pixel aspect
        let margin_x = 0.025_f32;
        let margin_y = 0.044_f32;
        yt_layers.push(LayerQuad {
            viewport: NormalizedRect {
                x: 1.0 - pip_w - margin_x,
                y: 1.0 - pip_h - margin_y,
                width: pip_w,
                height: pip_h,
            },
            uv_crop: aspect_fill_uv(cam_aspect, yt_aspect),
            blur: false,
        });
    }

    // 2. TikTok Vertical Canvas (1080x1920, 9:16)
    // Layer 0: Blurred full-bleed center-cropped game background (eliminates black bars)
    // Layer 1: Aspect-preserved gameplay box positioned cleanly in the center/lower-middle
    // Layer 2 (optional): Top facecam slot sitting directly above the gameplay box
    let tt_w = 1080u32;
    let tt_h = 1920u32;
    let tt_aspect = tt_w as f32 / tt_h as f32; // 0.5625 (9:16)

    let mut tt_layers = vec![LayerQuad {
        viewport: NormalizedRect {
            x: 0.0,
            y: 0.0,
            width: 1.0,
            height: 1.0,
        },
        uv_crop: aspect_fill_uv(game_aspect, tt_aspect),
        blur: true,
    }];

    // Preserve the full game aspect ratio across 100% of the 1080px width:
    // For a 16:9 game on a 9:16 canvas, height_norm = (1 / game_aspect) / (1 / tt_aspect) = tt_aspect / game_aspect (~0.3164 -> ~608px)
    let game_box_h = (tt_aspect / game_aspect).clamp(0.25, 0.65);

    if include_facecam {
        // Place top facecam slot (30% of vertical height -> 1080x576, 15:8 aspect) above gameplay
        let cam_top = 0.08_f32; // Leave top 8% clear for TikTok native header/live badge
        let cam_h = 0.30_f32;
        let cam_box_aspect = tt_aspect / cam_h; // (9/16) / 0.30 = 1.875

        tt_layers.push(LayerQuad {
            viewport: NormalizedRect {
                x: 0.0,
                y: cam_top,
                width: 1.0,
                height: cam_h,
            },
            uv_crop: aspect_fill_uv(cam_aspect, cam_box_aspect),
            blur: false,
        });

        // Place gameplay directly beneath the facecam slot
        tt_layers.push(LayerQuad {
            viewport: NormalizedRect {
                x: 0.0,
                y: cam_top + cam_h,
                width: 1.0,
                height: game_box_h,
            },
            uv_crop: NormalizedRect {
                x: 0.0,
                y: 0.0,
                width: 1.0,
                height: 1.0,
            },
            blur: false,
        });
    } else {
        // Without facecam, center the gameplay box vertically
        let game_top = (1.0 - game_box_h) * 0.5;
        tt_layers.push(LayerQuad {
            viewport: NormalizedRect {
                x: 0.0,
                y: game_top,
                width: 1.0,
                height: game_box_h,
            },
            uv_crop: NormalizedRect {
                x: 0.0,
                y: 0.0,
                width: 1.0,
                height: 1.0,
            },
            blur: false,
        });
    }

    DualCanvasLayout {
        youtube_landscape: CanvasPlan {
            output_width: yt_w,
            output_height: yt_h,
            layers: yt_layers,
        },
        tiktok_vertical: CanvasPlan {
            output_width: tt_w,
            output_height: tt_h,
            layers: tt_layers,
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_tiktok_layout_with_facecam_stays_in_bounds() {
        let layout = compute_layout(1920, 1080, 1280, 720, true);
        assert_eq!(layout.youtube_landscape.layers.len(), 2);
        assert_eq!(layout.tiktok_vertical.layers.len(), 3);

        for layer in &layout.tiktok_vertical.layers {
            assert!(layer.viewport.x >= 0.0 && layer.viewport.x + layer.viewport.width <= 1.0001);
            assert!(layer.viewport.y >= 0.0 && layer.viewport.y + layer.viewport.height <= 1.0001);
            assert!(layer.uv_crop.x >= 0.0 && layer.uv_crop.x + layer.uv_crop.width <= 1.0001);
            assert!(layer.uv_crop.y >= 0.0 && layer.uv_crop.y + layer.uv_crop.height <= 1.0001);
        }
    }
}
