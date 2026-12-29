//! OSPlus core library: SurfaceFlinger / frame / proc / sysfs / tuning helpers.
//!
//! Host unit tests cover the pure logic. Android loads the `cdylib` via JNI
//! (`RustFpsParser` + `RustCore`).

pub mod fps;
pub mod frame;
pub mod proc;
pub mod sysfs;
pub mod tuning;
pub mod util;

mod jni_api;

pub use fps::{
    parse_focus, parse_gfxinfo_framestats, parse_histogram, parse_latency, parse_layer_list,
    parse_time_stats, pick_time_stats_layer, rank_layers, refresh_hz, Focus, GfxFrame, Latency,
    TimeStatsLayer,
};
pub use frame::{
    decode_blob, dropped_vsyncs, encode_blob, frame_times_ms, low_fps, mean, percentile,
    percentile_sorted, usable_vsync, variance, JankDetector, IDLE_GAP_NS, PERFDOG_BIG_JANK_NS,
    PERFDOG_JANK_NS, SECOND_NS,
};
pub use proc::{
    khz_of, parse_cpu_list, parse_meminfo, parse_mm_stat, parse_res, parse_top_process_line,
    parse_top_thread_line, uid_from_user, MmStat, TopProcess, TopThread,
};
pub use sysfs::{bracket_selected, exact_match, selector_match, selector_options, write_ok};
pub use tuning::{
    preset_limits, snap_down, snap_up, split_tokens, to_milli_amp, zram_ratio, Preset,
};
pub use util::{
    compute_battery_energy, decode_histogram, encode_histogram, expand_histogram, frames_csv,
    parse_census, parse_compile_status, parse_suspended, stability_score, NodeProbe, NodeState,
};
