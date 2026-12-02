package com.chenxiao.myphoto.data.filter

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * M5-T3 下钻：P6 图表 → FilterSpec → RawQuery 真执行。
 * 重点覆盖「未知焦段」NULL/空串两态与占位符≡参数数（M2 悬空参数教训）。
 */
@RunWith(RobolectricTestRunner::class)
class StatsDrillDownTest {

    private lateinit var db: MyPhotoDatabase
    private val mb = 1024L * 1024L

    @Before
    fun setup() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.mediaDao().insertAll(
            listOf(
                item("1.jpg", Categories.PHOTO, "/sdcard/DCIM/Camera", FocalBands.WIDE, "Sony", "ILCE-7C"),
                item("2.jpg", Categories.PHOTO, "/sdcard/DCIM/Camera", null, null, null),
                item("3.jpg", Categories.PHOTO, "/sdcard/Pictures/Wechat", "", "Xiaomi", "15 Ultra"),
                item("4.arw", Categories.RAW, "/sdcard/DCIM/Raw", FocalBands.TELE, "Sony", "ILCE-7C"),
                item("5.mp4", Categories.VIDEO, "/sdcard/Movies", null, null, null).copy(trashed = true)
            )
        )
    }

    @After
    fun teardown() = db.close()

    @Test
    fun `类别下钻只命中该类且排除回收站`() {
        assertEquals(3, count(FilterSpec(categories = listOf(Categories.PHOTO))))
        assertEquals(1, count(FilterSpec(categories = listOf(Categories.RAW))))
        assertEquals(0, count(FilterSpec(categories = listOf(Categories.VIDEO))))
    }

    @Test
    fun `文件夹下钻按parentDir精确匹配`() {
        assertEquals(2, count(FilterSpec(parentDirs = listOf("/sdcard/DCIM/Camera"))))
        assertEquals(3, count(FilterSpec(parentDirs = listOf("/sdcard/DCIM/Camera", "/sdcard/Pictures/Wechat"))))
    }

    @Test
    fun `未知焦段下钻覆盖NULL与空串`() {
        assertEquals(2, count(FilterSpec(focalBands = listOf(FocalBands.UNKNOWN))))
        assertEquals(3, count(FilterSpec(focalBands = listOf(FocalBands.UNKNOWN, FocalBands.TELE))))
        assertEquals(1, count(FilterSpec(focalBands = listOf(FocalBands.WIDE))))
    }

    @Test
    fun `机型下钻联合键匹配含未知机型`() {
        assertEquals(2, count(FilterSpec(cameraRefs = listOf(CameraRef("Sony", "ILCE-7C")))))
        assertEquals(3, count(FilterSpec(cameraRefs = listOf(CameraRef("Sony", "ILCE-7C"), CameraRef()))))
        assertEquals(1, count(FilterSpec(cameraRefs = listOf(CameraRef("Xiaomi", "15 Ultra")))))
    }

    @Test
    fun `全维度下钻组合占位符数与参数数恒等`() {
        val spec = FilterSpec(
            sizeOp = "GE", sizeMinMb = 10,
            formats = listOf(FormatChips.JPG, FormatChips.RAW),
            dateStartMs = 100L, dateEndMs = 200L,
            focalBands = listOf(FocalBands.UNKNOWN, FocalBands.TELE),
            categories = listOf(Categories.PHOTO, Categories.RAW),
            parentDirs = listOf("/sdcard/DCIM/Camera", "/sdcard/DCIM/Raw"),
            cameraRefs = listOf(CameraRef("Sony", "ILCE-7C"), CameraRef())
        )
        val built = FilterQueryBuilder.build(spec, null)
        assertEquals(built.whereSql.count { it == '?' }, built.args.size)
        assertTrue(built.whereSql.contains("COALESCE(cameraMake, '')"))
        assertTrue(FilterQueryBuilder.isActive(spec))
        // 真执行不抛绑定异常（M2 悬空参数回归）：项2(未知焦段) + 项4(长焦)
        assertEquals(2, count(spec))
    }

    @Test
    fun `序列化往返保留下钻字段`() {
        val spec = FilterSpec(
            focalBands = listOf(FocalBands.UNKNOWN),
            categories = listOf(Categories.PHOTO),
            parentDirs = listOf("/sdcard/DCIM/Camera"),
            cameraRefs = listOf(CameraRef("Sony", "ILCE-7C"), CameraRef())
        )
        val json = kotlinx.serialization.json.Json.encodeToString(FilterSpec.serializer(), spec)
        assertEquals(
            spec,
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString(FilterSpec.serializer(), json)
        )
    }

    private fun count(spec: FilterSpec): Int {
        val built = FilterQueryBuilder.build(spec, null)
        val cursor = db.query(
            SimpleSQLiteQuery(
                "SELECT COUNT(*) FROM media_items WHERE ${built.whereSql}",
                built.args.toTypedArray()
            )
        )
        cursor.moveToFirst()
        val n = cursor.getInt(0)
        cursor.close()
        return n
    }

    private fun item(
        name: String, category: String, parentDir: String, focalBand: String?,
        make: String?, model: String?
    ) = MediaItem(
        path = "$parentDir/$name", parentDir = parentDir, fileName = name,
        ext = name.substringAfterLast('.'), category = category, sizeBytes = 20L * mb,
        width = 0, height = 0, durationMs = 0, dateTaken = 150L, dateModified = 150L,
        focalBand = focalBand, cameraMake = make, cameraModel = model
    )
}
