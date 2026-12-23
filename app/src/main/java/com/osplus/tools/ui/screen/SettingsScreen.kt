package com.osplus.tools.ui.screen

import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.components.PrefRadio
import com.osplus.tools.ui.components.PrefDivider
import com.osplus.tools.ui.components.PrefSwitch
import com.osplus.tools.ui.components.PrefItem
import com.osplus.tools.ui.components.PrefGroup
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.LiveNotif
import com.osplus.tools.core.NotifMetric
import com.osplus.tools.core.PrivilegeCapabilities
import com.osplus.tools.core.Shell
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.CardTitle
import com.osplus.tools.ui.components.ChoiceChip
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.NoticeBanner
import com.osplus.tools.ui.components.NumberInputField
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.SwitchRow
import com.osplus.tools.ui.theme.AppThemeMode
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.pageContentPadding

/** 跳转「使用情况访问」系统授权页 */
private fun openUsageAccess(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** 跳转本应用的「悬浮窗权限」系统授权页 */
private fun openOverlayAccess(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
fun SettingsScreen(
    vm: DeviceViewModel,
    /** 3.1.0 起「系统开关」移入调优页；参数保留只为不改动路由调用点，不再使用。 */
    @Suppress("UNUSED_PARAMETER") onOpenSystemToggles: () -> Unit = {},
    onOpenPrivilege: () -> Unit = {},
    onOpenPredictiveBack: () -> Unit = {},
    onOpenOverlayManager: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    /** 3.1.0 起「开机自动套用」只留在调优页；参数保留只为不改动路由调用点，不再使用。 */
    @Suppress("UNUSED_PARAMETER") onOpenBootApply: () -> Unit = {},
) {
    val context = LocalContext.current
    val c = osColors()
    val usageAccess by vm.usageAccess.collectAsStateWithLifecycle()
    val rootAvailable by vm.rootAvailable.collectAsStateWithLifecycle()
    val autoRefresh by vm.autoRefresh.collectAsStateWithLifecycle()
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val monet by vm.monet.collectAsStateWithLifecycle()
    val liveNotifEnabled by vm.liveNotifEnabled.collectAsStateWithLifecycle()
    val notifMetrics by vm.notifMetrics.collectAsStateWithLifecycle()
    val notifKeepAlive by vm.notifKeepAlive.collectAsStateWithLifecycle()
    // 悬浮窗权限在系统设置页授予，返回后需要重新读取
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        overlayGranted = Settings.canDrawOverlays(context)
        vm.refreshRootState()
        onPauseOrDispose { }
    }

    var kernelVersion by remember { mutableStateOf("-") }
    LaunchedEffect(Unit) {
        kernelVersion = Shell.run("uname -r", root = false).stdout.ifBlank { "-" }
    }
    var dualCell by remember { mutableStateOf(com.osplus.tools.core.Preferences.powerSerialDualCell(context)) }

    // 3.1.0：设置页只放 OSPlus 自身的偏好（DESIGN.md §5.2）：
    // 外观 → 实时采样 → 通知与后台 → 悬浮窗与交互 → 功率校准 → 权限与诊断 → 关于。
    // 「系统开关」「开机自动套用」会改变设备行为，已移入调优页。
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.xs),
    ) {
        // ---------------- 外观 ----------------
        item {
            PrefGroup(title = "外观") {
                AppThemeMode.entries.forEachIndexed { i, mode ->
                    if (i > 0) PrefDivider()
                    PrefRadio(
                        title = mode.label,
                        selected = mode == themeMode,
                        onSelect = { vm.setThemeMode(mode) },
                    )
                }
                PrefDivider()
                PrefSwitch(
                    title = "壁纸取色（Monet）",
                    summary = "用系统壁纸色替换 COUI 强调色；关闭后使用 ColorOS 原生冷蓝",
                    checked = monet,
                    onCheckedChange = { vm.setMonet(it) },
                )
            }
        }

        // ---------------- 实时采样 ----------------
        item {
            PrefGroup(title = "实时采样") {
                PrefSwitch(
                    title = "实时采样",
                    summary = "每秒采样一次，实时趋势以折线绘制",
                    checked = autoRefresh,
                    onCheckedChange = { vm.setAutoRefresh(it) },
                )
                PrefDivider()
                PrefItem(title = "采样间隔", value = "${DeviceViewModelInterval()} 毫秒")
                PrefDivider()
                PrefItem(title = "记录上限", value = "30 分钟（1800 条）")
            }
        }

        // ---------------- 通知与后台 ----------------
        item {
            PrefGroup(
                title = "通知与后台",
                footer = if (liveNotifEnabled) null else
                    "悬浮窗模式：显示项与下方多选一致（最多 3 项）；轻点切换记录，长按或拖动移动位置，位置与不透明度会被记住。",
            ) {
                PrefSwitch(
                    title = "实时任务通知",
                    summary = "开启：以系统实时任务通知呈现，状态栏芯片常驻；关闭：改用悬浮窗呈现实时数据",
                    checked = liveNotifEnabled,
                    onCheckedChange = { on ->
                        vm.setLiveNotifEnabled(on)
                        if (!on && !overlayGranted) openOverlayAccess(context)
                    },
                )
                if (liveNotifEnabled) {
                    PrefDivider()
                    // 1×1 保活锚点：ColorOS 在后台约 5~10 秒冻结进程，前台服务不足以豁免
                    PrefSwitch(
                        title = "保留保活锚点",
                        summary = "挂一个 1×1 的不可见悬浮窗，让进程保持「可见」而不被判定为后台应用；需要悬浮窗权限",
                        checked = notifKeepAlive,
                        onCheckedChange = { vm.setNotifKeepAlive(it) },
                    )
                }
            }
        }
        if (liveNotifEnabled && notifKeepAlive && !overlayGranted) {
            item { NoticeBanner("悬浮窗权限未授予：锚点无法建立，通知在后台仍会停止更新。") }
        }
        if (!liveNotifEnabled && !overlayGranted) {
            item { NoticeBanner("悬浮窗权限未授予：当前仍以通知呈现。授权后悬浮窗才会出现。") }
        }
        item {
            OsCard(modifier = Modifier.padding(top = OsSpace.s)) {
                CardTitle("通知显示项")
                Spacer(Modifier.height(OsSpace.xs))
                Text(
                    text = "最多 3 项：这是系统对指标样式通知的限制，超出部分不会显示。" +
                        "排列顺序固定按下方网格顺序，与勾选先后无关。",
                    style = OsType.micro,
                    color = c.text3,
                )
                Spacer(Modifier.height(OsSpace.s))
                MetricChipGrid(
                    selected = notifMetrics,
                    onToggle = { vm.toggleNotifMetric(it) },
                )
                Spacer(Modifier.height(OsSpace.m))
                ActionButton(
                    text = "恢复默认显示项",
                    onClick = { vm.resetNotifMetrics() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(OsSpace.s))
                Text(
                    text = "显示方式：帧率 FPS ｜ 占用率 % ｜ 频率 GHz/MHz ｜ 功耗 mW ｜ " +
                        "温度 ℃ ｜ 充电速度 W。读不到的项显示 --（多数厂商节点无 Root 时不可读）。",
                    style = OsType.micro,
                    color = c.text3,
                )
            }
        }

        // ---------------- 悬浮窗与交互 ----------------
        item {
            PrefGroup(title = "悬浮窗与交互") {
                PrefItem(
                    title = "悬浮窗管理器",
                    summary = "负载 / 进程 / 线程 / 迷你 / 帧率记录 / 温度，6 个独立监视器",
                    onClick = onOpenOverlayManager,
                )
                PrefDivider()
                PrefItem(
                    title = "预测性返回",
                    summary = "跟手位移、缩放、圆角、回弹耗时等动画参数",
                    onClick = onOpenPredictiveBack,
                )
            }
        }

        // ---------------- 功率校准 ----------------
        item {
            PrefGroup(title = "功率校准") {
                PrefSwitch(
                    title = "串联双电芯",
                    summary = "双电芯机型总电压是读数两倍，功率需 ×2（表现为功率只有预期一半时开启）",
                    checked = dualCell,
                    onCheckedChange = { dualCell = it; vm.setPowerSerialDualCell(it) },
                )
            }
        }
        item {
            OsCard(modifier = Modifier.padding(top = OsSpace.s)) {
                var factorText by remember {
                    mutableStateOf(
                        run {
                            val v = com.osplus.tools.core.Preferences.powerCurrentFactor(context)
                            if (v == v.toLong().toFloat()) v.toLong().toString() else v.toString()
                        },
                    )
                }
                NumberInputField(
                    label = "电流倍率（默认 1）",
                    value = factorText,
                    onValueChange = { t ->
                        factorText = t
                        t.toFloatOrNull()?.let { vm.setPowerCurrentFactor(it) }
                    },
                    numeric = true,
                )
                Spacer(Modifier.height(OsSpace.s))
                Text(
                    text = "功率整体偏大/偏小的机型按偏差倍数填写（如实测功率只有显示的一半填 0.5）",
                    style = OsType.micro,
                    color = c.text3,
                )
            }
        }

        // ---------------- 权限与诊断（DESIGN.md §5.3）----------------
        // 排障路径「权限通了吗 → 节点读得到吗 → 数据源采得到吗」在同一组里走完
        item {
            PrefGroup(title = "权限与诊断") {
                PrefItem(
                    title = "提权管理",
                    summary = "Root 授权状态、能力速查与探测明细",
                    value = if (rootAvailable) "已授权" else "未授权",
                    valueColor = if (rootAvailable) c.ok else c.warn,
                    onClick = onOpenPrivilege,
                )
                PrefDivider()
                PrefItem(
                    title = "诊断与自检",
                    summary = "SELinux / 节点普查、数据源自检、导出诊断日志",
                    onClick = onOpenDiagnostics,
                )
                PrefDivider()
                PrefItem(
                    title = "使用情况访问",
                    value = if (usageAccess) "已授权" else "未授权",
                    onClick = { openUsageAccess(context) },
                )
                PrefDivider()
                PrefItem(
                    title = "悬浮窗",
                    value = if (overlayGranted) "已授权" else "未授权",
                    onClick = { openOverlayAccess(context) },
                )
                PrefDivider()
                PrefItem(title = "通知", value = "安装后首次启动申请")
            }
        }

        // ---------------- 关于 ----------------
        item {
            PrefGroup(title = "关于") {
                PrefItem(title = "应用", value = "OSPlus")
                PrefDivider()
                // 版本号读 BuildConfig，不写死
                PrefItem(title = "版本", value = com.osplus.tools.BuildConfig.VERSION_NAME)
                PrefDivider()
                PrefItem(title = "界面", value = "COUI-Kit 0.0.1-alpha7")
                PrefDivider()
                PrefItem(title = "包名", value = context.packageName)
                PrefDivider()
                PrefItem(title = "设备", value = "${Build.MANUFACTURER} ${Build.MODEL}")
                PrefDivider()
                PrefItem(title = "系统", value = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                PrefDivider()
                PrefItem(title = "ABI", value = Build.SUPPORTED_ABIS.firstOrNull() ?: "-")
                PrefDivider()
                PrefItem(title = "内核", value = kernelVersion)
            }
        }

        item {
            PrefGroup(
                footer = "· 数据全部来自 /proc、/sys 与系统 API，不做任何云端上报。\n" +
                    "· 频率控制直接写入内核节点，不同机型可用项存在差异。\n" +
                    "· 耗电统计基于使用时长加权估算，非硬件实测功耗。",
            ) {
                PrefItem(title = "开源", summary = "github.com/zhouzt0121/OSPlus")
            }
        }
    }
}

private fun DeviceViewModelInterval(): Long = com.osplus.tools.vm.DeviceViewModel.SAMPLE_INTERVAL_MS

/**
 * 实时任务通知的指标项多选网格。
 *
 * 用三列等宽胶囊而不是自适应流式布局：9 个选项固定排成 3×3，行宽稳定、扫视路径短；
 * 标签长度不一（「帧率」对「充电速度」）时等宽比按内容宽度更整齐，
 * 也不会因为选中态改变字重而让行宽跳动。
 *
 * 达到数量边界（已选满 3 项 / 仅剩 1 项）时把不能再动的项置灰，
 * 而不是让点击静默失败——静默失败会让人以为点击没被识别。
 */
@Composable
private fun MetricChipGrid(
    selected: List<NotifMetric>,
    onToggle: (NotifMetric) -> Unit,
) {
    val atMax = selected.size >= LiveNotif.MAX_METRICS
    val atMin = selected.size <= LiveNotif.MIN_METRICS
    Column(verticalArrangement = Arrangement.spacedBy(OsSpace.s)) {
        NotifMetric.entries.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OsSpace.s),
            ) {
                row.forEach { metric ->
                    val isOn = metric in selected
                    // 已选到下限不能再取消、未选到上限不能再加
                    val canToggle = if (isOn) !atMin else !atMax
                    ChoiceChip(
                        text = metric.label,
                        selected = isOn,
                        enabled = canToggle,
                        // 原版 isInteractive=false 不拦截点击，守卫写在 onClick 里
                        onClick = { if (canToggle) onToggle(metric) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // 末行不足 3 项时补空位，否则最后一格会被拉伸成整行宽
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
