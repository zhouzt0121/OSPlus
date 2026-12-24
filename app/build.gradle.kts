plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val rustJniLibs = layout.buildDirectory.dir("generated/rustJniLibs")
val rustTargetDir = layout.buildDirectory.dir("rustTarget")
val buildRustAndroid = tasks.register<Exec>("buildRustAndroid") {
    val crateDir = rootProject.file("native/fps-core")
    workingDir(crateDir)
    inputs.files(fileTree(crateDir) { exclude("target/**") })
    outputs.dir(rustJniLibs)
    environment("CARGO_TARGET_DIR", rustTargetDir.get().asFile.absolutePath)
    commandLine(
        "cargo", "ndk", "-t", "arm64-v8a", "-t", "x86_64", "-P", "36",
        "-o", rustJniLibs.get().asFile.absolutePath,
        "build", "--release", "--manifest-path", crateDir.resolve("Cargo.toml").absolutePath,
    )
}

android {
    namespace = "com.osplus.tools"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.osplus.tools"
        // minSdk 36（Android 16）。3.0.0 换成 COUI-Kit 后，库本身只要 API 31，
        // 浮动底栏 / 顶栏按钮要 API 34；仍保留 36 作为基线：本应用面向 ColorOS 16+ 真机，
        // 采样链路（SELinux 节点、帧率节点）也只在 Android 16 上验证过。
        minSdk = 36
        targetSdk = 36
        // 1.3.0：信息架构改版（底栏四页 + 设置移出导航 + 统一顶栏 + 电源页提升为一级页）
        // 1.4.0：概览页指标改回圆环（CPU / GPU / 内存），电池卡换成帧率折线卡
        // 1.5.0：新增「性能调度」二级页，接管 Uperf Game Turbo 与 A-SOUL Games Optimization 两个模块
        // 1.5.1：全应用 SwitchRow 改用官方 LiquidToggle；LiquidToggle 修复「只能拖不能点」（加 pressable + didDrag）；
        //        6 处 miuix Slider 改用官方 LiquidSlider
        // 1.5.2：底栏加横向拖动切换（点击 + 拖动统一手势；选中胶囊跟随手指）
        // 2.0.0：实时任务通知（可配置显示项 + 保活锚点）、ZRAM 调整闸门、Shell 超时与并发读流
        // 2.1.0：新增「耗电统计」录制页（真实时间轴电量曲线 + 平均功耗/理论续航 + 按应用拆分）；
        //        修复电池节点被 SELinux 静默跳过、容量单位多除 1000、通知复制无回执；
        //        清理死代码（无引用的组件、不可达的 24 小时估算链路）
        // 2.5.0：按钮与分段条全面换装原版 Kyant0 组件——
        //        删除 LiquidGlassButton 适配层，全部按钮直接引用原版 LiquidButton；
        //        顶栏按钮 48dp → 36dp 正圆（原版新增 height / horizontalPadding 参数）；
        //        LiquidNavTabs 内部换成原版 LiquidBottomTabs（13 处调用点零改动）；
        //        ChoiceChip 换原版并调淡未选中灰；修复动作组与提权方式「点击后胶囊不跟随」
        // 2.6.0：对照 Scene5 Alpha 补能力缺口——
        //        新增「系统开关」页（settings get/put 类开关：显示点按操作 / 指针位置 /
        //        强制 GPU 渲染 / 自由窗口 / 强制可调整大小 / 网络 ADB；动画速度三档；
        //        隐藏状态栏图标多选）；
        //        新增「提权管理」页（Root 授权状态、能力速查、探测明细、重新探测）；
        //        概览页接线 SystemExtrasDataSource（负载 / 网络 / IO / 磁盘）；
        //        提权相关三块组件提取为共享件，设置页与提权页共用；
        //        版本号改读 BuildConfig，不再写死
        //        （注：早期注释里提过的「温控配置」页从未落地，此处予以更正）
        // 2.6.1：移除 Shizuku / ADB 两条非 Root 提权通道（实测在本应用需求下全部失效），
        //        只保留 Root；UI 组件实验室页；输入框组件与 ADB 解耦（AdbInputField → NumberInputField）
        // 2.6.2 / 2.6.3 / 2.6.4：系统开关页与提权管理页的迭代（开关项增删、探测明细）
        // 2.6.5：系统级监控数据补齐——
        //        CPU 温度语义修正（不再拿 thermal_zone0 当结温，改按 type 语义打分选 cpuss）；
        //        ZRAM 列举改用 shell glob（File.listFiles() 在厂商 sysfs 上恒 null）；
        //        ZRAM 解析放宽列数判据（缺 mem_used_total 时不再连容量一起丢）；
        //        删除「界面行为」卡片（settings 写得进去但 ColorOS 不响应，「能拨但没效果」）；
        //        删除「充电控制」（内核节点普遍不可写，功能整体不可用）；
        //        三级页面返回改走路由栈（原来单个 route 变量会被三级覆盖二级，返回跳级）
        // 2.7.0：修复帧率记录「重启后历史丢失」（四处独立缺陷叠加）——
        //        ① SysFpsDataSource 探测脚本用 `[ -e ]` 判存在性，在 SELinux
        //           拒绝父目录遍历时恒假，可用 sysfs 节点被误判为不存在，
        //           落到已失效的 SurfaceFlinger 兜底并写入垃圾帧率（实测 119.9/7.1/1.5）；
        //        ② startFpsRecording 先开记录开关再异步建会话，抢跑的采样
        //           因 activeSessionId 尚为 -1 被丢弃（实测 9.6 秒只落 5 条）；
        //        ③ 兜底通道加物理合理性闸门（≤200 FPS 且帧间隔 ≥5ms），
        //           不可信值返回「不可读」而非把垃圾数写进图表与数据库；
        //        ④ FpsScreen 图表区只判内存 `records.isEmpty()`，重启后打开历史
        //           会话（viewingSamples 有数据但 records 为空）整个图表区被判成
        //           空状态、曲线不渲染——改为统一下游数据集 `src`（历史优先）
        //        仓库瘦身：移除 dist/（167 个第三方 Magisk 模块文件）、历史 APK 与调试截图
        // 2.8.0：预测性返回（Predictive Back）接入——
        //        ① 层级重构：一级页提升为**常驻底层**，二级/三级页改为盖在其上的
        //           全屏浮层。改造前两级页面共用同一个 AnimatedContent 插槽，
        //           手势让开之后底下没有任何内容，接预测性返回会直接露底；
        //        ② 新增 PredictiveBack.kt：取出手势进度，手势中吃实时值保证零延迟跟手，
        //           结束后由 Animatable 平滑收尾；
        //        ③ 浮层跟手右移（屏幕宽 32%）+ 圆角渐显 + 缩放 0.94 + 轻微压暗，
        //           底栏随浮层让开同步淡入；
        //        ④ 移除 2.7.0 遗留的实测结论：`AnimatedContent` 单插槽方案
        // 2.8.1：修复预测性返回**完全没有跟手动画**（实测：日志里 progress 在平滑变化，
        //        屏幕却纹丝不动，松手瞬间才跳变）。两个叠加的根因：
        //        ① API 选错：原用 `navigationevent-compose` 的 NavigationBackHandler，
        //           它注册的是 PRIORITY_DEFAULT 回调，按官方文档会**抑制系统自身的
        //           预测性返回动画**，却又不是面向动画的 API。改用官方
        //           `androidx.activity.compose.PredictiveBackHandler`（直接给
        //           Flow<BackEventCompat>，progress 即跟手进度）；
        //        ② 进度读在组合函数体里：`val backProgress = backState.progress`
        //           只在组合那一刻取值一次，手势期间不会变化，因此 graphicsLayer
        //           永不失效、屏幕不重绘。改为在 graphicsLayer 的 lambda **内部**读，
        //           让读取发生在绘制阶段。
        //        排查方法（可复用）：Python 逐帧比较录屏帧间差异，修复前整段 0 帧
        //        有变化，修复后 38 帧连续变化。
        // 2.8.1：修复后手感仍因人而异——位移 / 缩放 / 圆角 / 回弹 / 压暗全部开放到
        //        设置 → 预测性返回，可在应用内实时调整，无需重启。
        // 2.8.2：悬浮窗管理器 6 个监视器；录制记录分析（4:3 卡片 / 独立整页 / 应用图标）；
        //        全站折线图加高、坐标系补全并加密刻度；帧率监视器极简化为「数值 + 点击切录制」；
        //        minSdk 33 → 36（液态玻璃与新系统 API 以 Android 16 为基线，不再向下兼容）。
        // 2.9.0：信息架构重构。底栏由「概览 / 性能 / 帧率 / 电源」改为按**用户任务**切分的
        //        「总览 / 监测 / 调优 / 记录」：总览答「设备现在怎么样」、监测答「现在正在发生什么」
        //        （纯只读，不放任何会改变设备行为的控件）、调优答「我想调整设备表现」、
        //        记录答「刚才发生了什么」。原「电源」页拆解——电池态势留总览、耗电与充电明细
        //        进「记录」的子页签；原「性能」页拆成监测 + 调优两页；「分析」不再是孤立二级入口，
        //        而是某条记录的详情动作。设置页按提案 9 类归并重排。
        //        全站按钮统一为液态玻璃 LiquidButton（ActionButton 封装）；
        //        监测页悬浮监视器改为单卡按钮直连悬浮窗管理器；
        //        两级页签改用直达回调修掉「点不动 / 高亮错位」；
        //        悬浮窗改半透明毛玻璃并整体缩小。
        // 3.0.0：UI 全面换装 COUI-Kit（io.github.itoseo:coui，ColorOS 17 风格 Compose 组件）——
        //        移除 Miuix 与 Kyant 液态玻璃；顶栏 / 底栏 / Scaffold / 开关 / 滑条 / 分组列表 / 弹窗
        //        全部为 COUI 组件。合并新功能：调优预设、CPU 高级（核心上下线 / CPUSET / I/O 调度）、
        //        ZRAM 压缩算法与扩展统计、充电控制、应用管理（冻结 / 解冻 / 编译）、Dex2Oat 批量编译、
        //        开机自动套用、环境诊断 / 自检 / 日志导出、帧率 14 维报告、调优风险分级。
        // 3.1.0：新设计语言（DESIGN.md 令牌 / 组件）；信息架构再整理——调优拆成处理器 / 内存 / 电源与充电 /
        //        应用 / 系统五组，系统开关并入调优，快捷操作移入总览正文，系统负载移到监测，提权与诊断合并；
        //        中 / 高风险写入先弹确认面板并回读校验；COUI 浮动材质不可用时退回不透明栏位；
        //        帧率 v2（前台应用 SurfaceFlinger 逐帧、降级链、逐帧 1% / 0.1% Low、刷新率归一化卡顿、
        //        录制库修复、历史 CSV、通知栏记录修复；系统帧率不可读时不再退回本应用帧率）。
        versionCode = 31
        versionName = "3.1.0"
    }

    buildFeatures {
        compose = true
        // 设置页的「版本」一行读 BuildConfig.VERSION_NAME。
        // 写死版本号在每次发版后都会与实际包体不一致，用户报障时给的是错信息。
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Android 15+ 强制 16 KB 内存页。除了 ELF 内部的 p_align，
            // 打包时 .so 在 APK 内的存储偏移也必须按 16 KB 对齐，
            // 否则真机会报「ELF 文件对齐检查失败 / 未知错误」。
            // useLegacyPackaging=false 让 AGP 走 zipalign -P 16 的页对齐路径。
            useLegacyPackaging = false
        }
    }

    // AGP 9 rejects Provider instances in the legacy source-set API; the explicit
    // preBuild dependency below wires this generated directory before packaging.
    sourceSets.getByName("main").jniLibs.srcDir(rustJniLibs.get().asFile)

    signingConfigs {
        // 个人设备自用：release 包用本机 debug 证书签名，便于直接覆盖安装。
        // 证书路径不再写死为某台 Windows 机器：默认取 ~/.android/debug.keystore，
        // 不存在时 release 包保持未签名（debug 包始终由 AGP 自动签名，不受影响）。
        val localKeystore = file(System.getProperty("user.home") + "/.android/debug.keystore")
        if (localKeystore.exists()) {
            create("localSign") {
                storeFile = localKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("localSign")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    testOptions {
        unitTests {
            // Robolectric 截图测试需要合并后的资源（COUI 主题、字符串）
            isIncludeAndroidResources = true
            all { test ->
                test.systemProperty("robolectric.graphicsMode", "NATIVE")
                test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                test.systemProperty("roborazzi.test.record", "true")
                test.maxHeapSize = "2g"
                test.jvmArgs(
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                )
                // 截图测试与普通单元测试分开跑：
                // - 默认（./gradlew testDebugUnitTest）只跑纯 JVM 单元测试；
                // - 加 -Pscreenshots 只跑 ui/screenshot 下的 Robolectric 截图测试。
                // Robolectric 原生图形只提供 x86_64 / macOS 的本地库，
                // 在 aarch64 Linux 上可再加 -PtestJvm=<x86_64 java 包装脚本>（qemu-user）。
                if (project.hasProperty("screenshots")) {
                    test.filter.includeTestsMatching("com.osplus.tools.screenshot.*")
                    (project.findProperty("testJvm") as String?)?.let { test.executable = it }
                } else {
                    test.filter.excludeTestsMatching("com.osplus.tools.screenshot.*")
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.named("preBuild").configure {
    dependsOn(buildRustAndroid)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // 3.1.0：JVM 截图测试（Robolectric 原生图形 + Roborazzi）
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.77.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.77.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // FPS v2：迁移测试在 JVM 上实跑 SQL（帧率库 v1 → v2），不需要 Robolectric
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")

    // COUI-Kit 17.0.2：ColorOS 17 风格 Compose 组件（Scaffold / TopAppBar / NavigationBar /
    // Group / Item / Button / SegmentedControl / TextField / Switch / Slider / Dialog …）。
    // 要求 compileSdk 37.1+、AGP ≥ 9.1；项目编译基线采用已安装的 37.2。
    // 核心库不依赖 Material3；COUI 预置图标由同版本扩展模块提供。
    implementation("io.github.itoseo:coui:17.0.2")
    implementation("io.github.itoseo:coui-icons:17.0.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
