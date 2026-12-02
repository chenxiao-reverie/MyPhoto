package com.chenxiao.myphoto.media.live

import java.io.File
import java.io.RandomAccessFile

/**
 * live 识别结果校验（M3-T2 spike 用，解析器内部亦用它过滤 R1 场景下的错误偏移）：
 * - [looksLikeMp4]：offset 处是否为合法 MP4 起始 box（size ∈ [8, 剩余字节]，类型 ftyp，major brand 可打印）；
 * - [verify]：端到端校验 [offset, offset+length) 是否恰为文件尾部且以 ftyp 开头（级 1/2/4 的末尾倒推语义）。
 */
object MotionPhotoValidator {

    fun looksLikeMp4(file: File, offset: Long): Boolean = try {
        RandomAccessFile(file, "r").use { raf -> looksLikeMp4(raf, offset, raf.length()) }
    } catch (_: Exception) {
        false
    }

    fun looksLikeMp4(raf: RandomAccessFile, offset: Long, fileSize: Long): Boolean {
        if (offset < 0 || offset + 12 > fileSize) return false
        raf.seek(offset)
        val h = ByteArray(12)
        raf.readFully(h)
        val boxSize = ((h[0].toLong() and 0xFF) shl 24) or ((h[1].toLong() and 0xFF) shl 16) or
            ((h[2].toLong() and 0xFF) shl 8) or (h[3].toLong() and 0xFF)
        if (boxSize < 8 || boxSize > fileSize - offset) return false
        if (h[4] != 'f'.code.toByte() || h[5] != 't'.code.toByte() ||
            h[6] != 'y'.code.toByte() || h[7] != 'p'.code.toByte()
        ) return false
        for (i in 8 until 12) {
            val c = h[i].toInt() and 0xFF
            if (c < 0x20 || c > 0x7E) return false
        }
        return true
    }

    /** 末尾倒推语义校验：[offset, offset+length) 必须正好到文件尾（SEF 除外，视频后还有 SEF 尾标） */
    fun verify(file: File, info: MotionPhotoParser.LiveInfo): Boolean {
        if (!looksLikeMp4(file, info.offset)) return false
        if (info.format == com.chenxiao.myphoto.data.db.LiveFormats.SEF) return true
        return info.offset + info.length == file.length()
    }
}
