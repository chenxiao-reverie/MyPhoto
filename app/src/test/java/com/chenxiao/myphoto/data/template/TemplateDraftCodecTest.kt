package com.chenxiao.myphoto.data.template

import com.chenxiao.myphoto.data.db.Categories
import com.chenxiao.myphoto.data.db.SizeOps
import com.chenxiao.myphoto.data.db.SizeRule
import com.chenxiao.myphoto.data.db.SizeRulesCodec
import com.chenxiao.myphoto.data.db.SizeTemplate
import com.chenxiao.myphoto.data.db.rulesSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4b 编辑器草稿：合并/展开/校验（M2-T2） */
class TemplateDraftCodecTest {

    @Test
    fun `库到草稿——同操作符同数值的多类别规则合并为一行`() {
        val rules = listOf(
            SizeRule(Categories.PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.RAW, SizeOps.GE, 35),
            SizeRule(Categories.LIVE_PHOTO, SizeOps.GE, 35),
            SizeRule(Categories.VIDEO, SizeOps.GE, 100)
        )
        val draft = TemplateDraftCodec.fromRules("一刻相册超限", true, rules)
        assertEquals("一刻相册超限", draft.name)
        assertTrue(draft.pinned)
        assertEquals(2, draft.rules.size)
        assertEquals(
            setOf(Categories.PHOTO, Categories.RAW, Categories.LIVE_PHOTO),
            draft.rules[0].categories
        )
        assertEquals(35L, draft.rules[0].minMb)
        assertEquals(setOf(Categories.VIDEO), draft.rules[1].categories)
    }

    @Test
    fun `草稿到库——每行按类别展开，介于保留 max 其他归 0`() {
        val draft = TemplateDraft(
            name = "T",
            rules = listOf(
                RuleDraft(setOf(Categories.PHOTO, Categories.RAW), SizeOps.BETWEEN, 10, 50),
                RuleDraft(setOf(Categories.VIDEO), SizeOps.LE, 20)
            )
        )
        val rules = TemplateDraftCodec.toRules(draft)
        assertEquals(3, rules.size)
        val photo = rules.first { it.category == Categories.PHOTO }
        assertEquals(SizeOps.BETWEEN, photo.op)
        assertEquals(10L, photo.minMb)
        assertEquals(50L, photo.maxMb)
        val video = rules.first { it.category == Categories.VIDEO }
        assertEquals(0L, video.maxMb)
    }

    @Test
    fun `往返一致——seed 模板经草稿展开后规则集合不变`() {
        val seed = com.chenxiao.myphoto.data.db.SeedData.sizeTemplates.first()
        val rules = SizeRulesCodec.decode(seed.rulesJson)
        val expanded = TemplateDraftCodec.toRules(TemplateDraftCodec.fromTemplate(seed))
        assertEquals(rules, expanded)
    }

    @Test
    fun `校验——名称空、类别空、数值 0、介于上限不大于下限`() {
        val bad = TemplateDraft(
            name = "  ",
            rules = listOf(
                RuleDraft(emptySet(), SizeOps.GE, 10),
                RuleDraft(setOf(Categories.PHOTO), SizeOps.GE, 0),
                RuleDraft(setOf(Categories.VIDEO), SizeOps.BETWEEN, 50, 50)
            )
        )
        val v = TemplateDraftCodec.validate(bad)
        assertFalse(v.isValid)
        assertEquals("请输入模板名称", v.nameError)
        assertEquals("至少选择一个类别", v.ruleErrors[0])
        assertEquals("请输入大于 0 的数值", v.ruleErrors[1])
        assertEquals("上限需大于下限", v.ruleErrors[2])
    }

    @Test
    fun `校验通过`() {
        val ok = TemplateDraft(
            name = "视频大文件",
            rules = listOf(RuleDraft(setOf(Categories.VIDEO), SizeOps.GE, 100))
        )
        val v = TemplateDraftCodec.validate(ok)
        assertTrue(v.isValid)
        assertNull(v.nameError)
    }

    @Test
    fun `空规则模板载入得到一行空草稿`() {
        val draft = TemplateDraftCodec.fromRules("x", false, emptyList())
        assertEquals(1, draft.rules.size)
        assertTrue(draft.rules[0].categories.isEmpty())
    }

    @Test
    fun `规则摘要文案与 seed 一致`() {
        val seed = SizeTemplate(
            name = "n",
            rulesJson = SizeRulesCodec.encode(listOf(SizeRule(Categories.VIDEO, SizeOps.BETWEEN, 10, 100)))
        )
        assertEquals("视频 10–100MB", seed.rulesSummary())
    }
}
