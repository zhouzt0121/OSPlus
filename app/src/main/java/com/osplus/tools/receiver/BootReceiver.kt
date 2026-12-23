package com.osplus.tools.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.osplus.tools.core.BootApply
import com.osplus.tools.core.ChargeGuard
import com.osplus.tools.core.Preferences
import com.osplus.tools.service.FpsOverlayService
import com.osplus.tools.service.MonitorOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机广播接收器。
 *
 * 1. 若用户开启过帧率悬浮窗 / 悬浮窗管理器里的监视器，恢复对应前台服务
 *    （两个服务各自独立判断，未授予悬浮窗权限时跳过）；
 * 2. 3.0.0：若开启了「开机自动套用」，在后台重放最近一次成功的调优配置；
 * 3. 3.0.0：按偏好注册充电守护（Application.onCreate 已调用一次，这里是保险）。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) return
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext

        if (Settings.canDrawOverlays(app)) {
            // 启动失败（如被系统限制）不应影响开机流程，服务内部已做异常兜底
            if (Preferences.isFpsOverlayEnabled(app)) {
                FpsOverlayService.start(app)
            }
            if (Preferences.enabledMonitors(app).isNotEmpty()) {
                MonitorOverlayService.start(app)
            }
        }

        ChargeGuard.sync(app)

        if (Preferences.bootApplyEnabled(app)) {
            // goAsync 只给约 10 秒；开机套用要等 su 就绪（最多 60 秒），
            // 因此不挂在广播生命周期上，放进进程级协程作用域，结果写入偏好由页面读取。
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { BootApply.run(app, boot = true) }
            }
        }
    }
}
