package com.chenxiao.myphoto.data.repository

import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.MediaItem
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** 回收站最小链路（M2-T3 → M4 复用）：同卷 rename + DB 标记；失败不中断 */
@RunWith(RobolectricTestRunner::class)
class TrashRepositoryTest {

    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: TrashRepository
    private lateinit var sourceDir: File

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TrashRepository(db.mediaDao())
        sourceDir = File(Environment.getExternalStorageDirectory(), "DCIM/Camera").apply { mkdirs() }
    }

    @After
    fun teardown() = db.close()

    private suspend fun insertFile(name: String, bytes: ByteArray): MediaItem {
        val f = File(sourceDir, name).apply { writeBytes(bytes) }
        val item = MediaItem(
            path = f.path,
            parentDir = sourceDir.path,
            fileName = name,
            ext = name.substringAfterLast('.'),
            category = Categories.PHOTO,
            sizeBytes = bytes.size.toLong(),
            width = 100, height = 100, durationMs = 0,
            dateTaken = System.currentTimeMillis(),
            dateModified = System.currentTimeMillis()
        )
        val id = db.mediaDao().insertAll(listOf(item)).first()
        return db.mediaDao().getById(id)!!
    }

    @Test
    fun `移入回收站——文件 rename 进 trash 目录，行标记 trashed 并记原路径`() = runBlocking {
        val item = insertFile("a.jpg", byteArrayOf(1, 2, 3))
        val result = repo.moveToTrash(listOf(item.id))

        assertEquals(1, result.moved)
        assertEquals(0, result.failed)
        assertFalse(File(item.path).exists())
        val row = db.mediaDao().getById(item.id)!!
        assertTrue(row.trashed)
        assertNotNull(row.trashedAt)
        assertEquals(item.path, row.originalPath)
        assertEquals(repo.trashDir().path, row.parentDir)
        assertTrue(File(row.path).exists())
        assertEquals("a.jpg", File(row.path).name)
        // 网格/筛选只看 trashed=0 → 自动消失
        assertEquals(0, db.mediaDao().totalCount())
        assertEquals(1, db.mediaDao().observeTrashCount().first())
    }

    @Test
    fun `回收站同名不覆盖——冲突时以 id 前缀区分`() = runBlocking {
        val x = insertFile("dup.jpg", byteArrayOf(1))
        // 让 trash 目录里已有同名文件
        repo.trashDir().mkdirs()
        File(repo.trashDir(), "dup.jpg").writeBytes(byteArrayOf(9))
        repo.moveToTrash(listOf(x.id))
        val rowX = db.mediaDao().getById(x.id)!!
        assertTrue(File(rowX.path).name.startsWith("${x.id}_"))
        // 原有同名文件未被覆盖
        assertEquals(9, File(repo.trashDir(), "dup.jpg").readBytes()[0].toInt())
    }

    @Test
    fun `单项失败不中断——缺失文件计入 failed 并带原因`() = runBlocking {
        val ok = insertFile("ok.jpg", byteArrayOf(1))
        val gone = insertFile("gone.jpg", byteArrayOf(1))
        File(gone.path).delete()
        val result = repo.moveToTrash(listOf(ok.id, gone.id))
        assertEquals(1, result.moved)
        assertEquals(1, result.failed)
        assertTrue(result.error != null)
        assertFalse(db.mediaDao().getById(gone.id)!!.trashed)
    }

    @Test
    fun `已回收项重复移入为空操作`() = runBlocking {
        val item = insertFile("once.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(item.id))
        val again = repo.moveToTrash(listOf(item.id))
        assertEquals(0, again.moved)
        assertEquals(0, again.failed)
    }
}
