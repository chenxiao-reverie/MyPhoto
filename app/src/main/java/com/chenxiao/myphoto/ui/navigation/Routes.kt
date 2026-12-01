package com.chenxiao.myphoto.ui.navigation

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

    /** 顶层 Tab 集合：底部导航返回栈行为用 */
    val topLevel = listOf(GALLERY, STATS, TRASH)
}
