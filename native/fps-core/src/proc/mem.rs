//! /proc/meminfo and zram mm_stat parsers.

use std::collections::BTreeMap;

pub type MemInfoMap = BTreeMap<String, i64>;

/// Parse `/proc/meminfo` into key → kB value.
pub fn parse_meminfo(text: &str) -> MemInfoMap {
    let mut out = BTreeMap::new();
    for line in text.lines() {
        let Some((key, rest)) = line.split_once(':') else {
            continue;
        };
        let key = key.trim();
        if key.is_empty() {
            continue;
        }
        let val = rest
            .split_whitespace()
            .next()
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0);
        out.insert(key.to_owned(), val);
    }
    out
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MmStat {
    pub orig_bytes: i64,
    pub compr_bytes: i64,
    pub mem_used_bytes: i64,
}

/// Parse zram `mm_stat` (field count varies; need at least first two).
pub fn parse_mm_stat(raw: Option<&str>) -> MmStat {
    let fields: Vec<&str> = raw
        .unwrap_or("")
        .trim()
        .split_whitespace()
        .collect();
    let at = |i: usize| fields.get(i).and_then(|s| s.parse().ok()).unwrap_or(-1);
    MmStat {
        orig_bytes: at(0),
        compr_bytes: at(1),
        mem_used_bytes: at(2),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn meminfo_and_mm_stat() {
        let map = parse_meminfo(
            "MemTotal:       7788544 kB
MemFree:         123456 kB
MemAvailable:    3000000 kB
",
        );
        assert_eq!(map.get("MemTotal"), Some(&7_788_544));
        assert_eq!(map.get("MemAvailable"), Some(&3_000_000));

        let m = parse_mm_stat(Some("1000 200 300 400"));
        assert_eq!(
            m,
            MmStat {
                orig_bytes: 1000,
                compr_bytes: 200,
                mem_used_bytes: 300
            }
        );
        assert_eq!(parse_mm_stat(None).orig_bytes, -1);
    }
}
