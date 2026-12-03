package com.chenxiao.myphoto.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * rulesJson 序列化往返（M1-T2 DoD）。
 */
class SizeRulesCodecTest {

    @Test
    fun `往返_完整规则列表`() {
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.VIDEO, SizeOps.BETWEEN, 10, 100),
            SizeRule(Categories.RAW, SizeOps.LE, 5)
        )
        val decoded = SizeRulesCodec.decode(SizeRulesCodec.encode(rules))
        assertEquals(rules, decoded)
    }

    @Test
    fun `往返_默认maxMb`() {
        val rules = listOf(SizeRule(Categories.PHOTO, SizeOps.GE, 35))
        val json = SizeRulesCodec.encode(rules)
        // 默认值也应显式/隐式可解码
        assertEquals(rules, SizeRulesCodec.decode(json))
    }

    @Test
    fun `往返_空列表`() {
        assertEquals(emptyList<SizeRule>(), SizeRulesCodec.decode(SizeRulesCodec.encode(emptyList())))
    }

    @Test
    fun `内置模板seed可解码`() {
        val seed = SeedData.sizeTemplates.first()
        val rules = SizeRulesCodec.decode(seed.rulesJson)
        assertEquals(4, rules.size)
        assertTrue(rules.all { it.minMb in setOf(30L, 100L) })
        // 照片/RAW/live ≥30（v1.6 用户裁决 35→30），视频 ≥100
        assertEquals(30L, rules.first { it.category == Categories.PHOTO }.minMb)
        assertEquals(30L, rules.first { it.category == Categories.RAW }.minMb)
        assertEquals(30L, rules.first { it.category == Categories.LIVE_PHOTO }.minMb)
        assertEquals(100L, rules.first { it.category == Categories.VIDEO }.minMb)
    }

    @Test
    fun `未知字段容错`() {
        // 前向兼容：老 JSON 新字段缺失不崩溃
        val json = """[{"category":"PHOTO","op":"GE","minMb":35}]"""
        val rules = SizeRulesCodec.decode(json)
        assertEquals(SizeRule(Categories.PHOTO, SizeOps.GE, 35), rules.first())
    }
}
