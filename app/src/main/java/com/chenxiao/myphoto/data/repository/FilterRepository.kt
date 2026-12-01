package com.chenxiao.myphoto.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.sqlite.db.SimpleSQLiteQuery
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.db.SizeTemplateDao
import com.chenxiao.myphoto.data.filter.FilterQueryBuilder
import com.chenxiao.myphoto.data.filter.FilterSorts
import com.chenxiao.myphoto.data.filter.FilterSpec
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 筛选引擎数据出口（M2-T1，方案书 §16.4）：
 * FilterSpec → FilterQueryBuilder → Room RawQuery；查询走 (category,sizeBytes) 等既有索引。
 */
@Singleton
class FilterRepository @Inject constructor(
    private val mediaDao: MediaDao,
    private val sizeTemplateDao: SizeTemplateDao
) {

    /** pinned 模板（P2 模板区 chips / M2-T4 主页胶囊行） */
    fun observePinnedTemplates(): Flow<List<SizeTemplate>> = sizeTemplateDao.observePinned()

    /** 模板 id → 规则（无模板/不存在 → null） */
    suspend fun rulesFor(spec: FilterSpec): List<SizeRule>? =
        spec.templateId?.let { id ->
            sizeTemplateDao.getById(id)?.let { SizeRulesCodec.decode(it.rulesJson) }
        }

    /** 结果数（P2 底部按钮「查看 N 项结果」实时计数） */
    fun observeCount(spec: FilterSpec, rules: List<SizeRule>?): Flow<Int> =
        mediaDao.observeCountFiltered(
            SimpleSQLiteQuery(
                "SELECT COUNT(*) FROM media_items WHERE ${FilterQueryBuilder.build(spec, rules).whereSql}",
                FilterQueryBuilder.build(spec, rules).args.toTypedArray()
            )
        )

    /** 结果总占用（P3 摘要行「N 项 · 共 X GB」） */
    fun observeTotalBytes(spec: FilterSpec, rules: List<SizeRule>?): Flow<Long?> =
        mediaDao.observeTotalBytesFiltered(
            SimpleSQLiteQuery(
                "SELECT SUM(sizeBytes) FROM media_items WHERE ${FilterQueryBuilder.build(spec, rules).whereSql}",
                FilterQueryBuilder.build(spec, rules).args.toTypedArray()
            )
        )

    /** 分页结果（P3，排序可切换） */
    fun paged(spec: FilterSpec, rules: List<SizeRule>?, sort: String): Flow<PagingData<MediaItem>> {
        val built = FilterQueryBuilder.build(spec, rules)
        val order = FilterQueryBuilder.orderBy(sort)
        return Pager(
            config = PagingConfig(
                pageSize = 120,
                prefetchDistance = 24,
                initialLoadSize = 240,
                enablePlaceholders = false,
                maxSize = 600
            ),
            pagingSourceFactory = {
                mediaDao.pagingFiltered(
                    SimpleSQLiteQuery(
                        "SELECT * FROM media_items WHERE ${built.whereSql} ORDER BY $order",
                        built.args.toTypedArray()
                    )
                )
            }
        ).flow
    }
}
