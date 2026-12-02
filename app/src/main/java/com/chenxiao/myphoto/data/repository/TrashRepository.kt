package com.chenxiao.myphoto.data.repository

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 自建回收站数据出口（方案书 §16.5，D2）。
 * - 移入（M2-T3）：同卷 rename 进 trash 目录 + DB 标记 trashed=1 / originalPath；
 * - 恢复 / 彻底删除 / 清空（M4-T1）：恢复 = rename 回原路径（占用则加「(恢复)」后缀），
 *   彻底删除 = File.delete + 删行；
 * - 保留期与到期清理由 TrashRetention（M4-T2）负责，复用本类 deleteForever。
 * 目录（M7 附带迁移，2026-12-02 裁决）：/storage/emulated/0/MyPhoto/.trash/
 *   （含 .nomedia；卸载应用不丢文件；扫描器对「.」开头目录 SKIP_SUBTREE，不会重新入库 → R4 仍成立）。
 * 旧目录 Android/media/<包名>/trash/ 由 migrateLegacyTrash() 首次启动时 rename 迁移。
 * 所有批量操作单项失败不中断，返回首条失败原因供 Snackbar「{原因}」。
 */
@Singleton
class TrashRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaDao: MediaDao
) {
    data class MoveResult(val moved: Int, val failed: Int, val error: String? = null)

    /** 恢复 / 彻底删除等批量操作结果：done 成功数、failed 失败数、error 首条失败原因 */
    data class OpResult(val done: Int, val failed: Int, val error: String? = null)

    /** M7 附带迁移结果：moved 成功数、failed 失败数 */
    data class MigrateResult(val moved: Int, val failed: Int)

    private val packageName = "com.chenxiao.myphoto"

    /** 新回收站目录（v0.7.0 起）：/storage/emulated/0/MyPhoto/.trash/（卸载应用不丢文件） */
    fun trashDir(): File =
        File(Environment.getExternalStorageDirectory(), "MyPhoto/.trash")

    /** 旧回收站目录（≤v0.6.0）：Android/media/<包名>/trash/（卸载应用即删除） */
    fun legacyTrashDir(): File =
        File(Environment.getExternalStorageDirectory(), "Android/media/$packageName/trash")

    fun observeTrashed(): Flow<List<MediaItem>> = mediaDao.observeTrashed()

    suspend fun getTrashed(): List<MediaItem> = mediaDao.getTrashed()

    /** 回收站目录：确保存在并含 .nomedia（系统媒体库不索引，R4） */
    private fun ensureTrashDir(): File {
        val dir = trashDir()
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建回收站目录")
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
        return dir
    }

    /**
     * M7 附带项：旧目录 → 新目录迁移（首次启动执行一次）。
     * 逐文件 rename（同卷原子移动）；新目录已存在同名文件 → 加时间戳后缀，绝不覆盖。
     * 迁移后更新 DB 行 path/parentDir（回收站行 trashed=1），失败单项不中断。
     * 旧目录清空后删除（有残留则保留现场）；重复调用安全（旧目录不存在即无操作）。
     */
    suspend fun migrateLegacyTrash(): MigrateResult {
        val legacy = legacyTrashDir()
        if (!legacy.exists() || !legacy.isDirectory) return MigrateResult(0, 0)
        val legacyFiles = legacy.listFiles { f -> f.isFile } ?: emptyArray()
        if (legacyFiles.isEmpty()) {
            legacy.deleteRecursively()
            return MigrateResult(0, 0)
        }
        val dir = ensureTrashDir()
        var moved = 0
        var failed = 0
        for (file in legacyFiles) {
            try {
                val target = uniqueTargetIn(dir, file.name)
                Files.move(file.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                // 更新回收站行：path/parentDir 指向新位置
                val rows = mediaDao.getTrashed().filter { it.path == file.path }
                if (rows.isNotEmpty()) {
                    mediaDao.updateAll(rows.map { it.copy(path = target.path, parentDir = dir.path) })
                }
                moved++
            } catch (e: Exception) {
                failed++
            }
        }
        // 旧目录清空后删除（只删空目录；有残留说明 rename 失败，保留现场）
        val remaining = legacy.listFiles()?.isEmpty() ?: true
        if (remaining) legacy.deleteRecursively()
        return MigrateResult(moved, failed)
    }

    /** 新目录内唯一目标名：同名冲突加时间戳，绝不覆盖 */
    private fun uniqueTargetIn(dir: File, fileName: String): File {
        val direct = File(dir, fileName)
        if (!direct.exists()) return direct
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext == fileName) {
            File(dir, "${base}_${System.currentTimeMillis()}")
        } else {
            File(dir, "${base}_${System.currentTimeMillis()}.$ext")
        }
    }

    /**
     * 批量移入回收站。单项失败不中断（UI 规格 §6：Snackbar danger「无法移入回收站：{原因}」）。
     * 同名冲突以 id 前缀区分，绝不覆盖已有文件。
     */
    suspend fun moveToTrash(ids: List<Long>): MoveResult {
        val items = mediaDao.getByIds(ids).filter { !it.trashed }
        if (items.isEmpty()) return MoveResult(0, 0)

        var moved = 0
        var failed = 0
        var firstError: String? = null

        items.forEach { item ->
            val source = File(item.path)
            try {
                if (!source.exists()) throw IOException("文件不存在")
                val dir = ensureTrashDir()
                val target = uniqueTarget(dir, item)
                // 同卷 rename：原子且不复制数据（R4 已知代价：系统相册不可见）
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                mediaDao.updateAll(
                    listOf(
                        item.copy(
                            path = target.path,
                            parentDir = dir.path,
                            trashed = true,
                            trashedAt = System.currentTimeMillis(),
                            originalPath = item.path
                        )
                    )
                )
                notifyMediaStore(item.path) // 原路径已无文件 → 系统媒体库清掉陈旧条目
                moved += 1
            } catch (e: Exception) {
                failed += 1
                if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
            }
        }
        return MoveResult(moved, failed, firstError)
    }

    /**
     * 批量恢复（M4-T1）：rename 回 originalPath；原路径已被占用 → 同目录「文件名(恢复).ext」，
     * 再冲突加时间戳，绝不覆盖。恢复后行回 trashed=0 并清空 originalPath / trashedAt。
     */
    suspend fun restore(ids: List<Long>): OpResult {
        val items = mediaDao.getByIds(ids).filter { it.trashed }
        return batch(items) { item -> restoreOne(item) }
    }

    private suspend fun restoreOne(item: MediaItem) {
        val original = item.originalPath ?: throw IOException("缺少原路径")
        val source = File(item.path)
        if (!source.exists()) throw IOException("回收站文件不存在")
        val originalFile = File(original)
        val dir = originalFile.parentFile ?: throw IOException("原目录不可用")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("原目录不可用")
        val target = restoreTarget(originalFile)
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        mediaDao.updateAll(
            listOf(
                item.copy(
                    path = target.path,
                    parentDir = dir.path,
                    fileName = target.name,
                    trashed = false,
                    trashedAt = null,
                    originalPath = null
                )
            )
        )
        notifyMediaStore(target.path) // 让系统媒体库重新收录恢复出来的文件
    }

    private fun restoreTarget(original: File): File {
        if (!original.exists()) return original
        val dir = original.parentFile!!
        val base = original.nameWithoutExtension
        val ext = original.extension
        fun named(suffix: String) =
            if (ext.isEmpty()) File(dir, "$base$suffix") else File(dir, "$base$suffix.$ext")
        val withSuffix = named("(恢复)")
        if (!withSuffix.exists()) return withSuffix
        return named("(恢复)_${System.currentTimeMillis()}")
    }

    /**
     * 批量彻底删除（M4-T1）：File.delete + 删行。文件已不存在视为已达成（仅删行）。
     * 只处理 trashed=1 的行，防止误删活跃条目。
     */
    suspend fun deleteForever(ids: List<Long>): OpResult {
        val items = mediaDao.getByIds(ids).filter { it.trashed }
        return batch(items) { item ->
            val file = File(item.path)
            if (file.exists() && !file.delete()) throw IOException("文件删除失败")
            mediaDao.deleteByIds(listOf(item.id))
        }
    }

    /** 彻底清空（P7 顶栏溢出，调用方已二次确认） */
    suspend fun emptyTrash(): OpResult = deleteForever(getTrashed().map { it.id })

    /** 统一的单项不中断批处理 */
    private suspend fun batch(items: List<MediaItem>, op: suspend (MediaItem) -> Unit): OpResult {
        var done = 0
        var failed = 0
        var firstError: String? = null
        items.forEach { item ->
            try {
                op(item)
                done += 1
            } catch (e: Exception) {
                failed += 1
                if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
            }
        }
        return OpResult(done, failed, firstError)
    }

    private fun uniqueTarget(dir: File, item: MediaItem): File {
        val direct = File(dir, item.fileName)
        if (!direct.exists()) return direct
        val prefixed = File(dir, "${item.id}_${item.fileName}")
        return if (!prefixed.exists()) prefixed else File(dir, "${item.id}_${System.currentTimeMillis()}_${item.fileName}")
    }

    /** 通知系统媒体库重扫路径（不存在 → 清掉陈旧条目；存在 → 重新收录）。失败不影响主流程 */
    private fun notifyMediaStore(path: String) {
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(path), null, null) }
    }
}
