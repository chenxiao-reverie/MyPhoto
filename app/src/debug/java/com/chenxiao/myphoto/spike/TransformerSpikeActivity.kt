package com.chenxiao.myphoto.spike

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File

/**
 * M6-T0 Gate spike（仅 debug 构建）：验证 Media3 Transformer 在小米 15 Ultra 可硬件转码。
 *
 * adb 启动：
 *   adb shell am start -n com.chenxiao.myphoto/.spike.TransformerSpikeActivity \
 *     --es input /sdcard/DCIM/Camera/VID_xxx.mp4 \
 *     --ei bitrate 4000000 [--ez plain true]
 * 输出固定写到 app 内部 cacheDir/spike_out.mp4（避免外部目录权限变量），
 * 结果以 TAG=TransformerSpike 写 logcat，同时落 cacheDir/spike_result.txt。
 * 输入只读、不碰用户文件与索引。
 */
class TransformerSpikeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = intent.getStringExtra("input")
        val bitrate = intent.getIntExtra("bitrate", 4_000_000)
        val plain = intent.getBooleanExtra("plain", false) // true=不设自定义码率（对照诊断）
        if (input == null) {
            log("FAIL 参数缺失：需要 --es input ...")
            finish()
            return
        }
        val inFile = File(input)
        if (!inFile.exists()) {
            log("FAIL 输入不存在：$input")
            writeResult("FAIL 输入不存在：$input")
            finish()
            return
        }
        val outFile = File(cacheDir, "spike_out.mp4")
        if (outFile.exists()) outFile.delete()
        val inMb = inFile.length() / 1024f / 1024f
        log("START input=${inFile.name} ${String.format("%.2f", inMb)}MB -> cache/spike_out.mp4, bitrate=$bitrate, plain=$plain")

        val started = System.currentTimeMillis()
        val builder = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) =
                    done(outFile, inMb, started)
                override fun onError(composition: Composition, result: ExportResult, e: ExportException) =
                    done(outFile, inMb, started, "${e.errorCode} ${e.message}")
            })
        if (!plain) {
            builder.setEncoderFactory(
                DefaultEncoderFactory.Builder(this)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(bitrate).build()
                    )
                    .build()
            )
        }
        try {
            builder.build().start(EditedMediaItem.Builder(MediaItem.fromUri(inFile.path)).build(), outFile.path)
        } catch (t: Throwable) {
            done(outFile, inMb, started, "抛异常 ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun done(outFile: File, inMb: Float, started: Long, error: String? = null) {
        val ms = System.currentTimeMillis() - started
        val msg = if (error != null) {
            "FAIL $error elapsed=${ms}ms"
        } else if (outFile.exists() && outFile.length() > 0) {
            val outMb = outFile.length() / 1024f / 1024f
            "OK out=${String.format("%.2f", outMb)}MB in=${String.format("%.2f", inMb)}MB " +
                "elapsed=${ms}ms bytes=${outFile.length()}"
        } else {
            "FAIL 输出文件为空 elapsed=${ms}ms"
        }
        log(msg)
        writeResult(msg)
        finish()
    }

    private fun log(msg: String) = Log.i("TransformerSpike", msg)

    private fun writeResult(msg: String) {
        runCatching { File(cacheDir, "spike_result.txt").writeText(msg) }
    }
}
