package com.chenxiao.myphoto.data.tasks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** M6-T4/T5 队列语义（v1.5 起服务净化）：串行取首个 QUEUED、失败记录继续、重试回队列、汇总。
 *  注意：read() 过滤历史 COMPRESS 行——本测试构造的均为默认 TYPE_SANITIZE 任务。 */
@RunWith(RobolectricTestRunner::class)
class SanitizeTaskStoreTest {

    private lateinit var store: SanitizeTaskStore

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("myphoto_compress_tasks", Context.MODE_PRIVATE).edit().clear().commit()
        store = SanitizeTaskStore(context)
    }

    private fun task(id: Long, name: String = "p$id") = SanitizeTask(
        id = id, sourcePath = "/sdcard/$name.jpg", fileName = name, mediaItemId = id,
        category = "PHOTO", beforeBytes = 1000
    )

    @Test
    fun `入队去重且串行取首个`() {
        store.enqueue(listOf(task(1), task(2), task(1)))
        assertEquals(2, store.tasks.value.size)
        assertEquals(1L, store.nextQueued()!!.id)
        store.markRunning(1)
        assertEquals(2L, store.nextQueued()!!.id) // 运行中不再被取到
        assertNull(store.current.value?.let { if (it.id == 2L) it else null })
    }

    @Test
    fun `失败记录继续且重试回队列`() {
        store.enqueue(listOf(task(1), task(2)))
        store.markRunning(1)
        store.markFailed(1, "模板不存在")
        assertEquals(SanitizeTask.STATUS_FAILED, store.tasks.value.first { it.id == 1L }.status)
        assertEquals(2L, store.nextQueued()!!.id)

        store.retry(1)
        assertEquals(SanitizeTask.STATUS_QUEUED, store.tasks.value.first { it.id == 1L }.status)
        assertNull(store.tasks.value.first { it.id == 1L }.error)
    }

    @Test
    fun `成功后汇总节省字节`() {
        store.enqueue(listOf(task(1), task(2)))
        store.markRunning(1)
        store.markSuccess(1, 400)
        store.markRunning(2)
        store.markSuccess(2, 300)
        val s = store.summary()
        assertEquals(2, s.total)
        assertEquals(2, s.done)
        assertEquals(0, s.failed)
        assertEquals(1300L, s.savedBytes)
        assertNull(store.current.value)
    }

    @Test
    fun `清空已完成保留排队项`() {
        store.enqueue(listOf(task(1), task(2), task(3)))
        store.markSuccess(1, 100)
        store.markFailed(2, "err")
        store.clearFinished()
        assertEquals(listOf(3L), store.tasks.value.map { it.id })
    }

    @Test
    fun `重建store后任务持久化`() = runBlocking {
        store.enqueue(listOf(task(7), task(8)))
        store.markSuccess(7, 500)
        val restored = SanitizeTaskStore(ApplicationProvider.getApplicationContext())
        assertEquals(2, restored.tasks.value.size)
        assertEquals(SanitizeTask.STATUS_SUCCESS, restored.tasks.value.first { it.id == 7L }.status)
        assertTrue(restored.tasks.value.any { it.status == SanitizeTask.STATUS_QUEUED })
    }
}
