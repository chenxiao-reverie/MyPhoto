package com.chenxiao.myphoto.media.compress

/**
 * 图片质量迭代的纯算法（D16 / 方案书 §16.8）。
 *
 * 规则：从模板给定 q 起步，若产出 exceeds targetSizeKb 则按步长降 q，
 * 最多 6 轮、q 下限 40；若降到 40 仍超限，接受 40 的结果（诚实返回，不伪造达标）。
 * 抽成纯函数便于单测覆盖边界，不依赖 Android Bitmap。
 */
object QualityIterations {

    const val MIN_QUALITY = 40
    const val MAX_ROUNDS = 6

    /**
     * @param startQuality 模板质量（40–95）
     * @param targetSizeKb 目标体积 KB，<=0 表示不做体积迭代（直接返回 startQuality）
     * @param sizeAtQuality 给定 q 估算产出 KB 的纯函数（真调用时 = 实际压缩后的字节数/1024）
     * @return 迭代结果：最终 q、轮数、是否达标
     */
    data class Result(val quality: Int, val rounds: Int, val met: Boolean)

    fun solve(
        startQuality: Int,
        targetSizeKb: Int,
        sizeAtQuality: (Int) -> Int
    ): Result {
        val start = startQuality.coerceIn(MIN_QUALITY, 95)
        if (targetSizeKb <= 0) return Result(start, 0, true)

        var q = start
        var rounds = 1
        var size = sizeAtQuality(q)
        while (size > targetSizeKb && q > MIN_QUALITY && rounds < MAX_ROUNDS) {
            // 步长按剩余区间折半（先快后稳）；最后一轮直接落到下限，保证 6 轮内触底
            val step = ((q - MIN_QUALITY) + 1) / 2
            q = if (rounds == MAX_ROUNDS - 1) MIN_QUALITY else (q - step).coerceAtLeast(MIN_QUALITY)
            rounds++
            size = sizeAtQuality(q)
        }
        return Result(q, rounds, size <= targetSizeKb)
    }

    /**
     * 降采样 inSampleSize：按 2 的幂取最大不过采样值（宽高任一超过目标即缩小）。
     * @return 1 表示不降采样
     */
    fun inSampleSize(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        if (targetW <= 0 && targetH <= 0) return 1
        // 单维为 0 时按另一维等比推算（如小红书模板 宽1080/高0）
        val wantW = if (targetW > 0) targetW else {
            val ratio = targetH.toFloat() / srcH
            (srcW * ratio).toInt()
        }
        val wantH = if (targetH > 0) targetH else {
            val ratio = targetW.toFloat() / srcW
            (srcH * ratio).toInt()
        }
        var sample = 1
        while (srcW / 2 / sample >= wantW && srcH / 2 / sample >= wantH && sample < 32) {
            sample *= 2
        }
        return sample
    }

    /** SCALE：保比例缩放到「不超过目标框」；某边目标为 0 表示该边不设限 */
    fun scaleTo(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 0 to 0
        if (targetW <= 0 && targetH <= 0) return srcW to srcH
        val ratio = when {
            targetW > 0 && targetH > 0 -> minOf(targetW.toFloat() / srcW, targetH.toFloat() / srcH)
            targetW > 0 -> targetW.toFloat() / srcW
            else -> targetH.toFloat() / srcH
        }
        if (ratio >= 1f) return srcW to srcH
        return maxOf(1, (srcW * ratio).toInt()) to maxOf(1, (srcH * ratio).toInt())
    }

    /** 中心裁剪框：left/top 为源图裁剪起点，w/h 为裁剪尺寸（保持目标宽高比） */
    data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

    /** CROP：先算中心裁剪框，再由 ImageCompressor 用 Matrix 应用后缩放到目标尺寸 */
    fun cropRect(srcW: Int, srcH: Int, targetW: Int, targetH: Int): CropRect {
        if (srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0) {
            return CropRect(0, 0, srcW, srcH)
        }
        val targetRatio = targetW.toFloat() / targetH
        val srcRatio = srcW.toFloat() / srcH
        val (cropW, cropH) = if (srcRatio > targetRatio) {
            (srcH * targetRatio).toInt().coerceAtLeast(1) to srcH
        } else {
            srcW to (srcW / targetRatio).toInt().coerceAtLeast(1)
        }
        return CropRect((srcW - cropW) / 2, (srcH - cropH) / 2, cropW, cropH)
    }

    /** CROP 最终输出尺寸（裁剪框按比例缩放到目标框内） */
    fun cropTo(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Pair<Int, Int> {
        val r = cropRect(srcW, srcH, targetW, targetH)
        return scaleTo(r.width, r.height, targetW, targetH)
    }
}
