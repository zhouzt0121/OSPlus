# Rust FPS 核心

OSPlus 3.1.0 将确定性的 FPS 核心解析迁到 Rust：`--latency` 帧数据、`--list` 图层名提取与候选层排序、`dumpsys window` 前台焦点识别。JNI 仅传递文本和紧凑字符串/数值结果；采样调度、Root shell、协程与 COUI Compose 界面仍由 Kotlin 管理。

Android 构建需要 Rust/Cargo、`cargo-ndk`、Android SDK/NDK，以及已安装的 `arm64-v8a` 和 `x86_64` NDK 工具链。Gradle 的 `preBuild` 会自动运行 `cargo ndk -t arm64-v8a -t x86_64 -P 36` 并打包两个 ABI；`-P 36` 将 NDK sysroot API 与应用 `minSdk = 36` 对齐。链接参数要求 16 KB ELF 页对齐，APK 仍由 AGP 负责 JNI 库归档对齐。

纯 Rust parser 回归测试（9 项）：

```sh
cd native/fps-core
cargo test
```

`SurfaceFlingerParsers` 在 APK 内优先调用 Rust；JVM 单测或本地库加载失败时使用保留的 Kotlin 等价实现。Rust 测试覆盖 AOSP 帧行、空槽、未 signal 的 fence、乱序/重复帧、Android 15 `RequestedLayerState`、层排名启发式、焦点优先级、异常输入以及 JNI 返回布局。Android JVM 回归测试默认排除 `app/src/test/java/com/osplus/tools/screenshot/` 下的 Robolectric 截图测试；当前默认套件为 9 个测试类、65 项。

> Broader core logic (frame math, proc parsers, tuning, sysfs match) is documented in [RUST-CORE.md](RUST-CORE.md).
