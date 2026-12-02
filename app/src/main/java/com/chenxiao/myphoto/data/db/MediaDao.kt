package com.chenxiao.myphoto.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/**
 * MediaDao：网格分页 / 计数 / 扫描增量比对 / 批量 upsert。
 * 动态筛选查询（M2 筛选引擎）届时以 RawQuery 扩展，不动表结构。
 */
@Dao
interface MediaDao {

    // ---- 网格（P1，M1-T5）----
    @Query("SELECT * FROM media_items WHERE trashed = 0 ORDER BY dateTaken DESC, id DESC")
    fun pagingAllByDate(): PagingSource<Int, MediaItem>

    // ---- 计数 ----
    @Query("SELECT COUNT(*) FROM media_items WHERE trashed = 0")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media_items WHERE trashed = 1")
    fun observeTrashCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM media_items WHERE trashed = 0")
    suspend fun totalCount(): Int

    // ---- 单项 ----
    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MediaItem?

    @Query("SELECT * FROM media_items WHERE trashed = 0 ORDER BY dateTaken DESC, id DESC")
    suspend fun getAllActive(): List<MediaItem>

    /** 批量多选取项（M2-T3 BatchActionBar 操作） */
    @Query("SELECT * FROM media_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<MediaItem>

    // ---- 扫描（M1-T4）----
    /** 全量指纹，供增量比对（dateModified + sizeBytes） */
    @Query("SELECT id, path, dateModified, sizeBytes, trashed FROM media_items")
    suspend fun allFingerprints(): List<MediaItemFingerprint>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<MediaItem>): List<Long>

    @Update
    suspend fun updateAll(items: List<MediaItem>)

    @Query("DELETE FROM media_items WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>): Int

    @Query("SELECT id FROM media_items WHERE path = :path LIMIT 1")
    suspend fun findIdByPath(path: String): Long?

    /** M7-T3：净化/压缩落盘后同步 sizeBytes（覆盖模式体积变化） */
    @Query("UPDATE media_items SET sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateSize(id: Long, sizeBytes: Long): Int

    // ---- 回收站（M4-T1 恢复 / 彻底删除）----
    @Query("SELECT * FROM media_items WHERE trashed = 1 ORDER BY trashedAt DESC")
    fun observeTrashed(): Flow<List<MediaItem>>

    @Query("SELECT * FROM media_items WHERE trashed = 1 ORDER BY trashedAt DESC")
    suspend fun getTrashed(): List<MediaItem>

    /** 彻底删除后删行（文件已 File.delete） */
    @Query("DELETE FROM media_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    // ---- 日期分组（P1 分组头计数）----
    @Query(
        "SELECT strftime('%Y-%m-%d', dateTaken / 1000, 'unixepoch', 'localtime') AS dayKey, " +
            "COUNT(*) AS cnt FROM media_items WHERE trashed = 0 AND dateTaken > 0 GROUP BY dayKey"
    )
    fun observeDayCounts(): Flow<List<DayCount>>

    // ---- 详情页相邻（P5 左右滑预加载相邻 2 张，按网格顺序 dateTaken DESC）----
    // 注意排序：取「紧邻」而非极端值——newer 用 ASC 取最靠近 current 的更新项，
    // older 用 DESC 取最靠近 current 的更早项；View 层再做 asReversed 拼接成 新→旧 窗口。
    @Query(
        "SELECT * FROM media_items WHERE trashed = 0 AND id != :id AND " +
            "(dateTaken > :dt OR (dateTaken = :dt AND id > :id)) " +
            "ORDER BY dateTaken ASC, id ASC LIMIT :limit"
    )
    suspend fun getNewerNeighbors(dt: Long, id: Long, limit: Int): List<MediaItem>

    // ---- 筛选引擎（M2-T1，RawQuery 动态 WHERE；observedEntities 让结果随扫描增量自动失效重查）----
    @RawQuery(observedEntities = [MediaItem::class])
    fun pagingFiltered(query: SupportSQLiteQuery): PagingSource<Int, MediaItem>

    @RawQuery(observedEntities = [MediaItem::class])
    fun observeCountFiltered(query: SupportSQLiteQuery): Flow<Int>

    @RawQuery(observedEntities = [MediaItem::class])
    fun observeTotalBytesFiltered(query: SupportSQLiteQuery): Flow<Long?>

    @Query(
        "SELECT * FROM media_items WHERE trashed = 0 AND id != :id AND " +
            "(dateTaken < :dt OR (dateTaken = :dt AND id < :id)) " +
            "ORDER BY dateTaken DESC, id DESC LIMIT :limit"
    )
    suspend fun getOlderNeighbors(dt: Long, id: Long, limit: Int): List<MediaItem>
}

data class DayCount(val dayKey: String, val cnt: Int)
