package com.chenxiao.myphoto.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** M6-T2：输出方式三态与另存位置的持久化（D14「记住此方式」前提） */
@RunWith(RobolectricTestRunner::class)
class CompressOutputSettingsTest {

    private lateinit var settings: SharedPrefsAppSettings

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("myphoto_settings", Context.MODE_PRIVATE).edit().clear().commit()
        settings = SharedPrefsAppSettings(context)
    }

    @Test
    fun `默认每次询问与后缀另存`() = runBlocking {
        assertEquals(CompressOutputMode.ASK, settings.compressOutputModeSync())
        assertEquals(CompressOutputMode.ASK, settings.compressOutputMode.first())
        assertEquals(CompressSaveLocation.SUFFIX, settings.compressSaveLocationSync())
    }

    @Test
    fun `记住覆盖模式后同步与Flow一致`() = runBlocking {
        settings.setCompressOutputMode(CompressOutputMode.OVERWRITE)
        assertEquals(CompressOutputMode.OVERWRITE, settings.compressOutputModeSync())
        assertEquals(CompressOutputMode.OVERWRITE, settings.compressOutputMode.first())
        // 切换后仍可改回另存
        settings.setCompressOutputMode(CompressOutputMode.SAVE_AS)
        assertEquals(CompressOutputMode.SAVE_AS, settings.compressOutputMode.first())
    }

    @Test
    fun `另存位置统一目录可持久化`() = runBlocking {
        settings.setCompressSaveLocation(CompressSaveLocation.UNIFIED)
        assertEquals(CompressSaveLocation.UNIFIED, settings.compressSaveLocationSync())
        assertEquals(CompressSaveLocation.UNIFIED, settings.compressSaveLocation.first())
    }

    @Test
    fun `未知store值回退安全默认`() {
        assertEquals(CompressOutputMode.ASK, CompressOutputMode.from("BOGUS"))
        assertEquals(CompressOutputMode.ASK, CompressOutputMode.from(null))
        assertEquals(CompressSaveLocation.SUFFIX, CompressSaveLocation.from("BOGUS"))
    }
}
