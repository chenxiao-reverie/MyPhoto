package com.chenxiao.myphoto.data.db

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 焦段分档（方案书 §16.7，任务书 §4 测试基线）：
 * <16 超广 / 16–24 广角 / 24–35 标准 / 35–70 中焦 / 70–200 长焦 / >200 超长焦 / 缺失未知。
 */
class FocalBandsTest {

    @Test
    fun `分档边界`() {
        assertEquals(FocalBands.ULTRA_WIDE, FocalBands.of(15))
        assertEquals(FocalBands.WIDE, FocalBands.of(16))        // 16 属广角
        assertEquals(FocalBands.WIDE, FocalBands.of(23))
        assertEquals(FocalBands.STANDARD, FocalBands.of(24))    // 24 属标准
        assertEquals(FocalBands.STANDARD, FocalBands.of(34))
        assertEquals(FocalBands.MID_TELE, FocalBands.of(35))    // 35 属中焦
        assertEquals(FocalBands.MID_TELE, FocalBands.of(69))
        assertEquals(FocalBands.TELE, FocalBands.of(70))        // 70 属长焦
        assertEquals(FocalBands.TELE, FocalBands.of(200))       // 200 含在长焦
        assertEquals(FocalBands.SUPER_TELE, FocalBands.of(201)) // >200 超长焦
    }

    @Test
    fun `典型机型焦段`() {
        // 小米 15 Ultra 主摄等效 23mm、超广 14mm、长焦 70/100/200
        assertEquals(FocalBands.WIDE, FocalBands.of(23))
        assertEquals(FocalBands.ULTRA_WIDE, FocalBands.of(14))
        assertEquals(FocalBands.TELE, FocalBands.of(70))
        assertEquals(FocalBands.TELE, FocalBands.of(100))
        assertEquals(FocalBands.TELE, FocalBands.of(200))
        // A7C 41mm → 中焦
        assertEquals(FocalBands.MID_TELE, FocalBands.of(41))
    }

    @Test
    fun `缺失归未知`() {
        assertEquals(FocalBands.UNKNOWN, FocalBands.of(null))
    }

    @Test
    fun `分档顺序与标签齐全`() {
        assertEquals(7, FocalBands.ordered.size)
        FocalBands.ordered.forEach { band ->
            require(FocalBands.labels.containsKey(band)) { "缺少标签：$band" }
        }
    }
}
