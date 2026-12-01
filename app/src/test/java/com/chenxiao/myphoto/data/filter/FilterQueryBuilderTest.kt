package com.chenxiao.myphoto.data.filter
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.FocalBands
import com.chenxiao.myphoto.data.db.MediaDao
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
/**
 * 筛选引擎（M2-T1）：FilterQueryBuilder → MediaDao RawQuery 往返（Robolectric 内存库）。
 * 覆盖：模板规则 OR、自定义区间、格式 chips、日期、焦段、排序、超限判定、isActive。
 */
@RunWith(RobolectricTestRunner::class)
class FilterQueryBuilderTest {
    private lateinit var db: MyPhotoDatabase
    private lateinit var dao: MediaDao
    private val MB = FilterQueryBuilder.MB
    @Before
    fun setup() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.mediaDao()
    }
    @After
    fun teardown() {
        db.close()
    }
    private fun item(
        path: String, category: String, ext: String, sizeMb: Long,
        dateTaken: Long = 1_000_000L, focalBand: String? = null, trashed: Boolean = false
    ) = MediaItem(
        path = path, parentDir = "/a", fileName = path.substringAfterLast('/'), ext = ext,
        category = category, sizeBytes = sizeMb * MB, width = 4000, height = 3000,
        durationMs = 0, dateTaken = dateTaken, dateModified = 1,
        focalBand = focalBand, trashed = trashed, trashedAt = if (trashed) 1L else null
    )
    private suspend fun ids(spec: FilterSpec, rules: List<SizeRule>? = null, sort: String = FilterSorts.SIZE_DESC): List<String> =
        rows(spec, rules, sort).map { it.path }
    /** 走与 FilterRepository 相同的 SQL 形状（含 ORDER BY） */
    private fun listQuery(spec: FilterSpec, rules: List<SizeRule>?, sort: String): SimpleSQLiteQuery {
        val built = FilterQueryBuilder.build(spec, rules)
        return SimpleSQLiteQuery(
            "SELECT * FROM media_items WHERE ${built.whereSql} ORDER BY ${FilterQueryBuilder.orderBy(sort)}",
            built.args.toTypedArray()
        )
    }
    private fun rows(spec: FilterSpec, rules: List<SizeRule>?, sort: String = FilterSorts.SIZE_DESC): List<MediaItem> {
        val cursor = db.query(listQuery(spec, rules, sort))
        return buildList {
            while (cursor.moveToNext()) {
                add(
                    MediaItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        path = cursor.getString(cursor.getColumnIndexOrThrow("path")),
                        parentDir = "", fileName = "", ext = "",
                        category = "", sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow("sizeBytes")),
                        width = 0, height = 0, durationMs = 0,
                        dateTaken = cursor.getLong(cursor.getColumnIndexOrThrow("dateTaken")),
                        dateModified = 0
                    )
                )
            }
            cursor.close()
        }
    }
    private fun count(spec: FilterSpec, rules: List<SizeRule>? = null): Int {
        val built = FilterQueryBuilder.build(spec, rules)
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
    // ---- 基线库：A PHOTO 36MB / B PHOTO 5MB / C RAW 40MB / D VIDEO 120MB / E VIDEO 10MB / F LIVE 36MB / G heic 36MB(trashed) ----
    private suspend fun seedBaseline() {
        dao.insertAll(
            listOf(
                item("/a.jpg", Categories.PHOTO, "jpg", 36),
                item("/b.jpg", Categories.PHOTO, "jpg", 5),
                item("/c.arw", Categories.RAW, "arw", 40),
                item("/d.mp4", Categories.VIDEO, "mp4", 120),
                item("/e.mp4", Categories.VIDEO, "mp4", 10),
                item("/f.heic", Categories.LIVE_PHOTO, "heic", 36),
                item("/g.heic", Categories.PHOTO, "heic", 36, trashed = true)
            )
        )
    }
    @Test
    fun `空条件只查未回收全量`() = runBlocking {
        seedBaseline()
        assertEquals(6, count(FilterSpec()))
        assertEquals(listOf("/a.jpg", "/b.jpg", "/c.arw", "/d.mp4", "/e.mp4", "/f.heic").size, ids(FilterSpec()).size)
    }
    @Test
    fun `模板规则组内部OR`() = runBlocking {
        seedBaseline()
        // 一刻相册超限 seed：照片/RAW/live ≥35MB；视频 ≥100MB → a/c/d/f
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.RAW, SizeOps.GE, 35),
            SizeRule(Categories.LIVE_PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.VIDEO, SizeOps.GE, 100)
        )
        val spec = FilterSpec(templateId = 1L)
        assertEquals(4, count(spec, rules))
        // 大小降序：d(120) > c(40) > a=f=36
        val result = ids(spec, rules)
        assertEquals("/d.mp4", result.first())
        assertEquals(120 * MB, rows(spec, rules).first().sizeBytes)
    }
    @Test
    fun `自定义大小类别分段`() = runBlocking {
        seedBaseline()
        // 照片段 ≥30MB：a(36) c(40) f(36)
        assertEquals(3, count(FilterSpec(sizeOp = SizeOps.GE, sizeMinMb = 30, sizeCat = SizeCats.PHOTO)))
        // 视频段 ≤15MB：e
        assertEquals(listOf("/e.mp4"), ids(FilterSpec(sizeOp = SizeOps.LE, sizeMinMb = 15, sizeCat = SizeCats.VIDEO)))
        // 全部段 BETWEEN 5–40MB：a b c e f
        assertEquals(5, count(FilterSpec(sizeOp = SizeOps.BETWEEN, sizeMinMb = 5, sizeMaxMb = 40)))
        // BETWEEN max<=min 视为无效
        assertEquals(6, count(FilterSpec(sizeOp = SizeOps.BETWEEN, sizeMinMb = 10, sizeMaxMb = 10)))
    }
    @Test
    fun `格式chips`() = runBlocking {
        seedBaseline()
        assertEquals(
            listOf("/b.jpg", "/a.jpg"),
            ids(FilterSpec(formats = listOf(FormatChips.JPG)), sort = FilterSorts.SIZE_ASC)
        )
        assertEquals(listOf("/f.heic"), ids(FilterSpec(formats = listOf(FormatChips.HEIC))))
        assertEquals(listOf("/e.mp4", "/d.mp4"), ids(FilterSpec(formats = listOf(FormatChips.VIDEO)), sort = FilterSorts.DATE_DESC))
        // RAW chip（category=RAW）与 PNG（ext）OR 合并 → 仅 c.arw
        assertEquals(1, count(FilterSpec(formats = listOf(FormatChips.RAW, FormatChips.PNG))))
    }
    @Test
    fun `日期与焦段`() = runBlocking {
        dao.insertAll(
            listOf(
                item("/old.jpg", Categories.PHOTO, "jpg", 1, dateTaken = 100L),
                item("/new.jpg", Categories.PHOTO, "jpg", 1, dateTaken = 900L),
                item("/tele.jpg", Categories.PHOTO, "jpg", 1, dateTaken = 500L, focalBand = FocalBands.TELE),
                item("/wide.jpg", Categories.PHOTO, "jpg", 1, dateTaken = 500L, focalBand = FocalBands.WIDE)
            )
        )
        assertEquals(listOf("/new.jpg"), ids(FilterSpec(dateStartMs = 600, dateEndMs = 1000)))
        assertEquals(listOf("/old.jpg"), ids(FilterSpec(dateEndMs = 100)))
        assertEquals(
            listOf("/tele.jpg"),
            ids(FilterSpec(focalBands = listOf(FocalBands.TELE)))
        )
        // 焦段 OR + 日期 AND 交叉
        assertEquals(2, count(FilterSpec(focalBands = listOf(FocalBands.TELE, FocalBands.WIDE), dateStartMs = 100)))
    }
    @Test
    fun `排序菜单`() = runBlocking {
        seedBaseline()
        assertEquals(
            "/b.jpg",
            ids(FilterSpec(sizeOp = SizeOps.GE, sizeMinMb = 0), sort = FilterSorts.SIZE_ASC).first()
        )
        // dateTaken 全相等 → 走 id 次序稳定，不抛错即可
        ids(FilterSpec(), sort = FilterSorts.DATE_DESC)
        Unit
    }
    @Test
    fun `超限判定`() = runBlocking {
        val rules = listOf(SizeRule(Categories.PHOTO, SizeOps.GE, 35))
        val a = item("/a.jpg", Categories.PHOTO, "jpg", 36)
        val b = item("/b.jpg", Categories.PHOTO, "jpg", 5)
        assertTrue(FilterQueryBuilder.isOversized(a, FilterSpec(templateId = 1), rules))
        assertFalse(FilterQueryBuilder.isOversized(b, FilterSpec(templateId = 1), rules))
        // 自定义 GE 也算超限；LE/BETWEEN 不算
        assertTrue(FilterQueryBuilder.isOversized(a, FilterSpec(sizeOp = SizeOps.GE, sizeMinMb = 30), null))
        assertFalse(FilterQueryBuilder.isOversized(a, FilterSpec(sizeOp = SizeOps.LE, sizeMinMb = 100), null))
        assertFalse(FilterQueryBuilder.isOversized(a, FilterSpec(sizeOp = SizeOps.BETWEEN, sizeMinMb = 30, sizeMaxMb = 40), null))
    }
    @Test
    fun `isActive与isEmpty`() {
        assertFalse(FilterQueryBuilder.isActive(FilterSpec()))
        assertTrue(FilterQueryBuilder.isActive(FilterSpec(templateId = 1)))
        assertTrue(FilterQueryBuilder.isActive(FilterSpec(formats = listOf(FormatChips.JPG))))
        assertTrue(FilterQueryBuilder.isActive(FilterSpec(dateStartMs = 1)))
        assertTrue(FilterQueryBuilder.isActive(FilterSpec(focalBands = listOf(FocalBands.TELE))))
        // 只有 op 无数值不算激活
        assertFalse(FilterQueryBuilder.isActive(FilterSpec(sizeOp = SizeOps.GE)))
        assertTrue(FilterQueryBuilder.build(FilterSpec(), null).isEmpty)
        assertNull(FilterSpec(templateId = null).templateId)
    }
    @Test
    fun `FilterSpec序列化往返`() {
        val spec = FilterSpec(
            templateId = 3, sizeCat = SizeCats.VIDEO, sizeOp = SizeOps.BETWEEN,
            sizeMinMb = 5, sizeMaxMb = 100, formats = listOf(FormatChips.JPG, FormatChips.RAW),
            dateStartMs = 123L, dateEndMs = 456L, focalBands = listOf(FocalBands.TELE, FocalBands.WIDE)
        )
        val json = kotlinx.serialization.json.Json.encodeToString(FilterSpec.serializer(), spec)
        assertEquals(spec, kotlinx.serialization.json.Json.decodeFromString(FilterSpec.serializer(), json))
    }
    @Test
    fun `rulesJson编解码与模板查询协同`() {
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.VIDEO, SizeOps.BETWEEN, 100, 500)
        )
        val decoded = SizeRulesCodec.decode(SizeRulesCodec.encode(rules))
        assertEquals(rules, decoded)
        // BETWEEN 规则查询不抛错：PHOTO GE35 → a；VIDEO BETWEEN 100–500 → d
        runBlocking {
            seedBaseline()
            assertEquals(2, count(FilterSpec(templateId = 9), rules))
        }
    }
}
