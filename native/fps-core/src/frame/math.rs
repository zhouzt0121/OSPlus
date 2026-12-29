//! Frame timing math (FPS v2). Pure functions mirrored from FrameMath.kt.

pub const PERFDOG_JANK_NS: i64 = 83_333_333;
pub const PERFDOG_BIG_JANK_NS: i64 = 125_000_000;
pub const IDLE_GAP_NS: i64 = 1_000_000_000;
pub const SECOND_NS: i64 = 1_000_000_000;

/// vsync period trusted range: 4ms (250Hz) … 50ms (20Hz).
pub fn usable_vsync(vsync_ns: i64) -> bool {
    (4_000_000..=50_000_000).contains(&vsync_ns)
}

/// Nearest-rank percentile. `p` in (0, 100]. Empty → 0.
pub fn percentile(values: &[f32], p: f32) -> f32 {
    if values.is_empty() {
        return 0.0;
    }
    let mut sorted = values.to_vec();
    sorted.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
    percentile_sorted(&sorted, p)
}

/// Same as Kotlin: use decimal literal of `p` for rank to avoid float noise (99.9f).
pub fn percentile_sorted(sorted: &[f32], p: f32) -> f32 {
    if sorted.is_empty() {
        return 0.0;
    }
    let p_lit: f64 = format!("{p}").parse().unwrap_or(p as f64);
    let rank = ((sorted.len() as f64) * p_lit / 100.0 - 1e-9)
        .ceil()
        .clamp(1.0, sorted.len() as f64) as usize;
    sorted[rank - 1]
}

/// x% Low FPS = 1000 / frame-time at percentile (100−x).
pub fn low_fps(sorted_frame_ms: &[f32], low_pct: f32) -> f32 {
    let ft = percentile_sorted(sorted_frame_ms, 100.0 - low_pct);
    if ft > 0.0 {
        1000.0 / ft
    } else {
        0.0
    }
}

pub fn dropped_vsyncs(interval_ns: i64, vsync_ns: i64) -> i32 {
    if !usable_vsync(vsync_ns) || interval_ns <= 0 {
        return 0;
    }
    let v = (interval_ns as f64 / vsync_ns as f64).round() as i32 - 1;
    v.max(0)
}

pub fn mean(v: &[f32]) -> f32 {
    if v.is_empty() {
        0.0
    } else {
        (v.iter().map(|&x| x as f64).sum::<f64>() / v.len() as f64) as f32
    }
}

/// Population variance (divide by N), same as Kotlin VARIANCE.
pub fn variance(v: &[f32]) -> f32 {
    if v.is_empty() {
        return 0.0;
    }
    let m = v.iter().map(|&x| x as f64).sum::<f64>() / v.len() as f64;
    (v.iter()
        .map(|&x| {
            let d = x as f64 - m;
            d * d
        })
        .sum::<f64>()
        / v.len() as f64) as f32
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn percentile_and_low_fps() {
        let v = [10.0_f32, 20.0, 30.0, 40.0, 50.0];
        assert!((percentile(&v, 50.0) - 30.0).abs() < 1e-3);
        assert!((percentile(&v, 100.0) - 50.0).abs() < 1e-3);
        let mut s = v;
        s.sort_by(|a, b| a.partial_cmp(b).unwrap());
        let low1 = low_fps(&s, 1.0);
        assert!((low1 - 20.0).abs() < 1e-2);
    }

    #[test]
    fn jank_thresholds_and_dropped() {
        assert!(usable_vsync(8_333_333));
        assert!(!usable_vsync(1_000_000_000));
        assert_eq!(dropped_vsyncs(25_000_000, 8_333_333), 2);
        assert_eq!(dropped_vsyncs(8_333_333, 8_333_333), 0);
    }
}
