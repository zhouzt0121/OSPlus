package com.osplus.tools.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.PerfSchedDataSource
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.ui.Routes
import com.osplus.tools.ui.components.ChartColors
import com.osplus.tools.ui.components.PrefGroup
import com.osplus.tools.ui.components.PrivilegeStatusBar
import com.osplus.tools.ui.components.TransientMessage
import com.osplus.tools.ui.components.TuneRow
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.vm.DeviceViewModel
import com.osplus.tools.vm.ToolsViewModel

/**
 * 调优（一级页）：所有**会改变设备行为**的入口集中于此（DESIGN.md §5.2）。
 *
 * 结构：提权状态条 → 调优预设（走写入确认面板）→ 按部件分五个区块
 * 处理器 / 内存 / 电源与充电 / 应用 / 系统，每行 = 图标 + 标题 + 当前值摘要 + 风险标签。
 *
 * 行恒可点：需要 Root 的行同样能进详情页，看清「能调什么 / 为什么调不了 / 去哪开权限」；
 * 一级页只到「当前值 + 风险」，取值范围与控件留给详情页，页面长度不随机型变化。
 *
 * 「系统开关」从设置移入本页「系统」区块（它用 settings put 改变系统行为）；
 * 「开机自动套用」只在本页保留一个入口（3.0.0 设置页里的重复入口已删）。
 */
