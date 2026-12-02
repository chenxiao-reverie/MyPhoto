package com.chenxiao.myphoto.ui.stats

import com.chenxiao.myphoto.ui.theme.LightMyPhotoColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** P6 自绘图表的点击命中：柱 x 区间 + 环极角反算（与 Canvas 绘制角一致） */
class StatsChartGeometryTest {

    @Test
    fun `柱命中按七等分槽位`() {
        // 左 12 右 412，7 槽每槽约 57.14
        val left = 12f
        val right = 412f
        val slot = (right - left) / 7
        assertEquals(0, StatsChartGeometry.barIndexAt(left + 1f, 7, left, right))
        assertEquals(0, StatsChartGeometry.barIndexAt(left + slot - 1f, 7, left, right))
        assertEquals(1, StatsChartGeometry.barIndexAt(left + slot + 1f, 7, left, right))
        assertEquals(6, StatsChartGeometry.barIndexAt(right - 1f, 7, left, right))
        assertNull(StatsChartGeometry.barIndexAt(left - 1f, 7, left, right))
        assertNull(StatsChartGeometry.barIndexAt(right, 7, left, right))
        assertNull(StatsChartGeometry.barIndexAt(100f, 0, left, right))
    }

    @Test
    fun `环段命中以十二点为起点顺时针且中心空白不响应`() {
        // 4 段各 90°：0=12点→3点, 1=3点→6点, 2=6点→9点, 3=9点→12点
        val sweeps = listOf(90f, 90f, 90f, 90f)
        assertEquals(0, StatsChartGeometry.donutIndexAt(70f, 20f, 70f, 70f, 40f, 60f, sweeps))
        assertEquals(1, StatsChartGeometry.donutIndexAt(120f, 70f, 70f, 70f, 40f, 60f, sweeps))
        assertEquals(2, StatsChartGeometry.donutIndexAt(70f, 120f, 70f, 70f, 40f, 60f, sweeps))
        assertEquals(3, StatsChartGeometry.donutIndexAt(20f, 70f, 70f, 70f, 40f, 60f, sweeps))
        // 中心空白 / 环外 / 空数据
        assertNull(StatsChartGeometry.donutIndexAt(70f, 70f, 70f, 70f, 40f, 60f, sweeps))
        assertNull(StatsChartGeometry.donutIndexAt(70f, 5f, 70f, 70f, 40f, 60f, sweeps))
        assertNull(StatsChartGeometry.donutIndexAt(120f, 70f, 70f, 70f, 40f, 60f, emptyList()))
    }

    @Test
    fun `环段配色全部由令牌派生`() {
        val ink = LightMyPhotoColors
        (0..6).forEach { i ->
            assertNotNull(StatsChartGeometry.sliceColor(i, ink))
        }
        assertEquals(ink.accent, StatsChartGeometry.sliceColor(0, ink))
        assertEquals(StatsChartGeometry.sliceColor(0, ink), StatsChartGeometry.sliceColor(6, ink))
    }
}
