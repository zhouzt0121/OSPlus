package com.osplus.tools.core

/**
 * 帧率库的表结构与迁移脚本（纯 SQL，不依赖 Android，单测里用 sqlite-jdbc 实跑）。
 *
 * ## 版本
 *
 * - **v1**（2.6 ~ 3.0.0）：`session` + `history` 双表。
 * - **v2**（FPS v2）：
 *   - `session` 加：数据源、刷新率、图层、逐帧汇总（帧数 / 平均 / 1%·0.1% Low / P50·90·95·99 /
 *     最大帧耗时 / 三档卡顿 / 丢帧 / 卡顿率 / 帧率标准差）、`schema`（1 = 老会话，没有逐帧数据）
 *   - `history` 加：`total_frames`（v1 漏存，导致历史会话的卡顿率恒为 0）、来源、前台包、
 *     刷新率、细微卡顿、丢帧、卡顿率、帧耗时 P50/90/95/99
 *   - 新表 `frame_chunk`：原始帧时间线的压缩分块（约 10 s 一块，杀进程最多丢最后一块）
 *
 * 迁移只做 `ALTER TABLE … ADD COLUMN` 与 `CREATE TABLE`，**不删、不改任何老数据**。
 */
object FpsSchema {

    const val VERSION = 2

    // 列清单必须在 CREATE_V2 之前初始化（object 属性按声明顺序初始化）
    private val SESSION_V2_COLUMNS = listOf(
        "schema" to "INTEGER default(1)",
        "source" to "text",
        "refresh_hz" to "REAL default(-1)",
        "layer" to "text",
        "frame_count" to "INTEGER default(0)",
        "avg_fps" to "REAL default(0)",
        "fps_std" to "REAL default(0)",
        "low1_fps" to "REAL default(0)",
        "low01_fps" to "REAL default(0)",
        "avg_frame_ms" to "REAL default(0)",
        "ft_p50" to "REAL default(0)",
        "ft_p90" to "REAL default(0)",
        "ft_p95" to "REAL default(0)",
        "ft_p99" to "REAL default(0)",
        "ft_max" to "REAL default(0)",
        "small_jank" to "INTEGER default(0)",
        "jank" to "INTEGER default(0)",
        "big_jank" to "INTEGER default(0)",
        "dropped" to "INTEGER default(0)",
        "stutter_pct" to "REAL default(0)",
        "per_frame" to "INTEGER default(0)",
    )

    private val HISTORY_V2_COLUMNS = listOf(
        "total_frames" to "INTEGER default(0)",
        "source" to "text",
        "pkg" to "text",
        "refresh_hz" to "REAL default(-1)",
        "small_jank" to "INTEGER default(0)",
        "dropped" to "INTEGER default(0)",
        "stutter_pct" to "REAL default(0)",
        "ft_p50" to "REAL default(0)",
        "ft_p90" to "REAL default(0)",
        "ft_p95" to "REAL default(0)",
        "ft_p99" to "REAL default(0)",
    )


    val CREATE_V2: List<String> = listOf(
        """
        create table session(
          id INTEGER primary key,
          package_name text,
          label text,
          time_begin INTEGER default(-1),
          time_end INTEGER default(-1),
          sample_count INTEGER default(0),
          ${SESSION_V2_COLUMNS.joinToString(",\n  ") { "${it.first} ${it.second}" }}
        )
        """.trimIndent(),
        """
        create table history(
          id INTEGER primary key AUTOINCREMENT,
          time INTEGER,
          session INTEGER,
          fps REAL,
          fps_sys REAL,
          jank INTEGER,
          big_jank INTEGER,
          avg_frame_ms REAL,
          max_frame_ms REAL,
          cpu_load REAL,
          gpu_mhz INTEGER,
          gpu_load INTEGER,
          mem_percent REAL,
          power_mw REAL,
          battery_temp_c REAL,
          core_loads text,
          core_freqs_khz text,
          ${HISTORY_V2_COLUMNS.joinToString(",\n  ") { "${it.first} ${it.second}" }}
        )
        """.trimIndent(),
        "create index idx_history_session on history(session)",
        CREATE_FRAME_CHUNK,
        CREATE_FRAME_CHUNK_INDEX,
    )

    /** v1 的建表语句（只给迁移测试用：先按 v1 建库写数据，再跑迁移） */
    val CREATE_V1: List<String> = listOf(
        """
        create table session(
          id INTEGER primary key, package_name text, label text,
          time_begin INTEGER default(-1), time_end INTEGER default(-1), sample_count INTEGER default(0)
        )
        """.trimIndent(),
        """
        create table history(
          id INTEGER primary key AUTOINCREMENT, time INTEGER, session INTEGER, fps REAL, fps_sys REAL,
          jank INTEGER, big_jank INTEGER, avg_frame_ms REAL, max_frame_ms REAL, cpu_load REAL,
          gpu_mhz INTEGER, gpu_load INTEGER, mem_percent REAL, power_mw REAL, battery_temp_c REAL,
          core_loads text, core_freqs_khz text
        )
        """.trimIndent(),
        "create index idx_history_session on history(session)",
    )

    /** 按版本号逐级迁移；返回要依次执行的语句 */
    fun migrations(oldVersion: Int, newVersion: Int): List<String> {
        val out = ArrayList<String>()
        if (oldVersion < 2 && newVersion >= 2) {
            SESSION_V2_COLUMNS.forEach { (c, t) -> out += "alter table session add column $c $t" }
            HISTORY_V2_COLUMNS.forEach { (c, t) -> out += "alter table history add column $c $t" }
            out += CREATE_FRAME_CHUNK
            out += CREATE_FRAME_CHUNK_INDEX
        }
        return out
    }

    private const val CREATE_FRAME_CHUNK =
        "create table if not exists frame_chunk(id INTEGER primary key AUTOINCREMENT, session INTEGER, " +
            "first_ns INTEGER, frame_count INTEGER, data BLOB)"
    private const val CREATE_FRAME_CHUNK_INDEX =
        "create index if not exists idx_frame_chunk_session on frame_chunk(session)"
}
