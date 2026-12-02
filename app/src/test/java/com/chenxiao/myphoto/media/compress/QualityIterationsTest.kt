package com.chenxiao.myphoto.media.compress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M6-T1 DoD：质量迭代逻辑单测（q 下限 40、≤6 轮、达标判定）。
 * 同时覆盖 inSampleSize / SCALE / CROP 几何，避免依赖 Android Bitmap。
 */
class QualityIterationsTest {

    @Test
    fun `目标为0时不做体积迭代`() {
        val r = QualityIterations.solve(85, 0) { 99999 }
        assertEquals(85, r.quality)
        assertEquals(0, r.rounds)
        assertTrue(r.met)
    }

    @Test
    fun `首轮达标直接返回不降质`() {
        val r = QualityIterations.solve(85, 1500) { if (it == 85) 1200 else 0 }
        assertEquals(85, r.quality)
        assertEquals(1, r.rounds)
        assertTrue(r.met)
    }

    @Test
    fun `超限逐轮降q直到达标`() {
        // 模拟：q>=70 时 3000KB，q=69..55 时 2000KB，q<=54 时 1400KB
        val sizeAt = { q: Int -> when { q >= 70 -> 3000; q >= 55 -> 2000; else -> 1400 } }
        val r = QualityIterations.solve(85, 1500, sizeAt)
        assertTrue(r.met)
        assertTrue(r.quality <= 54)
        assertTrue(r.rounds <= QualityIterations.MAX_ROUNDS)
        assertTrue(r.rounds >= 2)
    }

    @Test
    fun `降到下限仍超限则诚实返回未达标`() {
        val r = QualityIterations.solve(85, 100) { 5000 }
        assertEquals(QualityIterations.MIN_QUALITY, r.quality)
        assertEquals(QualityIterations.MAX_ROUNDS, r.rounds)
        assertFalse(r.met)
    }

    @Test
    fun `起始质量被钳制在40到95`() {
        assertEquals(95, QualityIterations.solve(100, 0) { 1 }.quality)
        assertEquals(40, QualityIterations.solve(10, 0) { 1 }.quality)
    }

    @Test
    fun `迭代轮数不超过6轮`() {
        var calls = 0
        val r = QualityIterations.solve(95, 1) { calls++; Int.MAX_VALUE }
        assertEquals(QualityIterations.MAX_ROUNDS, calls)
        assertEquals(QualityIterations.MAX_ROUNDS, r.rounds)
    }

    @Test
    fun `inSampleSize按2的幂不过采样`() {
        assertEquals(1, QualityIterations.inSampleSize(4000, 3000, 0, 0))
        assertEquals(2, QualityIterations.inSampleSize(4000, 3000, 1080, 0))
        // 4000/4=1000 < 1080，故最大不过采样为 2
        assertEquals(2, QualityIterations.inSampleSize(4000, 3000, 1080, 1080))
        // 源已小于目标 → 不放大
        assertEquals(1, QualityIterations.inSampleSize(800, 600, 1080, 1080))
    }

    @Test
    fun `SCALE保比例且单维为0时按比例算`() {
        assertEquals(1080 to 810, QualityIterations.scaleTo(4000, 3000, 1080, 0))
        assertEquals(1440 to 1080, QualityIterations.scaleTo(4000, 3000, 0, 1080))
        // 双方限定取 min 比例：4000×3000 → 1080×810（不裁剪、不放大）
        assertEquals(1080 to 810, QualityIterations.scaleTo(4000, 3000, 1080, 1080))
        // 源小于目标不放大
        assertEquals(800 to 600, QualityIterations.scaleTo(800, 600, 1080, 1080))
    }

    @Test
    fun `CROP中心裁剪框保持目标比例`() {
        // 4:3 源裁成 1:1 → 宽不变、高=宽，left=0、top=(3000-3000)/2=0（高本来=3000、宽4000→裁3000×3000）
        val r = QualityIterations.cropRect(4000, 3000, 1080, 1080)
        assertEquals(3000, r.width)
        assertEquals(3000, r.height)
        assertEquals(500, r.left)
        assertEquals(0, r.top)
        assertEquals(1080 to 1080, QualityIterations.cropTo(4000, 3000, 1080, 1080))
        // 竖源裁横目标
        val v = QualityIterations.cropRect(3000, 4000, 1080, 1080)
        assertEquals(3000, v.width)
        assertEquals(3000, v.height)
        assertEquals(0, v.left)
        assertEquals(500, v.top)
    }
}
