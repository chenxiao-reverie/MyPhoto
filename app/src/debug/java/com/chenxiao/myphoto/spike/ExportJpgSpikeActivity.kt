package com.chenxiao.myphoto.spike

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import com.chenxiao.myphoto.media.compress.ExportJpg
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** M6-T6 验收 spike（仅 debug）：adb 启动实跑 RAW 导出 JPG。 */
@AndroidEntryPoint
class ExportJpgSpikeActivity : ComponentActivity() {
    @Inject lateinit var exporter: ExportJpg

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input") ?: run { log("FAIL 缺 input"); finish(); return }
        val output = intent.getStringExtra("output") ?: run { log("FAIL 缺 output"); finish(); return }
        CoroutineScope(Dispatchers.IO).launch {
            val size = exporter.previewSize(input)
            val r = exporter.export(input, File(output))
            log("${if (r.success) "OK" else "FAIL"} preview=$size out=${r.width}x${r.height} before=${r.beforeBytes} after=${r.afterBytes} err=${r.error}")
            finish()
        }
    }
    private fun log(msg: String) = Log.i("ExportJpgSpike", msg)
}
