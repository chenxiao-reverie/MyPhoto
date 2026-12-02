package com.chenxiao.myphoto.data.trash

import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.repository.TrashRepository
import com.chenxiao.myphoto.data.settings.AppSettings
import com.chenxiao.myphoto.data.settings.SharedPrefsAppSettings
import kotlinx.coroutines.flow.first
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
import java.io.File

/**
 * 保留期核心逻辑（M4-T2）：到期删除 + 到期前 3 天提醒 + 永久不处理；保留期设置读写。
 */
@RunWith(RobolectricTestRunner::class)
class TrashRetentionTest {

    private class FakeNotifier : TrashNotifier {
        val deleted = mutableListOf<Int>()
        val expiring = mutableListOf<Pair<Int, Int>>()
        override fun notifyDeleted(count: Int) { deleted += count }
        override fun notifyExpiring(count: Int, retentionDays: Int) { expiring += count to retentionDays }
    }

    private lateinit var context: Context
    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: TrashRepository
    private lateinit var settings: SharedPrefsAppSettings
    private lateinit var notifier: FakeNotifier
    private lateinit var retention: TrashRetention
    private lateinit var sourceDir: File

    private val now = 1_800_000_000_000L   // 固定「现在」，便于推算

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = TrashRepository(context, db.mediaDao())
        settings = SharedPrefsAppSettings(context)
        notifier = FakeNotifier()
        retention = TrashRetention(repo, settings, notifier)
        sourceDir = File(Environment.getExternalStorageDirectory(), "DCIM/Camera").apply { mkdirs() }
    }

    @After
    fun teardown() {
        db.close()
        repo.trashDir().deleteRecursively()
        sourceDir.deleteRecursively()
    }

    /** 建文件 → 入库 → 移入回收站 → 把移入时间设为 now - daysAgo 天 */
    private suspend fun trashedDaysAgo(name: String, daysAgo: Double): MediaItem {
        val f = File(sourceDir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val id = db.mediaDao().insertAll(
            listOf(
                MediaItem(
                    path = f.path, parentDir = sourceDir.path, fileName = name, ext = "jpg",
                    category = Categories.PHOTO, sizeBytes = 3, width = 1, height = 1, durationMs = 0,
                    dateTaken = now, dateModified = now
                )
            )
        ).first()
        repo.moveToTrash(listOf(id))
        val row = db.mediaDao().getById(id)!!
        db.mediaDao().updateAll(listOf(row.copy(trashedAt = now - (daysAgo * TrashRetention.DAY_MS).toLong())))
        return db.mediaDao().getById(id)!!
    }

    @Test
    fun `永久保留——到期项也不删除、不通知`() = runBlocking {
        settings.setRetentionDays(null)
        val item = trashedDaysAgo("forever.jpg", daysAgo = 400.0)
        val outcome = retention.runOnce(now)
        assertEquals(0, outcome.deleted)
        assertEquals(0, outcome.expiringSoon)
        assertNull(outcome.retentionDays)
        assertTrue(File(item.path).exists())
        assertEquals(1, repo.getTrashed().size)
        assertTrue(notifier.deleted.isEmpty())
        assertTrue(notifier.expiring.isEmpty())
    }

    @Test
    fun `默认保留 30 天——29 天半前的临期提醒、30 天半前的彻底删除并通知`() = runBlocking {
        val soon = trashedDaysAgo("soon.jpg", daysAgo = 29.5)
        val overdue = trashedDaysAgo("overdue.jpg", daysAgo = 30.5)
        val fresh = trashedDaysAgo("fresh.jpg", daysAgo = 1.0)

        val outcome = retention.runOnce(now)

        assertEquals(30, settings.retentionDaysSync())
        assertEquals(30, outcome.retentionDays)
        assertEquals(1, outcome.deleted)
        assertEquals(1, outcome.expiringSoon)
        assertFalse(File(overdue.path).exists())                       // 到期：文件删除
        assertNull(db.mediaDao().getById(overdue.id))                   //       行删除
        assertTrue(File(soon.path).exists())                            // 临期：保留
        assertTrue(File(fresh.path).exists())                           // 新进：保留
        assertEquals(listOf(1), notifier.deleted)
        assertEquals(listOf(1 to 30), notifier.expiring)
    }

    @Test
    fun `改短为 7 天——6 天前的临期提醒、8 天前的彻底删除（DoD 场景）`() = runBlocking {
        settings.setRetentionDays(7)
        val soon = trashedDaysAgo("s7.jpg", daysAgo = 6.0)
        val overdue = trashedDaysAgo("o7.jpg", daysAgo = 8.0)
        val mid = trashedDaysAgo("m7.jpg", daysAgo = 20.0)              // 超过 7 天，同样到期

        val outcome = retention.runOnce(now)

        assertEquals(7, outcome.retentionDays)
        assertEquals(2, outcome.deleted)
        assertEquals(1, outcome.expiringSoon)
        assertFalse(File(overdue.path).exists())
        assertFalse(File(mid.path).exists())
        assertTrue(File(soon.path).exists())
        assertEquals(listOf(2), notifier.deleted)
        assertEquals(listOf(1 to 7), notifier.expiring)
    }

    @Test
    fun `剩余 4 天不算临期——不提醒不删除`() = runBlocking {
        trashedDaysAgo("edge.jpg", daysAgo = 26.0)                      // 30 − 26 = 4 天
        val outcome = retention.runOnce(now)
        assertEquals(0, outcome.deleted)
        assertEquals(0, outcome.expiringSoon)
        assertTrue(notifier.expiring.isEmpty())
    }

    @Test
    fun `remainingDays——恰好到期为 0、不足一天向上取整为 1、剩余 3 天为 3`() {
        val base = MediaItem(
            path = "/x/a.jpg", parentDir = "/x", fileName = "a.jpg", ext = "jpg",
            category = Categories.PHOTO, sizeBytes = 1, width = 1, height = 1, durationMs = 0,
            dateTaken = now, dateModified = now, trashed = true, trashedAt = now - 30 * TrashRetention.DAY_MS
        )
        assertEquals(0, TrashRetention.remainingDays(base, 30, now))
        assertTrue(TrashRetention.isExpired(base, 30, now))
        assertEquals(1, TrashRetention.remainingDays(base, 30, now - TrashRetention.DAY_MS + 1))
        assertEquals(3, TrashRetention.remainingDays(base, 30, now - 3 * TrashRetention.DAY_MS))
        assertEquals("剩余 2 天", TrashRetention.remainingLabel(base, 30, now - 2 * TrashRetention.DAY_MS))
        assertEquals("永久保留", TrashRetention.remainingLabel(base, null, now))
    }

    @Test
    fun `保留期设置——默认 30、改 7、改永久、跨实例持久`() = runBlocking {
        assertEquals(30, settings.retentionDaysSync())
        assertEquals(30, settings.retentionDays.first())
        settings.setRetentionDays(7)
        assertEquals(7, settings.retentionDaysSync())
        assertEquals(7, SharedPrefsAppSettings(context).retentionDaysSync())
        settings.setRetentionDays(90)
        assertEquals(90, settings.retentionDays.first())
        settings.setRetentionDays(null)
        assertNull(settings.retentionDaysSync())
        assertNull(SharedPrefsAppSettings(context).retentionDaysSync())
        assertEquals(listOf(7, 30, 90, null), AppSettings.OPTIONS)
        assertEquals("永久", AppSettings.label(null))
        assertEquals("30 天", AppSettings.label(30))
    }
}
