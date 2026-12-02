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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 回收站（M2-T3 移入 + M4-T1 恢复 / 彻底删除 / 清空）：
 * 同卷 rename + DB 标记；单项失败不中断；恢复冲突加「(恢复)」且绝不覆盖。
 */
@RunWith(RobolectricTestRunner::class)
class TrashRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: TrashRepository
    private lateinit var sourceDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TrashRepository(context, db.mediaDao())
        sourceDir = File(Environment.getExternalStorageDirectory(), "DCIM/Camera").apply { mkdirs() }
    }

    @After
    fun teardown() {
        db.close()
        repo.trashDir().deleteRecursively()
        sourceDir.deleteRecursively()
    }

    private suspend fun insertFile(name: String, bytes: ByteArray, dir: File = sourceDir): MediaItem {
        dir.mkdirs()
        val f = File(dir, name).apply { writeBytes(bytes) }
        val item = MediaItem(
            path = f.path,
            parentDir = dir.path,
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

    // ---- M2-T3 移入 ----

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
    fun `移入后 trash 目录含 · nomedia——系统媒体库不索引回收站（R4）`() = runBlocking {
        val item = insertFile("hide.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(item.id))
        assertTrue(File(repo.trashDir(), ".nomedia").exists())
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

    // ---- M4-T1 恢复 ----

    @Test
    fun `恢复——文件 rename 回原路径，行回 trashed=0 并清空 originalPath`() = runBlocking {
        val item = insertFile("back.jpg", byteArrayOf(1, 2, 3, 4))
        repo.moveToTrash(listOf(item.id))
        val result = repo.restore(listOf(item.id))

        assertEquals(1, result.done)
        assertEquals(0, result.failed)
        assertTrue(File(item.path).exists())
        assertEquals(4, File(item.path).length().toInt())
        val row = db.mediaDao().getById(item.id)!!
        assertFalse(row.trashed)
        assertNull(row.trashedAt)
        assertNull(row.originalPath)
        assertEquals(item.path, row.path)
        assertEquals("back.jpg", row.fileName)
        assertEquals(sourceDir.path, row.parentDir)
        // 回到网格 / 从回收站列表消失
        assertEquals(1, db.mediaDao().totalCount())
        assertEquals(0, db.mediaDao().observeTrashCount().first())
        assertEquals(0, repo.getTrashed().size)
    }

    @Test
    fun `恢复冲突——原路径被占用则加「(恢复)」后缀且不覆盖占用文件`() = runBlocking {
        val item = insertFile("conflict.jpg", byteArrayOf(1, 2))
        repo.moveToTrash(listOf(item.id))
        // 原位置出现了新文件（例如相机重新拍出同名照片，且已被扫描入库）
        val occupant = insertFile("conflict.jpg", byteArrayOf(9, 9, 9, 9, 9))
        val result = repo.restore(listOf(item.id))

        assertEquals(1, result.done)
        val row = db.mediaDao().getById(item.id)!!
        assertEquals("conflict(恢复).jpg", row.fileName)
        assertEquals(sourceDir.path, row.parentDir)
        assertEquals(2, File(row.path).length().toInt())           // 回收站里的原内容
        assertEquals(5, File(item.path).length().toInt())          // 占用文件原封未动
        assertFalse(row.trashed)
        assertNull(row.originalPath)
        assertNotNull(db.mediaDao().getById(occupant.id))          // 占用行不受影响
        assertEquals(2, db.mediaDao().totalCount())
    }

    @Test
    fun `恢复失败不中断——回收站文件缺失计入 failed，行保持 trashed`() = runBlocking {
        val ok = insertFile("r_ok.jpg", byteArrayOf(1))
        val missing = insertFile("r_missing.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(ok.id, missing.id))
        val missingRow = db.mediaDao().getById(missing.id)!!
        File(missingRow.path).delete()
        val result = repo.restore(listOf(ok.id, missing.id))

        assertEquals(1, result.done)
        assertEquals(1, result.failed)
        assertTrue(result.error!!.contains("不存在"))
        val still = db.mediaDao().getById(missing.id)!!
        assertTrue(still.trashed)                                   // 失败项留在回收站
        assertNotNull(still.originalPath)
        assertTrue(File(ok.path).exists())
    }

    @Test
    fun `恢复已不在回收站的项为空操作`() = runBlocking {
        val item = insertFile("active.jpg", byteArrayOf(1))
        val result = repo.restore(listOf(item.id))
        assertEquals(0, result.done)
        assertEquals(0, result.failed)
    }

    // ---- M4-T1 彻底删除 / 清空 ----

    @Test
    fun `彻底删除——文件删除且行删除，不触碰回收站外的行`() = runBlocking {
        val a = insertFile("del_a.jpg", byteArrayOf(1))
        val b = insertFile("del_b.jpg", byteArrayOf(1))
        val active = insertFile("keep.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(a.id, b.id))
        val trashPathA = db.mediaDao().getById(a.id)!!.path
        val trashPathB = db.mediaDao().getById(b.id)!!.path

        val result = repo.deleteForever(listOf(a.id, b.id, active.id))

        assertEquals(2, result.done)
        assertEquals(0, result.failed)
        assertFalse(File(trashPathA).exists())
        assertFalse(File(trashPathB).exists())
        assertNull(db.mediaDao().getById(a.id))
        assertNull(db.mediaDao().getById(b.id))
        // 活跃行既不删文件也不删行
        assertTrue(File(active.path).exists())
        assertNotNull(db.mediaDao().getById(active.id))
        assertEquals(1, db.mediaDao().totalCount())
        assertEquals(0, db.mediaDao().observeTrashCount().first())
    }

    @Test
    fun `彻底删除——文件已不存在时仅删行，视为成功`() = runBlocking {
        val item = insertFile("ghost.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(item.id))
        File(db.mediaDao().getById(item.id)!!.path).delete()
        val result = repo.deleteForever(listOf(item.id))
        assertEquals(1, result.done)
        assertEquals(0, result.failed)
        assertNull(db.mediaDao().getById(item.id))
    }

    @Test
    fun `清空回收站——全部 trashed 项文件与行一并删除，活跃项保留`() = runBlocking {
        val a = insertFile("e_a.jpg", byteArrayOf(1))
        val b = insertFile("e_b.png", byteArrayOf(2))
        val active = insertFile("e_keep.jpg", byteArrayOf(1))
        repo.moveToTrash(listOf(a.id, b.id))
        val paths = db.mediaDao().getByIds(listOf(a.id, b.id)).map { it.path }

        val result = repo.emptyTrash()

        assertEquals(2, result.done)
        assertEquals(0, result.failed)
        paths.forEach { assertFalse(File(it).exists()) }
        assertEquals(0, repo.getTrashed().size)
        assertTrue(File(active.path).exists())
        assertEquals(1, db.mediaDao().totalCount())
    }
}
