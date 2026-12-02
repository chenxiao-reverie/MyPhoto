package com.chenxiao.myphoto.media.raw

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * RAW 嵌入预览缓存（方案书 §16.2）：内存 LruCache（字节级，避免重复解析）+ cache 目录落盘，
 * Key = sha1(path + dateModified)——文件被替换（dateModified 变）即自动失效。
 * 提取失败做负缓存，避免网格滚动时反复解析同一坏文件（R2 占位图标路径）。
 */
@Singleton
class RawPreviewCache @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val mem = LruBytesCache(MEM_MAX_BYTES)
    private val negatives: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private val dir: File
        get() = File(context.cacheDir, DIR_NAME).also { it.mkdirs() }

    fun cacheKey(path: String, dateModified: Long): String = sha1("$path|$dateModified")

    /** 内存 → 磁盘 → 提取并落盘；文件不可读/无预览返回 null（调用方降级占位） */
    suspend fun load(path: String, dateModified: Long): ByteArray? = withContext(Dispatchers.IO) {
        val key = cacheKey(path, dateModified)
        if (key in negatives) return@withContext null
        mem.get(key)?.let { return@withContext it }
        val cached = File(dir, "$key.jpg")
        if (cached.isFile && cached.length() > 0) {
            val bytes = runCatching { cached.readBytes() }.getOrNull()
            if (bytes != null) {
                mem.put(key, bytes)
                return@withContext bytes
            }
        }
        val preview = RawPreviewExtractor.extract(File(path))
        if (preview == null) {
            rememberNegative(key)
            return@withContext null
        }
        runCatching {
            trimDiskIfNeeded(preview.jpeg.size.toLong())
            val tmp = File(dir, "$key.tmp")
            tmp.writeBytes(preview.jpeg)
            if (!tmp.renameTo(cached)) {
                cached.delete()
                tmp.renameTo(cached)
            }
        }
        mem.put(key, preview.jpeg)
        preview.jpeg
    }

    /** 清空（M7 设置页「清空预览缓存」可用） */
    fun clear() {
        mem.clear()
        negatives.clear()
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    fun diskCacheBytes(): Long = runCatching {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }.getOrDefault(0L)

    private fun rememberNegative(key: String) {
        if (negatives.size >= NEGATIVE_MAX) negatives.clear()
        negatives += key
    }

    /** 磁盘配额：超过上限按 lastModified 从旧到新删除 */
    private fun trimDiskIfNeeded(incomingBytes: Long) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() } + incomingBytes
        if (total <= DISK_MAX_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= DISK_MAX_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private class LruBytesCache(private val maxBytes: Long) {
        private val map = LinkedHashMap<String, ByteArray>(32, 0.75f, true)
        private var total = 0L

        @Synchronized
        fun get(key: String): ByteArray? = map[key]

        @Synchronized
        fun put(key: String, value: ByteArray) {
            map.remove(key)?.let { total -= it.size }
            map[key] = value
            total += value.size
            val it = map.entries.iterator()
            while (total > maxBytes && it.hasNext()) {
                val e = it.next()
                total -= e.value.size
                it.remove()
            }
        }

        @Synchronized
        fun clear() {
            map.clear()
            total = 0
        }
    }

    private companion object {
        const val DIR_NAME = "raw_preview"
        const val MEM_MAX_BYTES = 16L * 1024 * 1024
        const val DISK_MAX_BYTES = 256L * 1024 * 1024
        const val NEGATIVE_MAX = 1024

        fun sha1(input: String): String {
            val md = MessageDigest.getInstance("SHA-1")
            return md.digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }
}
