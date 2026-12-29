//! JNI exports for `RustFpsParser` (legacy FPS) and `RustCore` (expanded API).

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JByteArray, JClass, JLongArray, JString};
use jni::sys::{jboolean, jbyteArray, jint, jlong, jlongArray, jstring, jfloat, jdouble};
use jni::JNIEnv;

use crate::fps::{
    parse_focus, parse_gfxinfo_framestats, parse_latency, parse_layer_list, parse_time_stats,
    rank_layers, refresh_hz,
};
use crate::frame::{
    decode_blob, encode_blob, frame_times_ms, judge_step, low_fps, mean, percentile,
    variance,
};
use crate::proc::{
    khz_of, parse_cpu_list, parse_meminfo, parse_mm_stat, parse_res, parse_top_process_line,
    parse_top_thread_line, uid_from_user,
};
use crate::sysfs::{bracket_selected, selector_options, write_ok};
use crate::tuning::{preset_limits, snap_down, snap_up, to_milli_amp, zram_ratio, Preset};
use crate::util::{
    compute_battery_energy, encode_histogram, expand_histogram, frames_csv, parse_census,
    parse_compile_status, parse_suspended, stability_score, NodeState,
};
use crate::Latency;

const ABI_HEADER_SIZE: usize = 5;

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

fn long_array(env: &mut JNIEnv<'_>, payload: &[i64]) -> jlongArray {
    let Ok(length) = i32::try_from(payload.len()) else {
        return std::ptr::null_mut();
    };
    let Ok(array) = env.new_long_array(length) else {
        return std::ptr::null_mut();
    };
    if env.set_long_array_region(&array, 0, payload).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}

fn read_long_array(env: &mut JNIEnv<'_>, array: &JLongArray<'_>) -> Option<Vec<i64>> {
    let len = env.get_array_length(array).ok()? as usize;
    let mut buf = vec![0i64; len];
    env.get_long_array_region(array, 0, &mut buf).ok()?;
    Some(buf)
}

fn read_byte_array(env: &mut JNIEnv<'_>, array: &JByteArray<'_>) -> Option<Vec<u8>> {
    let len = env.get_array_length(array).ok()? as usize;
    let mut buf = vec![0i8; len];
    env.get_byte_array_region(array, 0, &mut buf).ok()?;
    Some(buf.into_iter().map(|b| b as u8).collect())
}

fn new_byte_array(env: &mut JNIEnv<'_>, bytes: &[u8]) -> jbyteArray {
    let Ok(length) = i32::try_from(bytes.len()) else {
        return std::ptr::null_mut();
    };
    let Ok(array) = env.new_byte_array(length) else {
        return std::ptr::null_mut();
    };
    let signed: Vec<i8> = bytes.iter().map(|&b| b as i8).collect();
    if env.set_byte_array_region(&array, 0, &signed).is_err() {
        return std::ptr::null_mut();
    }
    array.into_raw()
}

/// CSV of floats → Vec<f32>
fn parse_float_csv(text: &str) -> Vec<f32> {
    text.split(',')
        .filter_map(|s| s.trim().parse::<f32>().ok())
        .collect()
}

