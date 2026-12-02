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
class SanitizeOutputSettingsTest {

    private lateinit var settings: SharedPrefsAppSettings

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("myphoto_settings", Context.MODE_PRIVATE).edit().clear().commit()
        settings = SharedPrefsAppSettings(context)
    }

    @Test
    fun `默认每次询问与后缀另存`() = runBlocking {
        assertEquals(SanitizeOutputMode.ASK, settings.sanitizeOutputModeSync())
        assertEquals(SanitizeOutputMode.ASK, settings.sanitizeOutputMode.first())
        assertEquals(SanitizeSaveLocation.SUFFIX, settings.sanitizeSaveLocationSync())
    }

    @Test
    fun `记住覆盖模式后同步与Flow一致`() = runBlocking {
        settings.setSanitizeOutputMode(SanitizeOutputMode.OVERWRITE)
        assertEquals(SanitizeOutputMode.OVERWRITE, settings.sanitizeOutputModeSync())
        assertEquals(SanitizeOutputMode.OVERWRITE, settings.sanitizeOutputMode.first())
        // 切换后仍可改回另存
        settings.setSanitizeOutputMode(SanitizeOutputMode.SAVE_AS)
        assertEquals(SanitizeOutputMode.SAVE_AS, settings.sanitizeOutputMode.first())
    }

    @Test
    fun `另存位置统一目录可持久化`() = runBlocking {
        settings.setSanitizeSaveLocation(SanitizeSaveLocation.UNIFIED)
        assertEquals(SanitizeSaveLocation.UNIFIED, settings.sanitizeSaveLocationSync())
        assertEquals(SanitizeSaveLocation.UNIFIED, settings.sanitizeSaveLocation.first())
    }

    @Test
    fun `未知store值回退安全默认`() {
        assertEquals(SanitizeOutputMode.ASK, SanitizeOutputMode.from("BOGUS"))
        assertEquals(SanitizeOutputMode.ASK, SanitizeOutputMode.from(null))
        assertEquals(SanitizeSaveLocation.SUFFIX, SanitizeSaveLocation.from("BOGUS"))
    }

    // ---- 落盘方式解析（UI 规格 §5：ASK 不是落盘方式，只决定是否弹窗）----

    @Test
    fun `ASK不作为落盘方式始终兜底另存`() {
        assertEquals(
            SanitizeOutputMode.SAVE_AS,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = SanitizeOutputMode.ASK, configured = SanitizeOutputMode.OVERWRITE
            )
        )
        assertEquals(
            SanitizeOutputMode.SAVE_AS,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = null, configured = SanitizeOutputMode.ASK
            )
        )
    }

    @Test
    fun `显式落盘方式优先于设置默认`() {
        assertEquals(
            SanitizeOutputMode.OVERWRITE,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = SanitizeOutputMode.OVERWRITE, configured = SanitizeOutputMode.ASK
            )
        )
        assertEquals(
            SanitizeOutputMode.SAVE_AS,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = SanitizeOutputMode.SAVE_AS, configured = SanitizeOutputMode.OVERWRITE
            )
        )
    }

    @Test
    fun `未指定时沿用设置默认`() {
        assertEquals(
            SanitizeOutputMode.OVERWRITE,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = null, configured = SanitizeOutputMode.OVERWRITE
            )
        )
        assertEquals(
            SanitizeOutputMode.SAVE_AS,
            com.chenxiao.myphoto.data.sanitize.SanitizeOutputPolicy.resolveMode(
                requested = null, configured = SanitizeOutputMode.SAVE_AS
            )
        )
    }
}
