package com.chenxiao.myphoto.spike

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import com.chenxiao.myphoto.data.db.CompressTemplate
import com.chenxiao.myphoto.data.db.FitModes
import com.chenxiao.myphoto.data.db.PhotoFormats
import com.chenxiao.myphoto.data.db.Platforms
import com.chenxiao.myphoto.data.settings.CompressOutputMode
import com.chenxiao.myphoto.media.compress.CompressExecutor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * M6-T1/T4 验收 spike（仅 debug）：adb 启动，实跑图片压缩管线并写 logcat。
 *   adb shell am start -n com.chenxiao.myphoto/.spike.ImageCompressSpikeActivity \
 *     --es input /sdcard/Pictures/MyPhotoSpike/in.jpg --es output /sdcard/Pictures/MyPhotoSpike/out.jpg
 */
@AndroidEntryPoint
class ImageCompressSpikeActivity : ComponentActivity() {

    @Inject lateinit var executor: CompressExecutor

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input") ?: run { log("FAIL 缺 input"); finish(); return }
        val output = intent.getStringExtra("output") ?: run { log("FAIL 缺 output"); finish(); return }
        val targetKb = intent.getIntExtra("targetKb", 1500)
        CoroutineScope(Dispatchers.IO).launch {
            val template = CompressTemplate(
                name = "spike", platform = Platforms.XHS, photoFormat = PhotoFormats.JPEG,
                jpegQuality = 85, targetWidth = 1080, targetHeight = 0,
                fitMode = FitModes.SCALE, targetSizeKb = targetKb,
                videoWidth = 0, videoHeight = 0, videoBitrateMbps = 8
            )
            val r = executor.execute(input, "PHOTO", 0L, template, CompressOutputMode.SAVE_AS)
            // spike 把产物从默认另存路径搬到指定 output，便于 adb 核对
            val defaultOut = File(File(input).parentFile, "${File(input).nameWithoutExtension}_compressed.${File(input).extension}")
            if (r.success && defaultOut.exists()) defaultOut.renameTo(File(output))
            log("${if (r.success) "OK" else "FAIL"} before=${r.beforeBytes} after=${r.afterBytes} out=$output err=${r.error}")
            finish()
        }
    }

    private fun log(msg: String) = Log.i("ImageCompressSpike", msg)
}
