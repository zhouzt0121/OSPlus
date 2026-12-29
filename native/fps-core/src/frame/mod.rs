//! Frame metrics: math, jank detector, blob codec.

pub mod blob;
pub mod jank;
pub mod math;

pub use blob::{decode as decode_blob, encode as encode_blob, frame_times_ms};
pub use jank::{judge_step, JankDetector};
pub use math::{
    dropped_vsyncs, low_fps, mean, percentile, percentile_sorted, usable_vsync, variance, IDLE_GAP_NS,
    PERFDOG_BIG_JANK_NS, PERFDOG_JANK_NS, SECOND_NS,
};
