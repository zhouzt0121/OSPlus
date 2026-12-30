package com.osplus.tools.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.couiNavigationFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButtonGroup
import com.osplus.tools.ui.components.Icon
import com.osplus.tools.ui.components.LocalFloatingEffects
import com.osplus.tools.ui.components.LocalHasBottomBar
import com.osplus.tools.ui.components.LocalOsToastHost
import com.osplus.tools.ui.components.LocalScaffoldPadding
import com.osplus.tools.ui.components.OsToastHost
import com.osplus.tools.ui.components.OsTopBarButton
import com.osplus.tools.ui.components.OsTopBarAction
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.rememberOsToastHostState
import com.osplus.tools.ui.components.rememberPredictiveBackState
import com.osplus.tools.ui.screen.AppManagerScreen
import com.osplus.tools.ui.screen.BootApplyScreen
import com.osplus.tools.ui.screen.ChargeControlScreen
import com.osplus.tools.ui.screen.CpuAdvancedScreen
import com.osplus.tools.ui.screen.CpuDetailScreen
import com.osplus.tools.ui.screen.Dex2OatScreen
import com.osplus.tools.ui.screen.DiagnosticsScreen
import com.osplus.tools.ui.screen.FpsAnalysisScreen
import com.osplus.tools.ui.screen.GpuDetailScreen
import com.osplus.tools.ui.screen.MemDetailScreen
import com.osplus.tools.ui.screen.MonitorScreen
import com.osplus.tools.ui.screen.OverlayManagerScreen
import com.osplus.tools.ui.screen.OverviewDetail
import com.osplus.tools.ui.screen.OverviewScreen
import com.osplus.tools.ui.screen.PerfSchedScreen
import com.osplus.tools.ui.screen.PredictiveBackScreen
import com.osplus.tools.ui.screen.PrivilegeScreen
import com.osplus.tools.ui.screen.ProcessDetailScreen
import com.osplus.tools.ui.screen.RecordsScreen
import com.osplus.tools.ui.screen.SettingsScreen
import com.osplus.tools.ui.screen.SystemTogglesScreen
import com.osplus.tools.ui.screen.TuningScreen
import com.osplus.tools.ui.screen.ZramAdvancedScreen
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OSPlusTheme
import com.osplus.tools.ui.theme.OsMotion
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.ui.theme.osTween
import com.osplus.tools.vm.DeviceViewModel
import com.osplus.tools.vm.ToolsViewModel
import com.osplus.tools.ui.theme.OsType

/**
 * 底部导航的一级页面（2.9.0 信息架构，3.0.0 保持不变）。
 *
 * 按**用户任务**切分：
 * - **总览** 回答「设备现在怎么样」——结论 + 摘要；
 * - **监测** 回答「现在发生了什么」——实时指标与趋势，**只读**；
 * - **调优** 回答「我想调整设备表现」——所有会改变设备行为的控件集中于此
 *   （3.0.0 新增的预设 / CPU 高级 / ZRAM 算法 / 充电控制 / 应用管理 / Dex2Oat / 开机套用都在这里）；
 * - **记录** 回答「刚才发生了什么」——录制的会话与分析（含 3.0.0 的帧率 14 维报告）。
 *
 * 设置仍挂在顶栏右侧：低频入口不占底栏。
 */
private enum class RootTab(val title: String) {
    Overview("总览"), Monitor("监测"), Tuning("调优"), Records("记录")
}

/** 二级 / 三级路由。设置与详情页共用同一层，保证返回手势行为一致。 */
object Routes {
    const val Settings = "Settings"
    const val SystemToggles = "SystemToggles"
    const val Privilege = "Privilege"
    const val PredictiveBack = "PredictiveBack"
    const val OverlayManager = "OverlayManager"
    const val FpsAnalysis = "FpsAnalysis"

    // 3.0.0 新功能
    const val CpuAdvanced = "CpuAdvanced"
    const val ZramAdvanced = "ZramAdvanced"
    const val ChargeControl = "ChargeControl"
    const val AppManager = "AppManager"
    const val Dex2Oat = "Dex2Oat"
    const val BootApply = "BootApply"
    const val Diagnostics = "Diagnostics"

    /** 路由标题：与页面同一份定义，顶栏不会漂移。 */
    fun title(route: String): String = when (route) {
        Settings -> "设置"
        SystemToggles -> "系统开关"
        Privilege -> "提权管理"
        PredictiveBack -> "预测性返回"
        OverlayManager -> "悬浮窗管理器"
        FpsAnalysis -> "录制记录分析"
        CpuAdvanced -> "CPU 高级"
        ZramAdvanced -> "ZRAM 压缩"
        ChargeControl -> "充电控制"
        AppManager -> "应用管理"
        Dex2Oat -> "Dex2Oat 编译"
        BootApply -> "开机自动套用"
        Diagnostics -> "诊断与自检"
        else -> OverviewDetail.entries.firstOrNull { it.name == route }?.title ?: ""
    }
}

