//! Misc pure helpers: census / package status / battery energy / histogram expand / CSV.

use std::collections::BTreeMap;

/// Expand present2present histogram buckets into frame-time samples (ms).
/// Each bucket value is an upper bound; at most 2000 samples per bucket.
pub fn expand_histogram(h: &BTreeMap<i32, i32>) -> Vec<f32> {
    let mut out = Vec::new();
    for (&ms, &c) in h.iter() {
        let n = c.clamp(0, 2000) as usize;
        out.extend(std::iter::repeat(ms as f32).take(n));
    }
    out
}

/// Encode histogram map as `8ms=1,16ms=10`.
pub fn encode_histogram(h: &BTreeMap<i32, i32>) -> String {
    h.iter()
        .map(|(ms, c)| format!("{ms}ms={c}"))
        .collect::<Vec<_>>()
        .join(",")
}

/// Decode `8ms=1,16ms=10` or `8=1,16=10` into a map.
pub fn decode_histogram(s: &str) -> BTreeMap<i32, i32> {
    let mut map = BTreeMap::new();
    for tok in s.split(|c| c == ',' || c == ' ') {
        let tok = tok.trim();
        if tok.is_empty() {
            continue;
        }
        let (ms_part, count_part) = if let Some(p) = tok.split_once("ms=") {
            p
        } else if let Some(p) = tok.split_once('=') {
            p
        } else {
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

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum NodeState {
    Ok,
    Denied,
    Missing,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NodeProbe {
    pub path: String,
    pub state: NodeState,
    pub value: String,
}

/// Parse diagnostics census lines: `OK|path|value`, `PERM|path`, `NO|path`.
pub fn parse_census(out: &str) -> Vec<NodeProbe> {
    out.lines()
        .filter_map(|line| {
            let line = line.trim();
            if line.is_empty() {
                return None;
            }
            let mut parts = line.splitn(3, '|');
            let kind = parts.next()?;
            let path = parts.next().unwrap_or("").to_owned();
            let value = parts.next().unwrap_or("").to_owned();
            let state = match kind {
                "OK" => NodeState::Ok,
                "PERM" => NodeState::Denied,
                "NO" => NodeState::Missing,
                _ => return None,
            };
            Some(NodeProbe { path, state, value })
        })
        .collect()
}

/// Packages with `suspended=true` from `dumpsys package` output.
pub fn parse_suspended(out: &str) -> Vec<String> {
    let mut set = Vec::new();
    let mut current: Option<String> = None;
    for line in out.lines() {
        if let Some(start) = line.find("Package [") {
            let rest = &line[start + "Package [".len()..];
            if let Some(end) = rest.find(']') {
                current = Some(rest[..end].to_owned());
                continue;
            }
        }
        if let Some(ref pkg) = current {
            if line.contains("suspended=true") && !set.iter().any(|p| p == pkg) {
                set.push(pkg.clone());
            }
        }
    }
    set
}

/// Extract `status=...` from dexopt dumpsys snippet.
pub fn parse_compile_status(out: &str) -> Option<String> {
    if let Some(i) = out.find("status=") {
        let rest = &out[i + "status=".len()..];
        let status: String = rest
            .chars()
            .take_while(|c| c.is_ascii_lowercase() || *c == '-')
            .collect();
        if !status.is_empty() {
            return Some(status);
        }
    }
    None
}

/// Battery energy (Wh) from counter / design nodes. Returns (full_wh, remain_wh, measured).
pub fn compute_battery_energy(
    counter_nwh: i64,
    level_percent: i32,
    energy_full_design_uwh: i64,
    charge_full_design_uah: i64,
    charge_full_uah: i64,
    nominal_voltage_v: f32,
) -> (f32, f32, bool) {
    let measured = counter_nwh > 0;
    let remain_from_counter = if measured {
        counter_nwh as f32 / 1_000_000_000.0
    } else {
        0.0
    };

    let mut full_wh = if remain_from_counter > 0.0 && level_percent > 0 {
        remain_from_counter * 100.0 / level_percent as f32
    } else {
        0.0
    };
    if full_wh <= 0.0 && energy_full_design_uwh > 0 {
        full_wh = energy_full_design_uwh as f32 / 1_000_000.0;
    }
    if full_wh <= 0.0 && charge_full_design_uah > 0 {
        full_wh = charge_full_design_uah as f32 / 1_000_000.0 * nominal_voltage_v;
    }
    if full_wh <= 0.0 && charge_full_uah > 0 {
        full_wh = charge_full_uah as f32 / 1_000_000.0 * nominal_voltage_v;
    }
    let remain_wh = if remain_from_counter > 0.0 {
        remain_from_counter
    } else {
        full_wh * level_percent.max(0) as f32 / 100.0
    };
    (full_wh, remain_wh, measured)
}

/// Stability score: 100 − std*1.5 (cap 60) − jankRate*2 (cap 40), clamped 0..100.
pub fn stability_score(std_fps: f32, jank_rate_pct: f32) -> f32 {
    let s = 100.0 - (std_fps * 1.5).min(60.0) - (jank_rate_pct * 2.0).min(40.0);
    s.clamp(0.0, 100.0)
}

/// Build per-frame CSV from present timestamps and boundary flags.
pub fn frames_csv(present_ns: &[i64], boundary: &[bool]) -> String {
    let mut sb = String::from("frame_index,present_ms,frame_time_ms\n");
    if present_ns.is_empty() || present_ns.len() != boundary.len() {
        return sb;
    }
    let t0 = present_ns[0];
    for i in 0..present_ns.len() {
        sb.push_str(&format!(
            "{},{:.3},",
            i,
            (present_ns[i] - t0) as f64 / 1e6
        ));
        if i > 0 && !boundary[i] {
            sb.push_str(&format!(
                "{:.3}",
                (present_ns[i] - present_ns[i - 1]) as f64 / 1e6
            ));
        }
        sb.push('\n');
    }
    sb
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn histogram_roundtrip_and_expand() {
        let mut h = BTreeMap::new();
        h.insert(8, 1);
        h.insert(16, 3);
        let enc = encode_histogram(&h);
        assert!(enc.contains("16ms=3"));
        let dec = decode_histogram(&enc);
        assert_eq!(dec.get(&16), Some(&3));
        let samples = expand_histogram(&dec);
        assert_eq!(samples.len(), 4);
        assert_eq!(samples[0], 8.0);
    }

    #[test]
    fn census_and_suspended_and_compile() {
        let probes = parse_census("OK|/sys/a|1
PERM|/sys/b
NO|/sys/c
bogus
");
        assert_eq!(probes.iter().filter(|x| x.state == NodeState::Ok).count(), 1);
        assert_eq!(probes[1].state, NodeState::Denied);

        let sus = parse_suspended(
            "Package [com.foo]
  suspended=false
Package [com.bar]
  suspended=true
",
        );
        assert_eq!(sus, vec!["com.bar".to_string()]);

        assert_eq!(
            parse_compile_status("  status=speed-profile
  reason=ab-ota"),
            Some("speed-profile".into())
        );
    }

    #[test]
    fn battery_energy_and_stability() {
        let (full, remain, measured) =
            compute_battery_energy(28_000_000_000, 50, 0, 0, 0, 3.85);
        assert!(measured);
        assert!((remain - 28.0).abs() < 0.01);
        assert!((full - 56.0).abs() < 0.01);

        let (full2, _, m2) = compute_battery_energy(0, 80, 0, 5_000_000, 0, 3.85);
        assert!(!m2);
        assert!((full2 - 5.0 * 3.85).abs() < 0.01);

        assert!((stability_score(0.0, 0.0) - 100.0).abs() < 0.01);
        assert!((stability_score(100.0, 100.0) - 0.0).abs() < 0.01);
    }

    #[test]
    fn frames_csv_basic() {
        let p = [1_000_000_000i64, 1_016_666_667, 1_033_333_334];
        let b = [true, false, false];
        let csv = frames_csv(&p, &b);
        assert!(csv.starts_with("frame_index,present_ms,frame_time_ms
"));
        let lines: Vec<_> = csv.lines().collect();
        assert_eq!(lines.len(), 4);
        assert!(lines[1].starts_with("0,0.000,"));
        assert!(lines[2].contains("16.667"));
    }
}
