package com.osplus.tools.core.fps

/**
 * 帧率数据来源（FPS v2）。**每一条采样都必须带上它**，界面据此标明「这个数从哪来、有多可信」。
 *
 * 优先级即枚举顺序：前面的源能用就不往后退。
 *
 * | 源 | 粒度 | 覆盖 | 说明 |
 * |---|---|---|---|
 * | [SF_LATENCY] | 逐帧（present 时间戳） | 任意渲染方式（View / SurfaceView / GL / Vulkan） | 首选 |
 * | [SF_TIMESTATS] | 每窗口直方图（ms 桶） | 任意渲染方式 | 无逐帧序列 → 卡顿为近似值 |
 * | [GFXINFO] | 逐帧（HWUI 帧完成时间） | 仅 HWUI（View/Compose），测不到游戏 | |
 * | [DRM] | 显示控制器约 0.5 s 平均 | 整屏（不区分应用） | 2.x 的 measured_fps |
 * | [CHOREOGRAPHER] | 本应用逐帧回调 | 只有 OSPlus 自己 | 最后兜底 |
 */
enum class FpsSource(
    /** 存库 / CSV 用的稳定代号，**不要改** */
    val code: String,
    /** 界面短标签 */
    val label: String,
    /** 是否有逐帧时间序列（决定卡顿 / 百分位是否精确） */
    val perFrame: Boolean,
    /** 是否测的是前台应用（而不是整屏或本应用） */
    val perApp: Boolean,
) {
    SF_LATENCY("sf_latency", "SurfaceFlinger 逐帧", perFrame = true, perApp = true),
    SF_TIMESTATS("sf_timestats", "SurfaceFlinger TimeStats", perFrame = false, perApp = true),
    GFXINFO("gfxinfo", "gfxinfo framestats", perFrame = true, perApp = true),
    DRM("drm", "显示控制器 measured_fps", perFrame = false, perApp = false),
    CHOREOGRAPHER("choreographer", "本应用 Choreographer", perFrame = true, perApp = false),
    NONE("none", "不可读", perFrame = false, perApp = false);

    companion object {
        fun fromCode(code: String?): FpsSource? = entries.firstOrNull { it.code == code }
    }
}
