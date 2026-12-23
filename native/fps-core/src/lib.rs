use std::collections::HashSet;
use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JClass, JString};
use jni::sys::{jint, jlongArray, jstring};
use jni::JNIEnv;

const PENDING: i64 = i64::MAX;
const MIN_DISTINCT_PRESENT_NS: i64 = 2_000_000;
const ABI_HEADER_SIZE: usize = 5;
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
const SYSTEM_WINDOWS: [&str; 5] = [
    "NotificationShade",
    "StatusBar",
    "NavigationBar",
    "InputMethod",
    "PopupWindow",
];

#[derive(Debug, Default, PartialEq, Eq)]
pub struct Latency {
    pub vsync_period_ns: i64,
    pub present_ns: Vec<i64>,
    pub rows: usize,
    pub pending_rows: usize,
    pub supported: bool,
}

#[derive(Debug, PartialEq, Eq)]
pub struct Focus {
    pub pkg: String,
    pub component: String,
}

/// Parse `dumpsys SurfaceFlinger --latency <layer>` output.
///
/// The contract mirrors `SurfaceFlingerParsers.parseLatency`: malformed triples are ignored,
/// valid zero-filled and pending rows count toward `rows`, and actual-present timestamps are
/// sorted and deduplicated using the 2 ms threshold.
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

/// Prefer the actual focused window; fall back to mFocusedApp for system overlays.
pub fn parse_focus(text: &str) -> Option<Focus> {
    if let Some(after_marker) = text
        .split_once("mCurrentFocus=Window{")
        .map(|(_, rest)| rest)
    {
        if let Some((window, _)) = after_marker.split_once('}') {
            let fields: Vec<&str> = window.split_whitespace().collect();
            if fields.len() >= 3 && is_user_id(fields[1]) {
                if let Some((pkg, component)) = fields[2].split_once('/') {
                    if pkg.contains('.') && !component.is_empty() {
                        return Some(Focus {
                            pkg: pkg.to_owned(),
                            component: format!("{pkg}/{component}"),
                        });
                    }
                }
            }
        }
    }

    let after_marker = text.split_once("mFocusedApp=")?.1;
    for token in after_marker.split_whitespace() {
        let Some((pkg, component)) = token.split_once('/') else {
            continue;
        };
        if !is_focus_package(pkg) || !pkg.contains('.') || SYSTEM_WINDOWS.contains(&pkg) {
            continue;
        }
        let component_end = component
            .char_indices()
            .take_while(|(_, ch)| is_component_char(*ch))
            .map(|(index, ch)| index + ch.len_utf8())
            .last()
            .unwrap_or(0);
        if component_end == 0 {
            continue;
        }
        let component = &component[..component_end];
        return Some(Focus {
            pkg: pkg.to_owned(),
            component: format!("{pkg}/{component}"),
        });
    }
    None
}

fn is_user_id(value: &str) -> bool {
    value
        .strip_prefix('u')
        .is_some_and(|digits| !digits.is_empty() && digits.bytes().all(|b| b.is_ascii_digit()))
}

fn is_focus_package(value: &str) -> bool {
    let mut chars = value.chars();
    chars.next().is_some_and(|ch| ch.is_ascii_alphabetic())
        && chars.all(|ch| ch.is_ascii_alphanumeric() || ch == '_' || ch == '.')
}

fn is_component_char(ch: char) -> bool {
    ch.is_ascii_alphanumeric() || ch == '_' || ch == '.' || ch == '$'
}

fn to_jni_payload(parsed: &Latency) -> Vec<i64> {
    let mut values = Vec::with_capacity(ABI_HEADER_SIZE + parsed.present_ns.len());
    values.push(parsed.vsync_period_ns);
    values.push(parsed.rows as i64);
    values.push(parsed.pending_rows as i64);
    values.push(i64::from(parsed.supported));
    values.push(parsed.present_ns.len() as i64);
    values.extend_from_slice(&parsed.present_ns);
    values
}

fn read_java_string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Option<String> {
    let java_text = env.get_string(value).ok()?;
    Some(java_text.into())
}

