package com.chenxiao.myphoto.data.db

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * M5-T1 统计聚合（方案书 §16.7）：全部查询走既有索引，且只统计未进回收站的活跃项。
 * 聚合结果由 StatsRepository 组装；DAO 只出原始 GROUP BY 行，便于单测与 SQL 手工核对。
 */
@Dao
interface StatsDao {

    /** 总览：文件总数 + 总占用 */
    @Query(
        "SELECT COUNT(*) AS cnt, COALESCE(SUM(sizeBytes), 0) AS bytes " +
            "FROM media_items WHERE trashed = 0"
    )
    fun observeTotals(): Flow<StatsTotals>

    /** 类别占用（category 有 (category,sizeBytes) 索引） */
    @Query(
        "SELECT category AS statKey, COUNT(*) AS cnt, COALESCE(SUM(sizeBytes), 0) AS bytes " +
            "FROM media_items WHERE trashed = 0 GROUP BY category"
    )
    fun observeCategoryStats(): Flow<List<StatsRawRow>>

    /** 文件夹占用 Top 10（parentDir 有索引） */
    @Query(
        "SELECT parentDir AS statKey, COUNT(*) AS cnt, COALESCE(SUM(sizeBytes), 0) AS bytes " +
            "FROM media_items WHERE trashed = 0 GROUP BY parentDir ORDER BY bytes DESC, statKey LIMIT 10"
    )
    fun observeFolderStats(): Flow<List<StatsRawRow>>

    /**
     * 焦段分布（focalBand 有索引）：NULL / 空串一律归 UNKNOWN，
     * 保证 7 组之和 == 活跃文件总数（AC9 抽样核对前提）。
     */
    @Query(
        "SELECT COALESCE(NULLIF(focalBand, ''), 'UNKNOWN') AS statKey, " +
            "COUNT(*) AS cnt, COALESCE(SUM(sizeBytes), 0) AS bytes " +
            "FROM media_items WHERE trashed = 0 GROUP BY statKey"
    )
    fun observeFocalStats(): Flow<List<StatsRawRow>>

    /**
     * 机型分布：cameraMake + cameraModel 联合分组（cameraModel 有索引）。
     * 两个字段都可能是 NULL / 空串 → 归一为空串，UI 显示「未知机型」。
     */
    @Query(
        "SELECT COALESCE(cameraMake, '') AS make, COALESCE(cameraModel, '') AS model, " +
            "COUNT(*) AS cnt, COALESCE(SUM(sizeBytes), 0) AS bytes " +
            "FROM media_items WHERE trashed = 0 GROUP BY make, model ORDER BY cnt DESC, make, model"
    )
    fun observeCameraStats(): Flow<List<StatsCameraRow>>
}

data class StatsTotals(val cnt: Long, val bytes: Long)

data class StatsRawRow(val statKey: String, val cnt: Long, val bytes: Long)

data class StatsCameraRow(val make: String, val model: String, val cnt: Long, val bytes: Long)
