package com.osplus.tools.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * **常驻** root shell（FPS v2 采样专用）。
 *
 * ## 为什么要它
 *
 * [Shell.run] 每次都 `su -c`，而且 [RootBackend.isAvailable] 在每次 `run` 前**再起一个**
 * `su -c id -u` 做可用性判断——帧率采样 2 次/秒就是每秒 4 个 su 进程（fork + exec + KernelSU
 * 鉴权），这本身就会抢 CPU、污染被测游戏的帧率。这里开一个 `su` 进程常驻，
 * 每轮把整段脚本写进 stdin，用唯一结束标记切分输出。
 *
 * ## 沿用 README 的两条铁律
 *
 * 1. **必须有超时**：读输出用 `poll(剩余时间)`，超时即 `destroyForcibly()` 并丢弃会话，
 *    下一轮自动重建——最坏只丢一轮读数，采样循环不会被挂死。
 * 2. **读流不能抛到调用方**：stdout 由独立守护线程读进队列，线程自己吞异常；
 *    stderr 合并进 stdout（`redirectErrorStream`），不存在两个管道互相写满死锁的问题。
 *
 * 只在帧率采样开启后才会拉起（KernelSU 首次可能弹授权框，不能放在开机路径上）。
 */
object RootShellSession {

    private const val END = "__OSPLUS_END__"
    private val EOF = Any()

    private val mutex = Mutex()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var queue: LinkedBlockingQueue<Any>? = null
    private val seq = AtomicLong(0)

    /** 连续失败次数；达到上限后本进程内不再尝试常驻会话，调用方退回 [Shell.run] */
    @Volatile
    private var failures = 0
    private const val MAX_FAILURES = 3

    val usable: Boolean get() = failures < MAX_FAILURES

    /**
     * 在常驻 shell 里执行一段脚本。
     *
     * @return 输出（stdout+stderr 合并）；会话不可用或超时返回 `success=false`
     */
    suspend fun exec(script: String, timeoutMs: Long = Shell.COMMAND_TIMEOUT_MS): CommandResult =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!usable) return@withLock CommandResult(false, "", "常驻 shell 已停用")
                val q = ensureStarted() ?: run {
                    failures++
                    return@withLock CommandResult(false, "", "常驻 shell 启动失败")
                }
                val id = seq.incrementAndGet()
                val marker = "$END$id"
                val ok = runCatching {
                    writer!!.apply {
                        write(script)
                        write("\necho \"\"; echo \"$marker:\$?\"\n")
                        flush()
                    }
                }.isSuccess
                if (!ok) { kill(); failures++; return@withLock CommandResult(false, "", "写入常驻 shell 失败") }

                val sb = StringBuilder()
                val deadline = System.nanoTime() + timeoutMs * 1_000_000L
                var result: CommandResult? = null
                while (result == null) {
                    val left = deadline - System.nanoTime()
                    if (left <= 0) {
                        kill(); failures++
                        result = CommandResult(false, "", "常驻 shell 超时（${timeoutMs}ms），已重建", -1)
                        break
                    }
                    val item = q.poll(left, TimeUnit.NANOSECONDS) ?: continue
                    if (item === EOF) {
                        kill(); failures++
                        result = CommandResult(false, sb.toString(), "常驻 shell 已退出", -1)
                        break
                    }
                    val line = item as String
                    if (line.startsWith(marker)) {
                        failures = 0
                        val code = line.substringAfter("$marker:").trim().toIntOrNull() ?: -1
                        result = CommandResult(true, sb.toString().trimEnd(), "", code)
                    } else {
                        sb.append(line).append('\n')
                    }
                }
                result!!
            }
        }

    private fun ensureStarted(): LinkedBlockingQueue<Any>? {
        process?.let { p -> if (p.isAlive) return queue }
        kill()
        return runCatching {
            val su = Shell.findSu() ?: "su"
            val p = ProcessBuilder(su).redirectErrorStream(true).start()
            val q = LinkedBlockingQueue<Any>()
            val t = Thread({
                runCatching {
                    p.inputStream.bufferedReader().useLines { lines -> lines.forEach { q.put(it) } }
                }
                q.put(EOF)
            }, "osplus-rootshell-reader")
            t.isDaemon = true
            t.start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream))
            queue = q
            q
        }.getOrNull()
    }

    private fun kill() {
        runCatching { writer?.close() }
        runCatching { process?.destroyForcibly() }
        process = null
        writer = null
        queue = null
    }

    /** 采样停止时释放 su 进程 */
    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { writer?.apply { write("exit\n"); flush() } }
            kill()
        }
    }

    /** 切换提权通道 / 重新授权后调用，允许再次尝试常驻会话 */
    fun resetFailures() { failures = 0 }
}
