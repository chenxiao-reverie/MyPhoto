package com.chenxiao.myphoto.media.live

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * MotionPhotoParser（方案书 §16.3）——小米动态照片四级识别，命中即停：
 * 1. XMP `GCamera:MotionPhoto="1"` + Container:Directory Item:Length → 末尾倒推 mp4_start = fileSize − length
 * 2. XMP `GCamera:MicroVideo:Offset` → 末尾倒推 mp4_start = fileSize − offset
 * 3. 三星 SEF 尾标（SEFH/SEFT）
 * 4. 兜底：JPEG EOI(FFD9) 后扫描 `ftyp` box
 *
 * 只读头段（256KB）+ 兜底读尾段（1MB），M1-T4 扫描期调用；
 * 偏移正确性由 M3-T2 真机 spike 验证（任务书 §8 R1 触发点）。
 */
object MotionPhotoParser {

    data class LiveInfo(
        val offset: Long,   // MP4 数据起始字节（绝对）
        val length: Long,   // MP4 数据长度
        val format: String  // LiveFormats.xxx
    )

    private val HEAD_LIMIT = 256L * 1024L
    private val TAIL_LIMIT = 1024L * 1024L
    private val LATIN1: Charset = Charset.forName("ISO-8859-1")

    private val RE_MOTION_PHOTO = Regex(
        """GCamera:MotionPhoto\s*=\s*"1"|<GCamera:MotionPhoto>\s*1\s*</GCamera:MotionPhoto>"""
    )
    private val RE_CONTAINER_ITEM_LENGTH = Regex("""Container:Item[^>]*Item:Length\s*=\s*"(\d+)"""")
    // MicroVideo:Offset 兼容属性与元素两种 XMP 形式（Google 原始格式为元素形式）
    private val RE_MICRO_VIDEO_OFFSET = Regex(
        """GCamera:MicroVideo:Offset\s*=\s*"(\d+)"|<GCamera:MicroVideoOffset>\s*(\d+)\s*</GCamera:MicroVideoOffset>"""
    )
    private val RE_MICRO_VIDEO_PRESENT = Regex("""GCamera:MicroVideo(Version|Offset)""")

    /** 四级识别入口；非 live / 解析失败返回 null（UI 降级为普通静帧，方案书 §6）。 */
    fun parse(file: File): LiveInfo? {
        if (!file.isFile) return null
        // ---- 级 1 + 级 2：头段 XMP ----
        val head = readHead(file) ?: return null
        if (head.contains("GCamera:MotionPhoto") || head.contains("GContainer:Directory")) {
            val containerHit = RE_MOTION_PHOTO.containsMatchIn(head) ||
                head.contains("Container:Directory")
            if (containerHit) {
                val length = RE_CONTAINER_ITEM_LENGTH.find(head)?.groupValues?.get(1)?.toLongOrNull()
                if (length != null && length in 1 until file.length()) {
                    return LiveInfo(
                        offset = file.length() - length,
                        length = length,
                        format = com.chenxiao.myphoto.data.db.LiveFormats.GCAMERA_CONTAINER
                    )
                }
            }
        }
        if (RE_MICRO_VIDEO_PRESENT.containsMatchIn(head)) {
            val offsetFromTail = RE_MICRO_VIDEO_OFFSET.find(head)
                ?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
                ?.toLongOrNull()
            if (offsetFromTail != null && offsetFromTail in 1 until file.length()) {
                return LiveInfo(
                    offset = file.length() - offsetFromTail,
                    length = offsetFromTail,
                    format = com.chenxiao.myphoto.data.db.LiveFormats.MICROVIDEO
                )
            }
        }
        // ---- 级 3 + 级 4：尾段 ----
        val tail = readTail(file) ?: return null
        parseSef(tail, file.length())?.let { return it }
        return parseFtail(tail, file.length())
    }

    // ---------- 级 3：SEF ----------
    private fun parseSef(tail: String, fileSize: Long): LiveInfo? {
        val sefh = tail.indexOf("SEFH")
        if (sefh < 0) return null
        // SEFH 标记后 4 字节（小端 u32）为视频数据长度
        if (sefh + 8 > tail.length) return null
        val len = (tail[sefh + 4].code and 0xFF) or
            ((tail[sefh + 5].code and 0xFF) shl 8) or
            ((tail[sefh + 6].code and 0xFF) shl 16) or
            ((tail[sefh + 7].code and 0xFF) shl 24)
        // SEFH 相对尾段起点的绝对位置
        val sefhAbs = fileSize - tail.length + sefh
        if (len in 1..sefhAbs) {   // 视频起点 = sefhAbs - len ≥ 0 均合法（含贴文件头）
            return LiveInfo(
                offset = sefhAbs - len,
                length = len.toLong(),
                format = com.chenxiao.myphoto.data.db.LiveFormats.SEF
            )
        }
        return null
    }

    // ---------- 级 4：FFD9 后 ftyp ----------
    private fun parseFtail(tail: String, fileSize: Long): LiveInfo? {
        val ftyp = tail.indexOf("ftyp")
        if (ftyp < 4) return null
        // ftyp box 前 4 字节为 box size；mp4 数据从 box 头开始
        val mp4Start = fileSize - tail.length + ftyp - 4
        if (mp4Start <= 0) return null
        val length = fileSize - mp4Start
        if (length < 8) return null
        return LiveInfo(offset = mp4Start, length = length, format = com.chenxiao.myphoto.data.db.LiveFormats.FTAIL)
    }

    private fun readHead(file: File): String? = try {
        RandomAccessFile(file, "r").use { raf ->
            val len = minOf(HEAD_LIMIT, raf.length())
            if (len <= 0) return null
            val buf = ByteArray(len.toInt())
            raf.readFully(buf)
            String(buf, LATIN1)
        }
    } catch (_: Exception) {
        null
    }

    private fun readTail(file: File): String? = try {
        RandomAccessFile(file, "r").use { raf ->
            val size = raf.length()
            val len = minOf(TAIL_LIMIT, size)
            if (len <= 0) return null
            raf.seek(size - len)
            val buf = ByteArray(len.toInt())
            raf.readFully(buf)
            String(buf, LATIN1)
        }
    } catch (_: Exception) {
        null
    }
}
