package com.osplus.tools.ui.screen

import com.osplus.tools.ui.theme.OsSpace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.PrivilegeMode
import com.osplus.tools.core.Shell
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.CardTitle
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.PrivilegeBanner
import com.osplus.tools.ui.components.PrivilegeCapabilityCard
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.PrefGroup
import com.osplus.tools.ui.components.PrefItem
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import com.osplus.tools.ui.components.Text

/**
 * 提权管理独立页。
 *
 * ## 为什么不复用设置页
 *
 * 设置页里的提权入口是「顺带一提」——它和主题、通知、功率校准挤在同一列里，
 * 而提权其实是一个**有完整流程**的子功能：探测 → 授权 → 验证能力 → 排障。
 * 把流程塞进一张卡片的结果是：要么卡片长到看不见底，
 * 要么排障信息被砍掉，用户遇到「切了没反应」时无处可查。
 *
 * 本页把流程完整摊开，并补上设置页里没有的两块：
 * - **能力速查**：当前模式实际通过哪些能力、为什么某些不可用
 * - **探测明细**：原始探测结果，排障时直接看这一屏
 *
 * ## 注意：只剩 Root 一条通道
 *
 * 2.2.0 的 Shizuku / ADB 选择卡与配对表单已随通道一并移除。
 * 原因见 [PrivilegeMode] 的说明。
 */
@Composable
fun PrivilegeScreen(viewModel: DeviceViewModel, onOpenDiagnostics: () -> Unit = {}) {
    val c = osColors()
    val rootAvailable by viewModel.rootAvailable.collectAsStateWithLifecycle()
    val selection by viewModel.privilegeSelection.collectAsStateWithLifecycle()
    val mode by viewModel.privilegeMode.collectAsStateWithLifecycle()
    val probe by viewModel.privilegeProbe.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val message by viewModel.privilegeMessage.collectAsStateWithLifecycle()

    val suPath = remember(rootAvailable) { Shell.findSu() ?: "未找到" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.s),
    ) {
        item { PrivilegeBanner(capabilities) }

        item {
            OsCard {
                Column {
                    CardTitle("Root 授权")
                    Spacer(Modifier.height(OsSpace.xs))
                    Text(
                        text = "OSPlus 的全部控制功能（CPU 调频、进程管理、性能调度、帧率读取）" +
                            "都需要 Root 身份。请在系统 root 管理器（Magisk / KernelSU / APatch）" +
                            "中允许本应用取得 su。",
                        style = OsType.micro,
                        color = c.text3,
                    )
                    Spacer(Modifier.height(OsSpace.s))
                    ActionButton(
                        text = "请求 Root 授权",
                        onClick = { viewModel.selectPrivilegeMode(PrivilegeMode.ROOT) },
                        filled = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(OsSpace.s))
                    InfoRow("Root", value = if (rootAvailable) "已授权" else "未授权", emphasis = true)
                    InfoRow("su 路径", suPath)
                }
            }
        }

        item { PrivilegeCapabilityCard(capabilities) }

        item {
            OsCard {
                Column {
                    CardTitle("探测明细")
                    Spacer(Modifier.height(OsSpace.xs))
                    InfoRow("当前生效模式", mode?.label ?: "无", emphasis = true)
                    InfoRow("用户点选", selection?.label ?: "未选择")
                    InfoRow("Root 可用", if (rootAvailable) "是" else "否")
                    InfoRow("su 路径", suPath)
                    InfoRow("通道就绪", if (probe.rootReady) "是" else "否")
                }
            }
        }

        item {
            OsCard {
                Column {
                    CardTitle("重新探测")
                    Spacer(Modifier.height(OsSpace.xs))
                    Text(
                        text = "刚在 root 管理器里改过授权、或重新装过 Magisk 之后，" +
                            "探测结果可能已经过期，点下方按钮重新跑一次完整探测。",
                        style = OsType.micro,
                        color = c.text3,
                    )
                    Spacer(Modifier.height(OsSpace.s))
                    ActionButton(
                        text = "重新探测提权通道",
                        onClick = { viewModel.reprobePrivilege() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // DESIGN.md §5.3：提权页底部直达诊断，排障三步在同一处走完
        item {
            PrefGroup(footer = "权限通了之后，下一步看节点读不读得到、数据源采不采得到。") {
                PrefItem(
                    title = "运行诊断与自检",
                    summary = "SELinux / 节点普查、数据源自检、导出诊断日志",
                    onClick = onOpenDiagnostics,
                )
            }
        }

        if (message != null) {
            item {
                OsCard {
                    Column {
                        Text(
                            text = message.orEmpty(),
                            style = OsType.caption,
                            color = c.text1,
                        )
                        Spacer(Modifier.height(OsSpace.s))
                        ActionButton(
                            text = "知道了",
                            onClick = { viewModel.clearPrivilegeMessage() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
