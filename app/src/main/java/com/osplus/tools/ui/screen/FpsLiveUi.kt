package com.osplus.tools.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.osplus.tools.core.fps.FpsPipeline
import com.osplus.tools.core.fps.FpsSource
import com.osplus.tools.ui.components.CardHeader
import com.osplus.tools.ui.components.Dot
import com.osplus.tools.ui.components.Hairline
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.MetricHero
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.SpecGrid
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.toneColor
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors

/*
 * FPS v2 的界面口径（帧率页 / 分析页共用）。
 *
 * 文案与判定都放在纯函数里（[fpsSourceLabel] / [fpsStatusLabel] / [fpsLiveReading]），
 * 由 FpsLiveUiTest 覆盖；Composable 只负责排版。
 */

/** 管线落定的秒最多多旧仍算「实时」（与 DeviceViewModel.FPS_FRESH_MS 同值） */
internal const val FPS_LIVE_FRESH_MS = 4_000L

/** 数据源短标签（界面用；存库 / CSV 仍用 [FpsSource.code]） */
fun fpsSourceLabel(source: FpsSource): String = when (source) {
    FpsSource.SF_LATENCY -> "SurfaceFlinger 逐帧"
    FpsSource.SF_TIMESTATS -> "TimeStats"
    FpsSource.GFXINFO -> "gfxinfo"
    FpsSource.DRM -> "显示控制器(全屏)"
    FpsSource.CHOREOGRAPHER -> "本应用"
    FpsSource.NONE -> "不可读"
}

/** 数据源代号（库里的字符串）→ 短标签；老数据（null / 未知代号）返回 null */
fun fpsSourceLabel(code: String?): String? = FpsSource.fromCode(code)?.let { fpsSourceLabel(it) }

/** 管线状态 → (文案, 色调) */
fun fpsStatusLabel(status: FpsPipeline.Status): Pair<String, Tone> = when (status) {
    FpsPipeline.Status.STOPPED -> "未运行" to Tone.Neutral
    FpsPipeline.Status.DETECTING -> "正在识别前台应用与图层" to Tone.Info
    FpsPipeline.Status.ACTIVE -> "采集中" to Tone.Ok
    FpsPipeline.Status.IDLE -> "无新帧" to Tone.Neutral
    FpsPipeline.Status.FALLBACK -> "已降级" to Tone.Warn
    FpsPipeline.Status.UNAVAILABLE -> "不可用" to Tone.Danger
}

/** 实时帧率的展示结论 */
data class FpsLiveReading(
    /** 主读数；没有可信读数时为 `--` 或「无新帧」，**绝不**退回 OSPlus 自身帧率 */
    val value: String,
    val unit: String?,
    /** 主读数下方的一句话 */
    val context: String,
    /** true = 有可信的最新一秒 */
    val fresh: Boolean,
    /** true = 应用静止（这一秒没有任何新帧） */
    val idle: Boolean,
)

/**
 * 把管线状态折算成界面读数。
 *
 * - 管线没跑 / 还没有落定的秒 / 最新一秒已过期 → `--`；
 * - 最新一秒 idle（或状态是 IDLE）→「无新帧」：应用静止，fps=0 不代表卡死，也**不**拿本应用帧率顶替
 *   （v1 在系统帧率 -1 时会悄悄退回 OSPlus 自己的 Choreographer 值）；
 * - 数据源是「本应用」时照常显示，但上下文写明它只反映 OSPlus 自身。
 */
fun fpsLiveReading(live: FpsPipeline.LiveState, nowMs: Long): FpsLiveReading {
    val latest = live.latest
    if (!live.running || live.status == FpsPipeline.Status.STOPPED) {
        return FpsLiveReading("--", null, "帧率采集未运行", fresh = false, idle = false)
    }
    if (live.status == FpsPipeline.Status.UNAVAILABLE) {
        return FpsLiveReading("--", null, live.detail.ifBlank { "当前没有可用的帧率数据源" }, fresh = false, idle = false)
    }
    if (latest == null || nowMs - latest.wallMs > FPS_LIVE_FRESH_MS) {
        val why = if (live.status == FpsPipeline.Status.DETECTING) "正在识别前台应用与图层" else "等待第一秒数据"
        return FpsLiveReading("--", null, live.detail.ifBlank { why }, fresh = false, idle = false)
    }
    if (latest.idle || live.status == FpsPipeline.Status.IDLE) {
        return FpsLiveReading("无新帧", null, "应用静止：这一秒没有新帧，不计入统计", fresh = true, idle = true)
    }
    val ctx = buildString {
        if (latest.frames > 0 && latest.avgFrameMs > 0f) {
            append("帧耗时 %.1f ms".format(latest.avgFrameMs))
            if (latest.p95FrameMs > 0f) append(" · P95 %.1f ms".format(latest.p95FrameMs))
        }
        if (latest.source == FpsSource.CHOREOGRAPHER) {
            if (isNotEmpty()) append(" · ")
            append("只反映 OSPlus 自身")
        } else if (latest.source == FpsSource.DRM) {
            if (isNotEmpty()) append(" · ")
            append("整屏读数，不区分应用")
        }
        if (latest.approximate) {
            if (isNotEmpty()) append(" · ")
            append("近似值")
        }
    }
    return FpsLiveReading("%.1f".format(latest.fps), "FPS", ctx, fresh = true, idle = false)
}

