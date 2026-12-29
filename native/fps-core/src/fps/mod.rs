//! SurfaceFlinger / gfxinfo / TimeStats text parsers.

mod focus;
mod gfxinfo;
mod latency;
mod layers;
mod timestats;

pub use focus::{parse_focus, Focus};
pub use gfxinfo::{parse_gfxinfo_framestats, GfxFrame};
pub use latency::{parse_latency, refresh_hz, Latency};
pub use layers::{parse_layer_list, rank_layers};
pub use timestats::{parse_histogram, parse_time_stats, pick_time_stats_layer, TimeStatsLayer};
