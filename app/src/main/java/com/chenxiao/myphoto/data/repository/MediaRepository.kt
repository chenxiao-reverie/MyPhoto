package com.chenxiao.myphoto.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.chenxiao.myphoto.data.db.DayCount
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MediaRepository（方案书 §13）：Room Flow → Compose UI 的唯一数据出口。
 */
@Singleton
class MediaRepository @Inject constructor(
    private val mediaDao: MediaDao
) {

    fun pagedGallery(): Flow<PagingData<MediaItem>> = Pager(
        config = PagingConfig(
            pageSize = 120,
            prefetchDistance = 24,
            initialLoadSize = 240,
            enablePlaceholders = false,
            maxSize = 600
        ),
        pagingSourceFactory = { mediaDao.pagingAllByDate() }
    ).flow

    fun observeDayCounts(): Flow<List<DayCount>> = mediaDao.observeDayCounts()

    fun observeTrashCount(): Flow<Int> = mediaDao.observeTrashCount()

    fun observeTotalCount(): Flow<Int> = mediaDao.observeTotalCount()

    suspend fun getItem(id: Long): MediaItem? = mediaDao.getById(id)

    /** 批量多选取项（M6 压缩入口） */
    suspend fun getByIds(ids: List<Long>): List<MediaItem> = mediaDao.getByIds(ids)

    /** M7-T3：净化落盘后同步索引大小（覆盖模式 sizeBytes 变化；另存模式行不变） */
    suspend fun updateSize(id: Long, sizeBytes: Long) = mediaDao.updateSize(id, sizeBytes)

    suspend fun getNewerNeighbors(item: MediaItem, limit: Int = 2): List<MediaItem> =
        mediaDao.getNewerNeighbors(item.dateTaken, item.id, limit)

    suspend fun getOlderNeighbors(item: MediaItem, limit: Int = 2): List<MediaItem> =
        mediaDao.getOlderNeighbors(item.dateTaken, item.id, limit)
}
