package com.osplus.tools.ui.screen

import com.osplus.tools.ui.components.PrefGroup
import com.osplus.tools.ui.components.PrefItem
import com.osplus.tools.ui.components.PrefDivider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.FpsSessionStats
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.CardTitle
import com.osplus.tools.ui.components.ChartColors
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.NoticeBanner
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.CardHeader
import com.osplus.tools.ui.components.Hairline
import com.osplus.tools.ui.components.MetricHero
import com.osplus.tools.ui.components.OsButtonStyle
import com.osplus.tools.ui.components.OsTextButton
import com.osplus.tools.ui.components.SpecGrid
import com.osplus.tools.ui.components.StatusBanner
import com.osplus.tools.ui.theme.OsSpace

/**
 * 录制记录分析（独立整页）。
 *
 * ## 为什么是整页而不是内嵌卡片
 *
 * 之前分析卡塞在帧率页的会话列表下方，宽度受卡片内边距挤压，
 * 4:3 的卡片只能铺到屏幕宽度的 ~80%，两组四列统计挤在一起。改为独立页后：
 * 卡片可以铺满页面宽度，4:3 的纵横比下高度随之充足，数字与标签的层级
 * 才真正立得起来；同时「看分析」是一个明确的查看动作，本就该有自己的页面，
 * 而不是和会话列表抢同一块滚动区域。
 *
 * ## 内容
 *
 * - 顶栏：日期时间 / 应用图标 + 应用名 / crop 尺寸
 * - 组 1：MAX / MIN / AVG / VARIANCE（FPS）
 * - 组 2：≥60FPS / 5% Low / MAX / AVG（Smoothness · FPS · Temperature · Power）
 * - 操作：保存为图片 / 查看原始曲线（回到帧率页的会话视图）
 * - FPS v2：逐帧分析（1% / 0.1% Low、帧耗时 P50/P90/P95/P99、Jank / BigJank / SmallJank、
 *   Stutter、丢帧、稳定度）+ [com.osplus.tools.core.FpsReport.extendedDimensions] +
 *   该会话的逐秒 / 逐帧 CSV 导出（从 SQLite 读，重启后也能导）
 */