// ───────────────────────── RustFpsParser (existing ABI) ─────────────────────────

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
    long_array(&mut env, &payload)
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
            .map(|focus| format!("{}
{}", focus.pkg, focus.component))
            .unwrap_or_default()
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

// ───────────────────────── RustCore (expanded) ─────────────────────────

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeRefreshHz(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    vsync_ns: jlong,
) -> jfloat {
    catch_unwind(|| refresh_hz(vsync_ns)).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativePercentileCsv(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    csv: JString<'_>,
    p: jfloat,
) -> jfloat {
    let Some(input) = read_java_string(&mut env, &csv) else {
        return 0.0;
    };
    catch_unwind(AssertUnwindSafe(|| {
        let v = parse_float_csv(&input);
        percentile(&v, p)
    }))
    .unwrap_or(0.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeMeanCsv(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    csv: JString<'_>,
) -> jfloat {
    let Some(input) = read_java_string(&mut env, &csv) else {
        return 0.0;
    };
    catch_unwind(AssertUnwindSafe(|| mean(&parse_float_csv(&input)))).unwrap_or(0.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeVarianceCsv(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    csv: JString<'_>,
) -> jfloat {
    let Some(input) = read_java_string(&mut env, &csv) else {
        return 0.0;
    };
    catch_unwind(AssertUnwindSafe(|| variance(&parse_float_csv(&input)))).unwrap_or(0.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeLowFpsCsv(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    csv: JString<'_>,
    low_pct: jfloat,
) -> jfloat {
    let Some(input) = read_java_string(&mut env, &csv) else {
        return 0.0;
    };
    catch_unwind(AssertUnwindSafe(|| {
        let mut s = parse_float_csv(&input);
        s.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
        low_fps(&s, low_pct)
    }))
    .unwrap_or(0.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeEncodeBlob(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    present: JLongArray<'_>,
    boundary_bits: JLongArray<'_>,
) -> jbyteArray {
    let (Some(present), Some(bits)) = (
        read_long_array(&mut env, &present),
        read_long_array(&mut env, &boundary_bits),
    ) else {
        return std::ptr::null_mut();
    };
    if present.len() != bits.len() {
        return std::ptr::null_mut();
    }
    let boundary: Vec<bool> = bits.iter().map(|&b| b != 0).collect();
    let Ok(blob) = catch_unwind(AssertUnwindSafe(|| encode_blob(&present, &boundary))) else {
        return std::ptr::null_mut();
    };
    new_byte_array(&mut env, &blob)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeDecodeBlob(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    blob: JByteArray<'_>,
) -> jlongArray {
    let Some(bytes) = read_byte_array(&mut env, &blob) else {
        return std::ptr::null_mut();
    };
    let Ok((ts, bd)) = catch_unwind(AssertUnwindSafe(|| decode_blob(&bytes))) else {
        return std::ptr::null_mut();
    };
    let mut payload = Vec::with_capacity(1 + ts.len() * 2);
    payload.push(ts.len() as i64);
    payload.extend_from_slice(&ts);
    payload.extend(bd.iter().map(|&b| i64::from(b)));
    long_array(&mut env, &payload)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeFrameTimesMs(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    present: JLongArray<'_>,
    boundary_bits: JLongArray<'_>,
) -> jstring {
    let (Some(present), Some(bits)) = (
        read_long_array(&mut env, &present),
        read_long_array(&mut env, &boundary_bits),
    ) else {
        return std::ptr::null_mut();
    };
    let boundary: Vec<bool> = bits.iter().map(|&b| b != 0).collect();
    let Ok(fts) = catch_unwind(AssertUnwindSafe(|| frame_times_ms(&present, &boundary))) else {
        return std::ptr::null_mut();
    };
    let encoded = fts
        .iter()
        .map(|v| format!("{v}"))
        .collect::<Vec<_>>()
        .join(",");
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeJudgeJank(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    prev0: jlong,
    prev1: jlong,
    prev2: jlong,
    n: jint,
    interval: jlong,
    vsync: jlong,
) -> jlongArray {
    let Ok((flags, a, b, c, n2)) = catch_unwind(AssertUnwindSafe(|| {
        judge_step(prev0, prev1, prev2, n, interval, vsync)
    })) else {
        return std::ptr::null_mut();
    };
    long_array(&mut env, &[flags as i64, a, b, c, n2 as i64])
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseCpuList(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_cpu_list(&input)
            .into_iter()
            .map(|n| n.to_string())
            .collect::<Vec<_>>()
            .join(",")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseMmStat(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jlongArray {
    let input = read_java_string(&mut env, &text);
    let Ok(stat) = catch_unwind(AssertUnwindSafe(|| parse_mm_stat(input.as_deref()))) else {
        return std::ptr::null_mut();
    };
    long_array(
        &mut env,
        &[stat.orig_bytes, stat.compr_bytes, stat.mem_used_bytes],
    )
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseMemInfo(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_meminfo(&input)
            .into_iter()
            .map(|(k, v)| format!("{k}={v}"))
            .collect::<Vec<_>>()
            .join("\n")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseRes(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jlong {
    let Some(input) = read_java_string(&mut env, &text) else {
        return 0;
    };
    catch_unwind(AssertUnwindSafe(|| parse_res(&input))).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeUidFromUser(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jint {
    let Some(input) = read_java_string(&mut env, &text) else {
        return -1;
    };
    catch_unwind(AssertUnwindSafe(|| uid_from_user(&input))).unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseTopProcess(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_top_process_line(&input)
            .map(|p| {
                format!(
                    "{}\n{}\n{}\n{}\n{}\n{}",
                    p.cpu, p.rss_kb, p.pid, p.user, p.state, p.args
                )
            })
            .unwrap_or_default()
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseTopThread(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_top_thread_line(&input)
            .map(|t| {
                format!(
                    "{}\n{}\n{}\n{}\n{}\n{}\n{}",
                    t.cpu, t.rss_kb, t.pid, t.tid, t.user, t.state, t.thread_name
                )
            })
            .unwrap_or_default()
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeBracketSelected(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) =
        catch_unwind(AssertUnwindSafe(|| bracket_selected(&input).unwrap_or_default()))
    else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeSelectorOptions(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let input = read_java_string(&mut env, &text);
    let Ok(encoded) =
        catch_unwind(AssertUnwindSafe(|| selector_options(input.as_deref()).join("\n")))
    else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeWriteOk(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    requested: JString<'_>,
    read_back: JString<'_>,
    has_read_back: jboolean,
    selector: jboolean,
) -> jboolean {
    let Some(req) = read_java_string(&mut env, &requested) else {
        return 0;
    };
    let back = if has_read_back != 0 {
        read_java_string(&mut env, &read_back)
    } else {
        None
    };
    let ok = catch_unwind(AssertUnwindSafe(|| write_ok(&req, back.as_deref(), selector != 0)))
        .unwrap_or(false);
    u8::from(ok)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeSnapDown(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    target: jlong,
    steps: JLongArray<'_>,
) -> jlong {
    let Some(steps) = read_long_array(&mut env, &steps) else {
        return target;
    };
    catch_unwind(AssertUnwindSafe(|| snap_down(target, &steps))).unwrap_or(target)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeSnapUp(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    target: jlong,
    steps: JLongArray<'_>,
) -> jlong {
    let Some(steps) = read_long_array(&mut env, &steps) else {
        return target;
    };
    catch_unwind(AssertUnwindSafe(|| snap_up(target, &steps))).unwrap_or(target)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativePresetLimits(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    preset: JString<'_>,
    hw_min: jlong,
    hw_max: jlong,
    steps: JLongArray<'_>,
) -> jlongArray {
    let Some(name) = read_java_string(&mut env, &preset) else {
        return std::ptr::null_mut();
    };
    let Some(steps) = read_long_array(&mut env, &steps) else {
        return std::ptr::null_mut();
    };
    let Some(p) = Preset::from_name(&name) else {
        return std::ptr::null_mut();
    };
    let Ok((lo, hi)) =
        catch_unwind(AssertUnwindSafe(|| preset_limits(p, hw_min, hw_max, &steps)))
    else {
        return std::ptr::null_mut();
    };
    long_array(&mut env, &[lo, hi])
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeToMilliAmp(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    raw: jlong,
) -> jint {
    catch_unwind(|| to_milli_amp(raw)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeZramRatio(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    orig: jlong,
    compr: jlong,
) -> jdouble {
    catch_unwind(|| zram_ratio(orig, compr)).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeKhzOf(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jlong {
    let input = read_java_string(&mut env, &text);
    catch_unwind(AssertUnwindSafe(|| khz_of(input.as_deref()))).unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseTimeStats(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_time_stats(&input)
            .into_iter()
            .map(|l| {
                format!(
                    "{}\t{}\t{}\t{}\t{}",
                    l.name,
                    l.total_frames,
                    l.average_fps,
                    l.refresh_hz,
                    encode_histogram(&l.present_to_present)
                )
            })
            .collect::<Vec<_>>()
            .join("\n")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseGfxinfo(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jlongArray {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(frames) = catch_unwind(AssertUnwindSafe(|| parse_gfxinfo_framestats(&input))) else {
        return std::ptr::null_mut();
    };
    let mut payload = Vec::with_capacity(1 + frames.len() * 2);
    payload.push(frames.len() as i64);
    for f in frames {
        payload.push(f.vsync_id);
        payload.push(f.present_ns);
    }
    long_array(&mut env, &payload)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeExpandHistogram(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        let h = crate::util::decode_histogram(&input);
        expand_histogram(&h)
            .into_iter()
            .map(|v| format!("{v}"))
            .collect::<Vec<_>>()
            .join(",")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseCensus(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| {
        parse_census(&input)
            .into_iter()
            .map(|p| {
                let kind = match p.state {
                    NodeState::Ok => "OK",
                    NodeState::Denied => "PERM",
                    NodeState::Missing => "NO",
                };
                format!("{kind}|{}|{}", p.path, p.value)
            })
            .collect::<Vec<_>>()
            .join("\n")
    })) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseSuspended(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| parse_suspended(&input).join("\n")))
    else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeParseCompileStatus(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    text: JString<'_>,
) -> jstring {
    let Some(input) = read_java_string(&mut env, &text) else {
        return std::ptr::null_mut();
    };
    let Ok(encoded) =
        catch_unwind(AssertUnwindSafe(|| parse_compile_status(&input).unwrap_or_default()))
    else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeBatteryEnergy(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    counter_nwh: jlong,
    level_percent: jint,
    energy_full_design_uwh: jlong,
    charge_full_design_uah: jlong,
    charge_full_uah: jlong,
    nominal_voltage_v: jfloat,
) -> jlongArray {
    let Ok((full, remain, measured)) = catch_unwind(AssertUnwindSafe(|| {
        compute_battery_energy(
            counter_nwh,
            level_percent,
            energy_full_design_uwh,
            charge_full_design_uah,
            charge_full_uah,
            nominal_voltage_v,
        )
    })) else {
        return std::ptr::null_mut();
    };
    // Pack as bits of f32 in i64 slots: [full_bits, remain_bits, measured]
    let full_bits = full.to_bits() as i64;
    let remain_bits = remain.to_bits() as i64;
    long_array(&mut env, &[full_bits, remain_bits, i64::from(measured)])
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeStabilityScore(
    _env: JNIEnv<'_>,
    _class: JClass<'_>,
    std_fps: jfloat,
    jank_rate_pct: jfloat,
) -> jfloat {
    catch_unwind(|| stability_score(std_fps, jank_rate_pct)).unwrap_or(0.0)
}

#[no_mangle]
pub extern "system" fn Java_com_osplus_tools_core_fps_RustCore_nativeFramesCsv(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    present: JLongArray<'_>,
    boundary_bits: JLongArray<'_>,
) -> jstring {
    let Some(present) = read_long_array(&mut env, &present) else {
        return std::ptr::null_mut();
    };
    let Some(bits) = read_long_array(&mut env, &boundary_bits) else {
        return std::ptr::null_mut();
    };
    if present.len() != bits.len() {
        return std::ptr::null_mut();
    }
    let boundary: Vec<bool> = bits.iter().map(|&b| b != 0).collect();
    let Ok(encoded) = catch_unwind(AssertUnwindSafe(|| frames_csv(&present, &boundary))) else {
        return std::ptr::null_mut();
    };
    new_java_string(&mut env, encoded)
}
