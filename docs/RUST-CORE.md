# OSPlus Rust core

OSPlus keeps a thin Kotlin / COUI-Kit shell for UI and Android framework glue.
Deterministic logic (parsers, frame metrics, tuning math, sysfs match helpers,
diagnostics / package status / battery energy / CSV) lives in `native/fps-core`
(crate `osplus-fps-core`, shared library `libosplus_fps_core.so`).

This document supersedes the boundary description in `docs/RUST-FPS.md` for
everything beyond SurfaceFlinger latency / layers / focus. That file remains
valid for the original FPS JNI ABI.

## Layout

```
native/fps-core/
  Cargo.toml
  src/
    lib.rs          # module exports
    jni_api.rs      # JNI for RustFpsParser + RustCore
    fps/            # SurfaceFlinger / gfxinfo / TimeStats
    frame/          # FrameMath, JankDetector, FrameBlobCodec
    proc/           # cpu list, meminfo, mm_stat, top lines
    sysfs/          # bracket selector / write-ok match
    tuning/         # snapDown/Up, presetLimits, toMilliAmp, zram ratio
    util/           # histogram expand, census, suspended, compile status,
                    # battery energy, stability score, frames CSV
```

## What moved to Rust

| Area | Rust module | Kotlin entry |
|------|-------------|--------------|
| SF `--latency` / layer list / rank / focus | `fps::{latency,layers,focus}` | `RustFpsParser` / `SurfaceFlingerParsers` |
| TimeStats (+ histogram) + gfxinfo framestats | `fps::{timestats,gfxinfo}` | `SurfaceFlingerParsers` via `RustCore` (Kotlin fallback when `.so` missing) |
| Histogram → frame-time samples | `util::expand_histogram` | `FpsPipeline.expandHistogram` |
| Frame percentile / mean / variance / low FPS | `frame::math` | `FrameMath` / `FpsReport.percentile` via `RustCore` |
| Jank detector step | `frame::jank` | `JankDetector.judge` via `RustCore.judgeJank` |
| Frame blob encode/decode / frameTimesMs | `frame::blob` | `FrameBlobCodec` via `RustCore` |
| Per-frame CSV export | `util::frames_csv` | `FpsWatchStore.framesCsv` |
| CPU list / kHz parse | `proc::cpu` | `CpuDataSource` / `TuningExtras` |
| meminfo / zram mm_stat | `proc::mem` | `MemDataSource` / `ZramAdvanced` |
| top process/thread **whole line**, RES, uid | `proc::top` | `ProcessDataSource` / `ThreadDataSource` |
| Sysfs bracket / selector / writeOk | `sysfs` | `SysfsWriter` |
| Frequency snap + preset limits | `tuning` | `TuningExtras` |
| Charge µA→mA, zram ratio | `tuning` | `ChargeControl` / `ZramAdvanced` |
| Diagnostics census lines | `util::parse_census` | `Diagnostics.parseCensus` |
| App suspend / dexopt status text | `util::{parse_suspended,parse_compile_status}` | `AppManager` |
| Battery Wh from counter / design nodes | `util::compute_battery_energy` | `BatteryDataSource.readEnergy` |
| Stability score | `util::stability_score` | `FpsReport.stabilityOf` |

Hard rules preserved: sysfs existence only via try-read (Kotlin `Shell` /
`SysfsWriter.firstReadable`); kernel writes verified by readback
(`SysfsWriter.write` + selector match); no fake success.

## What stayed in Kotlin (and why)

| Piece | Why |
|-------|-----|
| COUI-Kit Compose screens / theme / components (`ui/**`) | COUI-Kit is a Kotlin UI library |
| `MainActivity`, `OsPlusApplication`, services, receivers, notifications, overlays | Android framework lifecycle / WindowManager / NotificationManager |
| `Shell` / `RootShellSession` / `Privilege*` | Process spawn, Magisk/KernelSU IPC, Context-bound privilege |
| `FpsPipeline` / `FrameTimelineEngine` orchestration | Coroutine sampling loop, StateFlow, Context; pure math underneath is Rust |
| `FpsWatchStore` SQLite / preferences | Android storage APIs (CSV builders call Rust) |
| `BatteryDataSource` Intent / BatteryManager reads | Needs `Context` / sticky intent; energy **math** is Rust |
| `PowerRecorder` usage maps + drain weighting | Mixes UsageStats / Context with aggregation; not fully pure yet |
| `BootApply.formatTime` | `SimpleDateFormat` + `Locale.CHINA` |
| Canvas `FpsCardRenderer` | Android graphics |
| ViewModels | Compose state holders |
| Kotlin fallbacks inside parsers | JVM unit tests cannot load the NDK `.so`; behavior matches Rust |

## Build

### Host unit tests (no Android SDK)

```bash
cd native/fps-core
cargo test
```

### Android `.so` (device / emulator)

Requires `cargo-ndk` and an NDK whose sysroot includes the chosen API level
(NDK 27 ships through API 35; the Gradle task uses `--platform 35`):

```bash
cargo ndk -t arm64-v8a -t x86_64 --platform 35 -o <jniLibsOut> build --release
```

Gradle wires this as task `buildRustAndroid` in `app/build.gradle.kts` and
packs the libraries into the APK before `merge*JniLibFolders`.

### Full app

```bash
./gradlew :app:assembleDebug
./gradlew :app:compileDebugKotlin
./gradlew :app:testDebugUnitTest
```

Needs JDK 17+, Android SDK (platforms 36 + 37.2), NDK, and `cargo-ndk`.

## JNI classes

- `com.osplus.tools.core.fps.RustFpsParser` — original FPS ABI (latency / layers / rank / focus)
- `com.osplus.tools.core.fps.RustCore` — expanded API (frame / proc / sysfs / tuning / util)

Both call `System.loadLibrary("osplus_fps_core")`. If load fails, Kotlin
fallbacks keep JVM unit tests green.
