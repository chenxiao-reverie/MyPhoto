package com.chenxiao.myphoto.media.live

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * MP4 顶层 box 链遍历（纯读取）：从 [start] 起逐个解析 size/type，
 * 用于把级 4（FTAIL）识别出的「到文件尾」范围裁成真正的 MP4 长度——
 * 小米 UltraHDR 动态照片尾部可能跟有 GainMap JPEG（R1），不属于视频。
 */
object Mp4Boxes {

    /** 返回 [start, limit) 内连续合法顶层 box 的总长度；首个 box 不合法返回 null */
    fun chainLength(file: File, start: Long, limit: Long): Long? = try {
        RandomAccessFile(file, "r").use { raf -> chainLength(raf, start, limit) }
    } catch (_: IOException) {
        null
    }

    fun chainLength(raf: RandomAccessFile, start: Long, limit: Long): Long? {
        if (start < 0 || limit > raf.length() || start + 8 > limit) return null
        var pos = start
        var boxes = 0
        while (pos + 8 <= limit && boxes < MAX_BOXES) {
            raf.seek(pos)
            val h = ByteArray(8)
            raf.readFully(h)
            var size = be32(h, 0)
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            var headerLen = 8L
            if (size == 1L) {                       // 64 位 largesize
                if (pos + 16 > limit) return null
                val ext = ByteArray(8)
                raf.readFully(ext)
                size = be64(ext, 0)
                headerLen = 16
            } else if (size == 0L) {                // 到 limit 为止
                return limit - start
            }
            if (size < headerLen || pos + size > limit) break
            if (!isValidType(type)) break
            pos += size
            boxes++
        }
        return if (boxes > 0) pos - start else null
    }

    private fun isValidType(type: String): Boolean =
        type.length == 4 && type.all { (it.code in 0x20..0x7E) && (it.isLetterOrDigit() || it == ' ') }

    private fun be32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    private fun be64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private const val MAX_BOXES = 4096
}
