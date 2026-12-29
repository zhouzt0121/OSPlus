//! Layer list parsing and ranking.

use std::collections::HashSet;

const EXCLUDED_LAYER_MARKERS: [&str; 14] = [
    "Background for",
    "Bounds for",
    "ActivityRecordInputSink",
    "ActivityRecord{",
    "InputSink",
    "Splash Screen",
    "Snapshot",
    "Task=",
    "WindowToken",
    "Dim Layer",
    "animation-leash",
    "Surface(name=",
    "Letterbox",
    "Input Consumer",
];

/// Restore layer names from both legacy output and Android 15+ RequestedLayerState lines.
pub fn parse_layer_list(text: &str) -> Vec<String> {
    let mut seen = HashSet::new();
    text.lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
        .filter_map(|line| {
            let name = if line.starts_with("RequestedLayerState{") {
                extract_requested_layer_name(line)?
            } else {
                line.to_owned()
            };
            seen.insert(name.clone()).then_some(name)
        })
        .collect()
}

fn extract_requested_layer_name(line: &str) -> Option<String> {
    let body = line.strip_prefix("RequestedLayerState{")?;
    let bytes = body.as_bytes();
    for (hash_at, ch) in body.char_indices() {
        if ch != '#' {
            continue;
        }
        let mut number_end = hash_at + 1;
        while number_end < bytes.len() && bytes[number_end].is_ascii_digit() {
            number_end += 1;
        }
        if number_end == hash_at + 1 {
            continue;
        }
        let boundary = body[number_end..].chars().next()?;
        if boundary.is_whitespace() || boundary == '}' {
            let name = body[..number_end].trim();
            if !name.is_empty() {
                return Some(name.to_owned());
            }
        }
    }
    None
}

/// Rank buffer-bearing candidates using the same SurfaceView/BLAST heuristic as Kotlin.
pub fn rank_layers(names: &[String], pkg: &str, limit: usize) -> Vec<String> {
    if pkg.trim().is_empty() || limit == 0 {
        return Vec::new();
    }
    let mut scored: Vec<(&str, i32)> = names
        .iter()
        .map(String::as_str)
        .filter(|name| name.contains(pkg))
        .filter(|name| {
            EXCLUDED_LAYER_MARKERS
                .iter()
                .all(|marker| !name.contains(marker))
        })
        .map(|name| (name, score_layer(name)))
        .collect();

    // Stable sort preserves original order for equally ranked candidates.
    scored.sort_by_key(|entry| std::cmp::Reverse(entry.1));
    let mut seen = HashSet::new();
    scored
        .into_iter()
        .filter(|(name, _)| seen.insert(*name))
        .take(limit)
        .map(|(name, _)| name.to_owned())
        .collect()
}

fn score_layer(name: &str) -> i32 {
    let is_surface_view = name.contains("SurfaceView");
    let is_blast = name.contains("(BLAST)");
    let mut score = if is_surface_view && is_blast {
        300
    } else if is_surface_view {
        200
    } else {
        100
    };
    if is_blast && !is_surface_view {
        score += 20;
    }
    if !is_surface_view && has_hex_prefix(name) {
        score -= 150;
    }
    if name.contains('/') {
        score += 10;
    }
    score
}

fn has_hex_prefix(name: &str) -> bool {
    let Some(space_at) = name.find(' ') else {
        return false;
    };
    let prefix = &name[..space_at];
    (5..=8).contains(&prefix.len())
        && prefix
            .bytes()
            .all(|byte| byte.is_ascii_digit() || (b'a'..=b'f').contains(&byte))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn requested_layer_state_and_dedup() {
        let text = "\
RequestedLayerState{com.foo/Main#1 parentId=2}\n\
RequestedLayerState{com.foo/Main#1 parentId=2}\n\
legacy Layer\n\
legacy Layer\n";
        let layers = parse_layer_list(text);
        assert_eq!(layers, vec!["com.foo/Main#1", "legacy Layer"]);
    }

    #[test]
    fn ranking_prefers_blast_surfaceview() {
        let names = vec![
            "Background for com.mlcg.game#1".into(),
            "84cd611 com.mlcg.game/org.cocos2dx.javascript.AppActivity#620".into(),
            "com.mlcg.game/org.cocos2dx.javascript.AppActivity#824".into(),
            "b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829".into(),
            "Bounds for com.mlcg.game#2".into(),
        ];
        let ranked = rank_layers(&names, "com.mlcg.game", 4);
        assert_eq!(
            ranked.first().map(String::as_str),
            Some(
                "b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829"
            )
        );
        assert!(ranked.iter().all(|name| {
            !name.starts_with("Background for")
                && !name.starts_with("Bounds for")
                && !name.contains("InputSink")
        }));
    }
}
