package com.chenxiao.myphoto.media.raw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * M3-T1 真机 spike：A7C ARW / 小米 DNG 嵌入预览提取验证（任务书 §8「RAW 预览」触发点）。
 *
 * 样本：真机 `adb pull` 若干 ARW/DNG 到本地目录，二选一指定：
 *   - 环境变量 MYPHOTO_RAW_SAMPLES=/abs/path
 *   - 默认 ~/myphoto-samples/raw/
 * 目录不存在或为空 → 测试跳过；存在时逐文件提取，要求 100% 成功且 JPEG 结构合法（SOI…EOI），
 * 输出报表（文件 / 大小 / 预览宽×高 / viaFallback / offset）供台账 §9.3 记录。
 * 失败样本保留在样本目录，按任务书 §8「台账记 BLOCKED + 失败样本保留」处理。
 */
class RawSamplesSpikeTest {

    private fun sampleDir(): File? {
        val env = System.getenv("MYPHOTO_RAW_SAMPLES")?.takeIf { it.isNotBlank() }?.let(::File)
        val home = File(System.getProperty("user.home"), "myphoto-samples/raw")
        return (env ?: home).takeIf { it.isDirectory }
    }

    @Test
    fun `真机样本_RAW预览提取100 percent_且JPEG结构合法`() {
        val dir = sampleDir()
        val files = dir?.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("arw", "dng", "cr2", "nef", "nrw", "rw2", "orf", "pef", "srw", "raf") }
            ?.sortedBy { it.name } ?: emptyList()
        assumeTrue("无真机 RAW 样本目录（$dir），跳过：请 adb pull A7C ARW / 小米 DNG 后设置 MYPHOTO_RAW_SAMPLES", files.isNotEmpty())

        val report = StringBuilder()
        report.appendLine("file\tsize\tpreview\tviaFallback\toffset\tjpegBytes\torientation\texifInjected")
        val failures = mutableListOf<String>()
        for (f in files) {
            val preview = RawPreviewExtractor.extract(f)
            if (preview == null) {
                failures += "${f.name}: 提取失败"
                report.appendLine("${f.name}\t${f.length()}\t-\t-\t-\t-\t-\t-")
                continue
            }
            val jpeg = preview.jpeg
            val soi = jpeg.size > 4 && (jpeg[0].toInt() and 0xFF) == 0xFF && (jpeg[1].toInt() and 0xFF) == 0xD8
            val eoi = jpeg.size > 4 && (jpeg[jpeg.size - 2].toInt() and 0xFF) == 0xFF && (jpeg[jpeg.size - 1].toInt() and 0xFF) == 0xD9
            if (!soi || !eoi) failures += "${f.name}: JPEG 结构不合法（SOI=$soi EOI=$eoi）"
            if (preview.width <= 0 || preview.height <= 0) failures += "${f.name}: 尺寸异常 ${preview.width}x${preview.height}"
            // 竖拍（Orientation≠1）时预览必须带方向信息，否则 Coil 会横图显示
            val app1Exif = jpeg.size > 12 && (jpeg[2].toInt() and 0xFF) == 0xFF && (jpeg[3].toInt() and 0xFF) == 0xE1 &&
                String(jpeg, 6, 4, Charsets.ISO_8859_1) == "Exif"
            if (preview.orientation != 1 && !app1Exif) failures += "${f.name}: Orientation=${preview.orientation} 但预览未注入 Exif APP1"
            report.appendLine("${f.name}\t${f.length()}\t${preview.width}x${preview.height}\t${preview.viaFallback}\t${preview.offset}\t${jpeg.size}\t${preview.orientation}\t$app1Exif")
        }
        println("==== RawSamplesSpikeTest report ====\n$report====")
        assertTrue("存在提取失败：$failures", failures.isEmpty())
        assertNotNull(files.firstOrNull())
        assertEquals(files.size, report.lines().count { it.contains("\t") && !it.startsWith("file\t") })
    }
}