/**
 * 应用根布局（3.0.0：COUI Scaffold）。
 *
 * 结构与 2.8.0 起的预测性返回结构一致：
 * - **底层**：一级页常驻，COUI `Scaffold`（TopAppBar + 浮动 NavigationBar）；
 * - **上层**：二级 / 三级页是盖在其上的全屏浮层（同样是一个 COUI `Scaffold`，只有顶栏）。
 *   手势进行中浮层跟手右移 + 缩放 + 圆角 + 压暗，底层一级页始终在渲染，不会露底。
 *
 * 背景采样：COUI Scaffold 自己录制正文并只提供给 topBar / bottomBar 槽位，
 * 栏位不在录制子树内——2.x 液态玻璃踩过的「采样自身 → RenderNode 自引用 → RenderThread 栈溢出」
 * 在结构上不会出现，不再需要手工管理多个 LayerBackdrop。
 */
@Composable
fun OsPlusApp(viewModel: DeviceViewModel = viewModel()) {
    val tools: ToolsViewModel = viewModel()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val monet by viewModel.monet.collectAsStateWithLifecycle()

    OSPlusTheme(mode = themeMode, monet = monet) {
        var rootTab by rememberSaveable { mutableStateOf(RootTab.Overview) }
        // 二级路由**栈**：「设置 → 系统开关」是三级导航，单个 route 变量会把「设置」覆盖掉，
        // 返回时跳级（2.6.5 修过）。
        var routeStack by rememberSaveable { mutableStateOf(listOf<String>()) }
        val route: String? = routeStack.lastOrNull()
        fun pushRoute(r: String) { routeStack = routeStack + r }
        fun popRoute() { if (routeStack.isNotEmpty()) routeStack = routeStack.dropLast(1) }

        val onPowerSession by viewModel.onPowerSession.collectAsStateWithLifecycle()
        val powerHasRecord by viewModel.powerHasRecord.collectAsStateWithLifecycle()
        val c = osColors()

        // 预测性返回：优先退二级路由 → 其次回总览 → 已在总览则交还系统执行退出动画。
        // 进度只在 graphicsLayer 的 lambda 内读（绘制阶段），见 PredictiveBack.kt。
        val backState = rememberPredictiveBackState(
            isBackEnabled = route != null || rootTab != RootTab.Overview,
        ) {
            if (routeStack.isNotEmpty()) popRoute() else rootTab = RootTab.Overview
        }

        // 3.1.0：COUI 浮动材质（RuntimeShader + Mesh 投影）能否创建，启动时探测一次。
        // 部分 GPU 驱动 / Robolectric 下 CouiShadowRenderer 构造会抛
        // 「MeshSpecification construction failed」——顶栏按钮的默认 renderer 与浮动底栏都会因此崩溃，
        // 所以探测失败时整套栏位退回不透明形态（LocalFloatingEffects = false），界面结构不变。
        val navRenderer = remember { runCatching { CouiFloatingRenderer() } }
        val floatingEffects = remember(navRenderer) {
            navRenderer.isSuccess && runCatching { CouiFloatingRenderer.standalone() }.isSuccess
        }

        val toastHost = rememberOsToastHostState()
        val reduceMotion = LocalReduceMotion.current
        CompositionLocalProvider(
            LocalFloatingEffects provides floatingEffects,
            LocalOsToastHost provides toastHost,
        ) {
        Box(Modifier.fillMaxSize()) {
            // ── 底层：一级页 ─────────────────────────────────────────
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = c.background,
                topBar = {
                    TopAppBar(
                        title = { AppBarTitle(rootTab.title) },
                        actions = {
                            TopAppBarButtonGroup {
                                RootActions(
                                    rootTab = rootTab,
                                    onPowerSession = onPowerSession,
                                    powerHasRecord = powerHasRecord,
                                    onCopyPowerRecord = { viewModel.copyPowerRecord() },
                                    onClearPowerRecord = { viewModel.clearPowerRecord() },
                                    onOpenSettings = { pushRoute(Routes.Settings) },
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    val items = remember {
                        listOf(
                            CouiNavigationItem("总览", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
                            CouiNavigationItem("监测", Icons.Outlined.Speed, Icons.Filled.Speed),
                            CouiNavigationItem("调优", Icons.Outlined.Tune, Icons.Filled.Tune),
                            CouiNavigationItem("记录", Icons.AutoMirrored.Outlined.ShowChart, Icons.AutoMirrored.Filled.ShowChart),
                        )
                    }
                    val onSelect: (Int) -> Unit = {
                        rootTab = RootTab.entries[it]
                        // 切一级页签时清空路由栈：栈里是上一个页签的子页面
                        routeStack = emptyList()
                    }
                    val renderer = navRenderer.getOrNull()?.takeIf { floatingEffects }
                    if (renderer != null) {
                        Box(Modifier.fillMaxWidth()) {
                            NavigationBar(
                                modifier = Modifier.align(Alignment.BottomCenter),
                                renderer = renderer,
                                items = items,
                                selectedIndex = rootTab.ordinal,
                                onSelection = onSelect,
                            )
                        }
                    } else {
                        PlainBottomBar(items, rootTab.ordinal, onSelect)
                    }
                },
            ) { padding ->
                CompositionLocalProvider(
                    LocalScaffoldPadding provides padding,
                    LocalHasBottomBar provides true,
                ) {
                    AnimatedContent(
                        targetState = rootTab,
                        transitionSpec = {
                            if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                            else fadeIn(osTween(false, OsMotion.STANDARD)) togetherWith fadeOut(osTween(false, OsMotion.FAST))
                        },
                        label = "rootTab",
                    ) { tab ->
                        Box(Modifier.fillMaxSize()) {
                            when (tab) {
                                RootTab.Overview -> OverviewScreen(
                                    vm = viewModel,
                                    onOpen = { pushRoute(it.name) },
                                    onOpenMonitor = { rootTab = RootTab.Monitor },
                                    onOpenRecords = { rootTab = RootTab.Records },
                                    onStartFps = { viewModel.startFpsRecording() },
                                    onOpenOverlayManager = { pushRoute(Routes.OverlayManager) },
                                )

                                RootTab.Monitor -> MonitorScreen(
                                    vm = viewModel,
                                    onOpen = { pushRoute(it.name) },
                                    onOpenOverlayManager = { pushRoute(Routes.OverlayManager) },
                                    onOpenPrivilege = { pushRoute(Routes.Privilege) },
                                )

                                RootTab.Tuning -> TuningScreen(
                                    vm = viewModel,
                                    tools = tools,
                                    onOpen = { pushRoute(it.name) },
                                    onOpenRoute = { pushRoute(it) },
                                    onOpenPrivilege = { pushRoute(Routes.Privilege) },
                                )

                                RootTab.Records -> RecordsScreen(
                                    vm = viewModel,
                                    onOpenAnalysis = { pushRoute(Routes.FpsAnalysis) },
                                )
                            }
                        }
                    }
                }
            }

            // ── 上层：二级/三级路由浮层 ─────────────────────────────
            if (route != null) {
                val density = LocalDensity.current
                // 位移基准取屏幕宽度（LocalConfiguration）：首帧就有值，不依赖布局测量
                val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
                val tuning = backState.tuning
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // 进度必须在 lambda **内部**读：绘制阶段读取，手势期间每帧失效重绘（2.8.1）
                            val p = backState.progress
                            translationX = p * screenWidthPx * tuning.translationRatio
                            val scale = 1f - p * tuning.scaleAmount
                            scaleX = scale
                            scaleY = scale
                            shape = RoundedCornerShape(tuning.cornerRadiusDp.dp * p)
                            clip = p > 0.001f
                            alpha = 1f - p * tuning.dimAmount
                        },
                ) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = c.background,
                        topBar = {
                            TopAppBar(
                                title = { AppBarTitle(Routes.title(route)) },
                                navigationIcon = {
                                    TopAppBarButtonGroup {
                                        OsTopBarButton(onClick = { popRoute() }) {
                                            Icon(CouiIcons.Outlined.Back, contentDescription = "返回", modifier = Modifier.size(22.dp))
                                        }
                                    }
                                },
                            )
                        },
                    ) { padding ->
                        CompositionLocalProvider(
                            LocalScaffoldPadding provides padding,
                            LocalHasBottomBar provides false,
                        ) {
                            AnimatedContent(
                                targetState = route,
                                transitionSpec = {
                                    if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                                    else fadeIn(osTween(false, OsMotion.STANDARD)) togetherWith fadeOut(osTween(false, OsMotion.FAST))
                                },
                                label = "routeScreen",
                            ) { key ->
                                Box(Modifier.fillMaxSize()) {
                                    RouteContent(
                                        key = key,
                                        vm = viewModel,
                                        tools = tools,
                                        push = { pushRoute(it) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OsToastHost(
                state = toastHost,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(bottom = 80.dp),
            )
        }
        }
    }
}

@Composable
private fun AppBarTitle(text: String) {
    Text(
        text = text,
        style = LocalCouiTextStyle.current,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 路由 → 页面。 */
@Composable
private fun RouteContent(
    key: String,
    vm: DeviceViewModel,
    tools: ToolsViewModel,
    push: (String) -> Unit,
) {
    val detail = OverviewDetail.entries.firstOrNull { it.name == key }
    when {
        key == Routes.Settings -> SettingsScreen(
            vm,
            onOpenSystemToggles = { push(Routes.SystemToggles) },
            onOpenPrivilege = { push(Routes.Privilege) },
            onOpenPredictiveBack = { push(Routes.PredictiveBack) },
            onOpenOverlayManager = { push(Routes.OverlayManager) },
            onOpenDiagnostics = { push(Routes.Diagnostics) },
            onOpenBootApply = { push(Routes.BootApply) },
        )
        key == Routes.PredictiveBack -> PredictiveBackScreen()
        key == Routes.OverlayManager -> OverlayManagerScreen()
        key == Routes.FpsAnalysis -> FpsAnalysisScreen(vm)
        key == Routes.SystemToggles -> SystemTogglesScreen(vm)
        key == Routes.Privilege -> PrivilegeScreen(vm, onOpenDiagnostics = { push(Routes.Diagnostics) })
        key == Routes.CpuAdvanced -> CpuAdvancedScreen(tools)
        key == Routes.ZramAdvanced -> ZramAdvancedScreen(tools)
        key == Routes.ChargeControl -> ChargeControlScreen(tools)
        key == Routes.AppManager -> AppManagerScreen(tools)
        key == Routes.Dex2Oat -> Dex2OatScreen(tools)
        key == Routes.BootApply -> BootApplyScreen(tools)
        key == Routes.Diagnostics -> DiagnosticsScreen(tools)
        detail != null -> when (detail) {
            OverviewDetail.Memory -> MemDetailScreen(vm)
            OverviewDetail.Gpu -> GpuDetailScreen(vm)
            OverviewDetail.Cpu -> CpuDetailScreen(vm)
            OverviewDetail.Process -> ProcessDetailScreen(vm)
            OverviewDetail.Sched -> PerfSchedScreen(vm)
        }
    }
}

/**
 * 一级页顶栏动作。
 *
 * 总览：仅设置（快捷操作已移入正文）；
 * 记录页的耗电会话：复制 / 删除本次记录（页面级操作放顶栏，不随列表滚走）。
 */
@Composable
private fun RootActions(
    rootTab: RootTab,
    onPowerSession: Boolean,
    powerHasRecord: Boolean,
    onCopyPowerRecord: () -> Unit,
    onClearPowerRecord: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // 3.1.0：总览的清内存 / 清交换 / 记录帧率移到页面正文的快捷操作（DESIGN.md §5.2，单手可达），
        // 顶栏只留低频的页面级动作与设置。
        if (rootTab == RootTab.Records && onPowerSession) {
            OsTopBarAction(
                icon = Icons.Rounded.ContentCopy,
                contentDescription = "复制本次耗电记录",
                enabled = powerHasRecord,
                onClick = { if (powerHasRecord) onCopyPowerRecord() },
            )
            OsTopBarAction(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = "删除本次耗电记录",
                enabled = powerHasRecord,
                onClick = { if (powerHasRecord) onClearPowerRecord() },
            )
        }
        // 设置在每个一级页都可达（2.x 只在总览可达，其余页要先切回总览）
        OsTopBarAction(
            icon = CouiIcons.Outlined.Setting,
            contentDescription = "设置",
            onClick = onOpenSettings,
        )
    }
}

/** 浮动底栏 renderer 创建失败时的普通底栏（COUI 导航反馈 + 强调色）。 */
@Composable
private fun PlainBottomBar(items: List<CouiNavigationItem>, selected: Int, onSelect: (Int) -> Unit) {
    val c = osColors()
    Row(
        Modifier
            .fillMaxWidth()
            .background(c.card)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val source = remember { MutableInteractionSource() }
            val active = index == selected
            Column(
                Modifier
                    .weight(1f)
                    .couiNavigationFeedback(c.isDark, source)
                    .clickable(source, null, role = Role.Tab) { onSelect(index) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val color = if (active) c.accent else c.text2
                Icon(if (active) item.selectedIcon else item.icon, null, Modifier.size(24.dp), tint = color)
                Text(item.title, style = com.osplus.tools.ui.theme.OsType.caption, color = color)
            }
        }
    }
}
