package com.chenxiao.myphoto.media.live

import com.chenxiao.myphoto.data.db.LiveFormats
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * MotionPhotoParser（方案书 §16.3）——小米动态照片四级识别，命中即停：
 * 1. XMP `GCamera:MotionPhoto="1"` + Container:Directory → 取 Mime 以 "video/" 开头（或 Semantic=MotionPhoto）Item 的
 *    Item:Length，`mp4_start = fileSize − length`（末尾倒推，R1）；
 * 2. XMP `GCamera:MicroVideoOffset` → `mp4_start = fileSize − offset`；
 * 3. 三星 SEF 尾标（SEFH 后 4 字节小端 = 视频长度，视频位于 SEFH 之前）；
 * 4. 兜底：从文件尾向前分窗扫描 `ftyp` box（MP4 起点），不再受 1MB 尾段限制。
 *
 * 级 1–3 的结果都做 `looksLikeMp4` 校验：若尾部被 UltraHDR GainMap 等段占据（R1），
 * 末尾倒推偏移落不到 ftyp box 上 → 不采纳、继续降级，级 4 从尾部反向找到真正的 MP4 起点。
 * 只读头段（256KB）；M1-T4 扫描期调用，偏移正确性由 M3-T2 真机 spike 验证（LiveSamplesSpikeTest）。
 */
object MotionPhotoParser {

    data class LiveInfo(
        val offset: Long,   // MP4 数据起始字节（绝对）
        val length: Long,   // MP4 数据长度
        val format: String  // LiveFormats.xxx
    )

    private const val HEAD_LIMIT = 256L * 1024L
    private const val SEF_TAIL_LIMIT = 1024L * 1024L
    private const val FTYP_SCAN_STEP = 4 * 1024 * 1024
    private const val FTYP_SCAN_MAX = 128L * 1024L * 1024

    private val LATIN1: Charset = Charset.forName("ISO-8859-1")