@Composable
fun TuningScreen(
    vm: DeviceViewModel,
    tools: ToolsViewModel,
    onOpen: (OverviewDetail) -> Unit,
    onOpenRoute: (String) -> Unit = {},
    onOpenPrivilege: () -> Unit = {},
) {
    val cpu by vm.cpu.collectAsStateWithLifecycle()
    val gpu by vm.gpu.collectAsStateWithLifecycle()
    val mem by vm.mem.collectAsStateWithLifecycle()
    val capabilities by vm.capabilities.collectAsStateWithLifecycle()
    val uperf by vm.uperfState.collectAsStateWithLifecycle()
    val zram by tools.zram.collectAsStateWithLifecycle()
    val charge by tools.charge.collectAsStateWithLifecycle()
    val freezeMode by tools.freezeMode.collectAsStateWithLifecycle()
    val boot by tools.boot.collectAsStateWithLifecycle()
    val presetMessage by tools.message.collectAsStateWithLifecycle()

    // 用能力表而非 rootAvailable 判据：有 root 但节点被 SELinux 拒绝的情况真实存在
    val canTune = capabilities.available

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item { TransientMessage(presetMessage) { tools.clearMessage() } }

        item { PrivilegeStatusBar(capabilities, onOpenPrivilege) }

        item { PresetCard(tools, enabled = canTune) }

        // ---------- 处理器 ----------
        item {
            PrefGroup(title = "处理器") {
                TuneRow(
                    title = "CPU 频率与调速器",
                    summary = buildString {
                        append(cpu.governors.firstOrNull { it.isNotBlank() } ?: "—")
                        cpu.clusters.maxOfOrNull { it.curKhz }?.let { append(" · 最高 ${it / 1000} MHz") }
                    },
                    onClick = { onOpen(OverviewDetail.Cpu) },
                    icon = Icons.Rounded.Memory,
                    iconTint = ChartColors.cpu,
                    risk = RiskLevel.Caution,
                )
                TuneRow(
                    title = "GPU 频率与调速器",
                    summary = buildString {
                        append(gpu.governor.ifBlank { "—" })
                        if (gpu.curMhz > 0) append(" · ${gpu.curMhz} MHz")
                    },
                    onClick = { onOpen(OverviewDetail.Gpu) },
                    icon = Icons.Rounded.DeveloperBoard,
                    iconTint = ChartColors.gpu,
                    risk = RiskLevel.Caution,
                )
                TuneRow(
                    title = "CPU 高级",
                    summary = "核心上下线 · CPUSET 分组 · I/O 调度器",
                    onClick = { onOpenRoute(Routes.CpuAdvanced) },
                    icon = Icons.Rounded.Tune,
                    iconTint = ChartColors.cpu,
                    risk = RiskLevel.High,
                )
                TuneRow(
                    title = "性能调度",
                    // 性能调度是唯一不需要 root 的调优项（Uperf 自己的服务写 sched 参数）；
                    // 未安装时行也可点，详情页给安装指引
                    summary = when {
                        !uperf.installed -> "未安装 Uperf · A-SOUL"
                        uperf.mode.isBlank() -> "Uperf 已安装 · 未选择档位"
                        else -> "Uperf · ${PerfSchedDataSource.uperfModeLabel(uperf.mode)}"
                    },
                    onClick = { onOpen(OverviewDetail.Sched) },
                    icon = Icons.Rounded.Speed,
                    iconTint = ChartColors.fps,
                    risk = RiskLevel.Routine,
                )
            }
        }

        // ---------- 内存 ----------
        item {
            PrefGroup(title = "内存") {
                TuneRow(
                    title = "内存与 ZRAM 容量",
                    summary = if (mem.zramTotalKb > 0) {
                        val used = mem.zramUsedKb.takeIf { it > 0L } ?: mem.zramOrigKb
                        "ZRAM 已用 ${tuneGb(used)} / ${tuneGb(mem.zramTotalKb)} · swappiness"
                    } else {
                        "ZRAM 未启用 · swappiness"
                    },
                    onClick = { onOpen(OverviewDetail.Memory) },
                    icon = Icons.Rounded.Storage,
                    iconTint = ChartColors.mem,
                    risk = RiskLevel.Caution,
                )
                TuneRow(
                    title = "ZRAM 压缩算法",
                    summary = zram?.algorithm?.let { "当前 $it" } ?: "lz4 / zstd / lzo-rle · 压缩统计",
                    onClick = { onOpenRoute(Routes.ZramAdvanced) },
                    icon = Icons.Rounded.Compress,
                    iconTint = ChartColors.zram,
                    risk = RiskLevel.Caution,
                )
            }
        }

        // ---------- 电源与充电 ----------
        item {
            PrefGroup(title = "电源与充电") {
                TuneRow(
                    title = "充电控制",
                    summary = charge?.let { s ->
                        listOfNotNull(
                            if (s.limitMa > 0) "限流 ${s.limitMa} mA" else null,
                            if (s.paused) "已暂停充电" else null,
                        ).joinToString(" · ").ifEmpty { "限流 · 停充 · 充电守护" }
                    } ?: "限流 · 停充 · 充电守护",
                    onClick = { onOpenRoute(Routes.ChargeControl) },
                    icon = Icons.Rounded.BatteryChargingFull,
                    iconTint = ChartColors.power,
                    risk = RiskLevel.Caution,
                )
            }
        }

        // ---------- 应用 ----------
        item {
            PrefGroup(title = "应用") {
                TuneRow(
                    title = "应用管理",
                    summary = "冻结 / 解冻 · 当前方式：${freezeMode.label}",
                    onClick = { onOpenRoute(Routes.AppManager) },
                    icon = Icons.Rounded.Apps,
                    iconTint = ChartColors.cyan,
                    risk = RiskLevel.Caution,
                )
                TuneRow(
                    title = "Dex2Oat 编译",
                    summary = "speed / speed-profile / everything · 后台优化",
                    onClick = { onOpenRoute(Routes.Dex2Oat) },
                    icon = Icons.Rounded.Build,
                    iconTint = ChartColors.amber,
                    risk = RiskLevel.Caution,
                )
            }
        }

        // ---------- 系统 ----------
        item {
            PrefGroup(
                title = "系统",
                footer = "内核节点的改动重启后失效；开机自动套用会重放最近一次成功应用的配置。",
            ) {
                TuneRow(
                    title = "系统开关",
                    summary = "动画速度 · 状态栏图标 · 开发者项",
                    onClick = { onOpenRoute(Routes.SystemToggles) },
                    icon = Icons.Rounded.ToggleOn,
                    iconTint = ChartColors.fps,
                    risk = RiskLevel.Routine,
                )
                TuneRow(
                    title = "开机自动套用",
                    summary = if (boot.enabled) "已开启 · 预设 · 充电 · ZRAM · I/O · 冻结" else "已关闭",
                    onClick = { onOpenRoute(Routes.BootApply) },
                    icon = Icons.Rounded.RestartAlt,
                    iconTint = ChartColors.gpu,
                    risk = RiskLevel.Routine,
                )
            }
        }
    }
}

/** 本页私有的容量格式化（不依赖总览页的同名工具函数，避免两个分支互相牵连）。 */
private fun tuneGb(kb: Long): String {
    if (kb <= 0L) return "—"
    val gb = kb / 1024f / 1024f
    return if (gb >= 1f) "%.2f GB".format(gb) else "%.0f MB".format(kb / 1024f)
}
