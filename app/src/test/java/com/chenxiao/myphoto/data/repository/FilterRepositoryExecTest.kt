package com.chenxiao.myphoto.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.paging.PagingSource
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import com.chenxiao.myphoto.data.filter.FilterQueryBuilder
import com.chenxiao.myphoto.data.filter.FilterSpec
import com.chenxiao.myphoto.data.filter.SizeCats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 筛选数据层真执行（RawQuery 绑定参数）：M2 真机回归「筛选没有效果」 */
@RunWith(RobolectricTestRunner::class)
class FilterRepositoryExecTest {

    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: FilterRepository
    private val mb = 1024L * 1024L

    @Before
    fun setup() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(com.chenxiao.myphoto.data.di.SeedCallback)
            .build()
        repo = FilterRepository(db.mediaDao(), db.sizeTemplateDao())
        db.mediaDao().insertAll(
            listOf(
                item("small.jpg", Categories.PHOTO, 5 * mb),
                item("big.jpg", Categories.PHOTO, 40 * mb),
                item("big.arw", Categories.RAW, 50 * mb),
                item("small.mp4", Categories.VIDEO, 50 * mb),
                item("big.mp4", Categories.VIDEO, 120 * mb)
            )
        )
    }

    @After
    fun teardown() = db.close()

    @Test
    fun `模板规则——照片、RAW ≥35MB 且视频 ≥100MB`() = runBlocking {
        val seedId = db.sizeTemplateDao().getAll().first().id
        val spec = FilterSpec(templateId = seedId)
        val rules = repo.rulesFor(spec)!!
        assertEquals(4, SizeRulesCodec.decode(db.sizeTemplateDao().getById(seedId)!!.rulesJson).size)
        assertEquals(3, repo.observeCount(spec, rules).first())
        // 分页查询与 paged() 同一 SQL（RawQuery 绑定参数）
        val built = FilterQueryBuilder.build(spec, rules)
        val page = db.mediaDao().pagingFiltered(
            androidx.sqlite.db.SimpleSQLiteQuery(
                "SELECT * FROM media_items WHERE ${built.whereSql} ORDER BY ${FilterQueryBuilder.orderBy("SIZE_DESC")}",
                built.args.toTypedArray()
            )
        ).load(PagingSource.LoadParams.Refresh(null, 100, false)) as PagingSource.LoadResult.Page
        assertEquals(listOf("big.mp4", "big.arw", "big.jpg"), page.data.map { it.fileName })
    }

    @Test
    fun `自定义大小——全部 ≥35MB（sizeOp=GE）`() = runBlocking {
        val spec = FilterSpec(sizeCat = SizeCats.ALL, sizeOp = "GE", sizeMinMb = 35)
        assertEquals(4, repo.observeCount(spec, null).first())
    }

    @Test
    fun `自定义大小——op 为空时条件被跳过（P2 旧 bug 复现用，修复后 P2 不再产出空 op）`() = runBlocking {        val spec = FilterSpec(sizeCat = SizeCats.ALL, sizeOp = null, sizeMinMb = 35)
        assertEquals(5, repo.observeCount(spec, null).first())
    }

    private fun item(name: String, cat: String, size: Long) = MediaItem(
        path = "/sdcard/DCIM/$name", parentDir = "/sdcard/DCIM", fileName = name,
        ext = name.substringAfterLast('.'), category = cat, sizeBytes = size,
        width = 0, height = 0, durationMs = 0, dateTaken = 1, dateModified = 1
    )
}