fn new_java_string(env: &mut JNIEnv<'_>, value: String) -> jstring {
    env.new_string(value)
        .map(|string| string.into_raw())
        .unwrap_or_else(|_| std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustFpsParser_nativeParseLatency(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jlongArray {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(payload) = catch_unwind(AssertUnwindSafe(|| to_jni_payload(&parse_latency(&input))))
    else {
        return std::ptr::null_mut();
    };
    let Ok(length) = i32::try_from(payload.len()) else {
        return std::ptr::null_mut();
    };
    let Ok(array) = env.new_long_array(length) else {
        return std::ptr::null_mut();
    };
    if env.set_long_array_region(&array, 0, &payload).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustFpsParser_nativeParseLayerList(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| parse_layer_list(&input).join("\n"))) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustFpsParser_nativeRankLayers(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    names: JString<'_>,
    pkg: JString<'_>,
    limit: jint,
) -> jstring {
    let (Some(names), Some(pkg)) = (
        read_java_string(&mut env, &names),
        read_java_string(&mut env, &pkg),
    ) else {
        return std::ptr::null_mut();
    };
    let owned_names: Vec<String> = names.lines().map(str::to_owned).collect();
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        rank_layers(&owned_names, &pkg, limit.max(0) as usize).join("\n")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustFpsParser_nativeParseFocus(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_focus(&input)
            .map(|focus| format!("{}\n{}", focus.pkg, focus.component))
            .unwrap_or_default()
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[cfg(test)]
mod tests {
    use super::{
        parse_focus, parse_latency, parse_layer_list, rank_layers, to_jni_payload, Focus, Latency,
    };

    const LAYERS_A15: &str = "RequestedLayerState{ActivityRecord{268222159 u0 com.mlcg.game/org.cocos2dx.javascript.AppActivity#608 parentId=607}\nRequestedLayerState{Bounds for - com.mlcg.game/org.cocos2dx.javascript.AppActivity#827 parentId=824}\nRequestedLayerState{b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity]#828 parentId=827 relativeParentId=824 z=-2}\nRequestedLayerState{Background for b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity]#830 parentId=828 relativeParentId=824 z=-2147483648}\nRequestedLayerState{3edf32e ActivityRecordInputSink com.mlcg.game/org.cocos2dx.javascript.AppActivity#618 parentId=608 z=-2147483648}\nRequestedLayerState{com.mlcg.game/org.cocos2dx.javascript.AppActivity#824 parentId=620}\nRequestedLayerState{84cd611 com.mlcg.game/org.cocos2dx/javascript.AppActivity#620 parentId=608}\nRequestedLayerState{b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829 parentId=828}";

    #[test]
    fn latency_parses_aosp_rows_drops_zero_and_pending_deduplicates() {
        let pending = i64::MAX;
        let text = format!(
            " 8333333 \n0\t0\t0\n0 0 0\n1000000000000 1000008333333 1000004000000\n1000008333333 1000016666666 1000012000000\n1000016666666 1000025000000 1000020000000\n1000016666666 1000025000000 1000020000000\n1000025000000 1000033333333 1000028000000\n1000033333333 {pending} 1000036000000\n{pending} {pending} {pending}\n"
        );
        let parsed = parse_latency(&text);
        assert_eq!(parsed.vsync_period_ns, 8_333_333);
        assert_eq!(parsed.rows, 9);
        assert_eq!(parsed.pending_rows, 2);
        assert_eq!(
            parsed.present_ns,
            vec![
                1_000_008_333_333,
                1_000_016_666_666,
                1_000_025_000_000,
                1_000_033_333_333
            ]
        );
        assert!(parsed.supported);
    }

    #[test]
    fn latency_header_only_and_unsupported_output() {
        let header = parse_latency("11111111\n\n");
        assert_eq!(header.vsync_period_ns, 11_111_111);
        assert!(header.supported);
        assert_eq!(header.rows, 0);
        assert!(header.present_ns.is_empty());
        for invalid in ["", " \n", "SurfaceFlinger dump:\nDisplay 0"] {
            assert_eq!(parse_latency(invalid), Latency::default());
        }
    }

    #[test]
    fn latency_deduplicates_below_but_keeps_exactly_two_milliseconds() {
        let parsed =
            parse_latency("8333333\n1 10000000 1\n1 11999999 1\n1 12000000 1\n1 13999999 1\n");
        assert_eq!(parsed.present_ns, vec![10_000_000, 12_000_000]);
    }

    #[test]
    fn latency_ignores_malformed_triples_and_accepts_extra_columns() {
        let parsed = parse_latency("8333333\nbad 100 200\n1 2\n1 nope 3\n1 100 3 extra\n1 200 3\n");
        assert_eq!(parsed.rows, 2);
        assert_eq!(parsed.present_ns, vec![100]);
    }

    #[test]
    fn latency_jni_payload_has_stable_header_and_frame_count() {
        let parsed = parse_latency("8333333\n1 9000000 3\n1 11000000 3\n");
        assert_eq!(
            to_jni_payload(&parsed),
            vec![8_333_333, 2, 0, 1, 2, 9_000_000, 11_000_000]
        );
    }

    #[test]
    fn layer_list_restores_a15_names_with_spaces_and_preserves_legacy_names() {
        let layers = parse_layer_list(LAYERS_A15);
        assert_eq!(layers.len(), 8);
        assert!(layers.contains(
            &"b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829"
                .to_owned()
        ));
        assert!(
            layers.contains(&"com.mlcg.game/org.cocos2dx.javascript.AppActivity#824".to_owned())
        );
        assert!(layers.iter().all(|name| !name.contains("parentId")));

        let legacy = parse_layer_list(
            "com.android.systemui.ImageWallpaper#0\n54dfae7 com.android.settings/com.android.settings.Settings#0\ncom.android.settings/com.android.settings.Settings#1\nStatusBar#0\n",
        );
        assert_eq!(legacy.len(), 4);
        assert_eq!(legacy[0], "com.android.systemui.ImageWallpaper#0");
    }

    #[test]
    fn layer_list_deduplicates_in_original_order_and_skips_malformed_requested_lines() {
        let layers = parse_layer_list(
            "com.foo/Main#1\ncom.foo/Main#1\nRequestedLayerState{broken parentId=1}\n",
        );
        assert_eq!(layers, vec!["com.foo/Main#1"]);
    }

    #[test]
    fn ranking_prefers_blast_surfaceview_excludes_helpers_and_penalizes_hex_windows() {
        let ranked = rank_layers(&parse_layer_list(LAYERS_A15), "com.mlcg.game", 4);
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
                && !name.contains("ActivityRecord{")
        }));
        let buffer = ranked
            .iter()
            .position(|name| name == "com.mlcg.game/org.cocos2dx.javascript.AppActivity#824");
        let container = ranked.iter().position(|name| {
            name == "84cd611 com.mlcg.game/org.cocos2dx/javascript.AppActivity#620"
        });
        assert!(buffer.is_some());
        assert!(container.is_none() || container > buffer);
    }

    #[test]
    fn focus_prefers_current_window_and_falls_back_to_focused_app() {
        let current = parse_focus(
            "mCurrentFocus=Window{9a1b2c u0 com.tencent.tmgp.sgame/com.tencent.tmgp.sgame.SGameActivity}\nmFocusedApp=ActivityRecord{1f2e u0 com.other.app/.Main t42}",
        );
        assert_eq!(
            current,
            Some(Focus {
                pkg: "com.tencent.tmgp.sgame".to_owned(),
                component: "com.tencent.tmgp.sgame/com.tencent.tmgp.sgame.SGameActivity".to_owned()
            })
        );

        let shade = parse_focus(
            "mCurrentFocus=Window{abc u0 NotificationShade}\nmFocusedApp=ActivityRecord{1 u0 com.foo.bar/.Main t3}",
        );
        assert_eq!(shade.map(|focus| focus.pkg), Some("com.foo.bar".to_owned()));
        assert_eq!(parse_focus("mCurrentFocus=null"), None);
    }
}
