package com.chenxiao.myphoto.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chenxiao.myphoto.data.db.MyPhotoDatabase
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import com.chenxiao.myphoto.data.di.SeedCallback
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** P4 模板管理数据链路（M2-T2 DoD：CRUD / 拖拽排序回写 / 恢复默认落末位） */
@RunWith(RobolectricTestRunner::class)
class TemplateRepositoryTest {

    private lateinit var db: MyPhotoDatabase
    private lateinit var repo: TemplateRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MyPhotoDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(SeedCallback)
            .build()
        repo = TemplateRepository(db, db.sizeTemplateDao(), db.compressTemplateDao())
    }

    @After
    fun teardown() = db.close()

    private fun rules(mb: Long) = listOf(SizeRule(com.chenxiao.myphoto.data.db.Categories.VIDEO, "GE", mb))

    @Test
    fun `新建追加末位且非内置`() = runBlocking {
        val id = repo.createSizeTemplate("视频大文件", rules(200), pinned = true)
        val all = db.sizeTemplateDao().getAll()
        assertEquals(2, all.size)
        val created = all.first { it.id == id }
        assertEquals(1, created.sortIndex)          // seed 占 0
        assertFalse(created.isBuiltin)
        assertTrue(created.pinned)
        assertEquals(1, SizeRulesCodec.decode(created.rulesJson).size)
    }

    @Test
    fun `编辑内置模板保留 isBuiltin 与 sortIndex`() = runBlocking {
        val seed = db.sizeTemplateDao().getAll().first()
        repo.updateSizeRules(seed.id, "改过的模板", rules(999), pinned = false)
        val after = db.sizeTemplateDao().getById(seed.id)!!
        assertEquals("改过的模板", after.name)
        assertTrue(after.isBuiltin)
        assertEquals(0, after.sortIndex)
        assertFalse(after.pinned)
        assertEquals(999L, SizeRulesCodec.decode(after.rulesJson).first().minMb)
    }

    @Test
    fun `复制——副本后缀、非内置、不置顶、落末位`() = runBlocking {
        val newId = repo.duplicateSizeTemplate(db.sizeTemplateDao().getAll().first().id)
        val copy = db.sizeTemplateDao().getById(newId)!!
        assertEquals("一刻相册超限 副本", copy.name)
        assertFalse(copy.isBuiltin)
        assertFalse(copy.pinned)
        assertEquals(1, copy.sortIndex)
    }

    @Test
    fun `重命名与置顶切换`() = runBlocking {
        val id = db.sizeTemplateDao().getAll().first().id
        repo.renameSizeTemplate(id, "  新名字 ")
        repo.setSizePinned(id, false)
        val t = db.sizeTemplateDao().getById(id)!!
        assertEquals("新名字", t.name)
        assertFalse(t.pinned)
    }

    @Test
    fun `删除后可恢复默认且 seed 落末位`() = runBlocking {
        val dao = db.sizeTemplateDao()
        dao.deleteById(dao.getAll().first().id)
        assertEquals(0, dao.count())

        val a = repo.createSizeTemplate("A", rules(1), false)
        val b = repo.createSizeTemplate("B", rules(2), false)
        assertEquals(1, repo.restoreSizeDefaults())
        assertEquals(0, repo.restoreSizeDefaults())      // 已存在同名不再重复
        val all = dao.getAll()
        assertEquals(listOf(a, b), all.take(2).map { it.id })
        val seed = all.last()
        assertEquals("一刻相册超限", seed.name)
        assertTrue(seed.isBuiltin)
        assertTrue(seed.pinned)
        assertEquals(2, seed.sortIndex)                 // 末位
    }

    @Test
    fun `拖拽排序回写 sortIndex 且与 pinned 解耦`() = runBlocking {
        val dao = db.sizeTemplateDao()
        val s = dao.getAll().first().id                 // seed pinned, sortIndex 0
        val x = repo.createSizeTemplate("X", rules(1), false)
        val y = repo.createSizeTemplate("Y", rules(2), true)

        // 拖成 Y, X, seed：pinned 的 seed 被拖到末位，顺序仍应完全跟随拖拽（D19）
        repo.reorderSizeTemplates(listOf(y, x, s))
        val ordered = dao.getAll()
        assertEquals(listOf(y, x, s), ordered.map { it.id })
        assertEquals(listOf(0, 1, 2), ordered.map { it.sortIndex })
        assertTrue(ordered.last().pinned)              // pinned 不变，不强制排前
        // pinned 集合顺序 = sortIndex 顺序（主页胶囊行依据）
        assertEquals(listOf(y, s), dao.observePinned().first().map { it.id })
    }

    @Test
    fun `恢复默认不重复同名 seed`() = runBlocking {
        assertEquals(0, repo.restoreSizeDefaults())
        assertEquals(1, db.sizeTemplateDao().count())
    }

    @Test
    fun `压缩组——置顶、排序、恢复默认按名称去重`() = runBlocking {
        val dao = db.compressTemplateDao()
        val first = dao.getAll().first()
        repo.setCompressPinned(first.id, true)
        assertTrue(dao.getById(first.id)!!.pinned)

        val ids = dao.getAll().map { it.id }.reversed()
        repo.reorderCompressTemplates(ids)
        assertEquals(ids, dao.getAll().map { it.id })

        assertEquals(0, repo.restoreCompressDefaults())
        dao.deleteById(first.id)
        assertEquals(1, repo.restoreCompressDefaults())
        val restored = dao.getAll().first { it.name == first.name }
        assertEquals(4, restored.sortIndex)           // 落末位（剩余 4 个占 0..3）
    }
}
