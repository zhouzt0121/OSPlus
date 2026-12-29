package com.osplus.tools.core.fps

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * 原始帧时间线的压缩编码（落 `frame_chunk.data`）。
 *
 * 格式 v1：`[0x01] deflate( varint(first_us) , { varint((delta_us << 1) | boundary) }* )`
 * - 时间单位 µs（present 时间戳本身是 ns，µs 足够区分 vsync）
 * - `boundary = 1` 表示这一帧与上一帧之间不连续（换层 / 缓冲溢出 / 会话起点），
 *   回放时那一段不能当作帧耗时
 *
 * 120fps 一小时 43 万帧，平均每帧约 1.5~2 字节（压缩前），压缩后通常 < 1 MB。
 */
object FrameBlobCodec {
    private const val VERSION: Byte = 1

    fun encode(presentNs: LongArray, boundary: BooleanArray): ByteArray {
        require(presentNs.size == boundary.size)
        RustCore.encodeBlob(presentNs, boundary)?.let { return it }
        val raw = ByteArrayOutputStream(presentNs.size * 2 + 16)
        var prevUs = 0L
        presentNs.forEachIndexed { i, ns ->
            val us = ns / 1000L
            if (i == 0) {
                writeVarint(raw, us)
                writeVarint(raw, if (boundary[0]) 1L else 0L)
            } else {
                val d = (us - prevUs).coerceAtLeast(0L)
                writeVarint(raw, (d shl 1) or (if (boundary[i]) 1L else 0L))
            }
            prevUs = us
        }
        val input = raw.toByteArray()
        val def = Deflater(Deflater.BEST_COMPRESSION)
        def.setInput(input); def.finish()
        val out = ByteArrayOutputStream(input.size / 2 + 16)
        out.write(VERSION.toInt())
        val buf = ByteArray(8192)
        while (!def.finished()) { val n = def.deflate(buf); out.write(buf, 0, n) }
        def.end()
        return out.toByteArray()
    }

    /** @return present 时间（ns，精度 µs）与边界标志 */
    fun decode(blob: ByteArray): Pair<LongArray, BooleanArray> {
        if (blob.isEmpty() || blob[0] != VERSION) return LongArray(0) to BooleanArray(0)
        RustCore.decodeBlob(blob)?.let { return it }
        val inf = Inflater()
        inf.setInput(blob, 1, blob.size - 1)
        val raw = ByteArrayOutputStream(blob.size * 4)
        val buf = ByteArray(8192)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            raw.write(buf, 0, n)
        }
        inf.end()
        val bytes = raw.toByteArray()
        val ts = ArrayList<Long>(); val bd = ArrayList<Boolean>()
        val pos = intArrayOf(0)
        if (bytes.isEmpty()) return LongArray(0) to BooleanArray(0)
        var us = readVarint(bytes, pos)
        ts += us * 1000L; bd += readVarint(bytes, pos) == 1L
        while (pos[0] < bytes.size) {
            val v = readVarint(bytes, pos)
            us += v ushr 1
            ts += us * 1000L; bd += (v and 1L) == 1L
        }
        return ts.toLongArray() to bd.toBooleanArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) { out.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }
        out.write(v.toInt())
    }

    private fun readVarint(b: ByteArray, pos: IntArray): Long {
        var shift = 0; var result = 0L
        while (pos[0] < b.size) {
            val x = b[pos[0]++].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) break
            shift += 7
        }
        return result
    }

    /** 由解码后的时间线还原有效帧耗时（ms），跳过边界与空闲间隔 */
    fun frameTimesMs(presentNs: LongArray, boundary: BooleanArray): FloatArray {
        RustCore.frameTimesMs(presentNs, boundary)?.let { return it }
        val out = FloatList(presentNs.size)
        for (i in 1 until presentNs.size) {
            if (boundary[i]) continue
            val d = presentNs[i] - presentNs[i - 1]
            if (d in 1..FrameMath.IDLE_GAP_NS) out.add(d / 1e6f)
        }
        return out.toArray()
    }
}
