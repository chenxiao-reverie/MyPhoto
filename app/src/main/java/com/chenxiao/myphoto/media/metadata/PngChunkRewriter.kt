package com.chenxiao.myphoto.media.metadata

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * PngChunkRewriter（方案书 §16.9，M7-T1）：PNG chunk 白名单过滤。
 *
 * 保留：IHDR / PLTE / IDAT / IEND / tIME / iCCP（内嵌 ICC 色彩配置——与 JPEG APP2(ICC)、
 * WebP ICCP 同口径，删除会导致显示偏色）/ 动图必需（acTL·fcTL·fdAT）；
 * 去除：tEXt / iTXt / zTXt / eXIf / sBIT 及其余未知 chunk。
 *
 * 布局规则：每个 chunk = 长度(4BE) + 类型(4ASCII) + 数据 + CRC(4BE)，共 12 字节头尾。
 * 重组时按原顺序输出保留 chunk，长度字段与 CRC 原样保留（chunk 内容未变，无需重算 CRC）。
 * 畸形防御：长度越界 / 文件头非 PNG 签名 / 缺 IEND → 抛 MalformedPngException。
 */
object PngChunkRewriter {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    private val KEEP_CHUNKS = setOf(
        "IHDR", "PLTE", "IDAT", "IEND", "tIME", "iCCP",
        "acTL", "fcTL", "fdAT"   // APNG 动图必需
    )

    class MalformedPngException(message: String) : IOException(message)

    data class Result(
        val bytes: ByteArray,
        val droppedTypes: List<String>   // 被去除的 chunk 类型（去重，按出现序，检测摘要用）
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as Result
            return bytes.contentEquals(other.bytes) && droppedTypes == other.droppedTypes
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + droppedTypes.hashCode()
    }

    fun rewrite(source: ByteArray): Result {
        if (source.size < PNG_SIGNATURE.size + 8 ||
            !source.copyOfRange(0, PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)
        ) {
            throw MalformedPngException("非 PNG 签名")
        }
        val out = ByteArrayOutputStream(source.size)
        out.write(PNG_SIGNATURE)
        val dropped = LinkedHashSet<String>()

        var pos = PNG_SIGNATURE.size.toLong()
        var sawIend = false
        var guard = 0
        while (pos + 8 <= source.size) {
            if (guard++ > MAX_CHUNKS) throw MalformedPngException("chunk 数超上限 $MAX_CHUNKS")
            val len = readIntBe(source, pos)
            if (len < 0 || pos + 12 + len > source.size) {
                throw MalformedPngException("chunk 长度 $len 越界 @$pos")
            }
            val type = String(source, (pos + 4).toInt(), 4, Charsets.US_ASCII)
            if (type in KEEP_CHUNKS) {
                // 整块原样输出（长度 + 类型 + 数据 + CRC）
                out.write(source, pos.toInt(), (12 + len).toInt())
                if (type == "IEND") sawIend = true
            } else {
                dropped += type
            }
            pos += 12 + len
        }
        if (!sawIend) throw MalformedPngException("未找到 IEND（文件截断）")
        return Result(out.toByteArray(), dropped.toList())
    }

    private fun readIntBe(b: ByteArray, off: Long): Int {
        val i = off.toInt()
        return ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or
            ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
    }

    private const val MAX_CHUNKS = 4096
}
