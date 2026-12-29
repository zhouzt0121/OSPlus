//! Tuning calculations (frequency snap / preset limits / charge units).

/// Snap target down to the nearest available step ≤ target.
pub fn snap_down(target: i64, steps: &[i64]) -> i64 {
    steps
        .iter()
        .copied()
        .filter(|&s| s <= target)
        .max()
        .or_else(|| steps.iter().copied().min())
        .unwrap_or(target)
}

/// Snap target up to the nearest available step ≥ target.
pub fn snap_up(target: i64, steps: &[i64]) -> i64 {
    steps
        .iter()
        .copied()
        .filter(|&s| s >= target)
        .min()
        .or_else(|| steps.iter().copied().max())
        .unwrap_or(target)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Preset {
    PowerSave,
    Balanced,
    Performance,
}

impl Preset {
    pub fn from_name(name: &str) -> Option<Self> {
        match name {
            "PowerSave" => Some(Self::PowerSave),
            "Balanced" => Some(Self::Balanced),
            "Performance" => Some(Self::Performance),
            _ => None,
        }
    }
}

/// Preset min/max kHz for a cluster (pure calculation).
pub fn preset_limits(preset: Preset, hw_min_khz: i64, hw_max_khz: i64, steps: &[i64]) -> (i64, i64) {
    let lo = if hw_min_khz > 0 {
        hw_min_khz
    } else {
        steps.iter().copied().min().unwrap_or(0)
    };
    let hi = if hw_max_khz > 0 {
        hw_max_khz
    } else {
        steps.iter().copied().max().unwrap_or(0)
    };
    match preset {
        Preset::PowerSave => {
            let max = snap_down(((hi as f64) * 0.6) as i64, steps).max(lo);
            (lo, max)
        }
        Preset::Balanced => (lo, hi),
        Preset::Performance => {
            let min = snap_up(lo + (((hi - lo) as f64) * 0.4) as i64, steps).min(hi);
            (min, hi)
        }
    }
}

/// Convert raw charge-current node value to mA (µA if > 100000, else already mA).
pub fn to_milli_amp(raw: i64) -> i32 {
    if raw > 100_000 {
        (raw / 1000) as i32
    } else {
        raw as i32
    }
}

/// Compression ratio = orig / compr; -1 when unavailable.
pub fn zram_ratio(orig_bytes: i64, compr_bytes: i64) -> f64 {
    if orig_bytes > 0 && compr_bytes > 0 {
        orig_bytes as f64 / compr_bytes as f64
    } else {
        -1.0
    }
}

/// Split whitespace-separated governor / freq lists.
pub fn split_tokens(raw: Option<&str>) -> Vec<String> {
    raw.unwrap_or("")
        .split_whitespace()
        .filter(|s| !s.is_empty())
        .map(|s| s.to_owned())
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn snap_and_presets() {
        let steps = vec![300_000i64, 600_000, 1_000_000, 1_800_000];
        assert_eq!(snap_down(900_000, &steps), 600_000);
        assert_eq!(snap_up(900_000, &steps), 1_000_000);
        let (lo, hi) = preset_limits(Preset::PowerSave, 300_000, 1_800_000, &steps);
        assert_eq!(lo, 300_000);
        assert_eq!(hi, 1_000_000); // 0.6 * 1800000 = 1080000 → snapDown → 1000000
        assert_eq!(to_milli_amp(1_500_000), 1500);
        assert_eq!(to_milli_amp(2000), 2000);
        assert!((zram_ratio(1000, 250) - 4.0).abs() < 1e-9);
    }
}
