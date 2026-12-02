package com.chenxiao.myphoto.media.live

import android.content.Context
import com.chenxiao.myphoto.data.db.LiveFormats
import com.chenxiao.myphoto.data.db.MediaItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * live 视频段提取（方案书 §16.3「播放：按 offset/length 提取 MP4 → Media3 ExoPlayer」）：
 * 从 live 照片按索引记录的 [liveVideoOffset, liveVideoLength] 切出 MP4 到 cache/live_video/<sha1>.mp4，
 * Key 含 path + dateModified + offset + length，文件变动即失效。
 * FTAIL 级识别的长度是「到文件尾」，按 MP4 顶层 box 链裁掉尾部 GainMap 等非视频数据（R1）。
 * 磁盘配额超过上限按 lastModified 从旧到新清理。
 */
@Singleton
class LiveVideoExtractor @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val dir: File
        get() = File(context.cacheDir, DIR_NAME).also { it.mkdirs() }

    suspend fun extract(item: MediaItem): File? = withContext(Dispatchers.IO) {
        if (!item.isLive || item.liveVideoOffset <= 0 || item.liveVideoLength <= 0) return@withContext null
        val src = File(item.path)
        if (!src.isFile) return@withContext null
        val key = cacheKey(item)
        val out = File(dir, "$key.mp4")
        if (out.isFile && out.length() > 0) return@withContext out

        val length = resolveLength(src, item)
        if (length < 8) return@withContext null

        val tmp = File(dir, "$key.tmp")
        try {
            RandomAccessFile(src, "r").use { raf ->
                raf.seek(item.liveVideoOffset)
                FileOutputStream(tmp).use { fos ->
                    val buf = ByteArray(COPY_CHUNK)
                    var remaining = length
                    while (remaining > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        fos.write(buf, 0, n)
                        remaining -= n
                    }
                    fos.flush()
                }
            }
            if (tmp.length() < 8) {
                tmp.delete()
                return@withContext null
            }
            if (!tmp.renameTo(out)) {
                out.delete()
                if (!tmp.renameTo(out)) {
                    tmp.delete()
                    return@withContext null
                }
            }
            trimCache()
            out
        } catch (_: IOException) {
            tmp.delete()
            null
        }
    }

    fun clear() {
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun resolveLength(src: File, item: MediaItem): Long {
        val available = src.length() - item.liveVideoOffset
        if (available <= 0) return 0
        val declared = minOf(item.liveVideoLength, available)
        if (item.liveFormat == LiveFormats.FTAIL) {
            val chained = Mp4Boxes.chainLength(src, item.liveVideoOffset, item.liveVideoOffset + declared)
            if (chained != null && chained >= 8) return chained
        }
        return declared
    }

    private fun trimCache() {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_MAX_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= DISK_MAX_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun cacheKey(item: MediaItem): String {
        val md = MessageDigest.getInstance("SHA-1")
        val seed = "${item.path}|${item.dateModified}|${item.liveVideoOffset}|${item.liveVideoLength}"
        return md.digest(seed.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val DIR_NAME = "live_video"
        const val DISK_MAX_BYTES = 512L * 1024 * 1024
        const val COPY_CHUNK = 256 * 1024
    }
}
