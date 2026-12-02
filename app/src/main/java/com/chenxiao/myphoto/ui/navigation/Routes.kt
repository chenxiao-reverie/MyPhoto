package com.chenxiao.myphoto.ui.navigation

import android.net.Uri
import com.chenxiao.myphoto.data.filter.FilterSpec
import kotlinx.serialization.json.Json

/**
 * 导航图（UI 规格 §3.2）。
 * 底部 3 Tab 为顶层 destination；其余均为相册 Tab 内二级页面。
 */
object Routes {
    const val GALLERY = "gallery"
    const val STATS = "stats"
    const val TRASH = "trash"

    const val DETAIL_ARG_ITEM_ID = "itemId"
    const val DETAIL = "detail/{$DETAIL_ARG_ITEM_ID}"
    fun detail(itemId: Long) = "detail/$itemId"

    // ---- P3 筛选结果页（P2 与 P6 下钻共用；spec 为 FilterSpec JSON，Uri 编码进路径段）----
    const val FILTER_ARG_SPEC = "spec"
    const val FILTER_ARG_TITLE = "title"
    const val FILTER_RESULT = "filterResult/{$FILTER_ARG_SPEC}/{$FILTER_ARG_TITLE}"

    fun filterResult(spec: FilterSpec, title: String): String {
        val json = Json.encodeToString(FilterSpec.serializer(), spec)
        return "filterResult/${Uri.encode(json)}/${Uri.encode(title)}"
    }

    // ---- P4 模板管理 / P4b 规则编辑器（M2-T2）；templateId = -1 表示新建 ----
    const val SETTINGS = "settings"
    const val TASKS = "tasks"
    const val TEMPLATES = "templates"
    const val TEMPLATE_EDITOR_ARG_ID = "templateId"
    const val NEW_TEMPLATE_ID = -1L
    const val TEMPLATE_EDITOR = "templateEditor/{$TEMPLATE_EDITOR_ARG_ID}"
    fun templateEditor(templateId: Long): String = "templateEditor/$templateId"

    // ---- P4c 压缩模板编辑器（M6-T3）；-1 表示新建 ----
    const val COMPRESS_TEMPLATE_EDITOR_ARG_ID = "templateId"
    const val COMPRESS_TEMPLATE_EDITOR = "compressTemplateEditor/{$COMPRESS_TEMPLATE_EDITOR_ARG_ID}"
    fun compressTemplateEditor(templateId: Long): String = "compressTemplateEditor/$templateId"

    /** 顶层 Tab 集合：底部导航返回栈行为用 */
    val topLevel = listOf(GALLERY, STATS, TRASH)
}
