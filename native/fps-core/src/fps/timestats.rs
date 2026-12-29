//! SurfaceFlinger TimeStats text parser.

use std::collections::BTreeMap;

#[derive(Debug, Clone, PartialEq)]
pub struct TimeStatsLayer {
    pub name: String,
    pub total_frames: i32,
    pub average_fps: f32,
    pub refresh_hz: i32,
    /// present2present histogram: bucket ms → frame count
    pub present_to_present: BTreeMap<i32, i32>,
}

/// Parse TimeStats per-layer sections (AOSP TimeStatsHelper::TimeStatsLayer::toString).
pub fn parse_time_stats(text: &str) -> Vec<TimeStatsLayer> {
    let mut out = Vec::new();
    let mut name: Option<String> = None;
    let mut total = 0i32;
    let mut avg = 0f32;
    let mut refresh = 0i32;
    let mut p2p: BTreeMap<i32, i32> = BTreeMap::new();
    let mut expect_p2p = false;
    let mut last_refresh = 0i32;

    let flush = |out: &mut Vec<TimeStatsLayer>,
                 name: &mut Option<String>,
                 total: &mut i32,
                 avg: &mut f32,
                 refresh: i32,
                 p2p: &mut BTreeMap<i32, i32>| {
        if let Some(n) = name.take() {
            out.push(TimeStatsLayer {
                name: n,
                total_frames: *total,
                average_fps: *avg,
                refresh_hz: refresh,
                present_to_present: std::mem::take(p2p),
            });
            *total = 0;
            *avg = 0.0;
        }
    };

    for raw in text.lines() {
        let line = raw.trim();
        if expect_p2p {
            expect_p2p = false;
            p2p = parse_histogram(line);
            continue;
        }
        if line.starts_with("present2present histogram") {
            expect_p2p = true;
            continue;
        }
        let Some((k, v)) = split_kv(line) else {
            continue;
        };
        match k {
            "displayRefreshRate" => {
                last_refresh = v
                    .split_whitespace()
                    .next()
                    .and_then(|s| s.parse().ok())
                    .unwrap_or(0);
            }
            "layerName" => {
                flush(&mut out, &mut name, &mut total, &mut avg, refresh, &mut p2p);
                name = Some(v.trim().to_owned());
                refresh = last_refresh;
            }
            "totalFrames" => {
                if name.is_some() {
                    total = v.trim().parse().unwrap_or(0);
                }
            }
            "averageFPS" => {
                if name.is_some() {
                    avg = v.trim().parse().unwrap_or(0.0);
                }
            }
            _ => {}
        }
    }
    flush(&mut out, &mut name, &mut total, &mut avg, refresh, &mut p2p);
    out
}

fn split_kv(line: &str) -> Option<(&str, &str)> {
    let line = line.trim();
    let eq = line.find('=')?;
    let key = line[..eq].trim();
    let val = line[eq + 1..].trim();
    if key.is_empty() || !key.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return None;
    }
    Some((key, val))
}

/// Parse `12ms=3 16ms=10` style histogram tokens (count > 0 only).
pub fn parse_histogram(line: &str) -> BTreeMap<i32, i32> {
    let mut map = BTreeMap::new();
    for tok in line.split_whitespace() {
        let Some((ms_part, count_part)) = tok.split_once("ms=") else {
            continue;
        };
        let Ok(ms) = ms_part.parse::<i32>() else {
            continue;
        };
        let Ok(count) = count_part.parse::<i32>() else {
            continue;
        };
        if count > 0 {
            map.insert(ms, count);
        }
    }
    map
}

/// Prefer layers that belong to `pkg` with the most frames; SurfaceView wins ties.
pub fn pick_time_stats_layer<'a>(
    layers: &'a [TimeStatsLayer],
    pkg: &str,
) -> Option<&'a TimeStatsLayer> {
    layers
        .iter()
        .filter(|l| l.name.contains(pkg) && l.total_frames > 0)
        .max_by(|a, b| {
            a.total_frames
                .cmp(&b.total_frames)
                .then_with(|| {
                    let asv = a.name.contains("SurfaceView") as i32;
                    let bsv = b.name.contains("SurfaceView") as i32;
                    asv.cmp(&bsv)
                })
        })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_timestats_and_histogram() {
        let text = "displayRefreshRate = 120 Hz\nlayerName = com.foo/Main#1\ntotalFrames = 42\naverageFPS = 59.5\npresent2present histogram\n8ms=1 16ms=10 33ms=2\n"
            .replace("\\n", "\n");
        let _ = text;
        let text = "displayRefreshRate = 120 Hz
layerName = com.foo/Main#1
totalFrames = 42
averageFPS = 59.5
present2present histogram
8ms=1 16ms=10 33ms=2
";
        let layers = parse_time_stats(text);
        assert_eq!(layers.len(), 1);
        assert_eq!(layers[0].name, "com.foo/Main#1");
        assert_eq!(layers[0].total_frames, 42);
        assert!((layers[0].average_fps - 59.5).abs() < 0.01);
        assert_eq!(layers[0].refresh_hz, 120);
        assert_eq!(layers[0].present_to_present.get(&16), Some(&10));
    }
}