@Composable
fun FpsAnalysisScreen(vm: DeviceViewModel) {
    val c = osColors()
    val context = LocalContext.current

    val analysisId by vm.analysisSessionId.collectAsStateWithLifecycle()
    val stats by vm.analysisStats.collectAsStateWithLifecycle()
    val sessions by vm.fpsSessions.collectAsStateWithLifecycle()
    val icons by vm.appIcons.collectAsStateWithLifecycle()
    val cardPath by vm.lastCardPath.collectAsStateWithLifecycle()
    val report by vm.analysisReport.collectAsStateWithLifecycle()
    val summary by vm.analysisSummary.collectAsStateWithLifecycle()
    val exportPath by vm.lastExportPath.collectAsStateWithLifecycle()

    val session = sessions.firstOrNull { it.id == analysisId }

    // 应用图标：会话带有包名时懒加载（同 PerfScreen 的做法）
    LaunchedEffect(session?.packageName) {
        session?.packageName?.let { vm.loadAppIcons(listOf(it)) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (session == null || stats == null) {
            item {
                OsCard {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        CardTitle("录制记录分析")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (analysisId <= 0L) {
                                "没有选中的记录。请回到「帧率」页，在历史会话里点「分析」。"
                            } else {
                                "正在读取统计…"
                            },
                            style = OsType.body2,
                            color = c.text2,
                        )
                    }
                }
            }
            return@LazyColumn
        }

        val s = stats!!
        val pkg = session.packageName
        val appName = vm.appLabel(pkg)

        item {
            OsCard {
                Column(Modifier.padding(vertical = 4.dp)) {
                    CardTitle("分析卡片")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "固定 4:3 版式，可保存为图片分享。统计口径：" +
                            "VARIANCE 为帧率总体方差；5% Low 取升序第 5 百分位；" +
                            "≥60FPS 为流畅帧占比；Temperature/Power 为全段均值。",
                        style = OsType.micro,
                        color = c.text3,
                    )
                    Spacer(Modifier.height(12.dp))
                    // 整页宽度下，卡片铺满；4:3 让它自然获得足够高度
                    FpsAnalysisCard(
                        session = session,
                        stats = s,
                        cropLabel = "crop: ${screenCropLabel(context)}",
                        icon = pkg?.let { icons[it] },
                        appName = appName,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    ActionButton(
                        text = "保存为图片",
                        onClick = { vm.exportFpsCard(session, s, screenCropLabel(context)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    cardPath?.let {
                        Spacer(Modifier.height(8.dp))
                        NoticeBanner(text = "分析卡已导出到 $it", tone = Tone.Ok)
                    }
                }
            }
        }

        // ---- FPS v2：逐帧分析 ----
        report?.let { r ->
            item {
                OsCard {
                    CardHeader(
                        title = "逐帧分析",
                        subtitle = buildString {
                            append(fpsSourceLabel(r.source))
                            append(if (r.perFrame) " · 逐帧" else " · 逐秒近似")
                            if (r.refreshHz > 0f) append(" · %.0f Hz".format(r.refreshHz))
                        },
                    )
                    Spacer(Modifier.height(OsSpace.m))
                    MetricHero(
                        label = appName.ifBlank { pkg ?: "未知应用" },
                        value = "%.1f".format(r.avgFps),
                        unit = "FPS",
                        context = "1% Low %.1f · 0.1% Low %.1f · 稳定度 %.0f 分".format(r.low1, r.low01, r.stability),
                        valueColor = c.series.fps,
                    )
                    Spacer(Modifier.height(OsSpace.m))
                    Hairline()
                    Spacer(Modifier.height(OsSpace.m))
                    SpecGrid(
                        listOf(
                            "帧耗时 P50 / P90" to "%.1f / %.1f ms".format(r.p50FrameMs, r.p90FrameMs),
                            "帧耗时 P95 / P99" to "%.1f / %.1f ms".format(r.p95FrameMs, r.p99FrameMs),
                            "Jank / BigJank" to "${r.jank} / ${r.bigJank}",
                            "SmallJank（>2 vsync）" to "${r.smallJank}",
                            "Stutter（卡顿时长占比）" to "%.2f%%".format(r.stutterPct),
                            "丢帧（相对刷新率）" to "${r.droppedFrames} 帧",
                            "总帧数" to "${r.totalFrames}",
                            "最长帧" to "%.1f ms".format(r.maxFrameMs),
                        ),
                    )
                    if (summary == null) {
                        Spacer(Modifier.height(OsSpace.m))
                        StatusBanner(
                            tone = Tone.Info,
                            title = "这段记录没有逐帧数据",
                            body = "旧版本录制或未正常结束的会话只有逐秒记录：1% Low、帧耗时百分位与卡顿" +
                                "由逐秒汇总近似，会把一秒内的波动抹平。用 3.1.0 重新录一次可得到逐帧结果。",
                        )
                    }
                    Spacer(Modifier.height(OsSpace.s))
                    Text(
                        text = "Jank / BigJank 为 PerfDog 口径（> 2× 前三帧均值且 > 83.3 / 125 ms）；" +
                            "SmallJank 按实际刷新率归一化（> 2× 前三帧均值且 > 2 个 vsync）；" +
                            "x% Low = 1000 / 帧耗时第 (100−x) 百分位；静止超过 1 秒的间隔不计为帧。",
                        style = OsType.micro,
                        color = c.text3,
                    )
                }
            }
            item {
                OsCard {
                    CardHeader(title = "导出该会话", subtitle = "从数据库读取，重启后也能导出")
                    Spacer(Modifier.height(OsSpace.m))
                    Row(horizontalArrangement = Arrangement.spacedBy(OsSpace.s)) {
                        OsTextButton(
                            text = "逐秒 CSV",
                            onClick = { vm.exportFpsSessionCsv(session.id) },
                            modifier = Modifier.weight(1f),
                        )
                        OsTextButton(
                            text = "逐帧 CSV",
                            onClick = { vm.exportFpsSessionCsv(session.id, frames = true) },
                            enabled = summary != null,
                            style = OsButtonStyle.Neutral,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    exportPath?.let {
                        Spacer(Modifier.height(OsSpace.s))
                        NoticeBanner(text = "已导出到 $it", tone = Tone.Ok)
                    }
                }
            }
            item {
                PrefGroup(
                    title = "FPS v2 附加维度",
                    footer = "数据源标「逐帧」时，帧耗时与卡顿来自真实逐帧序列；标「近似」时来自直方图或逐秒汇总。",
                ) {
                    r.extendedDimensions().forEachIndexed { i, (k, v) ->
                        if (i > 0) PrefDivider()
                        PrefItem(title = k, value = v)
                    }
                }
            }
        }

        // ---- 3.0.0：14 维帧率报告（COUI 分组列表） ----
        report?.let { r ->
            item {
                PrefGroup(
                    title = "14 维帧率报告",
                    footer = "帧率在 (0, 200] 之外的秒不计入（物理合理性闸门）。有逐帧数据时，" +
                        "1% Low、卡顿、卡顿率、平均 / P95 帧耗时由逐帧计算，其余维度由逐秒记录计算。" +
                        "卡顿 / 严重卡顿 = PerfDog Jank / BigJank；稳定度 = 100 − 抖动扣分 − 卡顿扣分。",
                ) {
                    r.dimensions().forEachIndexed { i, (k, v) ->
                        if (i > 0) PrefDivider()
                        PrefItem(title = "${i + 1}. $k", value = v)
                    }
                }
            }
            item {
                ActionButton(
                    text = "复制报告文本",
                    onClick = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(
                            android.content.ClipData.newPlainText(
                                "FPS 报告",
                                r.toText(appName.ifBlank { "会话 ${session.id}" }),
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // ---- 明细：把卡片上的汇总值摊开，便于核对 ----
        item {
            OsCard {
                Column(Modifier.padding(vertical = 3.dp)) {
                    CardTitle("统计明细")
                    Spacer(Modifier.height(6.dp))
                    InfoRow("帧率最大值", "%.1f FPS".format(s.max))
                    InfoRow("帧率最小值", "%.1f FPS".format(s.min))
                    InfoRow("帧率平均值", "%.1f FPS".format(s.avg))
                    InfoRow("帧率方差", "%.1f".format(s.variance))
                    InfoRow("≥60FPS 占比", "%.2f%%".format(s.smoothRatio))
                    InfoRow("5% Low", "%.1f FPS".format(s.fivePercentLow))
                    InfoRow("平均温度", "%.1f ℃".format(s.avgTempC))
                    InfoRow("平均功耗", "%.0f mW".format(s.avgPowerMw))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "样本 ${s.count} 条" +
                            if (session.durationMs > 0) {
                                " · 时长 ${fmtDur(session.durationMs)}"
                            } else {
                                " · 未正常结束"
                            },
                        style = OsType.micro,
                        color = c.text3,
                    )
                }
            }
        }
    }
}

/** 毫秒 → `mm:ss` / `h:mm:ss`（本页独立实现，避免跨文件可见性问题） */
private fun fmtDur(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
