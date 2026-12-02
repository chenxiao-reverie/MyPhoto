package com.chenxiao.myphoto.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.filter.CameraRef
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * M5-T1 统计聚合（DoD：与 SQL 手工核对一致；5 万级 ≤5 秒）。
 * 全部数据为合成样本，不触碰用户文件。
 */
@RunWith(RobolectricTestRunner::class)
class StatsAggregationTest {

    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: StatsRepository
    private val mb = 1024L * 1024L

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = StatsRepository(db.statsDao())
    }

    @After
    fun teardown() = db.close()

    @Test
    fun `总览与类别_文件夹聚合与手工核对一致`() = runBlocking {
        insertFixture()
        val s = repo.snapshot()
        assertEquals(11L, s.totalCount)     // 第 11 项已进回收站，不计入
        assertEquals(466L * mb, s.totalBytes)

        // 类别：照片 4（10+20+30+3）/ RAW 2 / live 2 / 视频 2 / 其他 1
        assertEquals(
            mapOf(
                Categories.PHOTO to 63L * mb, Categories.RAW to 90L * mb,
                Categories.LIVE_PHOTO to 12L * mb, Categories.VIDEO to 300L * mb,
                Categories.OTHER to 1L * mb
            ),
            s.categories.associate { it.key to it.bytes }
        )
        // 文件夹 Top：Movies 300 > Camera 105 > Raw 50 > Wechat 10 > Misc 1
        assertEquals(
            listOf("/sdcard/Movies", "/sdcard/DCIM/Camera", "/sdcard/DCIM/Raw", "/sdcard/Pictures/Wechat", "/sdcard/Misc"),
            s.folders.map { it.key }
        )
        assertEquals(300L * mb, s.folders.first().bytes)
        assertEquals("Movies", s.folders.first().label)
        assertEquals(5L, s.folders[1].count)
    }

    @Test
    fun `焦段七组恒齐全且未知组吸收NULL与脏值`() = runBlocking {
        insertFixture()
        val s = repo.snapshot()
        assertEquals(FocalBands.ordered, s.focal.map { it.key })
        assertEquals(
            mapOf(
                FocalBands.ULTRA_WIDE to 0L, FocalBands.WIDE to 3L, FocalBands.STANDARD to 2L,
                FocalBands.MID_TELE to 0L, FocalBands.TELE to 1L, FocalBands.SUPER_TELE to 0L,
                FocalBands.UNKNOWN to 5L
            ),
            s.focal.associate { it.key to it.count }
        )
        assertEquals(s.totalCount, s.focal.sumOf { it.count })
        assertEquals(s.totalBytes, s.focal.sumOf { it.bytes })
        assertTrue(s.hasFocalData)
    }

    @Test
    fun `机型分组_Top5加其他且每组可下钻`() = runBlocking {
        insertFixture()
        // 追加 7 个不同机型，触发「其他」合并
        db.mediaDao().insertAll((1..7).map { i ->
            item("camera$i.jpg", Categories.PHOTO, 2L * mb).copy(
                cameraMake = "Make$i", cameraModel = "Model$i",
                focalBand = FocalBands.STANDARD
            )
        })
        val s = repo.snapshot()
        assertEquals(10, s.cameras.size) // 未知 + Sony + Xiaomi + 7 个新机型
        assertEquals(6, s.cameraSlices.size) // Top5 + 其他
        val other = s.cameraSlices.last()
        assertEquals("其他", other.label)
        assertEquals(5L, other.count) // 7 个新机型里按 count 排序后有 5 个落入 Top5 之外？见下方断言
        assertEquals(5, other.refs.size)
        assertEquals(s.totalCount, s.cameraSlices.sumOf { it.count })
        assertEquals(s.totalBytes, s.cameraSlices.sumOf { it.bytes })
        assertTrue(s.hasCameraData)
        // 单机型下钻条件（未知机型 make/model 均为空串）
        val unknown = s.cameras.first { it.ref.isUnknown }
        assertEquals(CameraRef("", ""), unknown.ref)
        assertEquals("未知机型", unknown.label)
    }

    @Test
    fun `机型文案去重Make前缀`() {
        assertEquals("Xiaomi 15 Ultra", StatsRepository.cameraLabel(CameraRef("Xiaomi", "Xiaomi 15 Ultra")))
        assertEquals("Sony ILCE-7C", StatsRepository.cameraLabel(CameraRef("Sony", "ILCE-7C")))
        assertEquals("未知机型", StatsRepository.cameraLabel(CameraRef()))
    }

    @Test
    fun `五万行聚合耗时不超过五秒`() = runBlocking {
        db.withTransaction {
            repeat(50) { chunk ->
                db.mediaDao().insertAll(
                    (1..1000).map { i ->
                        item("bulk_${chunk}_$i.jpg", Categories.PHOTO, (i % 50 + 1) * mb).copy(
                            parentDir = "/sdcard/DCIM/Bulk${i % 20}",
                            focalBand = FocalBands.ordered[i % 7],
                            cameraMake = "Make${i % 6}", cameraModel = "Model${i % 6}"
                        )
                    }
                )
            }
        }
        val start = System.currentTimeMillis()
        val s = repo.snapshot()
        val elapsed = System.currentTimeMillis() - start
        println("M5-T1 5万行聚合耗时：${elapsed}ms")
        assertEquals(50_000L, s.totalCount)
        assertEquals(7, s.focal.size)
        assertTrue("聚合耗时 $elapsed ms 超过 5000ms", elapsed <= 5000L)
    }

    private suspend fun insertFixture() {
        db.mediaDao().insertAll(
            listOf(
                item("1.jpg", Categories.PHOTO, 10L * mb).copy(focalBand = FocalBands.WIDE, cameraMake = "Sony", cameraModel = "ILCE-7C"),
                item("2.jpg", Categories.PHOTO, 20L * mb).copy(focalBand = FocalBands.WIDE, cameraMake = "Sony", cameraModel = "ILCE-7C"),
                item("3.jpg", Categories.PHOTO, 30L * mb).copy(focalBand = FocalBands.TELE, cameraMake = "Sony", cameraModel = "ILCE-7C"),
                item("4.arw", Categories.RAW, 40L * mb, "/sdcard/DCIM/Camera").copy(focalBand = FocalBands.STANDARD, cameraMake = "Sony", cameraModel = "ILCE-7C"),
                item("5.arw", Categories.RAW, 50L * mb, "/sdcard/DCIM/Raw"), // 无 EXIF
                item("6.jpg", Categories.LIVE_PHOTO, 5L * mb).copy(focalBand = FocalBands.WIDE, cameraMake = "Xiaomi", cameraModel = "15 Ultra"),
                item("7.jpg", Categories.LIVE_PHOTO, 7L * mb, "/sdcard/Pictures/Wechat"),
                item("8.mp4", Categories.VIDEO, 100L * mb, "/sdcard/Movies"),
                item("9.mp4", Categories.VIDEO, 200L * mb, "/sdcard/Movies"),
                item("10.txt", Categories.OTHER, 1L * mb, "/sdcard/Misc"),
                item("11.jpg", Categories.PHOTO, 999L * mb).copy(trashed = true), // 回收站不计入
                item("12.jpg", Categories.PHOTO, 3L * mb, "/sdcard/Pictures/Wechat").copy(focalBand = FocalBands.STANDARD, cameraMake = "Xiaomi", cameraModel = "15 Ultra")
            )
        )
    }

    private fun item(name: String, category: String, size: Long, dir: String = "/sdcard/DCIM/Camera") = MediaItem(
        path = "$dir/$name", parentDir = dir, fileName = name,
        ext = name.substringAfterLast('.'), category = category, sizeBytes = size,
        width = 0, height = 0, durationMs = 0, dateTaken = 1L, dateModified = 1L
    )
}
