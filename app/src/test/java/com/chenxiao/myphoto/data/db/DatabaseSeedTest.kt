package com.chenxiao.myphoto.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
// v1.5：压缩模板 seed 测试随压缩功能整体移除（compress_templates 表由 Migration(1,2) DROP）
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Room 全表 + seed 往返（M1-T2 DoD：插入/查询 seed 与字段往返正确）。
 * 注意：验证 seed 逻辑本身用手工建库 + DAO 注入（绕过 onCreate 回调的进程内差异），
 * 同时验证 onCreate seed 路径（DataModule 同款 callback）。
 */
@RunWith(RobolectricTestRunner::class)
class DatabaseSeedTest {

    private lateinit var db: MyPhotoDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(com.chenxiao.myphoto.data.di.SeedCallback)
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `onCreate注入大小模板seed`() = runBlocking {
        val all = db.sizeTemplateDao().getAll()
        assertEquals(1, all.size)
        val seed = all.first()
        assertEquals(SeedData.OVERSIZE_TEMPLATE_NAME, seed.name)
        assertTrue(seed.isBuiltin)
        assertTrue(seed.pinned)
        assertEquals(0, seed.sortIndex)
        val rules = SizeRulesCodec.decode(seed.rulesJson)
        assertEquals(4, rules.size)
    }

    @Test
    fun `MediaItem全字段往返`() = runBlocking {
        val item = MediaItem(
            path = "/storage/emulated/0/DCIM/Camera/IMG_20260101_120000.jpg",
            parentDir = "/storage/emulated/0/DCIM/Camera",
            fileName = "IMG_20260101_120000.jpg",
            ext = "jpg",
            category = Categories.LIVE_PHOTO,
            sizeBytes = 12_345_678L,
            width = 4000,
            height = 3000,
            durationMs = 0,
            dateTaken = 1767225600000L,
            dateModified = 1767225600000L,
            isLive = true,
            liveVideoOffset = 11_000_000L,
            liveVideoLength = 1_345_678L,
            liveFormat = LiveFormats.GCAMERA_CONTAINER,
            cameraMake = "Xiaomi",
            cameraModel = "15 Ultra",
            lensModel = "main",
            focalLen35mm = 23,
            focalBand = FocalBands.WIDE,
            aperture = 1.6,
            shutterSpeed = "1/100",
            iso = 200,
            trashed = true,
            trashedAt = 1767312000000L,
            originalPath = "/storage/emulated/0/DCIM/Camera/IMG_20260101_120000.jpg"
        )
        db.mediaDao().insertAll(listOf(item))
        val loaded = db.mediaDao().getAllActive()
        // trashed=true 不在 active 列表
        assertEquals(0, loaded.size)
        val id = db.mediaDao().findIdByPath(item.path)
        assertNotNull(id)
        val roundTrip = db.mediaDao().getById(id!!)
        // autoGenerate id 由 Room 分配，比较时忽略
        assertEquals(item.copy(id = roundTrip!!.id), roundTrip)
    }

    @Test
    fun `path唯一约束`() = runBlocking {
        val item = MediaItem(
            path = "/a/b.jpg", parentDir = "/a", fileName = "b.jpg", ext = "jpg",
            category = Categories.PHOTO, sizeBytes = 1, width = 1, height = 1,
            durationMs = 0, dateTaken = 0, dateModified = 0
        )
        val ids = db.mediaDao().insertAll(listOf(item, item.copy()))
        // 第二条 IGNORE 冲突
        assertEquals(-1L, ids[1])
        assertEquals(1, db.mediaDao().totalCount())
    }
}