    private val RE_MOTION_PHOTO_ON = Regex(
        """GCamera:MotionPhoto\s*=\s*"1"|<GCamera:MotionPhoto>\s*1\s*</GCamera:MotionPhoto>"""
    )
    private val RE_CONTAINER_ITEM = Regex("""<Container:Item\b([^>]*)>""")
    private val RE_ATTR_MIME = Regex("""Item:Mime\s*=\s*"([^"]*)"""")
    private val RE_ATTR_SEMANTIC = Regex("""Item:Semantic\s*=\s*"([^"]*)"""")
    private val RE_ATTR_LENGTH = Regex("""Item:Length\s*=\s*"(\d+)"""")
    private val RE_ATTR_PADDING = Regex("""Item:Padding\s*=\s*"(\d+)"""")
    // MicroVideoOffset 兼容：属性 / 元素两种 XMP 形式，以及带冒号的旧写法 GCamera:MicroVideo:Offset
    private val RE_MICRO_VIDEO_OFFSET = Regex(
        """GCamera:MicroVideo(?:Offset|:Offset)\s*=\s*"(\d+)"""" +
            """|<GCamera:MicroVideo(?:Offset|:Offset)>\s*(\d+)\s*</GCamera:MicroVideo(?:Offset|:Offset)>"""
    )

    /** 四级识别入口；非 live / 解析失败返回 null（UI 降级为普通静帧，方案书 §6）。 */
    fun parse(file: File): LiveInfo? {
        if (!file.isFile) return null
        val size = file.length()
        if (size < 16) return null
        val head = readHead(file) ?: return null
        parseGCameraContainer(head, file, size)?.let { return it }
        parseMicroVideo(head, file, size)?.let { return it }
        parseSef(file)?.let { return it }
        return parseFtail(file)
    }

    // ---------- 级 1：GCamera MotionPhoto Container ----------

    private fun parseGCameraContainer(head: String, file: File, size: Long): LiveInfo? {
        if (!RE_MOTION_PHOTO_ON.containsMatchIn(head) || !head.contains("Container:Item")) return null
        val items = RE_CONTAINER_ITEM.findAll(head).map { it.groupValues[1] }.toList()
        if (items.isEmpty()) return null

        // 优先 Mime=video/*，其次 Semantic=MotionPhoto；都没有时仅当「恰有一个 Item 带 Length」才采纳
        val videoItem = items.firstOrNull {
            RE_ATTR_MIME.find(it)?.groupValues?.get(1)?.startsWith("video/", ignoreCase = true) == true
        } ?: items.firstOrNull {
            RE_ATTR_SEMANTIC.find(it)?.groupValues?.get(1)?.equals("MotionPhoto", ignoreCase = true) == true
        } ?: items.filter { RE_ATTR_LENGTH.containsMatchIn(it) }.singleOrNull()
            ?: return null
        val length = RE_ATTR_LENGTH.find(videoItem)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        if (length !in 1 until size) return null
        // Item:Padding（小米 MVIMG 实测带 Padding="0"）：视频后若有填充字节，起点再前移
        val padding = RE_ATTR_PADDING.find(videoItem)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val offset = size - length - padding
        if (offset < 0 || !MotionPhotoValidator.looksLikeMp4(file, offset)) return null
        return LiveInfo(offset, length, LiveFormats.GCAMERA_CONTAINER)
    }

    // ---------- 级 2：MicroVideoOffset ----------

    private fun parseMicroVideo(head: String, file: File, size: Long): LiveInfo? {
        if (!head.contains("GCamera:MicroVideo")) return null
        val m = RE_MICRO_VIDEO_OFFSET.find(head) ?: return null
        val offsetFromTail = m.groupValues[1].ifEmpty { m.groupValues[2] }.toLongOrNull() ?: return null
        if (offsetFromTail !in 1 until size) return null
        val offset = size - offsetFromTail
        if (!MotionPhotoValidator.looksLikeMp4(file, offset)) return null
        return LiveInfo(offset, offsetFromTail, LiveFormats.MICROVIDEO)
    }

    // ---------- 级 3：三星 SEF ----------

    private fun parseSef(file: File): LiveInfo? {
        val tail = readTail(file, SEF_TAIL_LIMIT) ?: return null
        val tailStart = file.length() - tail.length
        var idx = tail.lastIndexOf("SEFH")
        while (idx >= 0) {
            if (idx + 8 <= tail.length) {
                val len = le32(tail, idx + 4)
                val sefhAbs = tailStart + idx
                if (len in 1..sefhAbs) {
                    val offset = sefhAbs - len
                    if (MotionPhotoValidator.looksLikeMp4(file, offset)) {
                        return LiveInfo(offset, len, LiveFormats.SEF)
                    }
                }
            }
            idx = tail.lastIndexOf("SEFH", idx - 1)
        }
        return null
    }

    private fun le32(s: String, i: Int): Long =
        (s[i].code and 0xFF).toLong() or
            ((s[i + 1].code and 0xFF).toLong() shl 8) or
            ((s[i + 2].code and 0xFF).toLong() shl 16) or
            ((s[i + 3].code and 0xFF).toLong() shl 24)

    // ---------- 级 4：从尾部反向扫描 ftyp box ----------

    private fun parseFtail(file: File): LiveInfo? {
        val size = file.length()
        if (size < 16) return null
        val window = ByteArray(FTYP_SCAN_STEP)
        var end = size
        var scanned = 0L
        try {
            RandomAccessFile(file, "r").use { raf ->
                while (end > 12 && scanned < FTYP_SCAN_MAX) {
                    val start = (end - window.size).coerceAtLeast(0)
                    val n = (end - start).toInt()
                    raf.seek(start)
                    raf.readFully(window, 0, n)
                    scanned += n
                    var i = n - 8   // 需要前 4 字节 box size
                    while (i >= 0) {
                        if (window[i + 4] == 'f'.code.toByte() && window[i + 5] == 't'.code.toByte() &&
                            window[i + 6] == 'y'.code.toByte() && window[i + 7] == 'p'.code.toByte()
                        ) {
                            val abs = start + i
                            if (MotionPhotoValidator.looksLikeMp4(raf, abs, size)) {
                                val length = size - abs
                                if (length >= 8) return LiveInfo(abs, length, LiveFormats.FTAIL)
                            }
                        }
                        i--
                    }
                    if (start == 0L) break
                    end = start + 8   // 窗口重叠，避免跨界漏检
                }
            }
        } catch (_: Exception) {
            return null
        }
        return null
    }

    // ---------- 读取 ----------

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

    private fun readTail(file: File, limit: Long): String? = try {
        RandomAccessFile(file, "r").use { raf ->
            val size = raf.length()
            val len = minOf(limit, size)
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
