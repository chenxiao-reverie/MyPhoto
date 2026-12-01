package com.chenxiao.myphoto.data.repository

import android.os.Environment
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 自建回收站数据出口（方案书 §16.5，D2）。
 * M2-T3 先落「移入」最小链路：同卷 rename 进 trash 目录 + DB 标记 trashed=1 / originalPath；
 * 恢复 / 彻底删除 / 列表页 / 保留期属 M4。
 * 目录：/storage/emulated/0/Android/media/<包名>/trash/（扫描器已排除 Android/ 区，不会重新入库）。
 */
@Singleton
class TrashRepository @Inject constructor(
    private val mediaDao: MediaDao
) {
    data class MoveResult(val moved: Int, val failed: Int, val error: String? = null)

    private val packageName = "com.chenxiao.myphoto"

    fun trashDir(): File =
        File(Environment.getExternalStorageDirectory(), "Android/media/$packageName/trash")

    /**
     * 批量移入回收站。单项失败不中断（UI 规格 §6：Snackbar danger「无法移入回收站：{原因}」）。
     * 同名冲突以 id 前缀区分，绝不覆盖已有文件。
     */
    suspend fun moveToTrash(ids: List<Long>): MoveResult {
        val items = mediaDao.getByIds(ids).filter { !it.trashed }
        if (items.isEmpty()) return MoveResult(0, 0)

        val dir = trashDir()
        var moved = 0
        var failed = 0
        var firstError: String? = null

        items.forEach { item ->
            val source = File(item.path)
            try {
                if (!source.exists()) throw IOException("文件不存在")
                if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建回收站目录")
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
                moved += 1
            } catch (e: Exception) {
                failed += 1
                if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
            }
        }
        return MoveResult(moved, failed, firstError)
    }

    private fun uniqueTarget(dir: File, item: MediaItem): File {
        val direct = File(dir, item.fileName)
        if (!direct.exists()) return direct
        val prefixed = File(dir, "${item.id}_${item.fileName}")
        return if (!prefixed.exists()) prefixed else File(dir, "${item.id}_${System.currentTimeMillis()}_${item.fileName}")
    }
}
