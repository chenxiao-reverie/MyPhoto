package com.chenxiao.myphoto.data.repository

import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.StatsDao
import com.chenxiao.myphoto.data.filter.CameraRef
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * M5-T1 统计聚合数据出口（方案书 §16.7）：
 * 5 条 GROUP BY 查询经 Flow 合并为一个快照；Room 在 media_items 写入后自动重查。
 * 占比不在数据层计算（UI 按当前维度「数量/占用空间」实时换算），但每一行的 count/bytes 均为真值。
 */
@Singleton
class StatsRepository @Inject constructor(private val statsDao: StatsDao) {

    /** 类别 / 文件夹 / 焦段的统一展示行；key 用于下钻，label 用于展示 */
    data class Entry(val key: String, val label: String, val count: Long, val bytes: Long)

    /** 单个机型分组（全量，供「其他」下钻时展开为多个正向条件） */
    data class CameraEntry(val ref: CameraRef, val label: String, val count: Long, val bytes: Long)

    /** 环形图扇区：Top5 各自一片，其余合并为「其他」；refs 非空即可直接下钻 */
    data class CameraSlice(val label: String, val count: Long, val bytes: Long, val refs: List<CameraRef>)

    data class Snapshot(
        val totalCount: Long = 0L,
        val totalBytes: Long = 0L,
        val categories: List<Entry> = emptyList(),
        val folders: List<Entry> = emptyList(),
        /** 恒为 7 项（FocalBands.ordered 顺序），缺失组补 0 */
        val focal: List<Entry> = emptyList(),
        val cameras: List<CameraEntry> = emptyList(),
        /** 环形图扇区：Top5 + 其他（最多 6 片） */
        val cameraSlices: List<CameraSlice> = emptyList()
    ) {
        val hasCameraData: Boolean get() = cameras.any { !it.ref.isUnknown }
        val hasFocalData: Boolean get() = focal.any { it.key != FocalBands.UNKNOWN && it.count > 0 }
    }

    fun observe(): Flow<Snapshot> = combine(
        statsDao.observeTotals(),
        statsDao.observeCategoryStats(),
        statsDao.observeFolderStats(),
        statsDao.observeFocalStats(),
        statsDao.observeCameraStats()
    ) { totals, categories, folders, focal, cameras -> assemble(totals, categories, folders, focal, cameras) }

    /** 一次性快照（单测 / 性能核对用） */
    suspend fun snapshot(): Snapshot = observe().first()

    private fun assemble(
        totals: com.chenxiao.myphoto.data.db.StatsTotals,
        categories: List<com.chenxiao.myphoto.data.db.StatsRawRow>,
        folders: List<com.chenxiao.myphoto.data.db.StatsRawRow>,
        focal: List<com.chenxiao.myphoto.data.db.StatsRawRow>,
        cameras: List<com.chenxiao.myphoto.data.db.StatsCameraRow>
    ): Snapshot {
        val categoryOrder = listOf(
            Categories.PHOTO, Categories.RAW, Categories.LIVE_PHOTO, Categories.VIDEO, Categories.OTHER
        )
        val byCategory = categories.associateBy { it.statKey }
        val categoryEntries = (
            categoryOrder.mapNotNull { key ->
                byCategory[key]?.let { Entry(key, categoryLabel(key), it.cnt, it.bytes) }
            } + byCategory.filterKeys { it !in categoryOrder }.map { (key, row) ->
                Entry(key, key, row.cnt, row.bytes)
            }
        ).sortedByDescending { it.bytes }

        val folderEntries = folders.map { row ->
            Entry(row.statKey, folderLabel(row.statKey), row.cnt, row.bytes)
        }

        // 焦段：未知组接收 NULL / 空串 / 非枚举脏值，保证 7 组之和 == 总数
        val byBand = focal.associateBy { it.statKey }.toMutableMap()
        val extraToUnknown = byBand.keys.filter { it !in FocalBands.ordered }
        val unknownCount = extraToUnknown.sumOf { byBand.getValue(it).cnt }
        val unknownBytes = extraToUnknown.sumOf { byBand.getValue(it).bytes }
        byBand[FocalBands.UNKNOWN]?.let {
            byBand[FocalBands.UNKNOWN] = it.copy(
                cnt = it.cnt + unknownCount, bytes = it.bytes + unknownBytes
            )
        } ?: run {
            byBand[FocalBands.UNKNOWN] =
                com.chenxiao.myphoto.data.db.StatsRawRow(FocalBands.UNKNOWN, unknownCount, unknownBytes)
        }
        val focalEntries = FocalBands.ordered.map { band ->
            val row = byBand[band]
            Entry(band, FocalBands.labels[band] ?: band, row?.cnt ?: 0L, row?.bytes ?: 0L)
        }

        val cameraEntries = cameras.map { row ->
            val ref = CameraRef(row.make, row.model)
            CameraEntry(ref, cameraLabel(ref), row.cnt, row.bytes)
        }
        val top = cameraEntries.take(5)
        val rest = cameraEntries.drop(5)
        val slices = top.map { CameraSlice(it.label, it.count, it.bytes, listOf(it.ref)) }.toMutableList()
        if (rest.isNotEmpty()) {
            slices.add(
                CameraSlice(
                    label = "其他",
                    count = rest.sumOf { it.count },
                    bytes = rest.sumOf { it.bytes },
                    refs = rest.map { it.ref }
                )
            )
        }

        return Snapshot(totals.cnt, totals.bytes, categoryEntries, folderEntries, focalEntries, cameraEntries, slices)
    }

    companion object {
        fun categoryLabel(key: String): String = when (key) {
            Categories.PHOTO -> "照片"
            Categories.RAW -> "RAW"
            Categories.LIVE_PHOTO -> "live 图"
            Categories.VIDEO -> "视频"
            Categories.OTHER -> "其他"
            else -> key
        }

        fun folderLabel(path: String): String =
            path.trimEnd('/').substringAfterLast('/').ifEmpty { path }

        fun cameraLabel(ref: CameraRef): String = when {
            ref.isUnknown -> "未知机型"
            ref.make.isNotBlank() && ref.model.isNotBlank() ->
                // 小米 EXIF 常见 Make=Xiaomi / Model=Xiaomi 15 Ultra，去重前缀避免「Xiaomi Xiaomi 15 Ultra」
                if (ref.model.startsWith(ref.make, ignoreCase = true)) ref.model else "${ref.make} ${ref.model}"
            else -> ref.model.ifBlank { ref.make }
        }
    }
}