/**
 * 实时帧率卡（FPS v2）：数据源 / 前台应用 / 图层 / 刷新率 / 最近一秒的帧耗时与卡顿 / 缓冲溢出 / 录制状态。
 *
 * @param ownFps OSPlus 自身 Choreographer 帧率，只作为**对照**单独一行列出
 */
@Composable
fun FpsLiveCard(
    live: FpsPipeline.LiveState,
    appName: String,
    ownFps: Float,
    nowMs: Long,
    modifier: Modifier = Modifier,
) {
    val c = osColors()
    val reading = fpsLiveReading(live, nowMs)
    val (statusText, statusTone) = fpsStatusLabel(live.status)
    val latest = live.latest?.takeIf { reading.fresh }
    OsCard(modifier) {
        CardHeader(
            title = "实时帧率",
            subtitle = if (live.running) fpsSourceLabel(live.source) else null,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(toneColor(statusTone))
                    Spacer(Modifier.width(OsSpace.xs))
                    Text(statusText, style = OsType.label, color = c.text2, maxLines = 1)
                }
            },
        )
        Spacer(Modifier.height(OsSpace.m))
        MetricHero(
            label = when {
                live.source == FpsSource.CHOREOGRAPHER -> "OSPlus 自身"
                live.source == FpsSource.DRM -> "整屏（显示控制器）"
                appName.isNotBlank() -> appName
                else -> "前台应用"
            },
            value = reading.value,
            unit = reading.unit,
            context = reading.context,
            valueColor = when {
                reading.idle || !reading.fresh -> c.text2
                else -> c.series.fps
            },
        )
        Spacer(Modifier.height(OsSpace.m))
        Hairline()
        Spacer(Modifier.height(OsSpace.m))
        SpecGrid(
            listOf(
                "前台包" to (live.pkg ?: "—"),
                "刷新率" to if (live.refreshHz > 0f) "%.0f Hz".format(live.refreshHz) else "—",
                "Jank / BigJank" to (latest?.let { "${it.jank} / ${it.bigJank}" } ?: "—"),
                "SmallJank / 丢帧" to (latest?.let { "${it.smallJank} / ${it.droppedFrames}" } ?: "—"),
                "最长帧" to (latest?.takeIf { it.maxFrameMs > 0f }?.let { "%.1f ms".format(it.maxFrameMs) } ?: "—"),
                "本秒帧数" to (latest?.let { "${it.frames}" } ?: "—"),
                "缓冲溢出" to "${live.overruns} 次",
                "采集" to buildString {
                    append(if (live.capturing) "录制中" else "仅实时")
                    if (live.pollIntervalMs > 0) append(" · ${live.pollIntervalMs} ms")
                },
            ),
        )
        live.layer?.let {
            Spacer(Modifier.height(OsSpace.m))
            Text("图层", style = OsType.caption, color = c.text2)
            Spacer(Modifier.height(OsSpace.xxs))
            Text(it, style = OsType.micro, color = c.text3, maxLines = 2)
        }
        Spacer(Modifier.height(OsSpace.s))
        InfoRow(
            "OSPlus 自身帧率（对照）",
            if (ownFps > 0f) "%.1f FPS".format(ownFps) else "—",
        )
        if (live.detail.isNotBlank() && reading.fresh) {
            Text(live.detail, style = OsType.caption, color = c.text2, modifier = Modifier.padding(top = OsSpace.xxs))
        }
        Spacer(Modifier.height(OsSpace.xs))
        Text(
            text = "优先读前台应用在 SurfaceFlinger 的逐帧 present 时间（约每 500 ms 取一次）；" +
                "读不到时依次退回 TimeStats → gfxinfo → 显示控制器(全屏) → 本应用。" +
                "应用静止时显示「无新帧」，不会拿 OSPlus 自身帧率顶替。",
            style = OsType.micro,
            color = c.text3,
        )
    }
}

/** 会话列表的一行副文：主要应用 · 数据源 · 刷新率 · 条数 · 时长 */
fun fpsSessionSubtitle(
    appName: String,
    packageName: String?,
    sourceCode: String?,
    refreshHz: Float,
    sampleCount: Int,
    durationText: String?,
    ended: Boolean,
): String = buildString {
    val app = appName.ifBlank { packageName.orEmpty() }
    if (app.isNotBlank()) append(app) else append("未知应用")
    fpsSourceLabel(sourceCode)?.let { append(" · ").append(it) }
    if (refreshHz > 0f) append(" · ").append("%.0f Hz".format(refreshHz))
    append(" · ").append("$sampleCount 条")
    if (durationText != null) append(" · ").append(durationText)
    if (!ended) append(" · 未正常结束")
}
