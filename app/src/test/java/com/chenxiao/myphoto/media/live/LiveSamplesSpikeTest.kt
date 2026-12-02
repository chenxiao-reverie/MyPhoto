package com.chenxiao.myphoto.media.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/**
 * M3-T2 真机 spike：小米动态照片样本验证（任务书 §8 R1 触发点）。
 *
 * 样本来源：真机 `adb pull` 若干小米动态照片 + 若干普通 JPG（作为负样本）到本地目录，二选一指定：
 *   - 环境变量 MYPHOTO_LIVE_SAMPLES=/abs/path
 *   - 默认 ~/myphoto-samples/live/
 * 目录不存在或为空 → 测试跳过（不失败）；存在时逐文件跑 MotionPhotoParser，
 * 要求：XMP 声明为 live 的文件 100% 命中且 [MotionPhotoValidator.verify] 通过；普通 JPG 不得误判。
 * 输出逐文件报表（文件名 / 大小 / 识别级别 / offset / length）供台账 §9.3 记录。
 */
class LiveSamplesSpikeTest {

    private fun sampleDir(): File? {
        val env = System.getenv("MYPHOTO_LIVE_SAMPLES")?.takeIf { it.isNotBlank() }?.let(::File)
        val home = File(System.getProperty("user.home"), "myphoto-samples/live")
        return (env ?: home).takeIf { it.isDirectory }
    }

    private fun isDeclaredLive(file: File): Boolean = try {
        RandomAccessFile(file, "r").use { raf ->
            val len = minOf(256L * 1024L, raf.length()).toInt()
            val buf = ByteArray(len)
            raf.readFully(buf)
            val head = String(buf, Charsets.ISO_8859_1)
            head.contains("GCamera:MotionPhoto") || head.contains("GCamera:MicroVideo")
        }
    } catch (_: Exception) {
        false
    }

    @Test
    fun `真机样本_live识别率100 percent_偏移落在ftyp`() {
        val dir = sampleDir()
        val files = dir?.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "heic") }
            ?.sortedBy { it.name } ?: emptyList()
        assumeTrue("无真机样本目录（$dir），跳过：请 adb pull 小米动态照片后设置 MYPHOTO_LIVE_SAMPLES", files.isNotEmpty())

        val report = StringBuilder()
        report.appendLine("file\tsize\tformat\toffset\tlength\tdeclaredLive\tftypTruth")
        var declaredLive = 0
        var hits = 0
        val failures = mutableListOf<String>()
        for (f in files) {
            val declared = isDeclaredLive(f)
            val truth = ftypOffsets(f)              // 全文件暴力扫描的真实 MP4 起点（独立于解析器）
            val info = MotionPhotoParser.parse(f)
            val valid = info != null && MotionPhotoValidator.verify(f, info)
            if (declared) {
                declaredLive++
                if (valid) hits++ else failures += "${f.name}: 未识别或偏移校验失败 ($info)"
            } else if (info != null) {
                failures += "${f.name}: 普通 JPG 误判为 live ($info)"
            }
            // 解析出的 offset 必须等于暴力扫描到的 MP4 起点之一（偏移正确性，R1）
            if (info != null && truth.isNotEmpty() && info.offset !in truth.map { it.first }) {
                failures += "${f.name}: offset ${info.offset} 不在真实 ftyp 位置 $truth"
            }
            if (info == null && truth.isNotEmpty()) {
                failures += "${f.name}: 文件内存在 MP4(${truth.first()}) 但解析器未识别"
            }
            report.appendLine(
                "${f.name}\t${f.length()}\t${info?.format ?: "-"}\t${info?.offset ?: -1}\t${info?.length ?: -1}\t$declared\t${truth.firstOrNull() ?: "-"}"
            )
        }
        println("==== LiveSamplesSpikeTest report ====\n$report====")
        assumeTrue("样本目录中没有 XMP 声明的 live 照片，无法验证识别率", declaredLive > 0)
        assertEquals("识别率必须 100%，失败项：$failures", 0, failures.size)
        assertEquals(declaredLive, hits)
        assertTrue(hits > 0)
    }

    /** 暴力扫描全文件：所有「前 4 字节为合法 box size」的 ftyp 位置 */
    private fun ftypOffsets(file: File): List<Pair<Long, Long>> {
        val data = file.readBytes()
        val out = ArrayList<Pair<Long, Long>>()
        var i = 0
        while (true) {
            val j = indexOf(data, byteArrayOf('f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()), i)
            if (j < 4) break
            val size = ((data[j - 4].toLong() and 0xFF) shl 24) or ((data[j - 3].toLong() and 0xFF) shl 16) or
                ((data[j - 2].toLong() and 0xFF) shl 8) or (data[j - 1].toLong() and 0xFF)
            if (size in 8..(data.size - (j - 4))) out += (j - 4L) to size
            i = j + 1
        }
        return out
    }

    private fun indexOf(data: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..data.size - needle.size) {
            for (k in needle.indices) if (data[i + k] != needle[k]) continue@outer
            return i
        }
        return -1
    }
}
