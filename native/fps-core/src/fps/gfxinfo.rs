//! `dumpsys gfxinfo <pkg> framestats` parser.

use std::collections::HashMap;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GfxFrame {
    pub vsync_id: i64,
    pub present_ns: i64,
}

/// Parse PROFILEDATA CSV from gfxinfo framestats (possibly multiple window sections).
///
/// Columns are resolved by header name. Prefer DisplayPresentTime (>0) then FrameCompleted.
/// Rows with Flags != 0 are skipped.
pub fn parse_gfxinfo_framestats(text: &str) -> Vec<GfxFrame> {
    let mut out = Vec::new();
    let mut header: Option<HashMap<String, usize>> = None;
    for raw in text.lines() {
        let line = raw.trim();
        if line.starts_with("---PROFILEDATA---") {
            header = None;
            continue;
        }
        if line.starts_with("Flags,") {
            let map = line
                .split(',')
                .enumerate()
                .map(|(i, s)| (s.trim().to_owned(), i))
                .collect();
            header = Some(map);
            continue;
        }
        let Some(h) = header.as_ref() else {
            continue;
        };
        if line.is_empty() || !line.chars().next().is_some_and(|c| c.is_ascii_digit()) {
            continue;
        }
        let cols: Vec<&str> = line.split(',').collect();
        let col = |name: &str| -> Option<i64> {
            let idx = *h.get(name)?;
            cols.get(idx)?.trim().parse().ok()
        };
        if col("Flags").unwrap_or(1) != 0 {
            continue;
        }
        let Some(vsync) = col("IntendedVsync") else {
            continue;
        };
        let present = col("DisplayPresentTime")
            .filter(|&v| v > 0)
            .or_else(|| col("FrameCompleted"));
        let Some(present) = present else {
            continue;
        };
        if present <= 0 {
            continue;
        }
        out.push(GfxFrame {
            vsync_id: vsync,
            present_ns: present,
        });
    }
    out.sort_by_key(|f| f.present_ns);
    out.dedup_by_key(|f| f.vsync_id);
    // distinctBy then sortedBy in Kotlin: distinct keeps first occurrence order then sort.
    // We sort first then dedup by vsync — re-sort after unique by vsync keeping min present.
    let mut best: HashMap<i64, i64> = HashMap::new();
    for f in out {
        best.entry(f.vsync_id)
            .and_modify(|p| {
                if f.present_ns < *p {
                    *p = f.present_ns;
                }
            })
            .or_insert(f.present_ns);
    }
    let mut frames: Vec<GfxFrame> = best
        .into_iter()
        .map(|(vsync_id, present_ns)| GfxFrame {
            vsync_id,
            present_ns,
        })
        .collect();
    frames.sort_by_key(|f| f.present_ns);
    frames
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_framestats_by_header() {
        let text = "\
---PROFILEDATA---\n\
Flags,IntendedVsync,Foo,FrameCompleted,DisplayPresentTime\n\
0,1000,x,2000,0\n\
1,3000,x,4500,0\n\
0,5000,x,6000,5500\n\
---END---\n";
        let frames = parse_gfxinfo_framestats(text);
        assert_eq!(frames.len(), 2);
        assert_eq!(frames[0].vsync_id, 1000);
        assert_eq!(frames[0].present_ns, 2000); // FrameCompleted fallback
        assert_eq!(frames[1].vsync_id, 5000);
        assert_eq!(frames[1].present_ns, 5500); // DisplayPresentTime preferred
    }
}
