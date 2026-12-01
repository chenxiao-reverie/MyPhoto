package com.chenxiao.myphoto.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * 几何与间距令牌（UI 规格 §2.3）。
 * 间距基准 4dp：页边距 16 / 区块间距 20 / 分组内 12 / 列表行内 10。
 * 圆角：卡片 16 / chip·胶囊 999 / BottomSheet 顶 24 / 缩略图 8 / 按钮 12。
 */
object ShapeTokens {
    val card = RoundedCornerShape(16.dp)
    val chip = RoundedCornerShape(999.dp)
    val sheetTop = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val thumb = RoundedCornerShape(8.dp)
    val button = RoundedCornerShape(12.dp)
    val field = RoundedCornerShape(8.dp)   // 输入框
}

object SpacingTokens {
    val pageMargin = 16.dp
    val blockGap = 20.dp
    val groupGap = 12.dp
    val rowGap = 10.dp
}

object GridTokens {
    const val GRID_COLUMNS = 4          // 手机竖屏 4 列
    val gridGap = 2.dp                  // 贴紧感
    val listThumb = 56.dp               // 结果页/回收站列表行缩略图
    const val bottomNavHeight = 64      // dp + 系统 inset
    const val badgeDot = 4              // dp，回收站 Tab 小圆点
}
