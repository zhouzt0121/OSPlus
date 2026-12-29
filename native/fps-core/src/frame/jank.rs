//! PerfDog-style jank detector (previous-three-frames average).

use crate::frame::math::{self, PERFDOG_BIG_JANK_NS, PERFDOG_JANK_NS};

pub const SMALL: i32 = 1;
pub const JANK: i32 = 2;
pub const BIG: i32 = 4;

#[derive(Debug, Default, Clone)]
pub struct JankDetector {
    pub prev: [i64; 3],
    pub n: usize,
}

impl JankDetector {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn reset(&mut self) {
        self.n = 0;
    }

    /// Returns bit flags: SMALL / JANK / BIG.
    pub fn judge(&mut self, interval_ns: i64, vsync_ns: i64) -> i32 {
        let mut flags = 0i32;
        if self.n >= 3 {
            let avg3 = (self.prev[0] + self.prev[1] + self.prev[2]) as f64 / 3.0;
            if (interval_ns as f64) > 2.0 * avg3 {
                if math::usable_vsync(vsync_ns) && interval_ns > 2 * vsync_ns {
                    flags |= SMALL;
                }
                if interval_ns > PERFDOG_JANK_NS {
                    flags |= JANK | SMALL;
                }
                if interval_ns > PERFDOG_BIG_JANK_NS {
                    flags |= BIG;
                }
            }
        }
        self.prev[0] = self.prev[1];
        self.prev[1] = self.prev[2];
        self.prev[2] = interval_ns;
        if self.n < 3 {
            self.n += 1;
        }
        flags
    }
}

/// One-shot judge: input state [prev0,prev1,prev2,n] → (flags, new_prev0, new_prev1, new_prev2, new_n).
pub fn judge_step(
    prev0: i64,
    prev1: i64,
    prev2: i64,
    n: i32,
    interval_ns: i64,
    vsync_ns: i64,
) -> (i32, i64, i64, i64, i32) {
    let mut d = JankDetector {
        prev: [prev0, prev1, prev2],
        n: n.max(0) as usize,
    };
    let flags = d.judge(interval_ns, vsync_ns);
    (flags, d.prev[0], d.prev[1], d.prev[2], d.n as i32)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_jank_after_warmup() {
        let mut d = JankDetector::new();
        let vsync = 8_333_333i64;
        assert_eq!(d.judge(8_333_333, vsync), 0);
        assert_eq!(d.judge(8_333_333, vsync), 0);
        assert_eq!(d.judge(8_333_333, vsync), 0);
        let flags = d.judge(100_000_000, vsync);
        assert!(flags & JANK != 0);
        assert!(flags & SMALL != 0);
    }
}
