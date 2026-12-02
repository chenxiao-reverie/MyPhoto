package com.chenxiao.myphoto.media.metadata

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * WebpChunkRewriter（方案书 §16.9，M7-T1）：WebP RIFF chunk 白名单过滤。
 *
 * 保留：VP8 / VP8L / VP8X / ALPH / ICCP（色彩）；
 * 去除：EXIF / XMP chunk 及其余未知 chunk。
 *
 * RIFF 布局："RIFF" + 文件总长(4LE) + "WEBP" + chunk 序列；
 * 每个 chunk = 类型(4ASCII) + 长度(4LE) + 数据（奇数长度补 1 字节 padding）。
 * 重组：RIFF 头原样，chunk 按白名单过滤顺序输出，**重算 RIFF 总长**（= 4 + 各 chunk 8+data+pad 之和）。
 * 畸形防御：非 RIFF/WEBP 头、长度越界、缺 VP8/VP8L/VP8X 任一图像数据 chunk → 抛 MalformedWebpException。
 */
object WebpChunkRewriter {

    class MalformedWebpException(message: String) : IOException(message)

    data class Result(
        val bytes: ByteArray,
        val droppedTypes: List<String>
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as Result
            return bytes.contentEquals(other.bytes) && droppedTypes == other.droppedTypes
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + droppedTypes.hashCode()
    }

    private val KEEP_CHUNKS = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ICCP")

    fun rewrite(source: ByteArray): Result {
        if (source.size < 12) throw MalformedWebpException("文件过小")
        if (String(source, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(source, 8, 4, Charsets.US_ASCII) != "WEBP"
        ) {
            throw MalformedWebpException("非 RIFF/WEBP 头")
        }
        val out = ByteArrayOutputStream(source.size)   // 只装保留 chunk 序列（不含 RIFF/WEBP 头）

        val dropped = LinkedHashSet<String>()
        var pos = 12L
        var sawImageChunk = false
        var guard = 0
        while (pos + 8 <= source.size) {
            if (guard++ > MAX_CHUNKS) throw MalformedWebpException("chunk 数超上限 $MAX_CHUNKS")
            val type = String(source, pos.toInt(), 4, Charsets.US_ASCII)
            val len = readIntLe(source, pos + 4)
            if (len < 0 || pos + 8 + len > source.size) {
                throw MalformedWebpException("chunk $type 长度 $len 越界 @$pos")
            }
            val pad = (len % 2L).toInt()            // 奇数长度补 1 字节
            if (type in KEEP_CHUNKS) {
                out.write(source, pos.toInt(), (8 + len + pad).toInt())
                if (type == "VP8 " || type == "VP8L" || type == "VP8X") sawImageChunk = true
            } else {
                dropped += type
            }
            pos += 8 + len + pad
        }
        if (!sawImageChunk) throw MalformedWebpException("无 VP8/VP8L/VP8X 图像数据 chunk")

        // 回填 RIFF 总长（= 文件大小 - 8）：先写 body 后拼头，避免多次复制
        val body = out.toByteArray()          // 保留 chunk 序列
        val riffLen = 4 + body.size           // "WEBP" 4 字节 + body
        val result = ByteArrayOutputStream(12 + body.size)
        result.write(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()))
        result.write(intLeBytes(riffLen))
        result.write(byteArrayOf('W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()))
        result.write(body)
        return Result(result.toByteArray(), dropped.toList())
    }

    private fun intLeBytes(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), (v shr 8 and 0xFF).toByte(),
        (v shr 16 and 0xFF).toByte(), (v shr 24 and 0xFF).toByte()
    )

    private fun readIntLe(b: ByteArray, off: Long): Int {
        val i = off.toInt()
        return (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or ((b[i + 3].toInt() and 0xFF) shl 24)
    }

    private const val MAX_CHUNKS = 4096
}
