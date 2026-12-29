//! `dumpsys SurfaceFlinger --latency` parser.

const PENDING: i64 = i64::MAX;
const MIN_DISTINCT_PRESENT_NS: i64 = 2_000_000;

#[derive(Debug, Default, Clone, PartialEq, Eq)]
pub struct Latency {
    pub vsync_period_ns: i64,
    pub present_ns: Vec<i64>,
    pub rows: usize,
    pub pending_rows: usize,
    pub supported: bool,
}

impl Latency {
    pub fn header_only(&self) -> bool {
        self.supported && self.rows == 0
    }

    pub fn valid_frames(&self) -> usize {
        self.present_ns.len()
    }
}

/// Parse `dumpsys SurfaceFlinger --latency <layer>` output.
pub fn parse_latency(text: &str) -> Latency {
    let mut lines = text.lines().map(str::trim).filter(|line| !line.is_empty());
    let Some(period_line) = lines.next() else {
        return Latency::default();
    };
    let Ok(vsync_period_ns) = period_line.parse::<i64>() else {
        return Latency::default();
    };

    let mut rows = 0usize;
    let mut pending_rows = 0usize;
    let mut present_ns = Vec::new();

    for line in lines {
        let mut cols = line.split(['\t', ' ']).filter(|col| !col.is_empty());
        let (Some(desired), Some(actual), Some(ready)) = (cols.next(), cols.next(), cols.next())
        else {
            continue;
        };
        let (Ok(desired), Ok(actual), Ok(ready)) = (
            desired.parse::<i64>(),
            actual.parse::<i64>(),
            ready.parse::<i64>(),
        ) else {
            continue;
        };

        rows += 1;
        if actual == PENDING || desired == PENDING || ready == PENDING {
            pending_rows += 1;
            continue;
        }
        if actual > 0 {
            present_ns.push(actual);
        }
    }

    present_ns.sort_unstable();
    let mut deduplicated = Vec::with_capacity(present_ns.len());
    for timestamp in present_ns {
        let distinct = deduplicated
            .last()
            .map(|previous: &i64| timestamp - *previous >= MIN_DISTINCT_PRESENT_NS)
            .unwrap_or(true);
        if distinct {
            deduplicated.push(timestamp);
        }
    }

    Latency {
        vsync_period_ns,
        present_ns: deduplicated,
        rows,
        pending_rows,
        supported: true,
    }
}

/// vsync period (ns) → refresh Hz; returns -1 when period is out of range.
pub fn refresh_hz(vsync_period_ns: i64) -> f32 {
    if (4_000_000..=1_100_000_000).contains(&vsync_period_ns) {
        1_000_000_000.0 / vsync_period_ns as f32
    } else {
        -1.0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn latency_parses_period_drops_zero_pending_dedups() {
        let text = "8333333\n0\t0\t0\n0\t0\t0\n1000000000000\t1000008333333\t1000004000000\n1000008333333\t1000016666666\t1000012000000\n1000016666666\t1000025000000\t1000020000000\n1000016666666\t1000025000000\t1000020000000\n1000025000000\t1000033333333\t1000028000000\n1000033333333\t9223372036854775807\t1000036000000\n9223372036854775807\t9223372036854775807\t9223372036854775807\n";
        let p = parse_latency(text);
        assert!(p.supported);
        assert_eq!(p.vsync_period_ns, 8_333_333);
        assert_eq!(p.rows, 9);
        assert_eq!(p.pending_rows, 2);
        assert_eq!(
            p.present_ns,
            vec![1000008333333, 1000016666666, 1000025000000, 1000033333333]
        );
        assert!((refresh_hz(p.vsync_period_ns) - 120.0).abs() < 0.1);
    }

    #[test]
    fn latency_header_only_and_unsupported() {
        let h = parse_latency("11111111\n\n");
        assert!(h.supported);
        assert!(h.header_only());
        assert_eq!(h.valid_frames(), 0);
        assert!((refresh_hz(h.vsync_period_ns) - 90.0).abs() < 0.1);
        let bad = parse_latency("SurfaceFlinger dumpsys");
        assert!(!bad.supported);
        assert!((refresh_hz(-1) + 1.0).abs() < 0.01);
    }
}
